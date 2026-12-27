package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;

import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;

import static com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones.*;

/** 将逐项扫描得到的遮罩与原来整份解析的结果逐骨对比，覆盖大小写别名和未知字段。 */
public final class AnimationMaskCheck {
    public static void main(String[] args) throws Exception {
        var root = Path.of(System.getProperty("moreanimation.project"), "src/main/resources");
        int total = 0;
        for (var source : ActionCatalog.Source.values()) {
            String folder = source == ActionCatalog.Source.MAIN
                    ? "tlm_custom_pack/touhou_little_maid-1.0.0/assets/mypack/animation"
                    : "assets/moreanimation/animation";
            total += compare(Files.readString(root.resolve(folder).resolve(source.file)));
        }
        compare("""
                {"description":{},"animations":{"sample":{"meta":{},"bones":{
                 "Arm":{"position":[1,2,3]},"arm":{"rotation":1},"B":{"extra":true},"C":[],"D":{}
                }},"empty":{}}}
                """);
        System.out.println("通过 " + total + " 个动作的骨骼通道遮罩对照和未知字段保护");
    }

    private static int compare(String data) throws Exception {
        var parsed = AnimationTracks.readMasks(new JsonReader(new StringReader(data)));
        var raw = JsonParser.parseString(data).getAsJsonObject().getAsJsonObject("animations");
        if (!raw.keySet().equals(parsed.keySet())) throw new AssertionError("动作集合改变");
        for (var entry : raw.entrySet()) {
            var masks = new HashMap<String, Integer>();
            var bones = entry.getValue().getAsJsonObject().getAsJsonObject("bones");
            if (bones != null) for (var bone : bones.entrySet()) {
                int mask = 0;
                if (!bone.getValue().isJsonObject()) mask = ALL;
                else for (var key : bone.getValue().getAsJsonObject().keySet()) {
                    mask |= switch (key) {
                        case "rotation" -> ROTATION;
                        case "position" -> POSITION;
                        case "scale" -> SCALE;
                        default -> ALL;
                    };
                }
                masks.merge(bone.getKey(), mask, (a, b) -> a | b);
                masks.merge(bone.getKey().toLowerCase(Locale.ROOT), mask, (a, b) -> a | b);
            }
            var result = parsed.get(entry.getKey());
            if ("CLEANTAIL".equals(entry.getKey())) {
                if (result.channels("RightArm") != ROTATION || result.channels("RightForeArm") != ROTATION
                        || result.channels("Mouth_smile") != POSITION || result.channels("Mouth_smile2") != POSITION
                        || result.baseOverrides("Root") != 0 || result.channels("LeftLeg") != 0
                        || result.channels("RightHand") != 0 || result.channels("Mouth") != 0)
                    throw new AssertionError("摸尾巴必须保留基础坐姿、手掌与嘴部的未写通道");
            }
            if ("tail_step".equals(entry.getKey()) || "step2".equals(entry.getKey())) {
                if (result.channels("Root") != 0 || result.baseOverrides("Root") != POSITION
                        || result.channels("MAllbody") != POSITION)
                    throw new AssertionError("坐姿高度不能和踩尾位移叠加");
            }
            masks.forEach((key, value) -> {
                if (result.channels(key) != value) throw new AssertionError(entry.getKey() + " 遮罩变化 " + key);
            });
            if (result.channels("未绑定的骨骼") != 0) throw new AssertionError("空轨道发生冲突");
        }
        return parsed.size();
    }
}
