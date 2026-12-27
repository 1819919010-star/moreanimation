package com.github.JumDa5he.moreanimation.compat.ysm;

import com.github.JumDa5he.moreanimation.client.render.BoneGeometry;
import com.github.JumDa5he.moreanimation.client.render.RenderCoordinates;
import com.github.JumDa5he.moreanimation.mixin.MoreAnimationMixinPlugin;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.ILocationBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.render.built.GeoMesh;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.util.RenderUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * 不启动游戏或 YSM，直接比对本次编译出的注入描述符与开发环境实际类。
 */
public final class RenderContractsCheck {
    public static void main(String[] args) throws Exception {
        int hooks = 0;
        for (String mixin : List.of("AnimationProcessorMixin", "GeckoTimelineMixin", "GeckoFaceAnchorMixin", "GeckoRootRenderMixin",
                "EffectWorldRenderMixin", "EffectEntityDispatcherMixin", "StandingHandPlayerMixin",
                "CollisionBedrockMixin", "SackMaidRendererMixin")) {
            hooks += verifyHooks(mixin);
        }
        var renderer = read("com/github/JumDa5he/moreanimation/mixin/GeckoFaceAnchorMixin");
        check(renderer.methods.stream().noneMatch(method -> method.name.equals("renderRecursively")),
                "根骨采样不能覆盖其他模组的递归绘制");
        verifyOptionalBackend();
        verifyMasks();
        verifyCoordinates();
        verifyGeometry();
        System.out.println("通过 " + hooks + " 个实际渲染注入目标、选装隔离、姿态遮罩交集、大坐标转换与 TLM 几何对照");
    }

    private static void verifyOptionalBackend() throws Exception {
        var plugin = new MoreAnimationMixinPlugin();
        check(plugin.shouldApplyMixin("net.minecraft.client.renderer.LevelRenderer",
                "com.github.JumDa5he.moreanimation.mixin.EffectWorldRenderMixin"), "无 YSM 时误关世界绘制");
        var probe = MoreAnimationMixinPlugin.class.getDeclaredMethod("compatible", Function.class);
        probe.setAccessible(true);
        Function<String, Path> absent = path -> Path.of("missing-ysm", path);
        check(Set.of().equals(probe.invoke(null, absent)), "缺少 YSM 时仍有注入");
    }

    public static final class Bone {
        float value;
        boolean broken;

        public float get() {
            return value;
        }

        public void set(float v) {
            if (broken) throw new IllegalStateException("模拟局部模型失效");
            value = v;
        }
    }

    private static void verifyMasks() throws Exception {
        var claim = new YsmPoseBuffer();
        var undo = new YsmPoseBuffer();
        Method[] read = new Method[9], write = new Method[9];
        Arrays.fill(read, Bone.class.getMethod("get"));
        Arrays.fill(write, Bone.class.getMethod("set", float.class));
        var channels = new YsmChannels(read, write);
        var rotation = new Bone();
        var position = new Bone();
        var scale = new Bone();
        var other = new Bone();
        claim.add(rotation, 0, 1, "Head");
        claim.add(position, 3, 2, "Head");
        claim.add(scale, 6, 3, "Head");
        claim.add(other, 1, 4, "Ear");
        // 捕获与绘制之间，外部控制器写入了新姿态，头部只剩位置通道，耳朵已经释放。
        rotation.value = 10;
        position.value = 20;
        scale.value = 30;
        other.value = 40;
        claim.reapply(channels, undo, name -> "Head".equals(name) ? 2 : 0);
        check(rotation.value == 10 && position.value == 2 && scale.value == 30 && other.value == 40 && undo.size() == 1,
                "重申侵占了已释放的姿态");
        other.broken = true;
        undo.add(other, 1, 50);
        int[] failures = {0};
        undo.restore(channels, error -> failures[0]++);
        check(failures[0] == 1 && position.value == 20 && undo.size() == 0, "局部故障中断了其他分量恢复");
        claim.clear();
        claim.add(rotation, 0, 5, "Ear");
        claim.reapply(channels, undo, name -> "Head".equals(name) ? 7 : 0);
        check(undo.size() == 0 && rotation.value == 10, "跨帧复用了旧骨名");
    }

    private static void verifyCoordinates() {
        var camera = new Vec3(29_999_997.125, 64.75, -29_999_995.375);
        var offset = new Vector3f(.25f, .5f, -1.25f);
        var model = new Matrix4f().translation(offset).rotateY(.9f);
        var result = new Matrix4f();
        check(RenderCoordinates.rendered(camera, RenderCoordinates.world(camera, offset)).equals(offset, 1e-6f), "相机往返偏移");
        check(RenderCoordinates.relative(camera, model, camera.add(.125, -.75, -1), result), "有效世界坐标被拒绝");
        check(result.equals(new Matrix4f().translation(.125f, 1.25f, -.25f).rotateY(.9f), 1e-6f),
                "相机重复旋转或丢失远处精度");
        check(!RenderCoordinates.relative(camera, new Matrix4f().scale(0), camera, result), "零缩放矩阵未过滤");
    }

    private static void verifyGeometry() {
        var bone = new ILocationBone() {
            public float getRotationX() {
                return -.5f;
            }

            public float getRotationY() {
                return .75f;
            }

            public float getRotationZ() {
                return .2f;
            }

            public float getPositionX() {
                return 2;
            }

            public float getPositionY() {
                return -3;
            }

            public float getPositionZ() {
                return -1;
            }

            public float getScaleX() {
                return 1.2f;
            }

            public float getScaleY() {
                return .6f;
            }

            public float getScaleZ() {
                return 1.3f;
            }

            public float getPivotX() {
                return 7.5f;
            }

            public float getPivotY() {
                return 17.75f;
            }

            public float getPivotZ() {
                return -6;
            }
        };
        var nativeStack = new PoseStack();
        nativeStack.translate(.7f, -1.4f, 2.7f);
        var solved = new Matrix4f(nativeStack.last().pose());
        for (int i = 0; i < 4; i++) {
            RenderUtils.prepMatrixForBone(nativeStack, bone);
            BoneGeometry.append(solved, bone);
            check(nativeStack.last().pose().equals(solved, 1e-5f), "定位器计算与 TLM 绘制不符");
        }
        var mesh = new GeoMesh(1, new int[1], new Vector3f[]{new Vector3f(2, -1, 3)},
                new Vector3f[]{new Vector3f(0, 2, 0)}, new Vector3f[]{new Vector3f(-3, 0, 0)},
                new Vector3f[]{new Vector3f(0, 0, -1)}, new float[6], new float[6], new float[6], new float[6]);
        var points = BoneGeometry.corners(mesh, 0);
        check(points.length == 8 && points[7].equals(-1, 1, 2), "立方体方向有误");
        points[0].zero();
        var min = new Vector3f();
        var max = new Vector3f();
        BoneGeometry.bounds(mesh, min, max);
        check(min.equals(-1, -1, 2) && max.equals(2, 1, 3), "角点污染原网格或边界错误");
    }

    private static ClassNode read(String name) throws Exception {
        var result = new ClassNode();
        try (var input = RenderContractsCheck.class.getResourceAsStream("/" + name + ".class")) {
            check(input != null, "缺少字节码 " + name);
            new ClassReader(input).accept(result, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return result;
    }

    private static Object field(AnnotationNode annotation, String name) {
        if (annotation.values == null) return null;
        for (int i = 0; i < annotation.values.size(); i += 2)
            if (name.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        return null;
    }

    private static List<?> entries(Object value) {
        if (value == null) return List.of();
        return value instanceof List<?> items ? items : List.of(value);
    }

    private static int verifyHooks(String simple) throws Exception {
        ClassNode mixin = read("com/github/JumDa5he/moreanimation/mixin/" + simple);
        var marker = mixin.invisibleAnnotations.stream().filter(a -> a.desc.endsWith("/Mixin;")).findFirst().orElseThrow();
        var target = read(((Type) entries(field(marker, "value")).getFirst()).getInternalName());
        int hooks = 0;
        for (MethodNode handler : mixin.methods) {
            if (handler.visibleAnnotations == null) continue;
            for (var injection : handler.visibleAnnotations) {
                for (var selector : entries(field(injection, "method"))) {
                    var methods = target.methods.stream()
                            .filter(m -> selector.equals(m.name + m.desc) || selector.equals(m.name)).toList();
                    check(methods.size() == 1, simple + " 找不到唯一方法 " + selector);
                    MethodNode method = methods.getFirst();
                    if (injection.desc.endsWith("/WrapMethod;")) {
                        Type[] inputs = Type.getArgumentTypes(handler.desc);
                        String wrapped = Type.getMethodDescriptor(Type.getReturnType(handler.desc),
                                Arrays.copyOf(inputs, inputs.length - 1));
                        check(method.desc.equals(wrapped), simple + " 包装方法签名不符 " + method.name);
                    }
                    for (var at : entries(field(injection, "at"))) {
                        var position = (AnnotationNode) at;
                        if (!"INVOKE".equals(field(position, "value"))) continue;
                        Object expected = field(position, "target");
                        int calls = 0;
                        for (var instruction : method.instructions) {
                            if (instruction instanceof MethodInsnNode call
                                    && expected.equals("L" + call.owner + ";" + call.name + call.desc)) calls++;
                        }
                        check(calls == 1, simple + " 未找到唯一调用 " + expected);
                    }
                    hooks++;
                }
            }
        }
        check(hooks > 0, "没有解析出注入 " + simple);
        return hooks;
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
