package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.client.ActivePushPullInput;
import com.github.JumDa5he.moreanimation.client.ClientKeyMappings;
import com.github.JumDa5he.moreanimation.client.tears.LocalTears;
import com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket;
import com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig;
import com.github.JumDa5he.moreanimation.collision.ForceSessionFrame;
import com.github.JumDa5he.moreanimation.collision.ForceSource;
import com.github.JumDa5he.moreanimation.collision.HitRegion;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData;
import com.github.JumDa5he.moreanimation.compat.event.CryReason;
import com.github.JumDa5he.moreanimation.sack.MaidSackState;
import com.github.JumDa5he.moreanimation.sack.SackFootprint;
import com.github.JumDa5he.moreanimation.sack.SackPhysics;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Locale;
import java.util.OptionalDouble;

@EventBusSubscriber(modid = MoreAnimation.MOD_ID, value = Dist.CLIENT)
public final class BoneHitDebug {
    private static boolean on;
    private static BoneHitPicker.Hit hover;
    private static EntityMaid sackTarget;
    private static int lastGripId = -1;
    private static CollisionImpactPacket last;
    private static final int HEAD = 0x438CF4, CHEST = 0x57C68B, WAIST = 0xF59844, SELECTED = 0xFFFFFF;

    private BoneHitDebug() {
    }

    public static boolean enabled() {
        return on;
    }

    public static BoneHitPicker.Hit hover() {
        return hover;
    }

    public static CollisionImpactPacket lastImpact() {
        return last;
    }

    public static void accept(CollisionImpactPacket event) {
        if (!on || event.manual() == null) return;
        last = event;
    }

    /**
     * 旧世界调试原来都监听 F8。仅当骨骼调试占用普通 F8 时，旧功能使用 Shift+F8。
     */
    public static boolean legacyShortcut(InputEvent.Key event) {
        if (event.getKey() != GLFW.GLFW_KEY_F8 || event.getAction() != GLFW.GLFW_PRESS) return false;
        var key = ClientKeyMappings.BONE_HIT_DEBUG;
        boolean plainF8 = key.getKey().equals(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_F8))
                && key.getKeyModifier() == KeyModifier.NONE;
        return (event.getModifiers() & (GLFW.GLFW_MOD_SHIFT | GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_SUPER))
                == (plainF8 ? GLFW.GLFW_MOD_SHIFT : 0);
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        toggle(InputConstants.getKey(event.getKey(), event.getScanCode()), event.getAction(), legacyShortcut(event));
    }

    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Post event) {
        toggle(InputConstants.Type.MOUSE.getOrCreate(event.getButton()), event.getAction(), false);
    }

    private static void toggle(InputConstants.Key input, int action, boolean legacy) {
        var binding = ClientKeyMappings.BONE_HIT_DEBUG;
        if (action == GLFW.GLFW_RELEASE || !binding.getKey().equals(input) || !binding.consumeClick()) return;
        var mc = Minecraft.getInstance();
        if (action != GLFW.GLFW_PRESS || legacy || mc.screen != null || mc.getOverlay() != null
                || mc.level == null || mc.player == null || !mc.isWindowActive()) return;
        on = !on;
        hover = null;
        sackTarget = null;
        last = null;
    }

    @SubscribeEvent
    public static void world(RenderLevelStageEvent event) {
        if (!on || event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui) {
            hover = null;
            sackTarget = null;
            return;
        }
        if (last != null && (mc.level.getGameTime() - last.tick() > 80 || !mc.level.dimension().location().equals(last.dimension())))
            last = null;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        hover = BoneHitPicker.pick(mc.player, partial);
        var buffer = mc.renderBuffers().bufferSource();
        RenderType type = DebugLines.TYPE;
        var pen = new Pen(event.getPoseStack().last(), buffer.getBuffer(type), event.getCamera().getPosition());
        sackTarget = null;
        if (mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof EntityMaid maid
                && MaidSackState.of(maid).active()) sackTarget = maid;
        if (sackTarget == null && hover != null && MaidSackState.of(hover.maid()).active()) sackTarget = hover.maid();
        if (sackTarget == null) {
            var prone = SackFootprint.pick(mc.player, partial, CollisionReactionConfig.ACTIVE_DISTANCE.get());
            if (prone != null) sackTarget = prone.maid();
        }
        if (sackTarget != null) {
            double now = mc.level.getGameTime() + (double) partial;
            var state = SackPhysics.of(sackTarget);
            if (state.eventId() != 0 || state.phase() != SackPhysics.Phase.STABLE) {
                double yaw = Math.toRadians(state.yaw(now));
                var pivot = SackFootprint.support(sackTarget, now);
                var direction = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
                pen.mark(pivot, .055, 0xFDC458);
                pen.arrow(pivot, direction.scale(.55), 0x74E3AD);
                pen.line(pivot.add(-direction.z * .23, 0, direction.x * .23),
                        pivot.add(direction.z * .23, 0, -direction.x * .23), 0xFDC458, 230);
            }
        }
        BoneHitPicker.forEachNearby(mc.player, pen::shape);
        ForceSessionFrame session = visibleForce();
        if (session != null) {
            Vec3 anchor = currentAnchor(mc, session);
            Vec3 grip = currentGrip(mc, session);
            if (!session.ended()) {
                pen.mark(anchor, .040, 0x51EC84);
                pen.mark(grip, .044, 0xFFD64C);
                pen.line(anchor, grip, 0xFFDA72, 240);
                pen.arrow(anchor, session.force().scale(.5), 0xF65352);
                if (!session.traction().carrying()) pen.range(anchor, session.radius());
            }
            if (mc.level.getEntity(session.targetId()) instanceof EntityMaid maid && maid.getUUID().equals(session.target())) {
                Vec3 root = maid.getPosition(partial).add(0, .02, 0);
                Vec3 v = session.ended() ? maid.position().subtract(maid.xo, maid.yo, maid.zo) : session.rootVelocity();
                pen.arrow(root, v.scale(3), 0xD084FF);
                var balance = balance(maid, session);
                pen.mark(balance.center(), .038, 0xFEA547);
                pen.line(root, balance.center(), 0xFEA547, 185);
                if (!session.ended() && session.traction().load() > .02f)
                    pen.line(balance.center(), anchor, 0xFDB05D, 205);
                var state = CollisionForceState.active(maid);
                if (maid.onGround()) {
                    var box = maid.getBoundingBox();
                    double x = box.getXsize() * .5, z = box.getZsize() * .5;
                    for (int sign = -1; sign <= 1; sign += 2) {
                        pen.line(root.add(-x, 0, z * sign), root.add(x, 0, z * sign), 0x59D69B, 190);
                        pen.line(root.add(x * sign, 0, -z), root.add(x * sign, 0, z), 0x59D69B, 190);
                    }
                    if (state != null) for (int i = 0; i < 2; i++) {
                        var foot = state.legs.footTarget(i);
                        if (foot != null) {
                            pen.mark(foot, .045, i == 0 ? 0x49E3DB : 0xF45E63);
                            pen.line(root, foot, 0xF3D382, 180);
                        }
                    }
                }
            }
        }
        Vec3 eye = mc.player.getEyePosition(partial);
        Vec3 tip = hover == null ? eye.add(mc.player.getViewVector(partial).scale(CollisionReactionConfig.ACTIVE_DISTANCE.get())) : hover.point();
        pen.line(eye, tip, 0xC0DDFF, 135);
        if (hover != null) {
            pen.mark(hover.point(), .028, SELECTED);
            pen.mark(hover.pivot(), .036, 0xFA80C8);
            pen.line(hover.pivot(), hover.point(), 0xFA80C8, 255);
        }
        var impact = relevant();
        if (impact != null) {
            var world = impact.inBasis(0);
            var point = impact.manual().point();
            if (mc.level.getEntity(impact.entityId()) instanceof EntityMaid maid && maid.getUUID().equals(impact.uuid())) {
                var ik = LimbImpactState.debug(maid);
                if (ik != null && ik.target() != null) {
                    pen.mark(ik.target(), .036, 0x7FFBE6);
                    pen.line(point, ik.target(), 0x7FFBE6, 210);
                }
            }
            pen.arrow(point, new Vec3(-world.right(), impact.manual().up(), world.forward()).scale(.54 * impact.strength()), 0xFA6849);
            pen.arrow(impact.manual().pivot(), new Vec3(-world.torqueRight(), world.torqueUp(), world.torqueForward()).scale(1.5), 0xAB83FF);
        }
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        RenderSystem.disableDepthTest();
        try {
            buffer.endBatch(type);
        } finally {
            if (depth) RenderSystem.enableDepthTest();
        }
    }

    /**
     * 线框位于皮肤和衣料内部，只写颜色，调试结束立即归还原深度状态。
     */
    private static final class DebugLines extends RenderStateShard {
        private DebugLines() {
            super("moreanimation_bone_hit", () -> {
            }, () -> {
            });
        }

        private static final RenderType TYPE = RenderType.create("moreanimation_bone_hit", DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES, 4096, false, false, RenderType.CompositeState.builder().setShaderState(RENDERTYPE_LINES_SHADER)
                        .setLineState(new LineStateShard(OptionalDouble.of(1.7))).setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setDepthTestState(NO_DEPTH_TEST).setWriteMaskState(COLOR_WRITE).setCullState(NO_CULL).createCompositeState(false));
    }

    private static CollisionImpactPacket relevant() {
        return last != null && (hover == null || hover.maid().getUUID().equals(last.uuid())) ? last : null;
    }

    private static ForceSessionFrame visibleForce() {
        var own = ActivePushPullInput.debugFrame();
        if (own != null) {
            lastGripId = own.targetId();
            return own;
        }
        var mc = Minecraft.getInstance();
        if (lastGripId >= 0 && mc.level != null && mc.level.getEntity(lastGripId) instanceof EntityMaid m) {
            var released = SustainedForcePose.frame(m);
            if (released != null && mc.player != null && mc.player.getUUID().equals(released.source())) return released;
            lastGripId = -1;
        }
        var viewed = hover == null ? sackTarget : hover.maid();
        return viewed == null ? null : SustainedForcePose.frame(viewed);
    }

    private static Vec3 currentAnchor(Minecraft mc, ForceSessionFrame f) {
        if (f.boneId() != SackFootprint.SHELL_HIT && mc.level.getEntity(f.targetId()) instanceof EntityMaid maid
                && maid.getUUID().equals(f.target())) {
            Vec3 sampled = BoneHitPicker.anchor(maid, f.region(), f.bone(), f.local());
            if (sampled != null) return sampled;
        }
        return currentGrip(mc, f).subtract(f.grip()).add(f.anchor());
    }

    private static Vec3 currentGrip(Minecraft mc, ForceSessionFrame f) {
        if (mc.level.getEntity(f.targetId()) instanceof EntityMaid maid && maid.getUUID().equals(f.target()))
            return f.grip().add(maid.getPosition(mc.getTimer().getGameTimeDeltaPartialTick(false)).subtract(f.root()));
        return f.grip();
    }

    /**
     * 所有线段以相机为原点写入，远坐标处也保留骨代理边缘精度。
     */
    private record Pen(PoseStack.Pose pose, VertexConsumer vertices, Vec3 camera) {
        void range(Vec3 center, double radius) {
            for (int axis = 0; axis < 3; axis++) {
                Vec3 prev = null;
                for (int i = 0; i <= 24; i++) {
                    double angle = i * (Math.PI / 12);
                    double a = radius * Math.cos(angle), b = radius * Math.sin(angle);
                    Vec3 next = switch (axis) {
                        case 0 -> center.add(a, b, 0);
                        case 1 -> center.add(a, 0, b);
                        default -> center.add(0, a, b);
                    };
                    if (prev != null) line(prev, next, 0x769BF1, 95);
                    prev = next;
                }
            }
        }

        void line(Vec3 a, Vec3 b, int rgb, int alpha) {
            Vec3 delta = b.subtract(a);
            if (delta.lengthSqr() < 1e-12) return;
            Vec3 normal = delta.normalize();
            vertex(a, normal, rgb, alpha);
            vertex(b, normal, rgb, alpha);
        }

        void vertex(Vec3 p, Vec3 normal, int rgb, int alpha) {
            vertices.addVertex(pose.pose(), (float) (p.x - camera.x), (float) (p.y - camera.y), (float) (p.z - camera.z))
                    .setColor(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha)
                    .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
        }

        void mark(Vec3 p, double r, int rgb) {
            line(p.add(-r, 0, 0), p.add(r, 0, 0), rgb, 240);
            line(p.add(0, -r, 0), p.add(0, r, 0), rgb, 240);
            line(p.add(0, 0, -r), p.add(0, 0, r), rgb, 240);
        }

        void arrow(Vec3 from, Vec3 delta, int rgb) {
            double len = delta.length();
            if (len < .001) return;
            Vec3 to = from.add(delta), n = delta.scale(1 / len);
            Vec3 side = n.cross(Math.abs(n.y) < .9 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0)).normalize();
            double barb = Math.min(.085, len * .3);
            Vec3 base = to.subtract(n.scale(barb));
            line(from, to, rgb, 255);
            line(to, base.add(side.scale(barb * .55)), rgb, 255);
            line(to, base.subtract(side.scale(barb * .55)), rgb, 255);
        }

        void shape(BoneHitPicker.Proxy proxy) {
            boolean selected = hover != null && hover.maid().getUUID().equals(proxy.maidId()) && hover.region() == proxy.region()
                    && hover.bone().equals(proxy.bone()) && hover.zone() == proxy.zone();
            int color = selected ? SELECTED : switch (proxy.region()) {
                case HEAD -> HEAD;
                case CHEST -> CHEST;
                case WAIST -> WAIST;
                case EAR_LEFT -> 0x7DF4C9;
                case EAR_RIGHT -> 0xFD86D2;
                case TAIL -> (proxy.chainId() & 1) == 0 ? 0xF0BD66 : 0xBA8BFF;
                default -> proxy.region().leg() ? (proxy.region().left() ? 0x49E3DB : 0xF45E63)
                        : (proxy.region().left() ? 0xF8D542 : 0xBB76F5);
            };
            int alpha = selected ? 255 : 135;
            if (proxy.region().appendage()) {
                line(proxy.parentPoint(), proxy.pivot(), color, 220);
                line(proxy.pivot(), proxy.center(), color, 205);
            }
            if (proxy.shape() == BoneHitPicker.ShapeType.SPHERE) {
                for (int axis = 0; axis < 3; axis++) {
                    Vec3 prev = circle(proxy, axis, 0);
                    for (int i = 1; i <= 24; i++) {
                        Vec3 next = circle(proxy, axis, Math.PI * 2 * i / 24);
                        line(prev, next, color, alpha);
                        prev = next;
                    }
                }
            } else if (proxy.shape() == BoneHitPicker.ShapeType.CAPSULE) {
                capsule(proxy, color, alpha);
            } else {
                for (int a = -1; a <= 1; a += 2)
                    for (int b = -1; b <= 1; b += 2) {
                        line(proxy.world(-1, a, b), proxy.world(1, a, b), color, alpha);
                        line(proxy.world(a, -1, b), proxy.world(a, 1, b), color, alpha);
                        line(proxy.world(a, b, -1), proxy.world(a, b, 1), color, alpha);
                    }
            }
            if (selected) mark(proxy.center(), .042, 0xFAFAFA);
        }

        private Vec3 circle(BoneHitPicker.Proxy p, int axis, double theta) {
            double a = Math.cos(theta), b = Math.sin(theta);
            return switch (axis) {
                case 0 -> p.world(0, a, b);
                case 1 -> p.world(a, 0, b);
                default -> p.world(a, b, 0);
            };
        }

        private void capsule(BoneHitPicker.Proxy p, int rgb, int alpha) {
            double cap = p.capFraction(), end = 1 - cap;
            for (int sign = -1; sign <= 1; sign += 2) {
                Vec3 prev = p.world(1, sign * end, 0);
                for (int i = 1; i <= 16; i++) {
                    double a = i * Math.PI / 8;
                    Vec3 next = p.world(Math.cos(a), sign * end, Math.sin(a));
                    line(prev, next, rgb, alpha);
                    prev = next;
                }
            }
            for (int side = 0; side < 4; side++) {
                double x = side == 0 ? 1 : side == 2 ? -1 : 0, z = side == 1 ? 1 : side == 3 ? -1 : 0;
                line(p.world(x, -end, z), p.world(x, end, z), rgb, alpha);
                for (int sign = -1; sign <= 1; sign += 2) {
                    Vec3 prev = p.world(x, sign * end, z);
                    for (int i = 1; i <= 4; i++) {
                        double a = i * Math.PI / 8;
                        Vec3 next = p.world(x * Math.cos(a), sign * (end + cap * Math.sin(a)), z * Math.cos(a));
                        line(prev, next, rgb, alpha);
                        prev = next;
                    }
                }
            }
        }
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event) {
        if (!on) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.screen != null || mc.options.hideGui) return;
        var g = event.getGuiGraphics();
        var impact = relevant();
        var sustained = visibleForce();
        String marker;
        if (sustained == null) {
            marker = hover == null ? tr("miss") : region(hover.region());
        } else if (sustained.ended()) {
            marker = tr("release");
        } else {
            String mode = sustained.traction().carrying() && !sustained.grounded() ? "suspended"
                    : sustained.pull() ? "hold_pull" : "hold_push";
            marker = tr(mode) + " · " + region(sustained.region()) + " · " + sustained.bone();
        }
        g.drawCenteredString(mc.font, "[" + marker + "]", g.guiWidth() / 2, g.guiHeight() / 2 + 10, hover == null && sustained == null ? 0xCDD3DB : SELECTED);
        if (impact != null && impact.manual().player().equals(mc.player.getUUID()) && mc.level.getGameTime() - impact.tick() < 24) {
            boolean pull = impact.source() == ForceSource.MANUAL_PULL;
            if ((pull ? CollisionReactionConfig.PULL_FEEDBACK : CollisionReactionConfig.PUSH_FEEDBACK).get())
                g.drawCenteredString(mc.font, Component.translatable(pull ? "message.moreanimation.active_pull" : "message.moreanimation.active_push"),
                        g.guiWidth() / 2, g.guiHeight() / 2 + 21, SELECTED);
        }
        var lines = new ArrayList<String>();
        lines.add(tr("title"));
        lines.add(tr("bindings", ClientKeyMappings.ACTIVE_PUSH.getTranslatedKeyMessage().getString(),
                ClientKeyMappings.ACTIVE_PULL.getTranslatedKeyMessage().getString()));
        if (sustained != null && mc.level.getEntity(sustained.targetId()) instanceof EntityMaid target
                && target.getUUID().equals(sustained.target())) {
            var source = mc.level.getPlayerByUUID(sustained.source());
            long now = mc.level.getGameTime();
            lines.add(tr("hold", tr(sustained.ended() || SustainedForcePose.releasing(target) ? "release" : "active"),
                    tr(sustained.pull() ? "hold_pull" : "hold_push"),
                    source == null ? sustained.source().toString() : source.getScoreboardName(), target.getDisplayName().getString()));
            lines.add(tr("hold_time", Math.max(0, now - sustained.startTick()), Math.max(0, sustained.timeoutTicks() - Math.max(0, now - sustained.tick()))));
            lines.add(tr("hold_part", region(sustained.region()), sustained.bone(), sustained.boneId()));
            lines.add(tr("view_drag", number(sustained.dragAngles().length()), vec(sustained.dragAngles())));
            lines.add(tr("local", vec(sustained.local())));
            Vec3 grip = currentGrip(mc, sustained), anchor = currentAnchor(mc, sustained);
            if (!sustained.ended()) {
                lines.add(tr("hold_anchor", vec(anchor), vec(grip)));
                lines.add(tr("rebase", number(sustained.interactionDistance()), number(grip.distanceTo(anchor))));
            } else if (sustained.traction().thrown()) lines.add(tr("throw_velocity", vec(sustained.rootVelocity())));
            var applied = sustained.ended() ? Vec3.ZERO : sustained.force();
            lines.add(tr("traction", vec(applied.normalize()), number(applied.length()), number(sustained.traction().transfer())));
            if (!sustained.ended()) lines.add(tr("torque", vec(sustained.torque())));
            Vec3 velocity = sustained.ended() ? target.position().subtract(target.xo, target.yo, target.zo) : sustained.rootVelocity();
            lines.add(tr("hold_root", vec(velocity), number(sustained.displacement())));
            lines.add(tr("hold_owner", SustainedForcePose.owner(target)));
            var forceState = CollisionForceState.active(target);
            var motion = forceState == null || forceState.hold == null ? null : forceState.hold.suspension;
            var traction = sustained.traction();
            var b = balance(target, sustained);
            String phase = motion != null && motion.landing() ? "landing" :
                    motion != null && motion.falling() ? (traction.thrown() ? "thrown" : traction.carrying() && !sustained.ended() ? "suspended" : "falling") :
                            !sustained.ended() && traction.extension() > .01 ? "tightening" :
                                    target.isSleeping() || target.isPassenger() || target.isMaidInSittingPose() ? "resting_support" :
                                            target.onGround() ? "grounded" : "airborne";
            float load = sustained.ended() ? 0 : traction.load();
            lines.add(tr("bearing", tr(phase), load > .01 ? b.support() : tr("none"), number(load), number(sustained.ended() ? 0 : traction.extension())));
            if (traction.carrying() && !sustained.ended()) {
                String face = com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData.liftFaceActive(target)
                        ? com.github.JumDa5he.moreanimation.compat.animation.MaidAnimationData.effectiveExpression(target) : "";
                lines.add(tr("lift_face", face.isEmpty() ? tr("lift_natural")
                        : Component.translatable("gui.moreanimation.action." + face).getString()));
            }
            lines.add(tr("com", vec(target.getPosition(mc.getTimer().getGameTimeDeltaPartialTick(false))), vec(b.center())));
            lines.add(tr("feet", tr(b.left()), tr(b.right()), vec(motion == null ? Vec3.ZERO : motion.speed())));
            if (!sustained.ended())
                lines.add(tr("acceleration", vec(sustained.rootAcceleration()), tr(sustained.grounded() ? "grounded" : "airborne")));
            boolean footIk = forceState != null && target.onGround() && forceState.legs.travelStep();
            lines.add(tr("navigation", tr(sustained.navigationPaused() ? "paused" : "normal"), tr(footIk ? "active" : "rest")));
            if (sustained.region() == HitRegion.HEAD && forceState != null && forceState.neck() != null)
                lines.add(tr("hold_head_result", forceState.neck().gripAngles()));
        }
        EntityMaid maid = hover == null ? null : hover.maid();
        if (sustained != null && mc.level.getEntity(sustained.targetId()) instanceof EntityMaid locked
                && locked.getUUID().equals(sustained.target())) maid = locked;
        if (maid == null && impact != null && mc.level.getEntity(impact.entityId()) instanceof EntityMaid m && m.getUUID().equals(impact.uuid()))
            maid = m;
        if (maid != null) lines.add(tr("target", maid.getDisplayName().getString()));
        if (maid != null) describe(lines, maid, sustained);
        if (hover != null && sustained == null) {
            String shape = switch (hover.shape()) {
                case SPHERE -> tr("sphere");
                case CAPSULE -> tr("capsule");
                case OBB -> "OBB";
            };
            lines.add(tr("hit", region(hover.region()), hover.bone(), shape, number(hover.distance()), hover.snapshot()));
            lines.add(tr("point", vec(hover.point())));
            lines.add(tr("pivot", vec(hover.pivot())));
            lines.add(tr("local", vec(hover.local())));
        }
        if (impact != null) {
            var hit = impact.manual();
            lines.add(tr("event", impact.sequence(), hit.source().name(), region(hit.region()), number(impact.strength())));
            lines.add(tr("snapshot", hit.bone(), hit.snapshotTick()));
            lines.add(tr("point", vec(hit.point())));
            lines.add(tr("pivot", vec(hit.pivot())));
            lines.add(tr("local", vec(hit.localPoint())));
            lines.add(tr("force", vec(new Vec3(impact.right(), hit.up(), impact.forward()))));
            lines.add(tr("torque", vec(new Vec3(impact.torqueRight(), impact.torqueUp(), impact.torqueForward()))));
        }
        if (maid != null) {
            var physical = CollisionForceState.active(maid);
            if (physical != null) lines.add(physical.legs.debug());
            var head = CollisionForceState.headDebug(maid);
            if (head != null) {
                lines.add(tr("head_angles", axes(head.pitch(), head.roll(), head.yaw())));
                lines.add(tr("head_speed", axes(head.pitchSpeed(), head.rollSpeed(), head.yawSpeed())));
                lines.add(tr("head_split", head.neckBone(), head.headBone(),
                        Math.round(100 * head.neckShare()), Math.round(100 * head.headShare())));
                lines.add(tr("neck_delta", head.neckOffset()));
                lines.add(tr("head_delta", head.headOffset()));
                lines.add(tr("channels", head.channels()));
            }
            var ik = LimbImpactState.debug(maid);
            if (ik != null) {
                String result = ik.constrained() ? tr("ik_limited") : ik.solved() ? tr("ik_solved") : tr("ik_partial");
                lines.add(tr("ik", region(ik.region()), result));
                if (ik.target() != null) lines.add(tr("ik_point", vec(ik.target())));
                lines.add(tr("channels", ik.channels()));
            }
            String actual = CollisionForceState.constraintSummary(maid);
            var session = InteractionAnimationGuard.type(maid);
            String constraint = actual == null ? tr("unsampled") : actual.isEmpty() ? tr("none") : actual;
            if (session != null) constraint += " · " + session.name();
            lines.add(tr("state", CollisionForceState.active(maid) == null ? tr("rest") : tr("active"),
                    constraint));
        }
        if (sackTarget != null) {
            var state = SackPhysics.of(sackTarget);
            double now = mc.level.getGameTime() + (double) mc.getTimer().getGameTimeDeltaPartialTick(false);
            var bag = MaidSackState.of(sackTarget);
            lines.add(tr("sack_phase", bag.name(), state.phase().name()));
            lines.add(tr("sack_force", state.eventId(), number(state.strength()),
                    number(state.instability(now)), number(SackPhysics.THRESHOLD)));
            lines.add(tr("sack_motion", number(state.yaw(now)), number(state.angle(now)), number(state.velocity(now))));
            String expression = MaidAnimationData.effectiveExpression(sackTarget);
            lines.add(tr("sack_face", expression.isEmpty() ? tr("none") : expression,
                    LocalTears.sourceActive(sackTarget, CryReason.SACKED) ? tr("active") : tr("rest")));
            lines.add(tr("sack_contact", sackTarget.onGround() ? tr("active") : tr("none"),
                    bag.open() ? tr("sack_head_pose") : tr("sack_hidden_pose")));
        }
        // 在窄屏上优先沿信息分隔符换行，给模型和准星留出画面。不拆开坐标或骨骼名。
        if (sustained != null) {
            int limit = Math.max(220, (int) (g.guiWidth() * .44f));
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                if (mc.font.width(line) <= limit) continue;
                int at = line.lastIndexOf(" · ");
                while (at > 0 && mc.font.width(line.substring(0, at)) > limit) at = line.lastIndexOf(" · ", at - 1);
                if (at > 0) {
                    lines.set(i, line.substring(0, at));
                    lines.add(i + 1, "  " + line.substring(at + 3));
                }
            }
        }
        int width = 0;
        for (String line : lines) width = Math.max(width, mc.font.width(line));
        float available = sustained == null ? g.guiWidth() - 10f : Math.min(g.guiWidth() - 10f, Math.max(220, g.guiWidth() * .47f));
        float scale = Math.min(1f, Math.min(available / Math.max(1, width + 8), (g.guiHeight() - 12f) / (12 + 10f * lines.size())));
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1);
        g.fill(4, 4, 12 + width, 11 + lines.size() * 10, 0xCF121D29);
        for (int i = 0; i < lines.size(); i++)
            g.drawString(mc.font, lines.get(i), 8, 8 + 10 * i, i == 0 ? 0xFFE578 : 0xF2F5FA, false);
        g.pose().popPose();
    }

    private record Balance(Vec3 center, String left, String right, String support) {
    }

    /**
     * 只在 F8 下读取最终代理；重心为质量加权估计，鞋底分别探测真实方块表面。
     */
    private static Balance balance(EntityMaid maid, ForceSessionFrame f) {
        var root = maid.getPosition(Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        Vec3 center = Vec3.ZERO;
        double weight = 0;
        String left = "unsampled", right = "unsampled", support = f.bone();
        var seen = java.util.EnumSet.noneOf(HitRegion.class);
        for (var p : BoneHitPicker.proxies(maid)) {
            var r = p.region();
            if (r.appendage() && f.region() == r && p.bone().equals(f.bone())) {
                var part = BoneHitPicker.part(maid, r, p.bone(), f.boneId());
                if (part != null) support = part.bones()[0];
            }
            if (r.appendage() || !seen.add(r)) continue;
            if ((r.arm() || r.leg()) && f.region().support() == r.support() && r.left() == f.region().left() && r.segment() == 0)
                support = p.bone();
            double mass = r == HitRegion.HEAD ? .21 : r == HitRegion.CHEST ? .27 : r == HitRegion.WAIST ? .18 :
                    r.arm() ? .018 : r.segment() == 0 ? .06 : r.segment() == 1 ? .04 : .016;
            center = center.add(p.center().subtract(root).scale(mass));
            weight += mass;
            if (r.leg() && r.segment() == 2) {
                var pt = p.center();
                double radius = Math.abs(p.world(1, 0, 0).y - pt.y) + Math.abs(p.world(0, 1, 0).y - pt.y)
                        + Math.abs(p.world(0, 0, 1).y - pt.y);
                var sole = pt.add(0, -radius, 0);
                var ground = CollisionLegMotion.ground(maid, sole, Vec3.ZERO, maid.getBbHeight() * .5f);
                var contact = ground != null && Math.abs(sole.y - ground.y) < .085 ? "grounded" : "airborne";
                if (r.left()) left = contact;
                else right = contact;
            }
        }
        return new Balance(weight > 0 ? root.add(center.scale(1 / weight)) : root.add(0, maid.getBbHeight() * .52, 0),
                left, right, support);
    }

    private static void describe(ArrayList<String> lines, EntityMaid maid, ForceSessionFrame f) {
        var proxies = BoneHitPicker.proxies(maid);
        if (proxies.isEmpty()) return;
        String backend = proxies.get(0).profile();
        lines.add(tr("model", backend, backend.equals("YSM") ? maid.getYsmModelId() : maid.getModelId()));
        var ears = new java.util.LinkedHashSet<String>();
        var tails = new java.util.TreeMap<Integer, Integer>();
        for (var p : proxies) {
            if (p.region().ear()) ears.add(p.bone());
            if (p.region() == HitRegion.TAIL) tails.put(p.chainId(), p.count());
        }
        var lengths = new java.util.StringJoiner(" · ");
        tails.forEach((id, n) -> lengths.add(id + "×" + n));
        lines.add(tr("ears", ears.size(), String.join(" / ", ears)));
        lines.add(tr("tails", tails.size(), lengths.toString()));
        var p = f != null ? BoneHitPicker.find(maid, f.region(), f.bone(), f.boneId()) :
                hover != null ? BoneHitPicker.find(maid, hover.region(), hover.bone(), hover.zone()) : null;
        if (p != null && p.region().appendage()) {
            String zone = p.zone() == 0 ? "ROOT" : p.zone() == 1 ? "MIDDLE" : "TIP";
            String part = (p.region().ear() ? p.region().name() : "TAIL_" + p.chainId()) + "_" + zone;
            lines.add(tr("segment", part, p.index() + 1, p.count(), p.parent(), p.bone()));
        }
        var dynamics = CollisionForceState.tails(maid);
        boolean active = dynamics != null && dynamics.external.active();
        boolean applied = active && dynamics.external.appliedAt >= maid.level().getGameTime() - 1;
        lines.add(tr("spring", tr(active || dynamics != null && !dynamics.resting() ? "active" : "rest"),
                tr(applied ? "active" : "rest"), number(applied ? Math.toDegrees(dynamics.external.peakAngle) : 0)));
        if (active && f != null && f.region() == HitRegion.TAIL && p != null) {
            for (var load : dynamics.external.loads) {
                if (!load.bone.equals(f.bone())) continue;
                for (int i = 0; i < p.count(); i += 8) {
                    var values = new java.util.StringJoiner(" / ");
                    for (int j = i; j < Math.min(p.count(), i + 8); j++) values.add(number(load.tension[j]));
                    lines.add(tr("tail_load", p.chainId(), i + 1, values.toString()));
                }
            }
        }
    }

    static String tr(String key, Object... args) {
        return Component.translatable("debug.moreanimation.bone_hit." + key, args).getString();
    }

    private static String region(HitRegion r) {
        return tr(r.name().toLowerCase(Locale.ROOT));
    }

    private static String number(double d) {
        return String.format(Locale.ROOT, "%.2f", d);
    }

    private static String axes(double pitch, double roll, double yaw) {
        return String.format(Locale.ROOT, "%.1f / %.1f / %.1f", pitch, roll, yaw);
    }

    private static String vec(Vec3 v) {
        return String.format(Locale.ROOT, "%.2f / %.2f / %.2f", v.x, v.y, v.z);
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent e) {
        if (!on || !e.getLevel().isClientSide() || !(e.getEntity() instanceof EntityMaid m)) return;
        if (hover != null && hover.maid() == m) hover = null;
        if (sackTarget == m) sackTarget = null;
        if (last != null && last.uuid().equals(m.getUUID())) last = null;
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut e) {
        reset();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload e) {
        if (e.getLevel() instanceof ClientLevel) reset();
    }

    private static void reset() {
        on = false;
        hover = null;
        sackTarget = null;
        last = null;
        lastGripId = -1;
    }
}
