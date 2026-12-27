package com.github.JumDa5he.moreanimation.compat.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.UUID;

/**
 * 连续操作只传会话标识和递增序号，具体实体和维度由开启时的记录固定。
 */
public interface SessionInput extends ServerCommand {
    record Sample(UUID token, int sequence) {
        public Sample(FriendlyByteBuf buf) {
            this(buf.readUUID(), buf.readVarInt());
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeUUID(token);
            buf.writeVarInt(sequence);
        }
    }

    final class Cursor {
        private final UUID token;
        private int sequence;

        public Cursor(UUID token) {
            this.token = token;
        }

        public UUID token() {
            return token;
        }

        public Sample next() {
            return new Sample(token, ++sequence);
        }

        public boolean accept(Sample input) {
            if (!token.equals(input.token()) || input.sequence() <= sequence) return false;
            sequence = input.sequence();
            return true;
        }
    }

    Sample sample();

    @Override
    default boolean wellFormed() {
        return sample().sequence() > 0;
    }
}
