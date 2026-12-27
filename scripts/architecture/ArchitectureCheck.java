import com.github.JumDa5he.moreanimation.compat.animation.SessionIndex;
import com.github.JumDa5he.moreanimation.compat.util.PackUpgrade;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.BiConsumer;

public final class ArchitectureCheck {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void sessions() {
        var claims = new SessionIndex<String>();
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var p = UUID.randomUUID();
        var id = UUID.randomUUID();
        var next = UUID.randomUUID();
        check(claims.claim(a, id, p, "face"), "首次登记失败");
        check(!claims.claim(b, next, p, "hand") && !claims.claim(a, next, null, "tail"), "角色重复占用");
        check(!claims.claimPair(b, a, next, "hug") && claims.get(b) == null, "只锁定了一半");
        check(!claims.claimPair(b, b, next, "hug"), "配对目标重复");
        check(claims.release(a, next) == null && a.equals(claims.heldBy(p)), "误删正在使用的会话");
        check("face".equals(claims.release(a, id)) && claims.heldBy(p) == null, "未归还玩家控制权");
        check(claims.claimPair(a, b, next, "hug"), "配对失败");
        check(claims.release(a, id) == null && "hug".equals(claims.get(a)), "旧会话误删新会话");
        claims.release(a, next);
        claims.release(b, next);
        check(claims.isEmpty(), "配对索引残留");
    }

    static void packUpgrade() throws Exception {
        var root = Files.createTempDirectory(Path.of("."), "assets");
        var input = Files.createDirectories(root.resolve("bundle"));
        var pack = root.resolve("tlm_custom_pack/fixture");
        var file = input.resolve("model.json");
        var installed = pack.resolve("assets/model.json");
        var reports = new ArrayList<String>();
        BiConsumer<String, String> warning = (where, description) -> reports.add(where);
        Files.writeString(file, "1");
        check(PackUpgrade.install(input, pack, "1", warning).written() == 1, "首次安装失败");
        check(PackUpgrade.install(input, pack, "1", warning).unchanged() == 1, "相同文件不应重写");
        Files.writeString(file, "2");
        check(PackUpgrade.install(input, pack, "2", warning).written() == 1, "未修改文件需要升级");
        check(Files.readString(installed).equals("2"), "未正确安装第二版");
        Files.writeString(installed, "自定义");
        Files.writeString(file, "3");
        Files.writeString(input.resolve("skin.png"), "3");
        Files.writeString(installed.resolveSibling("skin.png"), "无清单");
        Files.writeString(input.resolve("new.json"), "新增");
        var result = PackUpgrade.install(input, pack, "3", warning);
        check(result.preserved() == 2 && result.written() == 1 && reports.size() == 2, "冲突不应阻断其他安装");
        check(Files.readString(installed).equals("自定义"), "不能覆盖用户编辑");
        check(Files.readString(installed.resolveSibling("skin.png")).equals("无清单"), "不能覆盖未知同名资源");
        check(PackUpgrade.install(input, pack, "3", warning).written() == 0, "重复启动应保持文件不变");
    }

    static void indexedPack() throws Exception {
        var root = Files.createTempDirectory(Path.of("."), "indexed");
        var source = Files.createDirectories(root.resolve("bundle/assets"));
        var pack = root.resolve("tlm_custom_pack/fixture");
        var file = Files.createDirectories(source.resolve("mypack")).resolve("texture.png");
        Files.writeString(file, "原始纹理");
        var hash = java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
        var index = source.resolveSibling("pack.sha256");
        Files.writeString(index, HexFormat.of().formatHex(hash) + "  mypack/texture.png");
        var reports = new ArrayList<String>();
        BiConsumer<String, String> warn = (name, reason) -> reports.add(name);
        check(PackUpgrade.install(source, pack, "1", warn).written() == 1, "内置资源独立安装失败");
        var target = pack.resolve("assets/mypack/texture.png");
        check(Files.mismatch(file, target) < 0, "内置文件字节不一致");
        Files.writeString(file, "损坏的内置文件");
        var clean = pack.resolveSibling("new");
        var result = PackUpgrade.install(source, clean, "2", warn);
        check(result.preserved() == 1 && Files.notExists(clean.resolve("assets/mypack/texture.png")), "写入了不匹配的文件");
        Files.writeString(target, "用户材质");
        check(PackUpgrade.install(source, pack, "2", warn).preserved() == 1
                && Files.readString(target).equals("用户材质"), "本地资源被覆盖");
        Files.writeString(index, HexFormat.of().formatHex(hash) + "  ../texture.png");
        try {
            PackUpgrade.install(source, pack, "3", warn);
            throw new AssertionError("清单错误地接受了跨目录路径");
        } catch (java.io.IOException expected) {
            check(Files.readString(target).equals("用户材质"), "错误清单影响本地已装文件");
        }
    }

    static void legacyPack() throws Exception {
        var root = Files.createTempDirectory(Path.of("."), "legacy");
        var source = Files.createDirectories(root.resolve("input/assets"));
        var pack = root.resolve("installed");
        var old = Files.createDirectories(pack.resolve("assets"));
        var reports = new ArrayList<String>();
        BiConsumer<String, String> warn = (file, reason) -> reports.add(file);
        var path = Files.writeString(old.resolve("model.json"), "旧正式版");
        var hash = java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path));
        String digest = HexFormat.of().formatHex(hash);
        Files.writeString(source.resolveSibling("pack-2.2.0.sha256"), digest + "  model.json\n" + digest + "  custom.json");
        Files.writeString(source.resolve("model.json"), "新版");
        Files.writeString(source.resolve("custom.json"), "新版");
        Files.writeString(old.resolve("custom.json"), "自行改动");
        Files.writeString(old.resolve("extra.json"), "第三方");
        var result = PackUpgrade.install(source, pack, "2.3", warn);
        check(result.written() == 1 && result.preserved() == 1 && Files.readString(path).equals("新版"),
                "旧版原件未升级");
        check(Files.readString(old.resolve("custom.json")).equals("自行改动")
                && Files.readString(old.resolve("extra.json")).equals("第三方"), "迁移影响了本地文件");
        var manifest = pack.resolve(".moreanimation-installed.properties");
        var first = Files.readString(manifest);
        Files.writeString(source.resolve("model.json"), "中间版");
        PackUpgrade.install(source, pack, "2.4", warn);
        // 模拟文件已更新、清单尚未写入时进程退出。
        Files.writeString(manifest, first);
        check(PackUpgrade.install(source, pack, "2.4", warn).written() == 0, "中断恢复不应重复写入");
        Files.writeString(source.resolve("model.json"), "后续版");
        check(PackUpgrade.install(source, pack, "2.5", warn).written() == 1
                && Files.readString(path).equals("后续版"), "中断恢复后失去资源更新记录");
    }

    public static void main(String[] args) throws Exception {
        sessions();
        packUpgrade();
        indexedPack();
        legacyPack();
        System.out.println("架构回归检查通过");
    }
}
