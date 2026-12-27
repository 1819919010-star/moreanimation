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
        for (String line : Files.readAllLines(index, StandardCharsets.UTF_8)) {
            var match = HASH_LINE.matcher(line);
            if (!match.matches()) throw new IOException("内置资源清单格式错误");
            String name = match.group(2);
            if (name.startsWith("/") || name.contains("..") || name.contains("\\") || name.contains(":")) {
                throw new IOException("内置资源路径无效 " + name);
            }
            Path path = root.resolve(name).normalize();
            if (!path.startsWith(root) || !Files.isRegularFile(path)) throw new IOException("内置资源缺失 " + name);
            if (result.putIfAbsent("assets/" + name, new File(path, match.group(1))) != null) {
                throw new IOException("重复的资源路径 " + name);
            }
        }
        if (result.isEmpty()) throw new IOException("内置资源清单为空");
        return result;
    }
}
