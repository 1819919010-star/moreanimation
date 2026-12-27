package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.client.render.EffectRenderContext;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.tileentity.TileEntityMaidBed;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import java.util.*;

/** 后端只发布当前可见立方体的副本；被子既不持有也不写回模型骨骼。 */
@Mod.EventBusSubscriber(modid="moreanimation",value=Dist.CLIENT)
public final class BlanketSupport {
    public enum Role { HEAD, HEAD_DETAIL, BODY, ARM, SLEEVE, TAIL, IGNORE }
    public record Part(String bone,Role role,List<Vec3> corners) {
        public Part { corners=List.copyOf(corners); }
    }
    /** 网格只需要床头板的几何类别。颜色和方块实体只在采集时读取。 */
    public enum Headboard { PINK, BLUE, STANDARD }
    public record Frame(BlanketBed bed,String backend,String modelId,List<Part> parts,long tick,long generation,
                        Headboard headboard) {
        public Frame { parts=List.copyOf(parts); }
        public Frame(BlanketBed bed, String backend, String modelId, List<Part> parts, long tick, long generation) {
            this(bed, backend, modelId, parts, tick, generation, Headboard.PINK);
        }
    }
    private static final BlanketSurface.Mesh FIXED = BlanketDrape.fixed();
    private static final Logger LOG=LogUtils.getLogger();
    public static final int CAPTURE_INTERVAL=2, MAX_AGE=200, MAX_PARTS=2048;
    private static final long FRAME_BUDGET_NANOS=2_000_000;
    private static final double POSE_EPSILON_SQR=.003*.003, MAX_DISTANCE_SQR=64*64;
    private static final Map<UUID,SleepBlanketEntity> MARKERS=new HashMap<>();
    private static final Map<UUID,State> STATES=new HashMap<>();
    private static ClientLevel world;
    private static long generation=Long.MIN_VALUE;
    private static int frameCaptures;
    private static long frameNanos,captures,builds,reuses,captureNanos,buildNanos,drawNanos,drawCalls;
    private static final class State {
        final SleepBlanketEntity blanket;
        Object model;
        String modelId="",status="";
        long attempt=-100,captured=-100,lastLog=-100,statusLog=-100,seenTick=-1000,seenFrame=-1000,settleUntil,started;
        int interval=CAPTURE_INTERVAL;
        boolean fallback;
        Frame frame;
        BlanketSurface.Mesh mesh;
        final BlanketMotion motion = new BlanketMotion();
        BlanketReach reach = new BlanketReach();
        long graspStart = Long.MIN_VALUE;

        BlanketReach reach() {
            if (graspStart != blanket.tuckStart()) {
                graspStart = blanket.tuckStart();
                reach = new BlanketReach();
            }
            return reach;
        }
        BlanketDrape drape = new BlanketDrape();
        BlanketDrawMesh draw;
        State(SleepBlanketEntity blanket) {this.blanket=blanket;}
        void release() {YsmBlanketVertexSampler.release(model);model=null;frame=null;mesh=null;draw=null;drape=new BlanketDrape();reach=new BlanketReach();attempt=-100;fallback=false;status="";}
    }
    private static void world() {
        var next=Minecraft.getInstance().level;
        if(next!=world) {
            STATES.clear();MARKERS.clear();generation=Long.MIN_VALUE;world=next;
            BlanketPoseCapture.clear();YsmBlanketPoseCapture.clear();
            captures=builds=reuses=captureNanos=buildNanos=drawNanos=drawCalls=0;
        }
    }
    @SubscribeEvent public static void joined(EntityJoinLevelEvent event) {
        if(event.getLevel().isClientSide&&event.getEntity() instanceof SleepBlanketEntity blanket) {
            world();MARKERS.put(blanket.getUUID(),blanket);
        }
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        world();if(world==null)return;
        MARKERS.values().removeIf(e->e.isRemoved()||e.level()!=world);
        var active=new HashSet<UUID>();
        for(var blanket:MARKERS.values())if(blanket.blanketVisible())blanket.maidId().ifPresent(id->{
            active.add(id);var old=STATES.get(id);
            if(old==null||old.blanket!=blanket) {if(old!=null)old.release();STATES.put(id,new State(blanket));}
        });
        var iterator=STATES.entrySet().iterator();
        while(iterator.hasNext()) {var entry=iterator.next();if(!active.contains(entry.getKey())) {entry.getValue().release();iterator.remove();}}
        long now=world.getGameTime();
        for(var state:STATES.values())if(state.model!=null&&(!BlanketRenderConfig.RENDER.get()||now-state.seenTick>MAX_AGE))state.release();
    }
    public static boolean accepts(EntityMaid maid,MultiBufferSource buffers) {
        return BlanketRenderConfig.RENDER.get() && BlanketRenderConfig.CONTOUR.get()
                && maid.level()==world && maid.isAlive() && maid.isSleeping() && !maid.isInvisible() && !maid.isRemoved()
                && STATES.containsKey(maid.getUUID()) && EffectRenderContext.accepts(maid,buffers);
    }
    /** 只有实际蒙头时才采集耳朵和发饰，避免待机时因为发梢抖动重建整个床面。 */
    static boolean needsHeadDetails(EntityMaid maid) {
        var state = STATES.get(maid.getUUID());
        return state != null && (state.blanket.fold().hooded() || state.drape.coversHead());
    }

    public static boolean wantsCapture(EntityMaid maid,Object model) {
        var state=STATES.get(maid.getUUID());
        if(state==null||!BlanketRenderConfig.CONTOUR.get()||maid.level()!=world
                ||!state.blanket.blanketVisible()||!state.blanket.bed().contains(maid))return false;
        // 只有通过主视图准入的女仆会来到这里。阴影绘制读取上一份被面，不消耗轮廓采样预算。
        long frame = EffectRenderContext.frame();
        if (generation != frame) {
            generation=frame;
            frameCaptures=0;
            frameNanos=0;
        }
        var camera=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        double distance=maid.position().distanceToSqr(camera);
        if(distance>MAX_DISTANCE_SQR)return false;
        long now=world.getGameTime();
        state.seenTick=now;
        // 顶点流无法区分手臂，抓布时沿用入睡轮廓，暂时退出等待队列，别挡住别的床位。
        if (state.model == model && state.frame != null && state.blanket.tucking()
                && state.frame.backend().equals("ysm-stream")) {
            state.seenFrame = -1000;
            return false;
        }
        state.seenFrame=generation;
        state.interval=Math.max(BlanketRenderConfig.INTERVAL.get(),distance>32*32?12:distance>16*16?6:CAPTURE_INTERVAL);
        if(state.model==model&&now-state.attempt<state.interval)return false;
        if(frameCaptures>=BlanketRenderConfig.PER_FRAME.get()||frameNanos>=FRAME_BUDGET_NANOS)return false;
        // 按等待时间让位，低帧率或多女仆时也不会永远只有渲染顺序靠前的对象获得预算。
        for(var other:STATES.values())if(other!=state&&generation-other.seenFrame<=2
                &&now-other.attempt>=other.interval&&other.attempt<state.attempt)return false;
        state.attempt=now;state.started=System.nanoTime();frameCaptures++;captures++;
        if(state.model!=model) {state.release();state.model=model;state.attempt=now;state.started=System.nanoTime();}
        return true;
    }
    public static void capture(EntityMaid maid,Object model,String backend,String modelId,List<Part> parts) {
        var state=STATES.get(maid.getUUID());
        if(state==null||state.model!=model||maid.level()!=world||state.seenFrame!=EffectRenderContext.frame())return;
        try {
        var local=new ArrayList<Part>();boolean head=false,body=false;int tails=0;
        var bed = state.blanket.bed();
        boolean grasp = state.blanket.tucking();
        boolean uncover = state.blanket.routine() == BlanketRoutine.UNCOVER;
        if(parts.size()<=MAX_PARTS)for(var part:parts) {
            if(part.role()==Role.IGNORE||part.corners().size()!=8)continue;
            // 抓布时手掌在布面外。若把它再当支撑，下一帧的手和被子就会相互抬高。
            if (part.role() == Role.ARM && grasp && !uncover) continue;
            var corners=new ArrayList<Vec3>(8);boolean valid=true;
            for(var point:part.corners()) {
                var p=local(bed,point);
                if(!Double.isFinite(p.x)||!Double.isFinite(p.y)||!Double.isFinite(p.z)
                        ||Math.abs(p.x)>4||p.y<-.5||p.y>5||p.z< -3||p.z>5) {valid=false;break;}
                corners.add(p);
            }
            if(!valid)continue;
            // 推被时的袖子只影响外层，不参与手的目标高度，阻断布料和手臂互相抬高。
            var role = uncover && part.role() == Role.ARM ? Role.SLEEVE : part.role();
            local.add(new Part(part.bone(),role,corners));
            head|=part.role()==Role.HEAD;
            body|=part.role()!=Role.HEAD && part.role()!=Role.HEAD_DETAIL;
            if(part.role()==Role.TAIL)tails++;
        }
        if(!head||!body) {
            state.frame=null;state.mesh=null;state.draw=null;state.fallback=true;
            status(state,backend+" / 固定回退："+(!head?"缺少有效头部":"缺少有效身体")
                    +" / 有效几何="+local.size()+"/"+parts.size()+" / "+modelId);return;
        }
        long now=world.getGameTime();
        Headboard board = Headboard.PINK;
        if (needsHeadDetails(maid) && world.getBlockEntity(bed.head()) instanceof TileEntityMaidBed tile) {
            var color = tile.getColor();
            board = color == DyeColor.BLUE ? Headboard.BLUE : color == DyeColor.PINK ? Headboard.PINK : Headboard.STANDARD;
        }
        boolean same=state.modelId.equals(modelId)&&samePose(state.frame,local) && state.frame.headboard() == board;
        state.captured=now;
        // 姿态不变时不重做三角形裁切、松弛、法线与绘制顶点；落布过渡只持续到收敛。
        if(same&&state.mesh!=null&&now>=state.settleUntil) {reuses++;return;}
        if(!same)state.settleUntil=now+30;
        var frame=new Frame(bed,backend,modelId,local,now,generation,board);
        var previous=state.modelId.equals(modelId)?state.mesh:null;
        long start=System.nanoTime();
        var mesh=BlanketSurface.build(frame,previous);
        if(mesh==null) {state.frame=null;state.mesh=null;state.draw=null;state.fallback=true;status(state,backend+" / 固定回退：轮廓范围异常");return;}
        if(same&&settled(previous,mesh))state.settleUntil=now;
        state.frame=frame;state.mesh=mesh;state.draw=null;state.modelId=modelId;state.fallback=false;
        builds++;buildNanos+=System.nanoTime()-start;
        status(state,backend+" / 轮廓被面 / "+(backend.equals("ysm-stream")?"表面支撑="+local.size():"尾部支撑="+tails)+" / "+modelId);
        if(BlanketRenderConfig.DEBUG.get()&&now-state.lastLog>=40) {
            LOG.info("[blanket-contour] rebuild maid={} mode={} parts={} grid={}x{} ms={}",maid.getUUID(),backend,
                    local.size(),mesh.columns(),mesh.rows(),(System.nanoTime()-start)/1000000.0);
            state.lastLog=now;
        }
        } finally {long elapsed=System.nanoTime()-state.started;frameNanos+=elapsed;captureNanos+=elapsed;}
    }
    private static boolean samePose(Frame old,List<Part> parts) {
        if(old==null||old.parts().size()!=parts.size())return false;
        for(int i=0;i<parts.size();i++) {
            var a=old.parts().get(i);var b=parts.get(i);
            if(a.role()!=b.role()||!a.bone().equals(b.bone()))return false;
            for(int j=0;j<8;j++)if(a.corners().get(j).distanceToSqr(b.corners().get(j))>POSE_EPSILON_SQR)return false;
        }
        return true;
    }
    private static boolean settled(BlanketSurface.Mesh old,BlanketSurface.Mesh next) {
        if(old==null||old.columns()!=next.columns()||old.rows()!=next.rows()||old.xMin()!=next.xMin()||old.zMin()!=next.zMin()||old.step()!=next.step())return false;
        for(int i=0;i<old.points().length;i++)if(old.points()[i].distanceToSqr(next.points()[i])>POSE_EPSILON_SQR)return false;
        return true;
    }
    private static void status(State state,String status) {
        if(state.status.equals(status))return;
        long now=world.getGameTime();
        boolean transition=state.status.isEmpty()||state.status.contains("固定回退")!=status.contains("固定回退");
        state.status=status;
        // 调试文字保留实时面数；细小姿态变化不能让正常游戏日志按采样频率刷屏。
        if(transition||BlanketRenderConfig.DEBUG.get()&&now-state.statusLog>=100) {
            state.statusLog=now;LOG.info("[blanket-contour] maid={} mode={}",state.blanket.maidId(),status);
        }
    }
    static Collection<SleepBlanketEntity> markers() {
        return MARKERS.values();
    }

    static BlanketSurface.Mesh base(SleepBlanketEntity blanket) {
        var state = blanket.maidId().map(STATES::get).orElse(null);
        if (state == null || state.blanket != blanket) return null;
        if (!BlanketRenderConfig.CONTOUR.get() || state.fallback) return FIXED;
        return state.mesh;
    }

    public static BlanketSurface.Mesh mesh(SleepBlanketEntity blanket) {
        return mesh(blanket, Minecraft.getInstance().getFrameTime());
    }

    static BlanketSurface.Mesh mesh(SleepBlanketEntity blanket, float partial) {
        var base = base(blanket);
        if (base == null) return null;
        var state = STATES.get(blanket.maidId().orElseThrow());
        var frame = state.motion.sample(blanket, world.getGameTime() + (double) partial, state.reach(), base);
        return state.drape.update(base, frame, base == FIXED ? null : state.frame);
    }

    public static BlanketDrawMesh drawMesh(SleepBlanketEntity blanket) {
        var state = blanket.maidId().map(STATES::get).orElse(null);
        if (state == null || state.blanket != blanket || base(blanket) == null) return null;
        return state.draw = state.drape.draw();
    }

    public static boolean needsHands(EntityMaid maid) {
        if (!maid.isSleeping() || maid.level() != world || !maid.isAlive() || maid.isInvisible()) return false;
        var state = STATES.get(maid.getUUID());
        return state != null && state.blanket.busy() && state.blanket.blanketVisible() && !state.blanket.isRemoved()
                && BlanketRenderConfig.RENDER.get() && state.blanket.bed().contains(maid);
    }

    public record Hands(BlanketBed bed, BlanketTuck tuck, BlanketSurface.Mesh mesh,
                        BlanketSurface.Mesh base, BlanketReach reach, BlanketKick kick) {
        public Vec3 edge(double x) {
            if (tuck.inside()) return BlanketDrape.under(mesh, base, x, tuck).add(0, BlanketShape.SURFACE_OFFSET, 0);
            return BlanketDrape.edge(mesh, x).add(0, BlanketShape.SURFACE_OFFSET, 0);
        }
    }

    public static Hands hands(EntityMaid maid, float partial) {
        if (!needsHands(maid)) return null;
        var state = STATES.get(maid.getUUID());
        var marker = state.blanket;
        var base = base(marker);
        if (base == null) return null;
        var reach = state.reach();
        var frame = state.motion.sample(marker, world.getGameTime() + (double) partial, reach, base);
        if (frame.tuck().reach() < .0001 && !frame.kick().moving()) return null;
        var mesh = state.drape.update(base, frame, base == FIXED ? null : state.frame);
        return new Hands(marker.bed(), frame.tuck(), mesh, base, reach, frame.kick());
    }

    public static boolean fallback(SleepBlanketEntity blanket) {
        if(!BlanketRenderConfig.CONTOUR.get())return true;
        var state=blanket.maidId().map(STATES::get).orElse(null);return state!=null&&state.fallback;
    }
    public static void drew(long nanos) {drawCalls++;drawNanos+=nanos;}
    public static Map<String,Long> metrics() {
        long meshes=0,parts=0,vertices=0;
        for(var state:STATES.values()) {if(state.mesh!=null)meshes++;if(state.frame!=null)parts+=state.frame.parts().size();if(state.draw!=null)vertices+=state.draw.vertices().length/8;}
        return Map.ofEntries(Map.entry("states",(long)STATES.size()),Map.entry("meshes",meshes),Map.entry("parts",parts),Map.entry("vertices",vertices),
                Map.entry("captures",captures),Map.entry("builds",builds),Map.entry("reuses",reuses),Map.entry("captureNanos",captureNanos),
                Map.entry("buildNanos",buildNanos),Map.entry("drawNanos",drawNanos),Map.entry("drawCalls",drawCalls));
    }
    public static Frame frame(SleepBlanketEntity blanket) {
        var state=blanket.maidId().map(STATES::get).orElse(null);return state==null?null:state.frame;
    }
    public static String status(SleepBlanketEntity blanket) {
        var state=blanket.maidId().map(STATES::get).orElse(null);
        return state==null||state.status.isEmpty()?"固定回退：等待主世界姿态":state.status;
    }
    public static Vec3 local(BlanketBed bed,Vec3 point) {
        return bed.local(point);
    }
    @Mod.EventBusSubscriber(modid="moreanimation",value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.MOD)
    public static final class Reload {
        @SubscribeEvent public static void register(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener)manager->Minecraft.getInstance().execute(()->{
                for(var state:STATES.values())state.release();
                BlanketPoseCapture.clear();YsmBlanketPoseCapture.clear();
            }));
        }
    }
    private BlanketSupport() {}
}
