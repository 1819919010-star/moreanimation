package com.github.JumDa5he.moreanimation.compat.event;

import com.github.JumDa5he.moreanimation.compat.animation.ActionCatalog;
import com.github.JumDa5he.moreanimation.compat.animation.BodyPlayback;
import com.github.JumDa5he.moreanimation.compat.animation.BodyRequests;
import com.github.JumDa5he.moreanimation.compat.animation.KneelRetchActions;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.network.MaidVisualSettingsPacket;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.compat.network.TerminalDataPacket;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualController;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualState;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

/**
 * 允许的请求与终端实际提供的栏目对应。专用动作始终保留自己的准入规则。
 */
public final class TerminalActions {
    private TerminalActions() {
    }

    public static boolean allowed(ServerPlayer player, EntityMaid maid) {
        return player.isAlive() && !player.isSpectator() && maid.isAlive() && !maid.isRemoved()
                && player.level() == maid.level() && maid.isOwnedBy(player) && player.distanceToSqr(maid) <= 16 * 16;
    }

    public static void apply(ServerPlayer player, EntityMaid maid, String command, String category, String value, boolean enabled) {
        if (!allowed(player, maid)) return;
        switch (command) {
            case "request" -> {
            }
            case "toggle" -> {
                if (!ActionCatalog.allowed(category, value)) return;
                MaidAnimationData.setEnabled(maid, category, value, enabled);
            }
            case "injured_auto" -> MaidAnimationData.setInjuredAuto(maid, enabled);
            case "auto_pet" -> MaidAnimationData.setAutoPet(maid, enabled);
            case "auto_hug" -> MaidAnimationData.setAutoHug(maid, enabled);
            case "random_sleep_pose" -> MaidAnimationData.setRandomSleepPose(maid, enabled);
            case "form_mode" -> {
                int mode = switch (value) {
                    case "0" -> MaidAnimationData.FORM_AUTO;
                    case "1" -> MaidAnimationData.FORM_HUMAN;
                    case "2" -> MaidAnimationData.FORM_FOX;
                    default -> -1;
                };
                if (mode < 0) return;
                MaidAnimationData.setFormMode(maid, mode);
                MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid), new MaidVisualSettingsPacket(maid));
            }
            case "stop_body" -> {
                KneelRetchActions.stopManual(maid);
                return;
            }
            case "play" -> {
                if (!play(maid, category, value)) {
                    String key = ActionCatalog.LEAN.equals(value) ? "lean_look.busy" : "ambient.busy";
                    player.displayClientMessage(Component.translatable("message.moreanimation." + key), true);
                }
                return;
            }
            case "interaction" -> {
                FearHug.Pose pose = FearHug.Pose.of(value);
                if ("hand_hold".equals(value)) StandingHandEvent.begin(player, maid);
                else if (pose != null) {
                    if (!MaidInteractionEvent.requestFearHug(maid, pose, FearHug.Trigger.TERMINAL)) {
                        player.displayClientMessage(Component.translatable("message.moreanimation.fear_hug.unavailable"), true);
                    }
                } else MaidInteractionEvent.requestInteraction(maid, value);
                return;
            }
            case "mood_play" -> {
                for (var effect : MoodVisualState.Effect.values()) {
                    if (effect != MoodVisualState.Effect.NONE && effect.name().equals(value)) {
                        MoodVisualController.trigger(maid, effect, MoodVisualState.Reason.MANUAL);
                        break;
                    }
                }
                return;
            }
            case "mood_stop" -> {
                MoodVisualController.stopEffects(maid);
                return;
            }
            default -> {
                return;
            }
        }
        MoreAnimationNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new TerminalDataPacket(maid));
    }

    private static boolean play(EntityMaid maid, String category, String value) {
        boolean injured = "injured_kneel".equals(value);
        if ("other".equals(category)) {
            if (KneelRetchActions.isAction(value)) return KneelRetchActions.tryManual(maid, value);
            if (!injured) return false;
        } else if (!ActionCatalog.allowed(category, value)) return false;
        if (MaidAmbientReactionEvent.isReaction(value)) return MaidAmbientReactionEvent.tryStart(maid, value, "MANUAL");
        if (ActionCatalog.LEAN.equals(value))
            return LeanLookEvent.tryStartLeanLook(maid, LeanLookEvent.TriggerReason.MANUAL);
        int priority = injured ? MaidAnimationData.PRIORITY_INJURED : MaidAnimationData.PRIORITY_MANUAL;
        return BodyRequests.submit(maid, new BodyRequests.Request(value, ActionCatalog.duration(value), priority,
                injured, BodyPlayback.Origin.MANUAL));
    }
}
