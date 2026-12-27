package com.github.JumDa5he.moreanimation.groom;

import com.github.JumDa5he.moreanimation.compat.network.GroomingInput;
import com.github.JumDa5he.moreanimation.compat.network.GroomingPartsPacket;
import com.github.JumDa5he.moreanimation.compat.network.GroomingPartsPacket.Part;
import com.github.JumDa5he.moreanimation.compat.network.GroomingTailPacket;
import com.github.JumDa5he.moreanimation.compat.network.MaidRef;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;
import java.util.UUID;

public final class GroomingCheck {
    private static final UUID SESSION = UUID.randomUUID();
    private static final MaidRef MAID = new MaidRef(1, UUID.randomUUID(), ResourceLocation.tryParse("minecraft:overworld"));

    public static void main(String[] args) {
        var a = new Part(1, GroomingPartsPacket.TAIL, 0, "tail/A");
        var b = new Part(2, GroomingPartsPacket.TAIL, 0, "tail/A");
        var hair = new Part(3, GroomingPartsPacket.HAIR, -1, "hair/Head");
        var ear = new Part(4, GroomingPartsPacket.EAR, -1, "ear/Left");
        var parts = GroomingParts.resolve(List.of(a, b, hair, ear));
        require(parts.surfaces().size() == 4 && parts.tails().size() == 1);
        require(GroomingParts.resolve(List.of(a, a)) == GroomingParts.EMPTY);
        require(GroomingParts.resolve(List.of(a, new Part(3, 1, 0, "tail/B"))) == GroomingParts.EMPTY);
        require(GroomingParts.resolve(List.of(new Part(1, 2, -1, "tail/A"))) == GroomingParts.EMPTY);
        var tools = new GroomingTools(SESSION, UUID.randomUUID(), MAID);
        require(tools.advance(input(0, 1)) && !tools.advance(input(0, 1)));
        tools.invalidate();
        require(!tools.advance(input(0, 3)) && tools.advance(input(1, 2)));
        checkPose();
        checkBrush();
        checkPicking();
        System.out.println("通过尾巴身份、表面清单、旧状态隔离、量化判重、刷毛暂停与奖励检查");
    }

    private static GroomingInput input(int revision, int sequence) {
        return new GroomingInput(GroomingInput.DRAG, SESSION, revision, sequence, 0, 0, 0, 1);
    }

    private static void checkPose() {
        float[] angles = new float[GroomingTailPacket.COMPONENTS];
        var first = packet(angles);
        angles[0] = .00004f;
        require(first.samePose(packet(angles)));
        angles[0] = .00006f;
        require(!first.samePose(packet(angles)));
        first.angles()[0] = 1;
        require(first.angles()[0] == 0);
    }

    private static GroomingTailPacket packet(float[] angles) {
        return new GroomingTailPacket(SESSION, MAID, 0, 0, false, true, angles);
    }

    private static void checkBrush() {
        var brush = new GroomingBrushState();
        for (int tick = 1; tick <= GroomingBrushState.FAVOR_TICKS; tick++) {
            if (tick == 200) {
                brush.pause();
                require(!brush.tick(400, false) && brush.validBrushTicks == 199);
            }
            long now = tick * 2L + 1;
            brush.contact = true;
            brush.contactAt = now;
            require(brush.tick(now, true) == (tick == GroomingBrushState.FAVOR_TICKS));
            require(!brush.tick(now, true));
        }
        require(!brush.tick(1000, true) && brush.validBrushTicks == 0);
    }

    private static void checkPicking() {
        var ear = cube("ear/L", 3);
        var front = new Vec3(0, 0, 1);
        var origin = new Vec3(0, 0, 0);
        var direct = GroomingPicker.pick(List.of(ear), origin, front, 8, null, point -> true);
        require(direct != null && direct.point().distanceTo(new Vec3(0, 0, 2)) < 1e-6);
        require(GroomingPicker.pick(List.of(ear), origin, front, 1, null, point -> true) == null);
        require(GroomingPicker.pick(List.of(cube("", 1.5), ear), origin, front, 8, null, point -> true) == null);
        require(GroomingPicker.pick(List.of(ear), origin, front, 8, "tail/A", point -> true) == null);
        var edge = new Vec3(.59, 0, 1).normalize();
        var projected = GroomingPicker.pick(List.of(ear), origin, edge, 8, null, point -> true);
        require(projected != null && projected.point().x <= 1 && projected.point().x >= .8);
        require(GroomingPicker.pick(List.of(ear), origin, edge, 8, null, point -> false) == null);
        var scalp = cube("scalp/Head", 3);
        require(GroomingPicker.pick(List.of(scalp), origin, front, 8, null, point -> true) == null);
        require(GroomingPicker.pick(List.of(scalp), new Vec3(0, 4, 3), new Vec3(0, -1, 0), 8, null, point -> true) != null);
    }

    private static GroomingClient.Surface cube(String part, double z) {
        var corners = new Vec3[8];
        for (int i = 0; i < corners.length; i++) {
            corners[i] = new Vec3((i & 1) == 0 ? -1 : 1, (i & 2) == 0 ? -1 : 1, z + ((i & 4) == 0 ? -1 : 1));
        }
        return new GroomingClient.Surface(1, part, "Head", corners, new Matrix4f(), true, Vec3.ZERO, new Vector3f(), -1, null);
    }

    private static void require(boolean value) {
        if (!value) throw new AssertionError("梳毛状态不符合预期");
    }
}
