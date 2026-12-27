import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.jar.JarFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** 独立 JavaExec 不经过 NeoForge。仅在临时测试目录应用女仆本体声明的实体方法访问变换。 */
public final class TestEntityAccess {
    public static void main(String[] args) throws IOException {
        var methods = new HashMap<String, Set<String>>();
        try (var jar = new JarFile(args[0]); var in = jar.getInputStream(jar.getJarEntry("META-INF/accesstransformer.cfg"))) {
            new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().forEach(line -> {
                var fields = line.strip().split("\\s+");
                if (fields.length >= 3 && fields[0].equals("public-f") && fields[2].contains("(")
                        && (fields[1].equals("net.minecraft.world.entity.Entity")
                        || fields[1].equals("net.minecraft.world.entity.LivingEntity"))) {
                    methods.computeIfAbsent(fields[1].replace('.', '/') + ".class", key -> new HashSet<>()).add(fields[2]);
                }
            });
        }
        for (var entry : methods.entrySet()) {
            var resource = entry.getKey();
            try (var in = TestEntityAccess.class.getClassLoader().getResourceAsStream(resource)) {
                var reader = new ClassReader(in);
                var writer = new ClassWriter(reader, 0);
                reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(int flags, String name, String descriptor, String signature, String[] exceptions) {
                        if (entry.getValue().remove(name + descriptor)) {
                            flags = flags & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED | Opcodes.ACC_FINAL) | Opcodes.ACC_PUBLIC;
                        }
                        return super.visitMethod(flags, name, descriptor, signature, exceptions);
                    }
                }, 0);
                if (!entry.getValue().isEmpty()) throw new AssertionError(entry);
                var target = Path.of(args[1]).resolve(resource);
                Files.createDirectories(target.getParent());
                Files.write(target, writer.toByteArray());
            }
        }
    }
}
