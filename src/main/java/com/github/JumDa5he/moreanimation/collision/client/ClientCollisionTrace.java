package com.github.JumDa5he.moreanimation.collision.client;

import com.github.JumDa5he.moreanimation.collision.CollisionContactDebugPacket;
import com.github.JumDa5he.moreanimation.collision.CollisionImpactPacket;
import com.github.JumDa5he.moreanimation.collision.CollisionReactionConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Locale;

/**
 * 调试开关打开时才分配。服务端记录接触几何，这里用同一序号记录弹簧与实际绘制输出。
 */
@EventBusSubscriber(modid = "moreanimation", value = Dist.CLIENT)
public final class ClientCollisionTrace {
    private static final Logger LOG = LogManager.getLogger("MoreAnimation/Collision");
    private static ClientCollisionTrace latest;
    String arms = "", base = "", constraints = "", restore = "";
    private static CollisionContactDebugPacket contact;
    private final CollisionImpactPacket event;
    private CollisionForceState.Pose pose;
    private long sampleTick, drawnTick = Long.MIN_VALUE;
    private double rollVelocity, pitchVelocity, peak;
    private String bones = "", conflicts = "", backend = "尚未绘制", status = "模拟中";
    private boolean overwritten, hadOutput, reported;

    ClientCollisionTrace(CollisionImpactPacket packet, double rollImpulse, double pitchImpulse) {
        latest = this;
        event = packet;
        if (event.manual() != null) LOG.info("主动受力 {} 来源={} 玩家={} 接触点={} 局部力矩={}/{}/{}",
                event.sequence(), event.source(), event.manual().player(), event.manual().point(),
                event.torqueRight(), event.torqueUp(), event.torqueForward());
        LOG.info("冲击 {} 女仆={} 服务端刻={} 局部右/前={}/{} 强度={} 施力后角速度(度/秒)={}/{}",
                event.sequence(), event.uuid(), event.tick(), event.right(), event.forward(), event.strength(),
                Math.toDegrees(rollImpulse), Math.toDegrees(pitchImpulse));
    }

    void step(long now, CollisionForceState.Pose value, double rollSpeed, double pitchSpeed) {
        sampleTick = now;
        pose = value;
        rollVelocity = Math.toDegrees(rollSpeed);
        pitchVelocity = Math.toDegrees(pitchSpeed);
        peak = Math.max(peak, Math.hypot(value.right(), value.forward()));
    }

    boolean needsFrame(long now) {
        return drawnTick != now && pose != null;
    }

    void output(long now, String renderer, String written, String denied, float roll, float pitch, float head, boolean changedLater) {
        drawnTick = now;
        backend = renderer;
        bones = written;
        conflicts = denied;
        hadOutput |= !written.isBlank() && !"无".equals(written);
        boolean firstOverwrite = changedLater && !overwritten;
        overwritten |= changedLater;
        // 只在首次真正输出和首次发生覆盖时报告，峰值在本次反应结束时汇总。
        if ((!reported && (hadOutput || !denied.isBlank())) || firstOverwrite) {
            reported = true;
            LOG.info("冲击 {} 最终模型={} 实写骨={} 跳过={} 实际侧倾/俯仰/头滞后(度)={}/{}/{} 后续写入覆盖={}",
                    event.sequence(), renderer, written, denied, Math.toDegrees(roll), Math.toDegrees(pitch),
                    Math.toDegrees(head), changedLater);
        }
    }

    void finish(String reason) {
        status = reason;
        String result = overwritten ? "检测到后续骨骼写入" : drawnTick == Long.MIN_VALUE ? "未进入已接入的绘制路径（含离屏）"
                : !hadOutput ? "没有可写骨骼" : Math.toDegrees(peak) < .25 ? "弹簧幅度小于0.25度" : "已绘制";
        LOG.info("冲击 {} 结束={} 判定={} 身体弹簧峰值(度)={} 后端={} 实写={} 跳过={}",
                event.sequence(), reason, result, Math.toDegrees(peak), backend, bones, conflicts);
    }

    public static void contact(CollisionContactDebugPacket packet) {
        var level = Minecraft.getInstance().level;
        if (level != null && level.dimension().location().equals(packet.dimension())) contact = packet;
    }

    @SubscribeEvent
    public static void hud(CustomizeGuiOverlayEvent.DebugText event) {
        var level = Minecraft.getInstance().level;
        if (level == null || !CollisionReactionConfig.DEBUG.get() || BoneHitDebug.enabled()) return;
        var t = latest;
        if (Minecraft.getInstance().crosshairPickEntity instanceof com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid maid) {
            var aimed = CollisionForceState.trace(maid.getUUID());
            if (aimed != null) t = aimed;
        }
        if (contact != null && level.getGameTime() - contact.tick() < 80) {
            event.getLeft().add("接触边沿：女仆 " + contact.maidId() + "  刻 " + contact.tick() + "  " + contact.phase());
            if (!contact.velocity().isEmpty()) event.getLeft().add(contact.velocity());
            if (!contact.normal().isEmpty()) event.getLeft().add(contact.normal());
        }
        // 主动推拉由可切换的骨骼面板显示；旧开发面板继续负责被动碰撞。
        if (t == null || t.event.manual() != null || t.pose == null || level.getGameTime() - t.sampleTick > 80) return;
        var p = t.pose;
        event.getLeft().add(String.format(Locale.ROOT, "碰撞 #%d  %s  强度 %.3f  局部(%.2f, %.2f)",
                t.event.sequence(), t.status, t.event.strength(), t.event.right(), t.event.forward()));
        event.getLeft().add(String.format(Locale.ROOT, "侧倾/俯仰 %.1f°/%.1f°  角速度 %.1f/%.1f°/s  头滞后 %.1f°",
                Math.toDegrees(p.right()), Math.toDegrees(p.forward()), t.rollVelocity, t.pitchVelocity,
                Math.toDegrees(Math.hypot(p.headRight(), p.headForward()))));
        if (!t.base.isEmpty()) event.getLeft().add(t.base);
        if (!t.constraints.isEmpty()) event.getLeft().add("末端约束 " + t.constraints);
        if (!t.restore.isEmpty()) event.getLeft().add("绘制后还原 " + t.restore);
        if (!t.arms.isEmpty()) event.getLeft().add(t.arms);
        CollisionForceState.appendParts(event.getLeft(), t.event.uuid());
        event.getLeft().add(t.backend + "  实写 " + t.bones + "  跳过 " + t.conflicts + (t.overwritten ? "  存在后续覆盖" : ""));
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ClientLevel) {
            latest = null;
            contact = null;
        }
    }
}
