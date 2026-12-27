package com.github.JumDa5he.moreanimation.groom;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.pojo.Converter;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.raw.tree.RawGeometryTree;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.render.GeoBuilder;
import org.joml.Vector3f;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** 以本体完整构建的骨架为基准，核对碰撞和梳毛共用的轻量几何。可额外传入本地模型目录。 */
public final class IkModelGeometryCheck {
    private static final String EXAMPLE = """
            {
              "format_version": "1.12.0",
              "minecraft:geometry": [{
                "description": {"identifier":"geometry.ik","texture_width":64,"texture_height":64},
                "bones": [
                  {"name":"Root","pivot":[0,0,0]},
                  {"name":"Limb","parent":"Root","pivot":[1.5,10,-1],"mirror":true,"inflate":0.1,
                   "cubes":[
                     {"origin":[1,5,-2],"size":[2,6,2],"uv":[3,6]},
                     {"origin":[1,4,-1],"size":[2,2,1],"pivot":[2,5,0],"rotation":[15,-35,70],
                      "inflate":0.25,"uv":{"north":{"uv":[2,4],"uv_size":[2,2]}}}
                   ]}
                ]
              }]
            }
            """;

    private int models, bones, cubes;

    public static void main(String[] args) throws Exception {
        var basic = new IkModelGeometryCheck();
        basic.compare("内置样例", EXAMPLE.getBytes(StandardCharsets.UTF_8));
        if (basic.bones != 2 || basic.cubes != 2) throw new AssertionError("未完整解析内置样例");
        System.out.println("轻量几何与本体一致，已核对父链、枢轴、镜像、膨胀、旋转和两类贴图坐标。");
        if (args.length == 0) return;
        var real = new IkModelGeometryCheck();
        var root = Path.of(args[0]);
        try (var files = Files.walk(root)) {
            for (var file : files.filter(p -> p.endsWith(Path.of("models", "main.json")) && Files.isRegularFile(p))
                    .sorted().toList()) {
                real.compare(root.relativize(file).toString(), Files.readAllBytes(file));
            }
        }
        if (real.models == 0) throw new AssertionError("指定目录下没有 models/main.json");
        System.out.printf("实物校验通过，%d 个模型、%d 根骨骼、%d 个方块、%d 个角点。%n",
                real.models, real.bones, real.cubes, real.cubes * 8);
    }

    private void compare(String file, byte[] json) throws Exception {
        var tree = RawGeometryTree.parseHierarchy(Converter.fromInputStream(new ByteArrayInputStream(json)));
        var reference = new AnimatedGeoModel(GeoBuilder.getGeoBuilder().constructGeoModel(tree));
        Map<String, GroomingYsm.Shape> actual = YsmModelGeometry.read(new ByteArrayInputStream(json)).bake();
        if (!reference.bones().keySet().equals(actual.keySet())) throw new AssertionError(file + " 骨骼集不匹配");
        models++;
        for (var bone : reference.bones().values()) {
            var shape = actual.get(bone.getName());
            var mesh = bone.geoBone().cubes();
            var parent = bone.geoBone().parent();
            var pivot = new Vector3f(bone.getPivotX(), bone.getPivotY(), bone.getPivotZ());
            if (!shape.parent().equals(parent == null ? "" : parent.name())
                    || !pivot.equals(shape.pivot(), 0) || shape.cubes().size() != mesh.getCubeCount())
                throw new AssertionError(file + " 骨架不匹配 " + bone.getName());
            bones++;
            for (int i = 0; i < mesh.getCubeCount(); i++) {
                cubes++;
                for (int k = 0; k < 8; k++) {
                    var corner = new Vector3f(mesh.position(i));
                    if ((k & 1) != 0) corner.add(mesh.dx(i));
                    if ((k & 2) != 0) corner.add(mesh.dy(i));
                    if ((k & 4) != 0) corner.add(mesh.dz(i));
                    if (!corner.equals(shape.cubes().get(i)[k], 0))
                        throw new AssertionError(file + " 角点不匹配 " + bone.getName() + " " + i + " " + k);
                }
            }
        }
    }
}
