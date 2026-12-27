package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget;
import com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig;
import com.github.JumDa5he.moreanimation.collision.ForceSessionFrame;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.collision.GripReach;
import com.github.JumDa5he.moreanimation.collision.SustainedForceMath;
import com.github.JumDa5he.moreanimation.collision.client.BoneHitPicker;
import com.github.JumDa5he.moreanimation.collision.client.GripJumpInput;
import com.github.JumDa5he.moreanimation.compat.network.ActivePushPullRequestPacket;
import com.github.JumDa5he.moreanimation.compat.network.ForceSessionBeginPacket;
import com.github.JumDa5he.moreanimation.compat.network.ForceSessionEndPacket;
import com.github.JumDa5he.moreanimation.compat.network.ForceSessionUpdatePacket;
import com.github.JumDa5he.moreanimation.sack.SackFootprint;
import com.github.tartaricacid.touhoulittlemaid.client.gui.entity.detail.MaidModelDetailsGui;
import com.github.tartaricacid.touhoulittlemaid.client.gui.entity.model.MaidModelGui;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.inventory.container.AbstractMaidContainer;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.lwjgl.glfw.GLFW;

import java.util.UUID;

@EventBusSubscriber(modid = MoreAnimation.MOD_ID, value = Dist.CLIENT)
public final class ActivePushPullInput {
    private static long sequence;
    private static Hold hold;
    private static UUID lastEnd;
    private static long cancelledBeforeAck;
    private static InputConstants.Key claimedSwapKey;
    private static KeyMapping claimedBinding;
    private static final net.minecraft.resources.ResourceLocation LIFT_STEP_ID =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(MoreAnimation.MOD_ID, "lift_step");
    private static AttributeInstance assistedStep;

    private static final class Hold {
        final ClientLevel level;
        final KeyMapping binding;
        final InputConstants.Key pressedKey;
        final ActivePushPullRequestPacket tap;
        final Vec3 gripLocal;
        final ActivePushPullTarget.Span span;
        final SustainedForceMath.TurnLimit turns = new SustainedForceMath.TurnLimit();
        final GripJumpInput jump = new GripJumpInput();
        final long since = Util.getMillis();
        boolean requested;
        ForceSessionFrame frame;
        int updates, reachSteps, reachRepeats;
        long reachUntil;
        long lastSent = -100;
        Vec3 lastAnchor;

        Hold(ClientLevel level, KeyMapping binding, ActivePushPullRequestPacket tap, Vec3 local, ActivePushPullTarget.Span span) {
            this.level = level;
            this.binding = binding;
            this.pressedKey = binding.getKey();
            this.tap = tap;
            this.gripLocal = local;
            this.span = span;
        }

        boolean longPress() { return Util.getMillis() - since >= CollisionReactionConfig.HOLD_THRESHOLD.get() * 1000; }
    }

    private ActivePushPullInput() {}

    private static void clearStep() {
        if (assistedStep == null) return;
        assistedStep.removeModifier(LIFT_STEP_ID);
        assistedStep = null;
    }

    /** 服务端玩家的基础跨高为一格，本地玩家为零点六格。只在本地移动前补足差额，仍走原版碰撞。 */
    private static void assistStep(Minecraft mc, Hold h) {
        var p = mc.player;
        if (h.frame == null || !h.frame.traction().carrying() || !CollisionReactionConfig.LIFT_STEP.get()
                || p.isShiftKeyDown() || p.getAbilities().flying || p.isFallFlying() || p.isInWaterOrBubble()) {
            clearStep();
            return;
        }
        var height = p.getAttribute(Attributes.STEP_HEIGHT);
        if (height == null) return;
        if (height == assistedStep && height.getModifier(LIFT_STEP_ID) != null
                && Math.abs(p.maxUpStep() - 1.) < .0001) return;
        clearStep();
        double current = p.maxUpStep();
        if (current > 0 && current < 1) {
            height.addTransientModifier(new AttributeModifier(LIFT_STEP_ID,
                    1. - current, AttributeModifier.Operation.ADD_VALUE));
            assistedStep = height;
        }
    }

    private static boolean jumpAvailable(Minecraft mc, Hold h) {
        return h != null && h.tap.pull() && h.tap.claim().boneId() != SackFootprint.SHELL_HIT
                && h.level == mc.level && ready(mc) && !mc.player.isPassenger() && !mc.player.isSleeping();
    }

    private static boolean jumpBinding(KeyMapping binding) {
        return !binding.isUnbound() && binding.isConflictContextAndModifierActive();
    }

    private static boolean jumpHeld(Minecraft mc, KeyMapping binding) {
        if (!jumpBinding(binding)) return false;
        var key = binding.getKey();
        // Forge 优先分发带修饰键的组合键。仅对拎持期间的跳跃补读游戏窗口内的按键状态。
        if (key.getType() == InputConstants.Type.KEYSYM && key.getValue() >= GLFW.GLFW_KEY_SPACE)
            return InputConstants.isKeyDown(mc.getWindow().getWindow(), key.getValue());
        if (key.getType() == InputConstants.Type.MOUSE)
            return GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), key.getValue()) == GLFW.GLFW_PRESS;
        return binding.isDown();
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void jumpWhileHeld(MovementInputUpdateEvent event) {
        var h = hold;
        var mc = Minecraft.getInstance();
        if (event.getEntity() != mc.player) return;
        if (!jumpAvailable(mc, h)) {
            clearStep();
            return;
        }
        assistStep(mc, h);
        var input = event.getInput();
        // 保留原版跳跃、双击切换飞行和升降判定，不赋予玩家飞行权限。
        input.jumping = h.jump.next(input.jumping || jumpHeld(mc, mc.options.keyJump)
                || jumpHeld(mc, ClientKeyMappings.LIFT_JUMP));
    }

    @SubscribeEvent
    public static void paceWalk(MovementInputUpdateEvent event) {
        var h = hold;
        if (h == null || h.frame == null || !h.frame.navigationPaused() || !h.frame.grounded()
                || !CollisionReactionConfig.ROOT_MOVEMENT.get()) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        var input = event.getInput();
        boolean pull = h.frame.pull();
        if (player == null || event.getEntity() != player || !ready(mc) || mc.level != h.level
                || !player.onGround() || player.isPassenger() || player.getAbilities().flying || input.jumping
                || (pull ? input.forwardImpulse >= 0 : input.forwardImpulse <= 0)
                || !(mc.level.getEntity(h.tap.targetId()) instanceof EntityMaid maid)
                || !maid.getUUID().equals(h.tap.targetUuid())) return;
        // 仅在已确认的持续推拉中收小同向步幅，避免追过女仆或后退过快拉断。侧移和反向走动不受限。
        double yaw = Math.toRadians(player.getYRot());
        double ahead = (maid.getZ()-player.getZ())*Math.cos(yaw) - (maid.getX()-player.getX())*Math.sin(yaw);
        if (ahead <= 0) return;
        double room = ahead - Math.max(1.05, (maid.getBbWidth()+player.getBbWidth())*.5 + .32);
        if (pull) {
            double gap = Math.max(player.getEyePosition().distanceTo(h.frame.anchor()), player.distanceTo(maid));
            room = Math.min(3.5, CollisionReactionConfig.SESSION_DISTANCE.get() - .85) - gap;
        }
        input.forwardImpulse *= (float)Math.max(0, Math.min(1, room / 1.55));
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        handle(InputConstants.getKey(event.getKey(), event.getScanCode()), event.getAction());
    }

    /** 只有本次有效的拎持接管滚轮，普通切栏、菜单和推搡保持原样。 */
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        var h = hold;
        var mc = Minecraft.getInstance();
        if (!jumpAvailable(mc, h) || !h.binding.isDown() || !h.tap.claim().region().loadBearing()
                || !CollisionReactionConfig.LIFT_ENABLED.get() || !CollisionReactionConfig.ROOT_MOVEMENT.get()
                || !Double.isFinite(event.getScrollDeltaY()) || event.getScrollDeltaY() == 0) return;
        event.setCanceled(true);
        h.reachSteps = GripReach.scroll(h.reachSteps, event.getScrollDeltaY());
        h.reachUntil = Util.getMillis() + 1250;
        // 上报绝对档位，网络合并两次采样后下一帧也能恢复到相同距离。
        h.reachRepeats = 3;
    }

    public static double visibleReach() {
        return hold != null && hold.reachUntil > Util.getMillis() ? GripReach.radius(hold.reachSteps) : 0;
    }

    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Post event) {
        handle(InputConstants.Type.MOUSE.getOrCreate(event.getButton()), event.getAction());
    }

    private static boolean ready(Minecraft mc) {
        return mc.level != null && mc.player != null && mc.getConnection() != null && mc.player.isAlive()
                && mc.isWindowActive() && mc.screen == null && mc.getOverlay() == null && !mc.isPaused();
    }

    private static void handle(InputConstants.Key key, int action) {
        var mc = Minecraft.getInstance();
        var h = hold;
        if (action != GLFW.GLFW_REPEAT && jumpAvailable(mc, h)
                && (key.equals(mc.options.keyJump.getKey()) && jumpBinding(mc.options.keyJump)
                || key.equals(ClientKeyMappings.LIFT_JUMP.getKey()) && jumpBinding(ClientKeyMappings.LIFT_JUMP))) {
            if (action == GLFW.GLFW_RELEASE) {
                if (key.equals(mc.options.keyJump.getKey())) mc.options.keyJump.setDown(false);
                if (key.equals(ClientKeyMappings.LIFT_JUMP.getKey())) ClientKeyMappings.LIFT_JUMP.setDown(false);
            }
            h.jump.edge(action == GLFW.GLFW_PRESS || jumpHeld(mc, mc.options.keyJump)
                    || jumpHeld(mc, ClientKeyMappings.LIFT_JUMP));
        }
        if (key.equals(claimedSwapKey)) {
            // 先松修饰键时系统可能继续重复发 F。本次按键直到物理松开都归刚才的互动。
            if (action == GLFW.GLFW_REPEAT && mc.screen == null && mc.options.keySwapOffhand.isActiveAndMatches(key)
                    && (!claimedBinding.isActiveAndMatches(key)
                    || mc.options.keySwapOffhand.getKeyModifier() == claimedBinding.getKeyModifier())) {
                mc.options.keySwapOffhand.consumeClick();
            }
            // 关菜单时原版会重读物理按键，松开时 Forge 却只通知当前修饰键对应的映射。
            // 只复位这次共用同一按键的两项，不消耗之后单按 F 的副手交换。
            if (action == GLFW.GLFW_RELEASE) {
                if (key.equals(claimedBinding.getKey())) claimedBinding.setDown(false);
                if (key.equals(mc.options.keySwapOffhand.getKey())) mc.options.keySwapOffhand.setDown(false);
            }
            if (action != GLFW.GLFW_REPEAT) { claimedSwapKey = null; claimedBinding = null; }
        }
        if (action == GLFW.GLFW_RELEASE) {
            if (hold != null && (hold.pressedKey.equals(key) || hold.binding.getKeyModifier().matches(key)
                    && !hold.binding.getKeyModifier().isActive(hold.binding.getKeyConflictContext())))
                finish(mc, ready(mc) && hold.level == mc.level);
            return;
        }
        boolean push = ClientKeyMappings.ACTIVE_PUSH.getKey().equals(key) && ClientKeyMappings.ACTIVE_PUSH.consumeClick();
        boolean pull = ClientKeyMappings.ACTIVE_PULL.getKey().equals(key) && ClientKeyMappings.ACTIVE_PULL.consumeClick();
        if (action != GLFW.GLFW_PRESS || push == pull || hold != null || !ready(mc)
                || !ActivePushPullTarget.canStart(mc.player)) return;
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
        var hit = BoneHitPicker.pick(mc.player, partial);
        var shell = SackFootprint.pick(mc.player, partial, CollisionReactionConfig.ACTIVE_DISTANCE.get());
        var maid = hit == null ? null : hit.maid();
        ActivePushPullTarget.Claim claim;
        Vec3 local;
        if (shell != null && (hit == null || shell.distance() < hit.distance())) {
            maid = shell.maid();
            var origin = maid.position();
            claim = new ActivePushPullTarget.Claim(HitRegion.CHEST, SackFootprint.SHELL_HIT, shell.point().subtract(origin),
                    shell.pivot().subtract(origin), Vec3.ZERO, mc.level.getGameTime(),
                    ActivePushPullTarget.interactionStamp(maid), shell.distance());
            local = Vec3.ZERO;
        } else {
            if (hit == null) return;
            int boneId = hit.region().appendage() ? hit.zone() : ActivePushPullTarget.boneId(hit.region(), hit.bone());
            if (boneId < 0) return;
            var origin = hit.snapshotOrigin();
            claim = new ActivePushPullTarget.Claim(hit.region(), boneId, hit.point().subtract(origin),
                    hit.pivot().subtract(origin), hit.local(), hit.snapshot(), ActivePushPullTarget.interactionStamp(maid),
                    hit.distance(),hit.region().appendage() ? hit.bone() : "");
            local = hit.gripLocal();
        }
        if (!ActivePushPullTarget.allowed(mc.player, maid)) return;
        var binding = pull ? ClientKeyMappings.ACTIVE_PULL : ClientKeyMappings.ACTIVE_PUSH;
        if (mc.options.keySwapOffhand.getKey().equals(key)) {
            claimedSwapKey = key;
            claimedBinding = binding;
            if (mc.options.keySwapOffhand.getKeyModifier() == binding.getKeyModifier())
                mc.options.keySwapOffhand.consumeClick();
        }
        mc.player.connection.send(new ServerboundMovePlayerPacket.Rot(mc.player.getYRot(), mc.player.getXRot(), mc.player.onGround()));
        var request = new ActivePushPullRequestPacket(maid.getId(), maid.getUUID(), pull, ++sequence, claim);
        if (!CollisionReactionConfig.SUSTAINED_ENABLED.get()
                || !(pull ? CollisionReactionConfig.CONTINUOUS_PULL : CollisionReactionConfig.CONTINUOUS_PUSH).get()) {
            send(request);
            return;
        }
        hold = new Hold(mc.level, binding, request, local, pull && claim.boneId() != SackFootprint.SHELL_HIT
                ? BoneHitPicker.span(hit) : ActivePushPullTarget.Span.NONE);
        send(new ForceSessionBeginPacket(true, request));
    }

    private static void begin(Hold h) {
        var r = h.tap;
        var c = r.claim();
        var claim = new ActivePushPullTarget.Claim(c.region(), c.boneId(), c.offset(), c.pivotOffset(), h.gripLocal,
                c.snapshotTick(), c.modelStamp(), c.rayDistance(), c.appendageBone());
        h.requested = true;
        send(new ForceSessionBeginPacket(false, new ActivePushPullRequestPacket(r.targetId(), r.targetUuid(), r.pull(), r.sequence(), claim), h.span));
    }

    private static void finish(Minecraft mc, boolean released) {
        var h = hold;
        if (h == null) return;
        hold = null;
        clearStep();
        if (mc.getConnection() == null) return;
        if (!h.requested && released) {
            if (h.longPress()) begin(h);
            else send(h.tap);
        }
        if (h.frame != null) {
            // 只在主动松开时补发最后一帧朝向。菜单、失焦、超时与迟到的确认包都不会触发甩出。
            boolean manual = released && ready(mc) && h.frame.traction().carrying();
            if (manual) mc.player.connection.send(new ServerboundMovePlayerPacket.Rot(mc.player.getYRot(),
                    mc.player.getXRot(), mc.player.onGround()));
            float limit = manual ? h.turns.finish(mc.player.getYRot()) : 0;
            end(h.frame.sessionId(), manual, limit, manual ? h.turns.continuousLimit() : 0);
        }
        else if (h.requested) {
            cancelledBeforeAck = h.tap.sequence();
            send(new ForceSessionEndPacket(cancelledBeforeAck));
        }
    }

    public static void receive(ForceSessionFrame frame) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !frame.source().equals(mc.player.getUUID())) return;
        var h = hold;
        if (h == null || !h.requested || frame.requestId() != h.tap.sequence() || !frame.target().equals(h.tap.targetUuid())) {
            if (!frame.ended() && frame.requestId() > cancelledBeforeAck) end(frame.sessionId(), false, 0, 0);
            return;
        }
        if (frame.ended()) {
            hold = null;
            clearStep();
        }
        else if (h.frame == null || h.frame.sessionId().equals(frame.sessionId()) && frame.tick() >= h.frame.tick()) h.frame = frame;
    }

    public static ForceSessionFrame debugFrame() { return hold == null ? null : hold.frame; }

    private static void end(UUID id, boolean manualRelease, float turnLimit, float continuousLimit) {
        if (!id.equals(lastEnd)) {
            lastEnd = id;
            send(new ForceSessionEndPacket(id, 0, manualRelease, turnLimit, continuousLimit));
        }
    }

    private static void send(net.minecraft.network.protocol.common.custom.CustomPacketPayload packet) { net.neoforged.neoforge.network.PacketDistributor.sendToServer(packet); }

    @SubscribeEvent
    public static void rendered(net.neoforged.neoforge.client.event.RenderFrameEvent.Post event) {
        if (hold != null) hold.turns.rendered(event.getPartialTick().getGameTimeDeltaPartialTick(false));
    }

    @SubscribeEvent
    public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        if (hold == null) return;
        var mc = Minecraft.getInstance();
        var h = hold;
        if (!ready(mc) || mc.level != h.level || !h.binding.getKey().equals(h.pressedKey)
                || !(mc.level.getEntity(h.tap.targetId()) instanceof EntityMaid maid)
                || !maid.getUUID().equals(h.tap.targetUuid()) || !ActivePushPullTarget.allowed(mc.player, maid)) {
            finish(mc, false);
            return;
        }
        if (!h.binding.getKeyModifier().isActive(h.binding.getKeyConflictContext())) {
            finish(mc, true);
            return;
        }
        if (!h.binding.isDown()) {
            finish(mc, false);
            return;
        }
        if (!h.requested && h.longPress()) begin(h);
        var f = h.frame;
        if (f == null) return;
        if (f.traction().carrying() && !f.grounded()) h.turns.tick(mc.player.getYRot());
        else h.turns.clear();
        long now = mc.level.getGameTime();
        if (now - f.tick() > 48) {
            finish(mc, false);
            return;
        }
        int interval = (20 + CollisionReactionConfig.UPDATE_RATE.get() - 1) / CollisionReactionConfig.UPDATE_RATE.get();
        if (now - h.lastSent < interval) return;
        Vec3 offset = f.boneId() == SackFootprint.SHELL_HIT ? null : BoneHitPicker.anchorOffset(maid, f.region(), f.bone(), f.local());
        if (offset == null) offset = f.anchor().subtract(f.root());
        boolean moved = h.lastAnchor == null || offset.distanceToSqr(h.lastAnchor) > .0001;
        if (moved || h.reachRepeats > 0 || now - h.lastSent >= 10) {
            send(new ForceSessionUpdatePacket(f.sessionId(), ++h.updates, offset, h.reachSteps));
            if (h.reachRepeats > 0) h.reachRepeats--;
            h.lastAnchor = offset;
            h.lastSent = now;
        }
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        hold = null;
        clearStep();
        lastEnd = null;
        cancelledBeforeAck = 0;
        claimedSwapKey = null;
        claimedBinding = null;
    }

    @SubscribeEvent
    public static void closeModelScreen(ScreenEvent.Closing event) {
        if (!(event.getScreen() instanceof MaidModelGui || event.getScreen() instanceof MaidModelDetailsGui)) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || !(player.containerMenu instanceof AbstractMaidContainer menu)) return;

        // 换肤页按 Esc 可能只退出画面。Closing 发生在切屏前，等切换完成再判定是否真的回到世界。
        // 切到详情页、返回背包或打开新容器时，不能关闭仍在使用的菜单。
        mc.tell(() -> {
            if (mc.screen == null && mc.player == player && player.containerMenu == menu
                    && mc.getConnection() == player.connection && !player.isRemoved()) {
                player.closeContainer();
            }
        });
    }

    @SubscribeEvent public static void screen(ScreenEvent.Opening event) {
        if (hold != null && event.getNewScreen() != null) finish(Minecraft.getInstance(), false);
    }
}
