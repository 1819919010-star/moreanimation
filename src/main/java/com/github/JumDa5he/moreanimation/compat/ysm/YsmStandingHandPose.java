package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.hand.client.HandPairView;
import com.github.JumDa5he.moreanimation.client.StandingHandClient;
import com.github.JumDa5he.moreanimation.client.StandingHandPose;
import com.github.JumDa5he.moreanimation.client.StandingHandRenderSpace;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.ILocationModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.fml.ModList;
import org.joml.Vector3f;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class YsmStandingHandPose {
    // 只在本地开始牵手时查询玩家自己的 YSM 开关。装有 YSM 的原版玩家仍可用方块手。
    private static Capability<?> playerCapability;
    private static Method playerEnabled;
    private static boolean detectionFailed;

    public static boolean customPlayer(AbstractClientPlayer player) {
        if (!ModList.get().isLoaded("yes_steve_model")) return false;
        if (detectionFailed) return true;
        try {
            if (playerEnabled == null) {
                String prefix = "com.elfmcys.yesstevemodel.";
                playerCapability = (Capability<?>) Class.forName(prefix + "O0OooOo0oOOoOoOoOooO000o")
                        .getField("Oo0Oo0o00O00Oo0OOoOOoooo").get(null);
                playerEnabled = Class.forName(prefix + "o0OOO0o0o0OOo000oO00o00O").getMethod("o0ooooOo0o000OOo0oO00OoO");
            }
            if (playerCapability == null) return false;
            var data = player.getCapability(playerCapability).resolve().orElse(null);
            return data != null && Boolean.TRUE.equals(playerEnabled.invoke(data));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            detectionFailed = true;
            org.apache.logging.log4j.LogManager.getLogger().warn("无法判断 YSM 玩家状态，保留原有第一人称绘制", ex);
            return true;
        }
    }

    private static Method entity, model, name, location, asLocation, bind;
    private static boolean ready, failed;
    private static YsmChannels channels;

    private static final Map<Object, YsmPoseBuffer> SAVED = new IdentityHashMap<>();

    private static void init() throws ReflectiveOperationException {
        if (ready) return;
        var access = YsmAccess.require();
        model = access.model;
        name = access.name;
        location = access.location;
        bind = access.bind;
        asLocation = access.locate;
        entity = access.entity;
        channels = access.channels;
        ready = true;
    }

    public static void restore(Object a) {
        var saved = SAVED.remove(a);
        if (saved != null) saved.restore(channels, YsmStandingHandPose::fail);
    }

    public static void apply(Object a, PoseStack root, float partial) {
        if (failed || !StandingHandRenderSpace.worldPass()
                || !StandingHandClient.hasSessions() && !HandPairView.any()) return;
        try {
            init();
            if (!(entity.invoke(a) instanceof LivingEntity living)) return;
            // 女仆由共用的接触骨架求解，玩家只在世界第三人称绘制时占用手臂。
            if (!(living instanceof AbstractClientPlayer player)) return;
            var mc = Minecraft.getInstance();
            if (player == mc.player && mc.options.getCameraType().isFirstPerson()) return;
            var state = StandingHandClient.state(player.getUUID());
            if (state == null ? !HandPairView.active(player)
                    : state.packet.phase() < 1 || !state.packet.player().equals(player.getUUID())) return;
            Object runtime = model.invoke(a);
            if (runtime == null) return;
            ILocationModel loc = (ILocationModel) location.invoke(runtime);
            var skeleton = YsmSkeleton.get(runtime, null);
            var left = loc.leftHandBones();
            var right = loc.rightHandBones();
            Arms arms = skeleton.playerArms;
            if (arms == null || !arms.matches(left, right)) {
                arms = new Arms(skeleton.source, left, right);
                skeleton.playerArms = arms;
            } else if (arms.saved.size() != 0) {
                // 同一运行时被嵌套绘制时，外层的回滚记录不能由内层覆盖。
                arms = new Arms(skeleton.source, left, right);
            }
            SAVED.put(a, arms.saved);
            StandingHandPose.player(player, arms.joints, left, right, root, partial);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            restore(a);
            fail(ex);
        }
    }

    /** 仅缓存骨骼身份与拓扑，位置、旋转及还原值始终取自当前绘制。 */
    static final class Arms {
        final List<StandingHandPose.Joint> joints = new ArrayList<>();
        final YsmPoseBuffer saved = new YsmPoseBuffer();
        private final ILocationBone[] left, right;

        Arms(Map<?, ?> source, List<? extends ILocationBone> left, List<? extends ILocationBone> right)
                throws ReflectiveOperationException {
            this.left = left.toArray(ILocationBone[]::new);
            this.right = right.toArray(ILocationBone[]::new);
            Map<ILocationBone, Object> nativeBones = new IdentityHashMap<>();
            for (Object b : source.values()) nativeBones.put((ILocationBone) asLocation.invoke(b), b);
            Set<ILocationBone> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            for (var chain : List.of(this.left, this.right)) {
                for (var pose : chain) {
                    if (!seen.add(pose)) continue;
                    Object b = nativeBones.get(pose);
                    if (b != null) joints.add(new HandJoint(pose, (String) name.invoke(b), b, saved));
                }
            }
        }

        boolean matches(List<? extends ILocationBone> l, List<? extends ILocationBone> r) {
            return same(left, l) && same(right, r);
        }

        private static boolean same(ILocationBone[] previous, List<? extends ILocationBone> current) {
            if (previous.length != current.size()) return false;
            for (int i = 0; i < previous.length; i++) if (previous[i] != current.get(i)) return false;
            return true;
        }
    }

    private record HandJoint(ILocationBone bone, String name, Object raw, YsmPoseBuffer saved)
            implements StandingHandPose.Joint {
        public Vector3f bind() {
            try {
                return new Vector3f((Vector3f) YsmStandingHandPose.bind.invoke(raw));
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException(ex);
            }
        }

        public void rotation(Vector3f value) {
            try {
                for (int i = 0; i < 3; i++) {
                    float previous = channels.read(raw, i);
                    if (Float.floatToIntBits(previous) == Float.floatToIntBits(value.get(i))) continue;
                    saved.add(raw, i, previous);
                    channels.write(raw, i, value.get(i));
                }
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException(ex);
            }
        }
    }

    private static void fail(Throwable ex) {
        if (!failed) org.apache.logging.log4j.LogManager.getLogger().warn("站定牵手模型适配失败，保留其他 YSM 动画", ex);
        failed = true;
    }
}
