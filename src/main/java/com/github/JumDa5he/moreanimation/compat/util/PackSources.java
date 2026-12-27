package com.github.JumDa5he.moreanimation.compat.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 发布包读取本包内的摘要，开发目录没有索引时按实际文件计算。
 */
final class PackSources {
    private static final Pattern HASH_LINE = Pattern.compile("([0-9a-f]{64})  (.+)");

    record File(Path path, String expected) {
    }

    private PackSources() {
    }

    static Map<String, File> collect(Path assets) throws IOException {
        Map<String, File> result = new LinkedHashMap<>();
        var index = assets.resolveSibling("pack.sha256");
        if (!Files.isRegularFile(index)) {
            try (var files = Files.walk(assets)) {
                files.filter(Files::isRegularFile).forEach(path -> {
                    String name = assets.relativize(path).toString().replace('\\', '/');
                    result.put("assets/" + name, new File(path, null));
                });
            }
            return result;
        }

        Path root = assets.toAbsolutePath().normalize();
        for (var entry : hashes(index).entrySet()) {
            String name = entry.getKey();
            Path path = root.resolve(name).normalize();
            if (!path.startsWith(root) || !Files.isRegularFile(path)) throw new IOException("内置资源缺失 " + name);
            result.put("assets/" + name, new File(path, entry.getValue()));
        }
        return result;
    }

    // 旧安装器没有留下清单。只用正式版逐文件摘要识别未经编辑的同路径文件。
    static Map<String, String> legacy(Path assets) throws IOException {
        var index = assets.resolveSibling("pack-2.2.0.sha256");
        if (!Files.isRegularFile(index)) return Map.of();
        Map<String, String> result = new LinkedHashMap<>();
        hashes(index).forEach((name, digest) -> result.put("assets/" + name, digest));
        return result;
    }

    private static Map<String, String> hashes(Path index) throws IOException {
        Map<String, String> result = new LinkedHashMap<>();
        for (String line : Files.readAllLines(index, StandardCharsets.UTF_8)) {
            var match = HASH_LINE.matcher(line);
            if (!match.matches()) throw new IOException("内置资源清单格式错误");
            String name = match.group(2);
            if (name.startsWith("/") || name.contains("..") || name.contains("\\") || name.contains(":")) {
                throw new IOException("内置资源路径无效 " + name);
            }
            if (result.putIfAbsent(name, match.group(1)) != null) {
                throw new IOException("重复的资源路径 " + name);
            }
        }
        if (result.isEmpty()) throw new IOException("内置资源清单为空");
        return result;
    }
}
