package com.github.JumDa5he.moreanimation.facecake;

import com.github.JumDa5he.moreanimation.client.tears.TearProfile;
import com.github.JumDa5he.moreanimation.client.tears.LocalTears;
import com.github.tartaricacid.simplebedrockmodel.client.bedrock.model.BedrockPart;
import com.github.tartaricacid.touhoulittlemaid.client.model.bedrock.BedrockModel;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** 原生模型使用本体明确提供的头部，不建立第二套骨骼搜索器。 */
public final class FaceCakeAnchors {
    private record Layout(BedrockPart head,BedrockPart blink,List<BedrockPart> chain,TearProfile.Face face,TearProfile paintedTears) {}
    private static final Map<BedrockModel<?>,Layout> BEDROCK=new WeakHashMap<>();
    private static final PoseStack WORK=new PoseStack();
    private FaceCakeAnchors() {}
    public static void clear() {BEDROCK.clear();}

    public static void bedrock(EntityMaid maid,BedrockModel<?> model,PoseStack rendered,MultiBufferSource buffers,int light) {
        if (maid.isYsmModel()) return;
        boolean cake = FaceCakeRenderer.accepts(maid,buffers);
        boolean tears = LocalTears.hasStates() && LocalTears.accepts(maid,buffers);
        if (!cake && !tears) return;
        var head=model.hasHead()?model.getHead():null;
        var blink=model.getModelMap().get("blink");
        var cached=BEDROCK.get(model);
        if(cached==null||cached.head!=head||cached.blink!=blink) {
            if(BEDROCK.size()>=128)BEDROCK.clear();
            cached=layout(head,blink);BEDROCK.put(model,cached);
        }
        if(cached.face==null) {if (cake) FaceCakeRenderer.capture(maid,"tlm-bedrock",model,head,maid.getModelId(),null,null,buffers,light);return;}
        WORK.last().pose().set(rendered.last().pose());WORK.last().normal().set(rendered.last().normal());
        for(var part:cached.chain) {
            if(!part.visible||part.xScale<=0||part.yScale<=0||part.zScale<=0) {
                if (cake) FaceCakeRenderer.capture(maid,"tlm-bedrock",model,head,maid.getModelId(),cached.face,null,buffers,light);return;
            }
            part.translateAndRotateAndScale(WORK);
        }
        // 原生模型局部 Y 向下；翻转局部 X/Y 保留正行列式，统一为已校准脸部的上方 +Y、前方 -Z。
        WORK.last().pose().rotateZ((float)Math.PI);
        if (cake) FaceCakeRenderer.capture(maid,"tlm-bedrock",model,head,maid.getModelId(),cached.face,WORK.last().pose(),buffers,light);
        if (tears && cached.paintedTears != null)
            LocalTears.capture(maid,new LocalTears.ModelKey("tlm-bedrock",model,maid.getModelId(),head),
                    cached.paintedTears,WORK.last().pose(),light);
    }

    /** 与接触求解共用原生头部的静态脸盒。 */
    public static TearProfile.Face face(BedrockPart head) {
        return layout(head,null).face;
    }

    private static Layout layout(BedrockPart head,BedrockPart blink) {
        if(head==null)return new Layout(null,blink,List.of(),null,null);
        List<BedrockPart> chain=new ArrayList<>();Set<BedrockPart> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        for(var p=head;p!=null;p=p.parent) {
            if(!seen.add(p)||chain.size()>=64)return new Layout(head,blink,List.of(),null,null);chain.add(p);
        }
        Collections.reverse(chain);
        Bounds best=null;double volume=0;
        PoseStack neutral=new PoseStack();Vector3f[] normals=new Vector3f[6];java.util.Arrays.setAll(normals,i->new Vector3f());
        // 只读取明确 Head 的实体方块一次，头饰和子树不参与脸部尺寸估计。
        for(var cube:head.cubes) {
            Bounds b=new Bounds();cube.compile(neutral.last(),normals,b,0,0,1,1,1,1);
            double width=b.maxX-b.minX,height=b.maxY-b.minY,depth=b.maxZ-b.minZ,v=width*height*depth;
            if(b.count>0&&width>.06&&height>.06&&depth>.02&&width/height>.35&&width/height<2.8&&v>volume) {volume=v;best=b;}
        }
        TearProfile.Face face=best==null?null:new TearProfile.Face("native-head","tlm-bedrock","Head",
                (float)-(best.minX+best.maxX)*8,(float)-(best.minY+best.maxY)*8,(float)best.minZ*16,
                (float)(best.maxX-best.minX)*16,(float)(best.maxY-best.minY)*16,false);
        // 贴图眼只接受头部直属的整脸眨眼平面。沿用原来的脸面尺寸校准，不按皮肤编号判断。
        TearProfile tears=null;
        if(blink!=null && blink.parent==head && blink.cubes.size()==1) {
            Bounds b=new Bounds();
            blink.cubes.get(0).compile(neutral.last(),normals,b,0,0,1,1,1,1);
            if(b.count>0 && Math.abs(b.maxX-b.minX-.5)<.002 && Math.abs(b.maxY-b.minY-.5)<.002 && b.maxZ-b.minZ<.002)
                tears=paintedReimuEyes(face);
        }
        return new Layout(head,blink,List.copyOf(chain),face,tears);
    }
    /** 本体灵梦的双眼画在 8×8 脸面上。开闭眼贴图差异在第 2–3、6–7 列和第 6–7 行。 */
    private static TearProfile paintedReimuEyes(TearProfile.Face face) {
        if (face == null || Math.abs(face.width()-8) > .02f || Math.abs(face.height()-8) > .02f) return null;
        float bottom = face.y()-4;
        float z = face.z()-.02f;
        var left = paintedTrail(face.x(),-1,bottom,z);
        var right = paintedTrail(face.x(),1,bottom,z);
        return new TearProfile("hakurei-eye-pixels","tlm-bedrock","head",left,right,.52f);
    }
    private static List<Vector3f> paintedTrail(float center, int side, float bottom, float z) {
        return List.of(new Vector3f(center+side*2.7f,bottom+1.2f,z),new Vector3f(center+side*2.67f,bottom+.65f,z),
                new Vector3f(center+side*2.6f,bottom,z));
    }
    private static final class Bounds implements VertexConsumer {
        double minX=Double.POSITIVE_INFINITY,minY=minX,minZ=minX,maxX=Double.NEGATIVE_INFINITY,maxY=maxX,maxZ=maxX;
        int count;
        public VertexConsumer vertex(double x,double y,double z) {minX=Math.min(minX,x);minY=Math.min(minY,y);minZ=Math.min(minZ,z);maxX=Math.max(maxX,x);maxY=Math.max(maxY,y);maxZ=Math.max(maxZ,z);count++;return this;}
        public VertexConsumer color(int r,int g,int b,int a) {return this;}
        public VertexConsumer uv(float u,float v) {return this;}
        public VertexConsumer overlayCoords(int u,int v) {return this;}
        public VertexConsumer uv2(int u,int v) {return this;}
        public VertexConsumer normal(float x,float y,float z) {return this;}
        public void endVertex() {}
        public void defaultColor(int r,int g,int b,int a) {}
        public void unsetDefaultColor() {}
    }
}
