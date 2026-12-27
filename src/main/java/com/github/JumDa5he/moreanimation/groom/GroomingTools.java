package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.compat.network.GroomingBrushContactSyncPacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingBrushPacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingContactPacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingInput;
import com.github.JumDa5he.moreanimation.compat.network.GroomingPartsPacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingTailPacket;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import com.github.JumDa5he.moreanimation.compat.network.MoreAnimationNetwork;
import com.github.JumDa5he.moreanimation.compat.network.SessionAudience;
import com.github.JumDa5he.moreanimation.core.ModDamageTypes;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 一次梳理中的工具、接触证据和尾链状态。旋转只使表面编号失效，不丢掉已累计的好感时间。
 */
final class GroomingTools {
    private final UUID session, player;
    private final MaidRef ref;
    private final Map<Integer, GroomingTailPacket> publishedTails = new HashMap<>();
    private final Map<Integer, GroomingTailPose> tails = new HashMap<>();
    private final GroomingBrushState brush = new GroomingBrushState();
    private GroomingParts parts = GroomingParts.EMPTY;
    private DamageSource brushDamage;
    private boolean brushSelected;
    private long lastBrush = -1, lastTail = -1;
    private int revision, sequence = -1;
    private int sentBrushTail = -1, sentBrushPart = -1;

    GroomingTools(UUID session, UUID player, MaidRef ref) {
        this.session = session;
        this.player = player;
        this.ref = ref;
    }

    int revision() {
        return revision;
    }

    int progress() {
        return brush.validBrushTicks;
    }

    boolean caused(DamageSource source) {
        return brushDamage != null && brushDamage == source;
    }

    void invalidate() {
        revision++;
        tails.clear();
        publishedTails.clear();
        brush.pause();
        sentBrushTail = sentBrushPart = -1;
        parts = GroomingParts.EMPTY;
    }

    void register(GroomingPartsPacket packet) {
        if (parts == GroomingParts.EMPTY) parts = GroomingParts.resolve(packet.parts());
    }

    boolean advance(GroomingInput input) {
        if (!session.equals(input.session()) || input.revision() != revision || input.sequence() <= sequence)
            return false;
        sequence = input.sequence();
        return true;
    }

    void select(GroomingInput input) {
        if (input.part() < 0 || input.part() > 1 || !advance(input)) return;
        brushSelected = input.part() == 1;
        if (!brushSelected) brush.pause();
    }

    void stroke(ServerPlayer sender, GroomingInput input, long now) {
        if (!brushSelected || lastBrush == now || !parts.surfaces().containsKey(input.part())
                || !GroomingSession.hasBrush(sender) || !input.vectorWithin(1.01f) || !advance(input)) return;
        lastBrush = now;
        SessionAudience.send(ref, player, new GroomingBrushPacket(session, ref, revision, input.part(),
                input.x(), input.y(), input.z()));
    }

    void tail(GroomingInput input, long now) {
        int tail = input.part();
        boolean dragging = input.kind() == GroomingInput.DRAG;
        if (!parts.tails().contains(tail) || !input.vectorWithin(3)
                || dragging && lastTail == now || !dragging && !tails.containsKey(tail) || !advance(input)) return;
        brush.pause();
        var pose = tails.computeIfAbsent(tail, ignored -> new GroomingTailPose());
        if (dragging) {
            for (var other : tails.values()) if (other != pose) other.release(now);
            pose.drag(input.x(), input.y(), input.z(), now);
            lastTail = now;
        } else if (input.kind() == GroomingInput.RELEASE) {
            pose.releaseTo(input.x(), input.y(), input.z(), now);
        } else {
            pose.toggle(now);
        }
        tailSync(tail, pose);
    }

    void contact(ServerPlayer p, EntityMaid m, GroomingContactPacket packet) {
        var b = brush;
        long now = p.level().getGameTime();
        if (packet.sequence() <= b.sequence || packet.stroke() < b.stroke) return;
        b.sequence = packet.sequence();
        if (!packet.active()) {
            b.pause();
            b.stroke = packet.stroke();
            return;
        }
        if (now == b.lastInput) return;
        b.lastInput = now;
        var part = parts.surfaces().get(packet.part());
        if (!brushSelected || !GroomingSession.hasBrush(p) || part == null || part.kind() == GroomingPartsPacket.EAR || part.tail() != packet.tail()
                || !Float.isFinite(packet.x()) || !Float.isFinite(packet.y()) || !Float.isFinite(packet.z())
                || !Float.isFinite(packet.from()) || !Float.isFinite(packet.to())
                || packet.from() < -1 || packet.from() > 1 || packet.to() < -1 || packet.to() > 1) {
            b.pause();
            return;
        }
        Vec3 relative = new Vec3(packet.x(), packet.y(), packet.z());
        if (relative.lengthSqr() > 36) {
            b.pause();
            return;
        }
        Vec3 point = m.position().add(relative), eye = p.getEyePosition().add(0, .2, 0);
        var wall = p.level().clip(new ClipContext(eye, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (wall.getType() != HitResult.Type.MISS && wall.getLocation().distanceToSqr(eye) + .002 < point.distanceToSqr(eye)) {
            b.pause();
            return;
        }
        if (packet.stroke() != b.stroke || packet.tail() != b.tail || !b.contact || now - b.contactAt > GroomingBrushState.CONTACT_GRACE)
            b.grain.reset();
        b.stroke = packet.stroke();
        b.part = packet.part();
        b.tail = packet.tail();
        b.contact = true;
        b.contactAt = now;
        if (part.kind() != GroomingPartsPacket.TAIL || packet.from() < 0 || packet.to() < 0) {
            b.grain.reset();
            return;
        }
        var event = b.grain.sample(packet.to() - packet.from());
        if (event == BrushGrain.Direction.WITH_GRAIN && now - b.lastComfort >= GroomingBrushState.COMFORT_COOLDOWN) {
            b.lastComfort = now;
            m.getChatBubbleManager().addTextChatBubble("bubble.moreanimation.groom.with_grain." + (m.getRandom().nextInt(6) + 1));
        } else if (event == BrushGrain.Direction.AGAINST_GRAIN && now - b.lastReverse >= GroomingBrushState.REVERSE_COOLDOWN) {
            b.lastReverse = now;
            var source = ModDamageTypes.playing(m.level());
            brushDamage = source;
            boolean damaged;
            try {
                damaged = m.hurt(source, 1.0f);
            } finally {
                brushDamage = null;
            }
            if (damaged)
                m.getChatBubbleManager().addTextChatBubble("bubble.moreanimation.groom.against_grain." + (m.getRandom().nextInt(6) + 1));
        }
    }

    private void syncBrushContact(EntityMaid maid, long now, boolean equipped) {
        boolean touching = equipped && brush.contact && brush.tail >= 0 && now >= brush.contactAt && now - brush.contactAt <= GroomingBrushState.CONTACT_GRACE;
        int tail = touching ? brush.tail : -1, part = touching ? brush.part : -1;
        if (tail == sentBrushTail && part == sentBrushPart) return;
        sentBrushTail = tail;
        sentBrushPart = part;
        MoreAnimationNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(() -> maid), brushContactPacket());
    }

    private GroomingBrushContactSyncPacket brushContactPacket() {
        return new GroomingBrushContactSyncPacket(session, ref, revision, sentBrushTail, sentBrushPart);
    }

    private GroomingTailPacket tailPacket(int id, GroomingTailPose pose) {
        return new GroomingTailPacket(session, ref, revision, id, pose.fixed, pose.dragging, pose.snapshot());
    }

    private void tailSync(int id, GroomingTailPose pose) {
        GroomingTailPacket next = tailPacket(id, pose);
        if (next.samePose(publishedTails.get(id))) return;
        publishedTails.put(id, next);
        SessionAudience.send(ref, player, next);
    }

    void tick(ServerPlayer sender, EntityMaid maid, long now) {
        boolean equipped = brushSelected && GroomingSession.hasBrush(sender);
        if (brush.tick(now, equipped)) maid.getFavorabilityManager().add(1);
        syncBrushContact(maid, now, equipped);
        for (var entry : tails.entrySet()) {
            var tail = entry.getValue();
            boolean finishing = tail.pendingRelease;
            tail.tick(now);
            if (finishing || !tail.fixed && now % 2 == 0) tailSync(entry.getKey(), tail);
        }
    }

    void tracking(ServerPlayer observer) {
        var recipient = PacketDistributor.PLAYER.with(() -> observer);
        if (sentBrushTail >= 0) MoreAnimationNetwork.CHANNEL.send(recipient, brushContactPacket());
        for (var entry : tails.entrySet()) {
            MoreAnimationNetwork.CHANNEL.send(recipient, tailPacket(entry.getKey(), entry.getValue()));
        }
    }
}
