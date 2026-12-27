package com.github.JumDa5he.moreanimation.compat.util;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Properties;
import java.util.function.BiConsumer;

/**
 * 仅更新本模组写入或有正式版摘要证明的原文件。未知同名文件和用户编辑保留原样。
 */
public final class PackUpgrade {
    private static final String MANIFEST = ".moreanimation-installed.properties";
    private static final String FORMAT = "1";

    public record Result(int written, int unchanged, int preserved) {
    }

    private PackUpgrade() {
    }

    public static Result install(Path source, Path pack, String version, BiConsumer<String, String> warning)
            throws IOException {
        if (!Files.isDirectory(source)) throw new IOException("找不到内置资源 " + source);
        pack = pack.toAbsolutePath().normalize();
        directory(pack.getParent());
        directory(pack);
        var manifest = pack.resolve(MANIFEST);
        var installed = load(manifest);
        var legacy = PackSources.legacy(source);
        boolean changed = false;
        int written = 0, same = 0, preserved = 0;
        for (var entry : PackSources.collect(source).entrySet()) {
            String name = entry.getKey();
            var item = entry.getValue();
            try {
                Path target = target(pack, name);
                String current = fingerprint(target);
                String supplied = item.expected() == null ? digest(item.path()) : item.expected();
                String recorded = installed.getProperty(name);
                String expected = recorded == null ? legacy.get(name) : recorded;
                if (supplied.equals(current)) {
                    // 旧版原件或替换成功后写清单被中断，允许补记。无来源的同名文件仍不接管。
                    if (!supplied.equals(recorded) && (recorded != null || supplied.equals(expected))) {
                        installed.setProperty(name, supplied);
                        changed = true;
                    }
                    same++;
                    continue;
                }
                if (current != null && !current.equals(expected)) {
                    warning.accept(name, "文件已编辑或无安装记录");
                    preserved++;
                    continue;
                }
                stage(item.path(), target, current, supplied);
                installed.setProperty(name, supplied);
                written++;
            } catch (IOException | SecurityException ex) {
                warning.accept(name, ex.getMessage());
                preserved++;
            }
        }
        if (written > 0 || changed) {
            installed.setProperty("format", FORMAT);
            installed.setProperty("version", version);
            save(manifest, installed);
        }
        return new Result(written, same, preserved);
    }

    private static Properties load(Path file) throws IOException {
        var result = new Properties();
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return result;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("清单路径不可用");
        try (var stream = Files.newInputStream(file)) {
            result.load(stream);
        }
        if (!FORMAT.equals(result.getProperty("format"))) throw new IOException("保留无法识别的已有清单");
        return result;
    }

    private static void save(Path file, Properties contents) throws IOException {
        Path pending = Files.createTempFile(file.getParent(), ".moreanimation-", ".tmp");
        try {
            try (var stream = Files.newOutputStream(pending)) {
                contents.store(stream, null);
            }
            replace(pending, file);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static void directory(Path dir) throws IOException {
        if (Files.notExists(dir, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(dir);
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(dir))
            throw new IOException("拒绝通过重定向目录写入 " + dir);
    }

    private static Path target(Path pack, String name) throws IOException {
        Path file = pack.resolve(name).normalize();
        if (!file.startsWith(pack.resolve("assets")) || name.contains("../") || name.contains(":"))
            throw new IOException("资源路径越界");
        Path parent = pack;
        for (Path step : pack.relativize(file.getParent())) {
            parent = parent.resolve(step);
            directory(parent);
        }
        if (!parent.toRealPath().startsWith(pack.toRealPath())) throw new IOException("资源目录离开安装范围");
        return file;
    }

    private static String fingerprint(Path file) throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("目标不是普通文件");
        return digest(file);
    }

    private static String digest(Path file) throws IOException {
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            try (InputStream stream = Files.newInputStream(file)) {
                byte[] block = new byte[16384];
                for (int n; (n = stream.read(block)) >= 0; ) hash.update(block, 0, n);
            }
            return HexFormat.of().formatHex(hash.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static void stage(Path input, Path file, String expected, String supplied) throws IOException {
        Path pending = Files.createTempFile(file.getParent(), ".moreanimation-", ".tmp");
        try {
            Files.copy(input, pending, StandardCopyOption.REPLACE_EXISTING);
            if (!supplied.equals(digest(pending))) throw new IOException("资源内容与安装清单不同");
            if (expected == null) Files.move(pending, file);
            else {
                if (!expected.equals(fingerprint(file))) throw new IOException("安装期间文件已改变");
                replace(pending, file);
            }
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static void replace(Path pending, Path file) throws IOException {
        try {
            Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(pending, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
