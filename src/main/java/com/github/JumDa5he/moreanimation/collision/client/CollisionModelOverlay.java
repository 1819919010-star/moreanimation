package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.sleepblanket.BlanketSupport;
import com.github.JumDa5he.moreanimation.client.render.BoneAngles;
import com.github.JumDa5he.moreanimation.client.ProtectedExpressionBones;
import com.github.JumDa5he.moreanimation.client.StandingHandClient;
import com.github.JumDa5he.moreanimation.compat.event.HeartCircle;
import com.github.JumDa5he.moreanimation.hand.client.HandPairView;
import com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmAnimationBridge;
import com.github.JumDa5he.moreanimation.sack.client.SackRender;
import com.github.tartaricacid.touhoulittlemaid.client.model.bedrock.BedrockModel;
import com.github.tartaricacid.touhoulittlemaid.entity.item.EntityChair;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntSupplier;

@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class CollisionModelOverlay {
    // 绑定中保存真实关节引用，限制缓存规模，避免换装后长期保留旧模型。
    private record Binding(Object model, Rig rig) {
    }

    private static final Map<UUID, Binding> BINDINGS = new LinkedHashMap<>(16, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Binding> eldest) {
            return size() > 64;
        }
    };
    private static final Map<Object, Rig> DRAWING = new IdentityHashMap<>();
    private static final int BODY = 1, HEAD = 2, LEFT = 4, RIGHT = 8;

    private CollisionModelOverlay() {
    }

    /**
     * 每种模型只绑定一次；仅保存本次绘制实际写过的分量。
     */
    public abstract static class Joint {
        /**
         * 局部旋转以弧度表示，位移以模型像素表示，缩放仅用来采样与判断有效性。
         */
        public static final int RX = 0, RZ = 1, X = 2, Y = 3, Z = 4, RY = 5, SX = 6, SY = 7, SZ = 8;
        public final String name, parentName;
        final ImpactJointFrame frame = new ImpactJointFrame(this);

        protected Joint(String name) {
            this(name, "");
        }

        protected Joint(String name, String parentName) {
            this.name = name;
            this.parentName = parentName;
        }

        protected abstract float read(int axis);

        protected abstract void write(int axis, float value);

        protected void parentRotation(Quaternionf out) {
            out.identity();
        }

        protected boolean nativeAxes() {
            return false;
        }

        protected boolean sharesNativePivot(Joint torso) {
            return false;
        }

        protected boolean visible() {
            return true;
        }

        protected float rotationWeight() {
            return 1;
        }

        protected float positionWeight() {
            return 1;
        }
    }

    private static final class Audit {
        final EntityMaid maid;
        final String backend;
        final StringBuilder blocked = new StringBuilder();
        final float pitchSign;
        float inheritedPitch, inheritedRoll;

        Audit(EntityMaid maid, String backend, float pitchSign) {
            this.maid = maid;
            this.backend = backend;
            this.pitchSign = pitchSign;
        }

        void skip(String reason) {
            if (!blocked.isEmpty()) blocked.append("、");
            blocked.append(reason);
        }
    }

    public static final class Rig {
        private final Joint body, head, left, right;
        private Joint neck;
        private final Quaternionf neckRotation = new Quaternionf(), neckNext = new Quaternionf();
        private final Quaternionf headBefore = new Quaternionf(), headAfter = new Quaternionf();
        private HeadPhysicsState readbackHead;
        private float readbackPitchSign, readbackYawSign;
        private final Vector3f pivotToHead = new Vector3f();
        private VirtualNeck virtualNeck;
        private Joint[] joints;
        private Joint leftFore, leftWrist, rightFore, rightWrist;
        private String armReadback = "";
        private CollisionTailRig tailRig;
        private AppendageConstraint appendages;
        private CollisionLegRig legRig;
        private RegionalLegResponse restLegs;
        private PoseContactRig contacts;
        private BedImpactPose bed;
        private boolean bedApplied;
        private int validBones, tailWrites, legWrites;
        private boolean failedRestore;
        private float forwardSign = -1;

        /**
         * 自定义后端可声明模型前倾所对应的局部俯仰方向。
         */
        public Rig withForwardPitchSign(float sign) {
            forwardSign = sign < 0 ? -1 : 1;
            return this;
        }

        public Rig withContacts(PoseContactRig rig) {
            contacts = rig;
            bed = rig == null ? null : new BedImpactPose(rig.boundBones(), body, head, left, right);
            return this;
        }

        public Rig withNeck(Joint actual) {
            neck = actual;
            return this;
        }

        public void render(EntityMaid maid, CollisionForceState.Pose pose, String backend, PoseStack stack, float partial) {
            restore();
            if (pose == null) {
                painted = true;
                try {
                    if (contacts != null && needsHand(maid)) {
                        contacts.capture(maid, stack, partial);
                        contacts.solve();
                    } else supportRest(maid, stack, partial);
                } catch (RuntimeException | Error error) {
                    restore();
                    throw error;
                }
                return;
            }
            if (SackRender.draws(maid)) {
                // 躯干弹簧在袋与模型的公共根上消费一次。封口只保留逻辑物理，露头才提交头颈关节。
                if (!SackRender.open() || head == null) return;
                painted = true;
                try {
                    head.frame.capture();
                    if (neck != null) neck.frame.capture();
                    boolean nativeAxes = usesNativeAxes(head);
                    float pitchSign = nativeAxes ? 1 : forwardSign;
                    head.frame.rotate(pitchSign * pose.headForward(), nativeAxes ? -pose.headTwist() : pose.headTwist(),
                            -pose.headRight(), false);
                    var active = CollisionForceState.active(maid);
                    if (active != null && active.neck() != null) {
                        var profile = nativeAxes ? BoneHitRig.Profile.NATIVE
                                : maid.isYsmModel() ? BoneHitRig.Profile.YSM : BoneHitRig.Profile.GECKO;
                        applyNeck(active.neck(), partial, pitchSign, nativeAxes ? -1 : 1, 1, profile);
                    }
                } catch (RuntimeException | Error error) {
                    restore();
                    throw error;
                }
                return;
            }
            painted = true;
            try {
                var local = CollisionForceState.active(maid);
                var motion = local != null && local.hold != null ? local.hold.suspension : null;
                // 长按拎起可以没有单击撞击记录。调试开启时同样核对每次悬挂绘制后的写回。
                if (motion != null && BoneHitDebug.enabled()) traceRestore = true;
                if (contacts != null && motion != null && motion.inversion(partial) > .0001f) {
                    if (pivot == null) pivot = new SuspensionPivot(contacts.boundBones());
                    if (pivot.apply(maid, stack, partial, motion)) pose = motion.jointBend(pose, partial);
                }
                validBones = 0;
                for (Joint joint : joints)
                    if (joint != null) {
                        joint.frame.capture();
                        if (joint.frame.valid()) validBones++;
                    }
                if (neck != null && CollisionForceState.active(maid) != null && CollisionForceState.active(maid).neck() != null)
                    neck.frame.capture();
                if (contacts != null) contacts.capture(maid, stack, partial);
                apply(maid, pose, backend, partial);
                if (contacts != null && local != null && local.limbs != null)
                    contacts.applyArmLoads(maid, local.limbs, partial);
                applyParts(maid, partial, stack);
                if (contacts != null) {
                    contacts.solve();
                    var viewer = Minecraft.getInstance().player;
                    if (motion != null && viewer != null && local.hold.frame.source().equals(viewer.getUUID())
                            && (local.hold.frame.traction().carrying() || local.hold.projection.pending())) {
                        if (pivot == null) pivot = new SuspensionPivot(contacts.boundBones());
                        pivot.project(maid, stack, partial, local.hold, contacts.boundBones());
                    }
                    if (BoneHitDebug.enabled()) CollisionForceState.noteConstraints(maid, contacts.constraintMask());
                }
                if (audit != null) {
                    if (contacts != null) contacts.rememberFinal();
                    tailWrites = tailRig == null ? 0 : tailRig.rememberFinal();
                    legWrites = legRig == null ? 0 : legRig.rememberFinal();
                    for (Joint joint : joints) if (joint != null) joint.frame.rememberFinal();
                }
            } catch (RuntimeException | Error error) {
                restore();
                throw error;
            }
        }

        private SuspensionPivot pivot;
        private NativeLegImpactRig nativeLegs;

        Rig withNativeLegs() {
            if (contacts != null) nativeLegs = NativeLegImpactRig.bind(contacts.boundBones());
            return this;
        }

        public Rig withLegs(CollisionLegRig rig) {
            this.legRig = rig;
            return this;
        }

        public Rig withTails(CollisionTailRig rig) {
            this.tailRig = rig;
            return this;
        }

        private boolean supportRest(EntityMaid maid, PoseStack stack, float partial) {
            if (legRig == null || !needsRestSupport(maid)) return false;
            if (restLegs == null || restLegs.binding != legRig) restLegs = new RegionalLegResponse(legRig);
            return restLegs.drawRest(maid, stack, partial);
        }

        public void applyParts(EntityMaid maid, float partial, PoseStack stack) {
            var state = CollisionForceState.active(maid);
            if (state == null) return;
            if (tailRig != null && (!maid.isSleeping() || bedApplied))
                tailRig.apply(maid, CollisionForceState.tails(maid), partial, contacts, bedApplied ? bed : null);
            var springs = CollisionForceState.tails(maid).external;
            if (contacts != null && springs.active() && (!maid.isSleeping() || bedApplied)) {
                if (appendages == null) appendages = new AppendageConstraint();
                appendages.apply(maid, contacts, springs, partial);
            }
            if (!supportRest(maid, stack, partial)) state.legs.draw(maid, legRig, stack, partial);
            if (nativeLegs != null && (state.limbs != null || state.legs.travelStep()))
                nativeLegs.draw(maid, contacts, state.limbs, state.legs, partial);
        }

        private Audit audit;
        private boolean painted;

        public Rig(Joint body, Joint head, Joint left, Joint right, IntSupplier oldTailParents) {
            this(body, head, left, right);
        }

        public Rig(Joint body, Joint head, Joint left, Joint right) {
            this.body = body;
            this.head = head;
            this.left = left;
            this.right = right;
            this.joints = new Joint[]{body, head, left, right};
        }

        public Rig withArms(Joint leftFore, Joint leftWrist, Joint rightFore, Joint rightWrist) {
            this.leftFore = leftFore;
            this.leftWrist = leftWrist;
            this.rightFore = rightFore;
            this.rightWrist = rightWrist;
            joints = new Joint[]{body, head, left, right, leftFore, leftWrist, rightFore, rightWrist};
            return this;
        }

        public void restore() {
            if (!painted) return;
            painted = false;
            readbackHead = null;
            if (lastSubmission != null) {
                String changed = lateWrite();
                if (!changed.isEmpty())
                    CollisionForceState.applied(lastSubmission.maid, lastSubmission.backend, changed,
                            "提交顶点期间还有后续写入", 0, 0, 0, true);
                lastSubmission = null;
            }
            if (pivot != null && !pivot.restoreProjection(traceRestore)) failedRestore = true;
            if (contacts != null) contacts.restore();
            if (nativeLegs != null) nativeLegs.restore();
            if (legRig != null) legRig.restore();
            if (appendages != null) appendages.restore();
            if (tailRig != null) tailRig.restore();
            if (contacts != null) contacts.restorePelvis();
            if (neck != null && !neck.frame.restore(traceRestore)) failedRestore = true;
            if (audit != null) {
                CollisionForceState.applied(audit.maid, audit.backend, "", "没有进入主体绘制", 0, 0, 0, false);
                audit = null;
            }
            for (Joint joint : joints) {
                if (joint != null && !joint.frame.restore(traceRestore)) failedRestore = true;
            }
            if (pivot != null && !pivot.restore(traceRestore)) failedRestore = true;
            if (traceRestore) restoreChecks++;
            traceRestore = false;
        }

        private boolean traceRestore;
        private int restoreChecks;
        private Audit lastSubmission;

        private static boolean usesNativeAxes(Joint joint) {
            return joint != null && joint.nativeAxes();
        }

        private void apply(EntityMaid maid, CollisionForceState.Pose pose, String backend, float partial) {
            boolean nativeAxes = usesNativeAxes(body) || usesNativeAxes(head) || usesNativeAxes(left) || usesNativeAxes(right);
            float pitchSign = nativeAxes ? 1 : forwardSign;
            if (CollisionForceState.wantsReport(maid)) {
                audit = new Audit(maid, backend, pitchSign);
                traceRestore = true;
            }
            bedApplied = maid.isSleeping() && bed != null && bed.apply(maid, pose, contacts, partial);
            if (maid.isSleeping()) {
                if (bedApplied) {
                    if (audit != null) armReadback = bed.report();
                } else if (audit != null) audit.skip("缺少有效床位或睡姿几何");
                return;
            }
            float weight = 1;
            int bodyChannels = available(body, "躯干");
            boolean rotate = (bodyChannels & ProtectedExpressionBones.ROTATION) != 0;
            boolean translate = !maid.isSleeping() && (bodyChannels & ProtectedExpressionBones.POSITION) != 0;
            float pitch = rotate ? pitchSign * pose.forward() * weight : 0;
            float roll = rotate ? -pose.right() * weight : 0;
            float yaw = rotate ? (nativeAxes ? -pose.twist() : pose.twist()) * weight : 0;
            // 两种格式的 X 位移字段都向角色左侧增加，模型的前方均为局部负 Z。
            boolean hipMoved = (pose.hipRight() != 0 || pose.hipForward() != 0) && contacts != null
                    && contacts.shiftPelvis(maid, pose.hipRight(), pose.hipForward());
            // 原生同级骨架缺少共有髋时，用已有躯干与同级随动通道表现重心偏移。
            float dx = translate ? -16 * (pose.offsetRight() + (hipMoved ? 0 : pose.hipRight())) * weight : 0;
            float dz = translate ? -16 * (pose.offsetForward() + (hipMoved ? 0 : pose.hipForward())) * weight : 0;
            if (rotate) body.frame.rotate(pitch, yaw, roll, true);
            if (translate) body.frame.move(dx, 0, dz, true);
            var active = CollisionForceState.active(maid);
            if (active != null && active.hold != null && contacts != null) {
                var grip = active.hold.articulation;
                float w = (float) active.hold.weight();
                var motion = active.hold.suspendedPose() ? active.hold.suspension : null;
                if (motion == null) contacts.tiltPelvis(maid, grip.hipRoll(partial) * w, grip.hipPitch(partial) * w);
                else {
                    w *= 1 - Math.max(motion.load(partial), motion.air(partial));
                    contacts.tiltPelvis(maid, grip.hipRoll(partial) * w + motion.hipSide(partial),
                            grip.hipPitch(partial) * w + motion.hipFore(partial));
                    contacts.sway(maid, motion, partial);
                }
            }
            float headWeight = contacts != null && contacts.headPinned() ? 0 : weight;
            applyLimb(head, available(head, "头部"), pitch, yaw, roll, dx, dz,
                    pitchSign * pose.headForward() * headWeight, -pose.headRight() * headWeight,
                    (nativeAxes ? -pose.headTwist() : pose.headTwist()) * headWeight);
            if (active != null && active.neck() != null) {
                var modelProfile = nativeAxes ? BoneHitRig.Profile.NATIVE : maid.isYsmModel() ? BoneHitRig.Profile.YSM : BoneHitRig.Profile.GECKO;
                applyNeck(active.neck(), partial, pitchSign, nativeAxes ? -1 : 1, headWeight, modelProfile);
            }
            balanceArm(maid, true, pose.arms().leftLift(), pose.arms().leftSpread(), pitchSign,
                    pitch, yaw, roll, dx, dz, weight);
            balanceArm(maid, false, pose.arms().rightLift(), pose.arms().rightSpread(), pitchSign,
                    pitch, yaw, roll, dx, dz, weight);
        }

        private void applyNeck(HeadPhysicsState state, float partial, float pitchSign, float yawSign, float weight,
                               BoneHitRig.Profile profile) {
            String name = head == null ? "" : head.name;
            boolean real = neck != null && neck.frame.valid() && ImpactJointFrame.unit(neck.rotationWeight()) > 0;
            String proximal = real ? neck.name : "虚拟颈";
            boolean measure = BoneHitDebug.enabled();
            if (measure) {
                state.measuredNeck.zero();
                state.measuredHead.zero();
                state.measuredArc = 0;
                state.measured(false);
            }
            if (weight == 0 || (available(head, "头部") & ProtectedExpressionBones.ROTATION) == 0) {
                state.applied(proximal, name, 0, 0, "头部接触约束或骨骼不可用");
                return;
            }
            state.interpolate(partial, pitchSign, yawSign, neckRotation, neckNext);
            if (measure) {
                head.parentRotation(headBefore);
                headBefore.rotateZYX(head.read(Joint.RZ), head.read(Joint.RY), head.read(Joint.RX)).normalize().conjugate();
                readbackHead = state;
                readbackPitchSign = pitchSign;
                readbackYawSign = yawSign;
            }
            float fraction = LocalImpactResolver.NECK_SHARE;
            if (real) {
                neck.frame.articulation(neckRotation, fraction);
                head.frame.articulation(neckRotation, 1 - fraction);
                state.applied(proximal, name, fraction, 1 - fraction, "颈旋转 + 头旋转");
                if (measure) neck.frame.measureArticulation(state.measuredNeck);
            } else {
                if (virtualNeck == null) virtualNeck = new VirtualNeck(contacts, profile, name);
                float arc = ImpactJointFrame.unit(head.positionWeight()) == 0 ? 0 : fraction;
                if (arc > 0) {
                    virtualNeck.pivotToHead(pivotToHead);
                    head.frame.arc(neckRotation, arc, pivotToHead);
                    if (measure) state.measuredArc = head.frame.arcLength();
                }
                // 虚颈的近端和远端转角都由头呈现，只有近端份额产生绕下方支点的弧形位移。
                head.frame.articulation(neckRotation, 1);
                state.applied(proximal, name, arc, 1 - arc, arc > 0 ? "虚颈弧移 + 头旋转" : "头旋转");
            }
            if (measure) head.frame.measureArticulation(state.measuredHead);
        }

        private void balanceArm(EntityMaid maid, boolean isLeft, float lift, float spread, float sign,
                                float pitch, float yaw, float roll, float dx, float dz, float weight) {
            Joint upper = isLeft ? left : right, fore = isLeft ? leftFore : rightFore, hand = isLeft ? leftWrist : rightWrist;
            if (upper == null) return;
            String label = isLeft ? "左臂" : "右臂";
            int channels = available(upper, label);
            boolean main = (maid.getMainArm() == HumanoidArm.LEFT) == isLeft;
            boolean empty = (main ? maid.getMainHandItem() : maid.getOffhandItem()).isEmpty();
            boolean using = maid.isUsingItem() && (maid.getUsedItemHand() == InteractionHand.MAIN_HAND) == main;
            boolean swinging = maid.swinging && (maid.swingingArm == InteractionHand.MAIN_HAND) == main;
            boolean free = empty && !using && !swinging;
            if (!free && audit != null) audit.skip(label + "持物、使用中或已有抓点");
            float armPitch = -sign * lift * weight;
            float armRoll = (isLeft ? -spread : spread) * weight;
            int foreChannels = fore == null ? 0 : available(fore, label);
            int handChannels = hand == null ? 0 : available(hand, label);
            // 已占用的手掌或前臂不能被祖先旋转带离抓点。单段模型由上臂承担整次抬举。
            boolean wristFree = hand == null || (handChannels & ProtectedExpressionBones.ROTATION) != 0;
            boolean foreFree = fore == null || (foreChannels & ProtectedExpressionBones.ROTATION) != 0;
            float upperLift = fore == null ? armPitch : .78f * armPitch;
            applyLimb(upper, channels, pitch, yaw, roll, dx, dz, free && foreFree && wristFree ? upperLift : 0,
                    free && foreFree && wristFree ? armRoll : 0, 0);
            if (free && wristFree && fore != null && foreFree) fore.frame.rotate(armPitch * .45f, 0, false);
            if (free && wristFree && hand != null) hand.frame.rotate(0, -.12f * armRoll, false);
        }

        private int available(Joint joint, String label) {
            if (joint == null || !joint.frame.valid()) {
                if (audit != null) audit.skip(label + "缺失、隐藏或变换无效");
                return 0;
            }
            return (ImpactJointFrame.unit(joint.rotationWeight()) > 0 ? ProtectedExpressionBones.ROTATION : 0)
                    | (ImpactJointFrame.unit(joint.positionWeight()) > 0 ? ProtectedExpressionBones.POSITION : 0);
        }

        private void applyLimb(Joint limb, int channels, float pitch, float yaw, float roll, float offsetX, float offsetZ,
                               float localPitch, float localRoll, float localYaw) {
            if (channels == 0) return;
            // 原生灵梦的头和双臂与腰是同级，绕同一个腰点随动，留下腿与脚的落点。
            if (limb.sharesNativePivot(body) && (channels & ProtectedExpressionBones.POSITION) != 0) {
                float dx = limb.frame.original(2) - body.frame.original(2), dy = limb.frame.original(3) - body.frame.original(3), dz = limb.frame.original(4) - body.frame.original(4);
                float sx = (float) Math.sin(pitch), cx = (float) Math.cos(pitch);
                float sz = (float) Math.sin(roll), cz = (float) Math.cos(roll);
                float y = cx * dy - sx * dz;
                float x = dx, z = sx * dy + cx * dz;
                if (yaw != 0) {
                    float sy = (float) Math.sin(yaw), cy = (float) Math.cos(yaw);
                    x = cy * dx + sy * z;
                    z = cy * z - sy * dx;
                }
                limb.frame.move(cz * x - sz * y - dx + offsetX, sz * x + cz * y - dy, z - dz + offsetZ, false);
                localPitch += pitch;
                localRoll += roll;
                localYaw += yaw;
                if (audit != null && limb == head && (channels & ProtectedExpressionBones.ROTATION) != 0) {
                    audit.inheritedPitch = pitch;
                    audit.inheritedRoll = roll;
                }
            }
            if ((channels & ProtectedExpressionBones.ROTATION) != 0) {
                limb.frame.rotate(localPitch, localYaw, localRoll, limb == head || limb.nativeAxes());
            }
        }

        private String lateWrite() {
            for (Joint joint : joints) if (joint != null && joint.frame.overwritten()) return joint.name;
            String changed = tailRig == null ? "" : tailRig.lateWrite();
            if (changed.isEmpty() && legRig != null) changed = legRig.lateWrite();
            if (changed.isEmpty() && contacts != null) changed = contacts.lateWrite();
            return changed;
        }

        public void beforeDraw() {
            if (readbackHead != null) {
                // 在最终约束解算之后，从提交顶点前的父子骨姿态反读总偏转，消除作者原姿与胸肩随动。
                head.parentRotation(headAfter);
                headAfter.rotateZYX(head.read(Joint.RZ), head.read(Joint.RY), head.read(Joint.RX)).mul(headBefore);
                BoneAngles.zyx(headAfter, readbackHead.submitted);
                readbackHead.submitted.mul(readbackPitchSign, readbackYawSign, -1);
                readbackHead.measured(readbackHead.submitted.isFinite());
                readbackHead = null;
            }
            if (audit == null) return;
            Audit capture = audit;
            lastSubmission = capture;
            audit = null;
            StringBuilder applied = new StringBuilder();
            boolean overwritten = false;
            for (Joint joint : joints) {
                if (joint == null || !joint.frame.changed()) continue;
                if (!applied.isEmpty()) applied.append("、");
                applied.append(joint.name);
                boolean differs = joint.frame.overwritten();
                if (differs) capture.skip(joint.name + "在绘制前被改写");
                overwritten |= differs;
            }
            if (tailWrites + legWrites > 0)
                applied.append(" 尾骨×").append(tailWrites).append(" 腿及骨盆×").append(legWrites);
            String changed = lateWrite();
            if (!changed.isEmpty()) {
                overwritten = true;
                capture.skip(changed + "后续写入");
            }
            if (applied.isEmpty() && capture.blocked.isEmpty()) capture.skip("本帧所有自由通道的增量为零");
            float lag = head == null ? 0 : (float) Math.hypot(head.frame.delta(0) - capture.inheritedPitch, head.frame.delta(1) - capture.inheritedRoll);
            if (!capture.maid.isSleeping() && (left != null || right != null)) {
                armReadback = String.format(Locale.ROOT, "左/右上臂实写 X,Z=%.1f/%.1f · %.1f/%.1f°",
                        angle(left, 0), angle(left, 1), angle(right, 0), angle(right, 1));
            }
            CollisionForceState.partsDebug(capture.maid, armReadback);
            var state = CollisionForceState.active(capture.maid);
            if (state != null) state.pipeline(capture.maid, capture.backend, validBones, restoreChecks, failedRestore,
                    contacts == null ? "无可绑定接触骨架" : contacts.activeSummary());
            CollisionForceState.applied(capture.maid, capture.backend, applied.toString(), capture.blocked.toString(),
                    body == null ? 0 : -body.frame.delta(1), body == null ? 0 : body.frame.delta(0) * capture.pitchSign, lag, overwritten);
        }

        private double angle(Joint j, int axis) {
            return j == null ? 0 : Math.toDegrees(j.frame.delta(axis));
        }

        public boolean hasReport() {
            return audit != null;
        }
    }

    static float postureWeight(EntityMaid maid) {
        return (float) ImpactResponseProfile.select(maid).tailGain();
    }

    private static Rig bind(EntityMaid maid, Object model) {
        var binding = BINDINGS.get(maid.getUUID());
        if (binding == null || binding.model != model) {
            Rig rig = model instanceof AnimatedGeoModel geo ? GeckoImpactBinding.bind(geo)
                    : BedrockImpactBinding.bind(((BedrockModel<?>) model).getModelMap());
            binding = new Binding(model, rig);
            BINDINGS.put(maid.getUUID(), binding);
        }
        Rig previous = DRAWING.put(model, binding.rig);
        if (previous != null) previous.restore();
        return binding.rig;
    }

    public static boolean needsHand(EntityMaid maid) {
        return BlanketSupport.needsHands(maid) || StandingHandClient.active(maid.getUUID())
                || HandPairView.any() && HeartCircle.controls(maid);
    }

    public static void bedrock(EntityMaid maid, BedrockModel<?> model, float partial, PoseStack stack) {
        if (SackRender.draws(maid) && SackRender.hiddenFace()) return;
        var pose = CollisionForceState.sample(maid, partial);
        BedrockInteractionPose.apply(maid, model, stack, partial);
        if (pose == null && !needsHand(maid)) return;
        bind(maid, model).render(maid, pose, "TLM Bedrock", stack, partial);
    }

    /**
     * 只校正实际睡在床上或坐在低坐垫上的女仆，其他载具和专用互动不改写。
     */
    public static boolean needsRestSupport(EntityMaid maid) {
        boolean rest = maid.isSleeping() ? maid.getSleepingPos().isPresent()
                : maid.getVehicle() instanceof EntityChair chair
                && chair.getMountedHeight() < .48;
        return rest && !SackRender.draws(maid)
                && CollisionReactionConfig.LIFT_ENABLED.get()
                && InteractionAnimationGuard.type(maid) == null
                && BoneHitPicker.wants(maid);
    }

    public static void gecko(EntityMaid maid, AnimatedGeoModel model, float partial, PoseStack stack) {
        if (model == null || SackRender.draws(maid) && SackRender.hiddenFace()) return;
        var pose = CollisionForceState.sample(maid, partial);
        if (pose == null && !needsRestSupport(maid) && !needsHand(maid)) return;
        bind(maid, model).render(maid, pose, "TLM Gecko", stack, partial);
    }

    public static int ysmTailParents(Set<String> parents, String torso) {
        if (parents == null || parents.isEmpty()) return -1;
        return (parents.contains(torso) ? BODY : 0) | (parents.contains("Head") ? HEAD : 0)
                | (parents.contains("LeftArm") ? LEFT : 0) | (parents.contains("RightArm") ? RIGHT : 0);
    }

    public static void restore(Object model) {
        Rig rig = DRAWING.remove(model);
        if (rig != null) rig.restore();
        BedrockInteractionPose.restore(model);
    }

    public static void beforeDraw(Object model) {
        if (!CollisionForceState.hasActive()) return;
        Rig rig = DRAWING.get(model);
        if (rig != null) rig.beforeDraw();
    }

    public static void endFrame() {
        if (!DRAWING.isEmpty()) {
            DRAWING.values().forEach(Rig::restore);
            DRAWING.clear();
        }
        BedrockInteractionPose.endFrame();
    }

    private static void clear() {
        endFrame();
        BINDINGS.clear();
        ExternalPoseAdapter.clearBindings();
        YsmAnimationBridge.clearCollision();
        CollisionForceState.clearModels();
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof EntityMaid maid) {
            BINDINGS.remove(maid.getUUID());
            ExternalPoseAdapter.forget(maid.getUUID());
            YsmAnimationBridge.forgetCollision(maid.getUUID());
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel) clear();
    }

    @EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
    public static final class Reload {
        @SubscribeEvent
        public static void register(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) manager -> clear());
        }
    }
}
