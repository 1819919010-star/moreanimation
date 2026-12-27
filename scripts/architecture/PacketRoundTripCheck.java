package com.github.JumDa5he.moreanimation.compat.network;

import com.github.JumDa5he.moreanimation.hand.HandMotion;
import net.minecraft.world.InteractionHand;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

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
        var ids = new HashSet<Integer>();
        var types = new HashSet<Class<?>>();
        var manifest = Files.readAllLines(Path.of(System.getProperty("moreanimation.project"),
                "scripts/architecture/packet-ids.csv"));
        check(manifest.size() == PacketTable.TYPES.size() + 1, "注册数量有变");
        for (var type : PacketTable.TYPES) {
            String label = type.id() + "," + (type.toServer() ? "PLAY_TO_SERVER" : "PLAY_TO_CLIENT")
                    + "," + type.type().getSimpleName();
            check(ids.add(type.id()) && types.add(type.type()) && manifest.contains(label), "重复或方向错位 " + label);
            try {
                run(type, fixture(type.type()));
            } catch (Throwable error) {
                throw new AssertionError(label, error);
            }
        }
        // 兼容入口仍须能读取旧联动写出的定宽编号、开关和有符号耳侧。
        for (int number : new int[]{0, 1, 2, 3, 4, 6}) {
            var entry = PacketTable.TYPES.stream().filter(t -> t.id() == number).findFirst().orElseThrow();
            verifyLegacy(entry, number == 6 ? "1234567801ffffffff" : "1234567801");
        }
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
        test(new HandMotionPacket(ID, HandMotion.FLICK, InteractionHand.OFF_HAND, 1234, 56, 71));
        test(new HandMotionPacket(ID, HandMotion.HEART, InteractionHand.MAIN_HAND, 1234, 0, 0));
        test(new HandGesturePacket(HandMotion.LINK));
        for (var mode : BlanketPullPacket.Action.values())
            test(new BlanketPullPacket(215, 72, mode, 456, -2135, new Vec3(.625, .82, 2.05)));
        var cursor = new SessionInput.Cursor(ID);
        check(cursor.accept(new SessionInput.Sample(ID, 1)) && !cursor.accept(new SessionInput.Sample(ID, 1))
                && !cursor.accept(new SessionInput.Sample(new UUID(3, 4), 5))
                && cursor.accept(new SessionInput.Sample(ID, 2)), "重复或跨会话操作被接受");
        System.out.println("PASS " + ids.size() + " 个消息的唯一编号、方向、编解码和顺序校验");
    }

    private static <T> void verifyLegacy(PacketTable.Type<T> entry, String bytes) {
        var buffer = new FriendlyByteBuf(Unpooled.wrappedBuffer(ByteBufUtil.decodeHexDump(bytes)));
        try {
            T packet = entry.decode().apply(buffer);
            check(!buffer.isReadable(), "兼容消息没有读完 " + entry.id());
            buffer.clear();
            entry.encode().accept(packet, buffer);
            check(ByteBufUtil.hexDump(buffer).equals(bytes), "旧联动消息的字节布局改变 " + entry.id());
        } finally {
            buffer.release();
        }
    }

    private static void test(Object packet) {
        var element = PacketTable.TYPES.stream().filter(t -> t.type().isInstance(packet)).findFirst().orElseThrow();
        run(element, packet);
    }

    private static <T> void run(PacketTable.Type<T> entry, Object sample) {
        T packet = entry.type().cast(sample);
        FriendlyByteBuf first = new FriendlyByteBuf(Unpooled.buffer());
        FriendlyByteBuf second = new FriendlyByteBuf(Unpooled.buffer());
        try {
            entry.encode().accept(packet, first);
            var original = ByteBufUtil.getBytes(first);
            T copy = entry.decode().apply(first);
            check(!first.isReadable(), "解码后剩余 " + first.readableBytes() + " 字节");
            entry.encode().accept(copy, second);
            check(Arrays.equals(original, ByteBufUtil.getBytes(second)), "重新编码不一致 " + entry.id());
        } finally {
            first.release();
            second.release();
        }
    }

    private static Object fixture(Class<?> type) throws Exception {
        int n = ++seed;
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
