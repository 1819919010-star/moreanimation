package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.core.ModResources;
import com.github.JumDa5he.moreanimation.groom.GroomingSession;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 当前姿态的部位目录。目录只描述客户端几何，不能指定实体、伤害量或奖励。
 */
public record GroomingPartsPacket(UUID session, int revision, List<Part> parts) implements ServerCommand {
    public static final Type<GroomingPartsPacket> TYPE = new Type<>(ModResources.id("grooming_parts"));
    public static final StreamCodec<FriendlyByteBuf, GroomingPartsPacket> STREAM_CODEC =
            StreamCodec.ofMember(GroomingPartsPacket::encode, GroomingPartsPacket::new);

    @Override
    public Type<GroomingPartsPacket> type() {
        return TYPE;
    }

    public static final int MAX_COUNT = 1024, MAX_NAME = 128;
    public static final int TAIL = 1, HAIR = 2, EAR = 3;

    public record Part(int index, int kind, int tail, String id) {
    }

    public GroomingPartsPacket {
        if (parts.size() > MAX_COUNT) throw new IllegalArgumentException("部位数量超限");
        parts = List.copyOf(parts);
    }

    public GroomingPartsPacket(FriendlyByteBuf buf) {
        this(buf.readUUID(), buf.readInt(), read(buf));
    }

    private static List<Part> read(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_COUNT) throw new IllegalArgumentException("部位数量超限");
        var parts = new ArrayList<Part>(size);
        for (int i = 0; i < size; i++) {
            parts.add(new Part(buf.readVarInt(), buf.readByte(), buf.readInt(), buf.readUtf(MAX_NAME)));
        }
        return parts;
    }

    @Override
    public void encode(FriendlyByteBuf buf) {
        buf.writeUUID(session);
        buf.writeInt(revision);
        buf.writeVarInt(parts.size());
        for (var part : parts) {
            buf.writeVarInt(part.index);
            buf.writeByte(part.kind);
            buf.writeInt(part.tail);
            buf.writeUtf(part.id, MAX_NAME);
        }
    }

    @Override
    public void apply(ServerPlayer player) {
        GroomingSession.parts(player, this);
    }
}
