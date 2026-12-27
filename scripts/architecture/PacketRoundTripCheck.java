package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualPacket;
import com.github.JumDa5he.moreanimation.sleepblanket.BlanketFold;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualState;
import com.github.JumDa5he.moreanimation.hand.HandMotion;
import net.minecraft.world.InteractionHand;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.connection.ConnectionType;

import java.lang.reflect.RecordComponent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PacketRoundTripCheck {
    private static final UUID ID = new UUID(1, 2);
    private static final ResourceLocation WORLD = ResourceLocation.tryParse("minecraft:overworld");
    private static final MaidRef TARGET = new MaidRef(37, ID, WORLD);
    private static int seed;

    public static void main(String[] args) throws Exception {
        var ids = new HashSet<ResourceLocation>();
        var types = new HashSet<Class<?>>();
        var manifest = Files.readAllLines(Path.of(System.getProperty("moreanimation.project"),
                "scripts/architecture/payloads.csv"));
        check(manifest.size() == PacketTable.TYPES.size() + 1, "注册数量有变");
        for (var type : PacketTable.TYPES) {
            var key = type.type().id();
            String label = (type.toServer() ? "Server" : "Client") + "," + key + "," + type.payload().getSimpleName();
            check(ids.add(key) && types.add(type.payload()) && manifest.contains(label), "重复或方向错位 " + label);
            try {
                run(type, fixture(type.payload()));
                if (LegacyInteractionFlag.class.isAssignableFrom(type.payload())) {
                    // 1.21 原有联动使用变长实体编号、布尔开关和有符号耳侧。
                    verifyLegacy(type, type.payload() == EarPullSyncPacket.class ? "c10101ffffffff0f" : "c10101");
                }
            } catch (Throwable error) {
                throw new AssertionError(label, error);
            }
        }
        check(types.stream().filter(LegacyInteractionFlag.class::isAssignableFrom).count() == 6, "旧联动消息缺失");
        test(new AnimationSyncPacket(TARGET, null));
        test(new HairPullPacket((MaidRef) null));
        test(new FaceInteractionRequestPacket(TARGET, null, true));
        test(new TailPoseSyncPacket(TARGET, ID, true, false, new TailPoseData("Left_ear3", false, true, -.7342f, 1.1204f)));
        var pose = TailPoseData.freeze("Tail2", .45f, -.33f,
                new float[]{.12f, -.15f, .1f, 0, 0, 0, .04f}, new float[]{-.14f, 0, .08f, 0, 0, 0, -.03f});
        test(new TailPoseSyncPacket(TARGET, ID, true, false, pose));
        var x = new float[7];
        var y = new float[7];
        pose.applyFrozen(x, y);
        check(x[1] == -.15f && y[6] == -.03f, "冻结姿态符号丢失");
        test(new GroomingPartsPacket(ID, 2, List.of(new GroomingPartsPacket.Part(10, 3, 2, "FOX3"))));
        test(new GroomingBrushContactSyncPacket(ID, TARGET, 3, -1, -1));
        for (var action : BlanketPullPacket.Action.values()) {
            test(new BlanketPullPacket(215, 72, action, 456, -2135, new Vec3(.625, .82, 2.05)));
            var hit = action == BlanketPullPacket.Action.GRAB || action == BlanketPullPacket.Action.COVER
                    ? new Vec3(-.25, .75, 1.625) : Vec3.ZERO;
            for (int amount : new int[]{-BlanketFold.TRAVEL, -4096, 0, 4096, BlanketFold.TRAVEL}) {
                var request = new BlanketPullPacket(61, 32769, action, 316, amount, hit);
                check(request.wellFormed(), "合法的被角操作被拒绝");
                test(request);
            }
        }
        check(!new BlanketPullPacket(61, 0, BlanketPullPacket.Action.MOVE, 456, 1, Vec3.ZERO).wellFormed()
                && !new BlanketPullPacket(61, 1, BlanketPullPacket.Action.MOVE, 457, 1, Vec3.ZERO).wellFormed()
                && !new BlanketPullPacket(61, 1, BlanketPullPacket.Action.MOVE, 1, BlanketFold.TRAVEL + 1, Vec3.ZERO).wellFormed()
                && !new BlanketPullPacket(61, 1, BlanketPullPacket.Action.MOVE, 1, -BlanketFold.TRAVEL - 1, Vec3.ZERO).wellFormed()
                && !new BlanketPullPacket(61, 1, BlanketPullPacket.Action.GRAB, 1, 0, new Vec3(0, Double.NaN, 0)).wellFormed(),
                "被角消息边界校验失效");
        for (var phase : FlickRequestPacket.Phase.values()) test(new FlickRequestPacket(TARGET, 129, phase));
        for (var motion : HandMotion.values()) {
            var gesture = new HandGesturePacket(motion);
            check(gesture.wellFormed() == (motion == HandMotion.IDLE || HandMotion.GESTURES.contains(motion)),
                    "轮盘越权触发 " + motion);
            test(gesture);
            for (var hand : InteractionHand.values()) {
                test(new HandMotionPacket(ID, motion, hand, 1234, 56, 71));
                test(new HandMotionPacket(ID, motion, hand, 1234, -1, 0));
            }
        }
        var cursor = new SessionInput.Cursor(ID);
        check(cursor.accept(new SessionInput.Sample(ID, 1)) && !cursor.accept(new SessionInput.Sample(ID, 1))
                && !cursor.accept(new SessionInput.Sample(new UUID(3, 4), 5))
                && cursor.accept(new SessionInput.Sample(ID, 2)), "重复或跨会话操作被接受");
        System.out.println("PASS " + ids.size() + " 个消息的唯一编号、方向、编解码和顺序校验");
    }

    private static RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
    }

    private static <T extends CustomPacketPayload> void verifyLegacy(PacketTable.Entry<T> entry, String bytes) {
        var buffer = buffer();
        buffer.writeBytes(ByteBufUtil.decodeHexDump(bytes));
        try {
            T packet = entry.codec().decode(buffer);
            check(!buffer.isReadable(), "兼容消息没有读完 " + entry.type().id());
            buffer.clear();
            entry.codec().encode(buffer, packet);
            check(ByteBufUtil.hexDump(buffer).equals(bytes), "旧联动消息的字节布局改变 " + entry.type().id());
        } finally {
            buffer.release();
        }
    }

    private static void test(Object packet) {
        var element = PacketTable.TYPES.stream().filter(t -> t.payload().isInstance(packet)).findFirst().orElseThrow();
        run(element, packet);
    }

    private static <T extends CustomPacketPayload> void run(PacketTable.Entry<T> entry, Object sample) {
        T packet = entry.payload().cast(sample);
        var first = buffer();
        var second = buffer();
        try {
            check(entry.type().equals(packet.type()), "注册与实际编号不一致");
            entry.codec().encode(first, packet);
            var original = ByteBufUtil.getBytes(first);
            T copy = entry.codec().decode(first);
            check(!first.isReadable(), "解码后剩余 " + first.readableBytes() + " 字节");
            entry.codec().encode(second, copy);
            check(Arrays.equals(original, ByteBufUtil.getBytes(second)), "重新编码不一致 " + entry.type().id());
        } finally {
            first.release();
            second.release();
        }
    }

    private static Object fixture(Class<?> type) throws Exception {
        int n = ++seed;
        if (type == BlanketPullPacket.class)
            return new BlanketPullPacket(61, 12345, BlanketPullPacket.Action.GRAB, 180, 0, new Vec3(.5, .75, 1.125));
        if (type == TailStepRequestPacket.class) {
            var claim = new com.github.JumDa5he.moreanimation.collision.ActivePushPullTarget.Claim(
                    com.github.JumDa5he.moreanimation.collision.HitRegion.TAIL, 1, new Vec3(.5, .125, -.5),
                    new Vec3(.25, .25, -.5), Vec3.ZERO, 901, 126, 1.5, "Tail59");
            return new TailStepRequestPacket(TARGET, claim, true);
        }
        if (type == TailStepSyncPacket.class)
            return new TailStepSyncPacket(TARGET, ID, new UUID(3, 4), 900, "Tail59", true,
                    new Vec3(19481.4001, 72.05, -57304.3201), true, false);
        if (type == MoodVisualPacket.class) {
            var question = new MoodVisualState.Snapshot(MoodVisualState.Effect.QUESTION,
                    MoodVisualState.Reason.OWNER_BLACKLIST, 1000, 40, 2, -1);
            var sunny = new MoodVisualState.Snapshot(MoodVisualState.Effect.SUNNY_RAINBOW,
                    MoodVisualState.Reason.WAKE_DAILY, 995, 60, 0, 1002);
            return new MoodVisualPacket(TARGET.id(), ID, WORLD, question.effect(), question.reason(),
                    question.startServerTick(), question.duration(), 4, question.questionCount(), false, false,
                    List.of(sunny, question));
        }
        if (type == String.class) return "FOX" + n;
        if (type == UUID.class) return new UUID(n, -n);
        if (type == int.class) return 1 + n % 16;
        if (type == byte.class) return (byte) 1;
        if (type == long.class) return 1002L + n;
        if (type == float.class) return .25f;
        if (type == double.class) return .5d;
        if (type == boolean.class) return n % 2 == 0;
        if (type == List.class) return List.of();
        if (type == Map.class) return Map.of("stand", 3, "sit", 2, "sleep", 4);
        if (type == float[].class) {
            float[] angles = new float[GroomingTailPacket.COMPONENTS];
            angles[0] = -.5f;
            angles[20] = .5f;
            return angles;
        }
        if (type == ResourceLocation.class) return WORLD;
        if (type == Vec3.class) return new Vec3(.25, .125, -.5);
        if (type.isEnum()) return type.getEnumConstants()[0];
        var constructor = type.isRecord()
                ? type.getDeclaredConstructor(Arrays.stream(type.getRecordComponents()).map(RecordComponent::getType).toArray(Class<?>[]::new))
                : Arrays.stream(type.getConstructors()).filter(c -> c.getParameterCount() > 1).findFirst().orElseThrow();
        Object[] values = new Object[constructor.getParameterCount()];
        for (int i = 0; i < values.length; i++) values[i] = fixture(constructor.getParameterTypes()[i]);
        return constructor.newInstance(values);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
