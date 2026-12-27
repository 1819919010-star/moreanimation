import com.github.JumDa5he.moreanimation.compat.ysm.YsmAccess;
import com.github.JumDa5he.moreanimation.compat.ysm.YsmSignatures;
import com.github.JumDa5he.moreanimation.mixin.MoreAnimationMixinPlugin;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

public class OfficialBoneCheck {
    public static void main(String[] args) throws Exception {
        String p = "com.elfmcys.yesstevemodel.";
        Class<?> geo = Class.forName(p + "O0o0OoO0O0ooo0o0ooo0OOOo");
        Object template = geo.getConstructors()[0].newInstance("Head", false, false, false, 0f, 0f, 0f, .1f, .2f, .3f);
        Class<?> bone = Class.forName(p + "oOoOoO0OoOoOOoOO00O000O0");
        float[] first = new float[12], second = new float[24];
        var constructor = bone.getConstructor(geo, float[].class, int.class, float[].class, int.class);
        Object a = constructor.newInstance(template, first, 0, new float[4], 0);
        Object b = constructor.newInstance(template, second, 12, new float[4], 0);
        var geometry = YsmAccess.require();
        var pose = YsmAccess.pose();
        Method[] readers = new Method[9], writers = new Method[9];
        pose.components(readers, writers);
        if (geometry.bufferOffset().getInt(a) != 0 || geometry.bufferOffset().getInt(b) != 12)
            throw new AssertionError("YSM 原生骨骼偏移不符");
        verifyPlugin(bone);
        var playerModel = YsmAccess.class.getDeclaredMethod("playerModel");
        playerModel.setAccessible(true);
        playerModel.invoke(null);
        var gaze = YsmAccess.class.getDeclaredMethod("gaze", Class.class);
        gaze.setAccessible(true);
        String constructorDesc = YsmSignatures.GAZE_CTOR.substring("<init>".length());
        String data = Type.getArgumentTypes(constructorDesc)[3].getClassName();
        gaze.invoke(null, Class.forName(data, false, bone.getClassLoader()));
        verifyRenderHooks();
        float[] original = first.clone(), other = second.clone();
        for (int i = 0; i < 9; i++) {
            Method setter = writers[i];
            setter.invoke(a, 20f + i);
            setter.invoke(b, 40f + i);
            if (first[i] != 20f + i || (float) readers[i].invoke(a) != 20f + i ||
                    second[i + 12] != 40f + i || (float) readers[i].invoke(b) != 40f + i)
                throw new AssertionError("Wrong buffer component " + i);
            setter.invoke(b, other[i + 12]);
            setter.invoke(a, original[i]);
        }
        if (!java.util.Arrays.equals(first, original) || !java.util.Arrays.equals(second, other))
            throw new AssertionError("Restore/isolation failure");
        if (!geometry.name.invoke(a).equals("Head")) throw new AssertionError("Bone name mismatch");
        System.out.println("PASS: supplied official YSM bone class; nine buffer accessors, restore and separate instance buffers. Does not test Minecraft render/mixin lifecycle.");
    }

    // 直接给生产插件提供正式 JAR 的路径解析器，单独模拟缺少附加能力和缺少绘制生命周期。
    private static void verifyPlugin(Class<?> bone) throws Exception {
        Path jar = Path.of(bone.getProtectionDomain().getCodeSource().getLocation().toURI());
        var check = MoreAnimationMixinPlugin.class.getDeclaredMethod("compatible", Function.class);
        check.setAccessible(true);
        var all = Set.of("YsmRendererMixin", "CollisionYsmDrawMixin", "SackYsmLayersMixin",
                "SleepBlanketYsmNativeMixin", "YsmLeanGazeMixin");
        try (var files = FileSystems.newFileSystem(jar)) {
            Function<String, Path> source = path -> files.getPath(path);
            if (!all.equals(check.invoke(null, source))) throw new AssertionError("正式包的注入筛选失败");
            Function<String, Path> noVertices = path -> path.equals(YsmSignatures.VERTICES.replace('.', '/') + ".class")
                    ? files.getPath("missing.class") : source.apply(path);
            var expected = new java.util.HashSet<>(all);
            expected.remove("SleepBlanketYsmNativeMixin");
            if (!expected.equals(check.invoke(null, noVertices))) throw new AssertionError("顶点缺失误关其他能力");
            Function<String, Path> noRender = path -> path.equals(YsmSignatures.RENDERER.replace('.', '/') + ".class")
                    ? files.getPath("missing.class") : source.apply(path);
            if (!Set.of().equals(check.invoke(null, noRender))) throw new AssertionError("不兼容绘制接口仍被注入");
        }
    }

    // 用正式模组和实际编译出的 Mixin 做字节码比对，避免另抄一份混淆名后只验证了测试自身。
    private static ClassNode bytecode(String name) throws IOException {
        var node = new ClassNode();
        try (var input = OfficialBoneCheck.class.getResourceAsStream("/" + name.replace('.', '/') + ".class")) {
            if (input == null) throw new AssertionError("找不到类 " + name);
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return node;
    }

    private static Object field(AnnotationNode annotation, String name) {
        if (annotation.values != null) {
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (name.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
            }
        }
        return null;
    }

    private static List<?> entries(Object value) {
        return value instanceof List<?> list ? list : List.of(value);
    }

    private static void checkCall(MethodNode method, String expected) {
        for (var insn : method.instructions) {
            if (insn instanceof MethodInsnNode call
                    && expected.equals("L" + call.owner + ";" + call.name + call.desc)) return;
        }
        throw new AssertionError("找不到指定调用 " + expected);
    }

    private static void verifyRenderHooks() throws IOException {
        int hooks = 0;
        int calls = 0;
        for (String simpleName : List.of("YsmRendererMixin", "CollisionYsmDrawMixin", "SackYsmLayersMixin",
                "SleepBlanketYsmNativeMixin", "YsmLeanGazeMixin")) {
            var mixin = bytecode("com.github.JumDa5he.moreanimation.mixin." + simpleName);
            var marker = mixin.invisibleAnnotations.stream()
                    .filter(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")).findFirst().orElseThrow();
            var target = bytecode((String) entries(field(marker, "targets")).getFirst());
            int previous = hooks;
            for (var member : mixin.methods) {
                if (member.visibleAnnotations == null) continue;
                for (var injection : member.visibleAnnotations) {
                    if (!injection.desc.endsWith("/Inject;") && !injection.desc.endsWith("/ModifyVariable;")) continue;
                    for (var selector : entries(field(injection, "method"))) {
                        var method = target.methods.stream().filter(m -> selector.equals(m.name + m.desc))
                                .findFirst().orElseThrow(() -> new AssertionError(simpleName + " 找不到方法 " + selector));
                        hooks++;
                        for (var position : entries(field(injection, "at"))) {
                            var at = (AnnotationNode) position;
                            if (!"INVOKE".equals(field(at, "value"))) continue;
                            checkCall(method, (String) field(at, "target"));
                            calls++;
                        }
                    }
                }
            }
            if (previous == hooks) throw new AssertionError(simpleName + " 未读取到注入项");
        }
        System.out.println("通过 YSM 正式包的 " + hooks + " 处注入目标和 " + calls + " 处方法调用检查");
    }
}
