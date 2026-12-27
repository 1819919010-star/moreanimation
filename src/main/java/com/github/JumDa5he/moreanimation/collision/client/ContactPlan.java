package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.client.ContactBones.Node;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.StringJoiner;

/**
 * 一帧内接触点的所有权。先核对全部冲突，再替换低优先级约束，不改动任何骨骼。
 */
final class ContactPlan {
    private final Constraint[] contacts;
    private final Vector3f angles = new Vector3f();
    private int count;

    ContactPlan(int tails) {
        contacts = new Constraint[Math.min(32, tails) + 5];
        Arrays.setAll(contacts, i -> new Constraint());
    }

    int size() {
        return count;
    }

    Constraint get(int index) {
        return contacts[index];
    }

    enum Kind {
        HOLD("牵手", 100), BRUSH("毛刷", 90), TAIL("持尾", 95), FACE("脸部", 95),
        EAR("耳朵", 95), SELF("手摸尾", 85), RELEASE("松手", 0);
        final String label;
        final int priority;

        Kind(String label, int priority) {
            this.label = label;
            this.priority = priority;
        }
    }

    /**
     * 目标可以固定在本次基础姿势，也可以附着到另一段真实尾骨。所有坐标均以实体为原点。
     */
    static final class Constraint {
        TailContact chain;
        Kind kind;
        EndEffectorConstraint arm;
        Node tip, target, lower, upper, shift;
        String tail;
        final Vector3f localTip = new Vector3f(), targetPoint = new Vector3f(), finalTarget = new Vector3f();
        final Vector3f upperBefore = new Vector3f(), lowerBefore = new Vector3f(), positionBefore = new Vector3f();
        final Vector3f finalUpper = new Vector3f(), finalLower = new Vector3f(), finalPosition = new Vector3f();
        float weight, before, after, usedWeight;
        boolean corrected, limited, headTurn, debugSaved;

        void restore() {
            if (!corrected) return;
            if (chain != null) {
                chain.restore();
            } else if (shift != null) {
                shift.pose.move(positionBefore);
                if (headTurn) shift.pose.rotate(upperBefore);
            } else {
                upper.pose.rotate(upperBefore);
                if (lower != null) lower.pose.rotate(lowerBefore);
            }
            corrected = false;
        }
    }

    Constraint reserve(Kind kind, Node tip, Vector3f point, Node shift, Node upper, Node lower, String tail, float weight) {
        if (tip == null || !point.isFinite() || !Float.isFinite(weight) || weight <= 0) return null;
        for (int i = 0; i < count; i++) {
            var existing = contacts[i];
            if (conflicts(existing, tip, shift, upper, lower) && existing.kind.priority >= kind.priority) return null;
        }
        for (int i = count - 1; i >= 0; i--) {
            if (!conflicts(contacts[i], tip, shift, upper, lower)) continue;
            var reused = contacts[i];
            System.arraycopy(contacts, i + 1, contacts, i, count - i - 1);
            contacts[--count] = reused;
        }
        if (count == contacts.length) return null;
        var result = contacts[count++];
        result.kind = kind;
        result.tip = tip;
        result.localTip.set(point);
        result.upper = upper;
        result.lower = lower;
        result.shift = shift;
        result.tail = tail;
        result.chain = null;
        result.target = null;
        result.arm = null;
        result.weight = Math.min(1, weight);
        result.corrected = result.limited = result.headTurn = result.debugSaved = false;
        result.before = result.after = result.usedWeight = 0;
        tip.world.transformPosition(point, result.targetPoint);
        result.finalTarget.set(result.targetPoint);
        return result;
    }

    void restore() {
        for (int i = count - 1; i >= 0; i--) contacts[i].restore();
        count = 0;
    }

    private static boolean conflicts(Constraint c, Node tip, Node shift, Node upper, Node lower) {
        return c.tip == tip || writes(c, shift) || writes(c, upper) || writes(c, lower);
    }

    private static boolean writes(Constraint c, Node n) {
        return n != null && (c.upper == n || c.lower == n || c.shift == n);
    }

    public boolean holdsTail(String group) {
        for (int i = 0; i < count; i++) if (group.equals(contacts[i].tail)) return true;
        return false;
    }

    /**
     * 同一团被两手接触时，返回较远一节；其他尾巴继续完整模拟。
     */
    public int selfSegment(String group, ContactBones bones) {
        int segment = -1;
        for (int i = 0; i < count; i++) {
            var c = contacts[i];
            if (c.kind != Kind.SELF || !group.equals(c.tail) || c.target == null) continue;
            var binding = bones.tails.bindings().get(c.target.name);
            if (binding != null) segment = Math.max(segment, binding.segment());
        }
        return segment;
    }

    /**
     * 仅调试帧采样所有约束写入的最终通道，拿它和送交绘制时的值对照。
     */
    public void rememberFinal() {
        for (int i = 0; i < count; i++) {
            var c = contacts[i];
            if (!c.corrected) continue;
            if (c.shift != null) {
                c.shift.pose.position(c.finalPosition);
                if (c.headTurn) c.shift.pose.rotation(c.finalUpper);
            } else {
                c.upper.pose.rotation(c.finalUpper);
                if (c.lower != null) c.lower.pose.rotation(c.finalLower);
            }
            c.debugSaved = true;
        }
    }

    public String lateWrite() {
        for (int i = 0; i < count; i++) {
            var c = contacts[i];
            if (!c.debugSaved) continue;
            if (c.shift != null) {
                c.shift.pose.position(angles);
                if (!angles.equals(c.finalPosition, .0001f)) return c.shift.name;
                if (c.headTurn) {
                    c.shift.pose.rotation(angles);
                    if (!angles.equals(c.finalUpper, .0001f)) return c.shift.name;
                }
            } else {
                c.upper.pose.rotation(angles);
                if (!angles.equals(c.finalUpper, .0001f)) return c.upper.name;
                if (c.lower != null) {
                    c.lower.pose.rotation(angles);
                    if (!angles.equals(c.finalLower, .0001f)) return c.lower.name;
                }
            }
        }
        return "";
    }

    /**
     * 仅在请求调试读数时格式化，不在常规绘制时创建字符串。
     */
    boolean headPinned(Node head) {
        for (int i = 0; i < count; i++) if (contacts[i].shift == head && head != null) return true;
        return false;
    }

    int constraintMask(boolean unavailable) {
        if (unavailable) return -1;
        int mask = 0;
        for (int i = 0; i < count; i++) mask |= 1 << contacts[i].kind.ordinal();
        return mask;
    }

    static String constraintNames(int mask) {
        if (mask == 0) return "";
        var names = new StringJoiner(" / ");
        for (Kind kind : Kind.values()) if ((mask & (1 << kind.ordinal())) != 0) names.add(kind.label);
        return names.toString();
    }

    public String activeSummary(boolean unavailable, boolean missingPlayerPalm) {
        if (count == 0) return unavailable ? "世界姿态不可读" : missingPlayerPalm ? "缺少本会话玩家掌点" : "无接触";
        var text = new StringBuilder();
        for (int i = 0; i < count; i++) {
            var c = contacts[i];
            if (i > 0) text.append("、");
            text.append(c.kind.label).append('/').append(c.tip.name);
            if (c.kind == Kind.RELEASE) {
                text.append(" 剩余").append(Math.round(c.weight * 100)).append('%');
                continue;
            }
            if (c.arm != null)
                text.append(c.arm.left ? " 左手" : " 右手").append(" 作用权重").append(Math.round(c.usedWeight * 100) / 100f)
                        .append(" 肩父空间臂长").append(Math.round(c.arm.maxReach * 1000) / 1000f);
            if (c.tail != null) text.append('→').append(c.tail);
            text.append(" 目标(").append(Math.round(c.finalTarget.x * 1000) / 1000f).append(',')
                    .append(Math.round(c.finalTarget.y * 1000) / 1000f).append(',').append(Math.round(c.finalTarget.z * 1000) / 1000f)
                    .append(") 权重").append(c.weight).append(" 实际")
                    .append(c.before > .0001f ? Math.round(Math.max(0, Math.min(1, 1 - c.after / c.before)) * 100) / 100f : c.weight)
                    .append(" 偏差").append(Math.round(c.before * 1000))
                    .append('→').append(Math.round(c.after * 1000)).append("毫格");
            if (c.limited) text.append("（已限幅）");
        }
        return text.toString();
    }

    public Vec3 primaryTarget(Vec3 entityOrigin) {
        if (count == 0 || entityOrigin == null) return null;
        var p = contacts[0].finalTarget;
        return entityOrigin.add(p.x, p.y, p.z);
    }
}
