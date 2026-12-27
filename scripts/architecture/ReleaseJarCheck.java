import com.github.JumDa5he.moreanimation.compat.util.PackUpgrade;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.jar.Manifest;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/**
 * 从真正要安装的重映射包还原皮肤，并检查入口、混入配置、授权说明和两份语言表。
 */
public final class ReleaseJarCheck {
    private static final String PACK = "tlm_custom_pack/touhou_little_maid-1.0.0/assets/";
    private static final String ASSETS = "assets/moreanimation/";
    private static final Pattern PLACEHOLDER = Pattern.compile("%(?:[0-9]+\\$)?[a-zA-Z]");

    public static void main(String[] args) throws Exception {
        try (var archive = FileSystems.newFileSystem(Path.of(args[0]))) {
            Path root = archive.getPath("/");
            var version = args[1];
            var manifest = new Manifest();
            try (var stream = Files.newInputStream(root.resolve("META-INF/MANIFEST.MF"))) {
                manifest.read(stream);
            }
            var attributes = manifest.getMainAttributes();
            require(version.equals(attributes.getValue("Implementation-Version")), "版本与工程不一致");
            var metadata = Files.readString(root.resolve("META-INF/mods.toml"));
            require(!metadata.contains("$" + "{") && metadata.contains("version = \"" + version + "\"")
                    && metadata.contains("modId = \"touhou_little_maid\""), "依赖或版本未展开");
            for (String name : List.of("com/github/JumDa5he/moreanimation/MoreAnimation.class",
                    "MOREANIMATION-THIRD-PARTY-SOUNDS.txt", "pack.mcmeta",
                    ASSETS + "hand/hand.bbmodel", ASSETS + "hand/hand_left.bbmodel",
                    ASSETS + "textures/item/hand_animated.png",
                    ASSETS + "sounds/slap.ogg", ASSETS + "sounds/tail_sniff.ogg")) {
                require(Files.size(root.resolve(name)) > 0, "内容为空 " + name);
            }
            try (var files = Files.walk(root)) {
                files.filter(file -> file.toString().endsWith(".class")).forEach(file ->
                        require(file.startsWith("/com/github/JumDa5he/moreanimation/")
                                && !file.getFileName().toString().endsWith("Check.class"), "混入非发布类 " + file));
            }
            int mixins = checkMixins(root, attributes.getValue("MixinConfigs"));
            int keys = checkLanguages(root);
            int resources = restorePack(root);
            System.out.printf("PASS %s  检查 %d 个混入、%d 对语言键和 %d 个原始资源%n", version, mixins, keys, resources);
        }
    }

    private static int checkMixins(Path root, String configuration) throws IOException {
        var mixin = json(root.resolve(configuration));
        var prefix = mixin.get("package").getAsString().replace('.', '/') + "/";
        var names = new HashSet<String>();
        for (String side : List.of("mixins", "client")) {
            for (var entry : mixin.getAsJsonArray(side)) {
                String className = entry.getAsString();
                require(names.add(className), "重复混入 " + className);
                require(Files.isRegularFile(root.resolve(prefix + className + ".class")), "缺少混入 " + className);
            }
        }
        var refmap = json(root.resolve(mixin.get("refmap").getAsString()));
        require(refmap.getAsJsonObject("mappings").size() > 0, "重映射表为空");
        return names.size();
    }

    private static int checkLanguages(Path root) throws IOException {
        var zh = json(root.resolve(ASSETS + "lang/zh_cn.json"));
        var en = json(root.resolve(ASSETS + "lang/en_us.json"));
        require(zh.keySet().equals(en.keySet()), "中英文语言键不成对");
        for (String key : zh.keySet()) {
            require(placeholders(zh.get(key)).equals(placeholders(en.get(key))), "两种语言的占位符不一致 " + key);
        }
        return zh.size();
    }

    private static List<String> placeholders(JsonElement text) {
        return PLACEHOLDER.matcher(text.getAsString()).results().map(MatchResult::group).sorted().toList();
    }

    private static int restorePack(Path root) throws Exception {
        var original = Path.of(System.getProperty("moreanimation.project"), "src/main/resources", PACK);
        var temp = Files.createTempDirectory(Path.of("."), "jar-check-");
        try (var paths = Files.walk(original)) {
            var sources = root.resolve(PACK);
            require(Files.isRegularFile(sources.resolveSibling("pack.sha256")), "缺少本包资源摘要");
            PackUpgrade.install(sources, temp, "test", (file, reason) -> {
                throw new AssertionError(file + " " + reason);
            });
            var installed = temp.resolve("assets");
            var expected = paths.filter(Files::isRegularFile).toList();
            require(!expected.isEmpty(), "没有原始皮肤资源");
            for (Path path : expected) {
                require(Files.mismatch(path, installed.resolve(original.relativize(path))) == -1, "安装后资源不同 " + path);
            }
            String condition = "moreanimation/animation/dismember.condition.animation.json";
            var local = json(installed.resolve(condition));
            require(local.equals(json(root.resolve("assets/" + condition))), "不同入口的兼容轨道不一致");
            var tracks = local.getAsJsonObject("animations");
            var winefox = json(installed.resolve("mypack/animation/winefox.animation.json")).getAsJsonObject("animations");
            var both = new JsonObject();
            for (String key : List.of("dismember_head", "dismember_tail")) {
                require(winefox.get(key).equals(tracks.get(key)), "原始轨道变化 " + key);
                winefox.getAsJsonObject(key).getAsJsonObject("bones").entrySet().forEach(entry ->
                        both.add(entry.getKey(), entry.getValue()));
            }
            require(both.equals(tracks.getAsJsonObject("dismember_both").get("bones")), "兼容轨道与原始骨骼集合不一致");
            var again = PackUpgrade.install(sources, temp, "test", (file, reason) -> {
                throw new AssertionError(file + " " + reason);
            });
            require(again.written() == 0 && again.unchanged() == expected.size() + 1, "第二次启动重复安装或清单不完整");
            return expected.size();
        } finally {
            try (var files = Files.walk(temp)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
    }

    private static JsonObject json(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
