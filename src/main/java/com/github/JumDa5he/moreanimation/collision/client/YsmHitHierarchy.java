package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.groom.GroomingYsm;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.JumDa5he.moreanimation.groom.YsmModelGeometry;

import java.util.HashMap;
import java.util.WeakHashMap;
import java.util.List;
import java.util.Map;

/** 只在绑定时读取父链和手足、耳尾的几何，避免逐帧处理模型顶点。 */
final class YsmHitHierarchy {
    record Bone(String parent,float x,float y,float z,boolean hasMesh,PalmGeometry palm,FootGeometry shoe,AppendageGeometry appendage) {}
    private static final Map<YsmModelGeometry, Map<String, Bone>> FILES = new WeakHashMap<>();

    static Map<String,Bone> find(String modelId,Object runtime,Map<String,ILocationBone> poses,Object revision) throws Exception {
        for (String category : List.of("custom", "builtin")) {
            try {
                var model = YsmModelGeometry.local(category, modelId);
                if (model == null) continue;
                var bones = FILES.computeIfAbsent(model, YsmHitHierarchy::describe);
                if (matches(bones, poses)) return bones;
            } catch (Exception ignored) { /* 文件与实际加载模型不一致时继续核对已有骨架资料。 */ }
        }
        var geometry=GroomingYsm.geometry(runtime,modelId,poses,revision);
        if(geometry==null)return Map.of();
        Map<String,Bone> out=new HashMap<>();
        geometry.forEach((n,b)->out.put(n,new Bone(b.parent(),b.pivot().x,b.pivot().y,b.pivot().z,!b.cubes().isEmpty(),
                PalmGeometry.archived(n,b),FootGeometry.archived(n,b),AppendageGeometry.archived(n,b,poses.get(n)))));
        return out;
    }

    private static Map<String, Bone> describe(YsmModelGeometry model) {
        var bones = new HashMap<String, Bone>();
        for (var bone : model.bones()) {
            var p = bone.getPivot();
            if (p == null || p.length != 3) continue;
            String name = bone.getName(), parent = bone.getParent();
            float x = (float) -p[0], y = (float) p[1], z = (float) p[2];
            var cubes = bone.getCubes();
            bones.put(name, new Bone(parent == null ? "" : parent, x, y, z, cubes != null && cubes.length > 0,
                    PalmGeometry.raw(name, parent, x, y, z, cubes),
                    FootGeometry.raw(name, x, y, z, cubes),
                    AppendageGeometry.raw(name, x, y, z, bone.getRotation(), cubes)));
        }
        return Map.copyOf(bones);
    }

    private static boolean matches(Map<String,Bone> bones,Map<String,ILocationBone> poses){
        if(bones.isEmpty())return false;
        for(var entry:bones.entrySet()){
            Bone b=entry.getValue();
            var live=poses.get(entry.getKey());
            if(live==null || Math.abs(live.getPivotX()-b.x)>.035f || Math.abs(live.getPivotY()-b.y)>.035f
                    || Math.abs(live.getPivotZ()-b.z)>.035f)return false;
        }
        return true;
    }

    static void clear(){FILES.clear();}
}
