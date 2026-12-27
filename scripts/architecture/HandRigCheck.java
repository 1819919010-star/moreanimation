package com.github.JumDa5he.moreanimation.hand.client;

import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.network.HandGesturePacket;
import com.github.JumDa5he.moreanimation.hand.FlickTiming;
import com.github.JumDa5he.moreanimation.hand.HandMotion;
import com.google.gson.JsonParser;
import org.joml.Vector3f;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

public final class HandRigCheck {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static HandRig model(Path base, String file) throws Exception {
        HandRig rig;
        try (var reader = Files.newBufferedReader(base.resolve("hand").resolve(file))) {
            rig = new HandRig(reader);
        }
        check(rig.joints.length == 18, "手指骨架不完整");
        int faces = 0;
        for (var joint : rig.joints) {
            float[] data = joint.vertices();
            faces += data.length / HandRig.FACE_SIZE;
            for (float value : data) check(Float.isFinite(value), "手部网格存在无效值");
        }
        check(faces == 1252, "手部网格缺面");
        check(HandMotion.GESTURES.size() == 9 && Set.copyOf(HandMotion.GESTURES).size() == 9, "轮盘缺少手势或包含重复项");
        check(Set.copyOf(HandMotion.PUSH_GESTURES).equals(Set.of(HandMotion.OK, HandMotion.MIDDLE,
                HandMotion.UP, HandMotion.DOWN, HandMotion.FINGER_HEART))
                && HandMotion.PUSH_GESTURES.size() == 5, "推倒后只能从五个单手手势里选");
        check(HandMotion.GESTURES.stream().filter(HandMotion::paired).count() == 2
                && HandMotion.HEART.paired() && HandMotion.LINK.paired(), "双手动作分类错误");
        for (var motion : HandMotion.values()) {
            boolean selectable = motion == HandMotion.IDLE || HandMotion.GESTURES.contains(motion);
            check(new HandGesturePacket(motion).wellFormed() == selectable, "不能从轮盘请求交互专用片段");
            if (motion == HandMotion.IDLE) continue;
            float length = rig.length(motion);
            check(length > 0, "无效手势时长");
            if (motion.duration > 0)
                check(motion.duration == (int) Math.ceil(length * 20), "收势时间错误 " + motion);
            if (motion.selectable()) {
                var box = rig.preview(motion);
                check(box.right() > box.left() && box.top() > box.bottom(), "手势缩略图无效");
            }
            for (int sample = 0; sample <= 64; sample++) {
                rig.sample(motion, sample * length / 64, 1);
                for (var m : rig.matrices) check(m.isFinite() && Math.abs(m.determinant3x3() - 1) < .001f,
                        "手势变换失效 " + motion);
            }
        }
        check(rig.length(HandMotion.FLICK) * 20 == FlickTiming.LENGTH, "弹指片长和收手时刻不一致");
        rig.sample(HandMotion.FLICK, FlickTiming.READY / 20f, 1);
        var held = new Vector3f();
        var fired = new Vector3f();
        int finger = 0;
        for (int i = 0; i < rig.joints.length; i++) if (rig.joints[i].name().equals("middle_3")) finger = i;
        rig.matrices[finger].transformPosition(0, 2, 0, held);
        rig.sample(HandMotion.FLICK, FlickTiming.CONTACT / 20f, 1);
        rig.matrices[finger].transformPosition(0, 2, 0, fired);
        check(finger != 0 && fired.distance(held) > 3, "手指松开后没有弹出");
        return rig;
    }

    private static Vector3f at(HandRig rig, String name, float y) {
        for (int i = 0; i < rig.joints.length; i++) {
            if (rig.joints[i].name().equals(name)) return rig.matrices[i].transformPosition(0, y, 0, new Vector3f());
        }
        throw new AssertionError("缺少关节 " + name);
    }

    public static void main(String[] args) throws Exception {
        var base = Path.of(System.getProperty("moreanimation.project"), "src/main/resources/assets/moreanimation");
        var right = model(base, "hand.bbmodel");
        var left = model(base, "hand_left.bbmodel");
        for (var motion : HandMotion.values()) {
            if (motion != HandMotion.IDLE) check(left.length(motion) == right.length(motion), "左右手时长不同");
        }
        for (float time : new float[]{.94f, 1.3f, 90f}) {
            right.sample(HandMotion.HEART, time, 1);
            left.sample(HandMotion.HEART, time, 1);
            for (var digit : new String[]{"thumb_3", "index_3"}) {
                var a = at(right, digit, 2);
                var b = at(left, digit, 2);
                check(a.distance(b) < 1.4 && Math.abs(a.x + b.x) < .02, "双手比心没有合拢 " + digit);
            }
            right.sample(HandMotion.LINK, time, 1);
            left.sample(HandMotion.LINK, time, 1);
            check(at(left, "index_3", 2).y > 9 && at(right, "index_3", 2).y < 0, "双指互扣的左右手方向失效");
        }
        for (var motion : new HandMotion[]{HandMotion.LEFT, HandMotion.BACK}) {
            for (int side = 0; side < 2; side++) {
                var rig = side == 0 ? right : left;
                var action = motion.forSide(side == 1);
                rig.sample(action, 0, 1);
                float x = at(rig, "hand_root", 0).x;
                rig.sample(action, rig.length(action), 1);
                check((at(rig, "hand_root", 0).x < x) == (motion == HandMotion.LEFT), "挥掌方向反转");
            }
        }
        for (int ticks = 0; ticks <= 400; ticks++) {
            check(FlickTiming.frame(ticks, FlickTiming.CHARGING) == Math.min(ticks, 5), "蓄力未停在第 5 刻");
            check(FlickTiming.frame(ticks, ticks) == Math.min(ticks, 5), "松手时进度跳变");
            int hit = FlickTiming.impact(ticks);
            int end = FlickTiming.finish(ticks);
            check(hit == Math.max(7, ticks + 2) && FlickTiming.frame(hit, ticks) == 7
                    && end - hit == 13, "命中应跟随弹指并保留收手动作");
            check(end == Math.max(20, ticks + 15) && FlickTiming.frame(end - 1, ticks) == 19
                    && FlickTiming.frame(end, ticks) == 20, "收手动作未完整播放");
            check(FlickTiming.damage(ticks) == Math.max(1, ticks / 20f), "玩弄伤害和蓄力时间不符");
            String action = ticks <= 40 ? "flick_light" : ticks <= 100 ? "flick_rub" : "flick_fall";
            check(action.equals(FlickTiming.reaction(ticks)), "档位边界错误");
        }
        for (float seatY : new float[]{0, -3, -13, -14, -14.25f}) {
            check(FlickFall.relativeDrop(0, seatY, 1) == 0, "摔倒起手不能抬高坐姿");
            check(seatY + FlickFall.relativeDrop(-16, seatY, 1) == -16, "坐姿、站姿应落在同一高度");
        }
        for (float hip : new float[]{5.03f, 8.55f, 10.48f, 18.95f}) {
            float scale = FlickFall.scale(hip);
            float seated = -hip * .75f;
            float end = FlickFall.relativeDrop(-16, 0, scale);
            check(Math.abs(seated + FlickFall.relativeDrop(-16, seated, scale) - end) < 1.e-5,
                    "小骨架坐姿落点偏移");
            check(end > -hip && end < -.8f * hip, "摔倒不能没入地面");
        }
        check(FlickFall.scale(Float.NaN) == 1 && FlickFall.scale(0) == 1, "缺骨保留原片");
        for (float time = 0; time < 2; time += .01f) {
            float fold = FlickFall.fold(time);
            check(fold >= 0 && fold <= 1, "坐姿腿部混合越界");
            float thigh = FlickFall.kneeLift("LeftLeg", 1.09f, fold);
            float shin = FlickFall.kneeLift("LeftLowerLeg", -2.88f, fold);
            check(thigh >= 0 && thigh + shin == 0, "抬膝改变了小腿的整体朝向");
            check(FlickFall.kneeLift("RightLeg", 0, fold) == 0, "迷你骨架不重复抬膝");
        }
        var clips = JsonParser.parseString(Files.readString(base.resolve("animation/wine_fox_flick.animation.json")))
                .getAsJsonObject().getAsJsonObject("animations");
        for (String id : Set.of("flick_light", "flick_rub", "flick_fall")) {
            var length = clips.getAsJsonObject(id).get("animation_length").getAsDouble();
            check(ActionCatalog.duration(id) == (int) Math.ceil(length * 20)
                    && ActionCatalog.has(id, ActionCatalog.Trait.YSM_BODY)
                    && ActionCatalog.has(id, ActionCatalog.Trait.FLICK_REACTION), "酒狐反应或时长错误 " + id);
        }
        for (String locale : Set.of("zh_cn", "en_us")) {
            var lang = JsonParser.parseString(Files.readString(base.resolve("lang/" + locale + ".json"))).getAsJsonObject();
            for (String id : clips.keySet()) {
                for (int line = 1; line <= 3; line++)
                    check(lang.has("bubble.moreanimation." + id + "." + line), "缺少脑瓜崩台词 " + id);
                check(lang.has("gui.moreanimation.hand." + id), "缺少蓄力提示 " + id);
            }
            for (var gesture : HandMotion.GESTURES)
                check(lang.has("gui.moreanimation.hand." + gesture.clip), "缺少手势说明 " + gesture);
        }
        System.out.println("通过左右手各 13 个片段、轮盘和推倒准入、手指合拢、401 组蓄力和三档反应检查");
    }
}
