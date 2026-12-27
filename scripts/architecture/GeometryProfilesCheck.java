package com.github.JumDa5he.moreanimation.groom;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import org.joml.Vector3f;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

public final class GeometryProfilesCheck {
    private record Pivot(Vector3f p) implements ILocationBone {
        public float getRotationX() {
            return 0;
        }

        public float getRotationY() {
            return 0;
        }

        public float getRotationZ() {
            return 0;
        }

        public float getPositionX() {
            return 0;
        }

        public float getPositionY() {
            return 0;
        }

        public float getPositionZ() {
            return 0;
        }

        public float getScaleX() {
            return 1;
        }

        public float getScaleY() {
            return 1;
        }

        public float getScaleZ() {
            return 1;
        }

        public float getPivotX() {
            return p.x;
        }

        public float getPivotY() {
            return p.y;
        }

        public float getPivotZ() {
            return p.z;
        }
    }

    public static void main(String[] args) throws Exception {
        Path path = Path.of(System.getProperty("moreanimation.project"),
                "src/main/resources/assets/moreanimation/grooming_profiles.json");
        var all = GeometryProfiles.load(Files.newBufferedReader(path));
        var names = new HashSet<String>();
        for (var v : all) {
            names.add(v.source());
            Map<String, ILocationBone> active = new HashMap<>();
            for (var b : v.bones().values()) active.put(b.name(), new Pivot(b.pivot()));
            var selected = GeometryProfiles.select(all, v.source(), active);
            if (selected == null || !selected.keySet().equals(v.bones().keySet())) {
                throw new AssertionError("未能定位模型 " + v.source());
            }
            for (var b : v.bones().values()) {
                var match = selected.get(b.name());
                if (!match.pivot().equals(b.pivot(), .001f) || !match.parent().equals(b.parent())
                        || match.cubes().size() != b.cubes().size())
                    throw new AssertionError(v.source() + " / " + b.name());
            }
            active.replaceAll((key, old) -> new Pivot(new Vector3f(((Pivot) old).p).mul(.8f).add(0, 1, 0)));
            var scaled = GeometryProfiles.select(all, v.source(), active);
            if (scaled == null || !scaled.keySet().equals(v.bones().keySet()))
                throw new AssertionError("比例不符 " + v.source());
        }
        // 同一酒狐替换衣着后，外观标识和衣饰骨可以不同，不能把拆掉的衣饰子骨重新接入。
        var original = all.stream().filter(v -> v.source().equals("wine_fox/01_taisho_maid")).findFirst().orElseThrow();
        Map<String, ILocationBone> outfit = new HashMap<>();
        original.bones().forEach((name, b) -> outfit.put(name, new Pivot(new Vector3f(b.pivot()).mul(.8f).add(0, 1, 0))));
        outfit.remove("bow");
        outfit.put("NewHat", new Pivot(new Vector3f(0, 32, 0)));
        var fitted = GeometryProfiles.select(java.util.List.of(original), "custom_outfit", outfit);
        if (fitted == null || !fitted.containsKey("Head") || !fitted.containsKey("LeftHand") || !fitted.containsKey("Tail2")
                || fitted.containsKey("bow") || fitted.containsKey("bowL") || fitted.containsKey("NewHat"))
            throw new AssertionError("换装后身体和衣饰的识别范围错误");
        outfit.remove("UpperBody");
        if (GeometryProfiles.select(java.util.List.of(original), "custom_outfit", outfit) != null)
            throw new AssertionError("换装后错误复用断开的头部父链");
        if (all.size() != 49 || names.size() != 45) throw new AssertionError("模型变体被覆盖或重复");
        if (GeometryProfiles.select(all, "wine_fox/17_mini", Map.of()) != null) throw new AssertionError("空骨架误判");
        System.out.println("核对 " + all.size() + " 套模型资料和缩放匹配，覆盖 " + names.size() + " 个模型名");
    }
}
