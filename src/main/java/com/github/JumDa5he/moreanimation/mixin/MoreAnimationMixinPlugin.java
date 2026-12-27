package com.github.JumDa5he.moreanimation.mixin;

import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import static com.github.JumDa5he.moreanimation.compat.ysm.YsmSignatures.*;

/**
 * 只核对选装模组的原始字节码，避免提前加载或初始化目标类。
 */
public final class MoreAnimationMixinPlugin implements IMixinConfigPlugin {
    private static final Set<String> OPTIONAL = Set.of("YsmRendererMixin", "YsmLeanGazeMixin",
            "SleepBlanketYsmNativeMixin", "SackYsmLayersMixin", "CollisionYsmDrawMixin");
    private Set<String> available;

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String name = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        if ("CutePatchGrabMixin".equals(name)) return supportsGrab(targetClassName);
        if (!OPTIONAL.contains(name)) return true;
        if (available == null) available = probe();
        return available.contains(name);
    }

    private static boolean supportsGrab(String target) {
        try {
            var mods = LoadingModList.get();
            var file = mods == null ? null : mods.getModFileById("maid_cute_activity_patch");
            if (file == null) return false;
            var owner = read(path -> file.getFile().findResource(path), target);
            String maid = "Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;";
            if (method(owner, "register()V", true) != null
                    && method(owner, "isActive(" + maid + ")Z", true) != null
                    && method(owner, "getGrabbedMaid(Lnet/minecraft/world/entity/player/Player;)" + maid, true) != null
                    && method(owner, "startInternal(" + maid + "Lnet/minecraft/server/level/ServerPlayer;ZZ)Ljava/lang/String;", true) != null)
                return true;
            System.getLogger("moreanimation").log(System.Logger.Level.WARNING, "可爱互动补丁抓取接口不匹配，跳过抓取互斥");
        } catch (RuntimeException | LinkageError error) {
            System.getLogger("moreanimation").log(System.Logger.Level.WARNING, "无法核对可爱互动补丁，已跳过抓取互斥", error);
        }
        return false;
    }

    private static Set<String> probe() {
        try {
            var mods = LoadingModList.get();
            if (mods == null) return Set.of();
            var file = mods.getModFileById(ID);
            if (file == null) return Set.of();
            var found = compatible(path -> file.getFile().findResource(path));
            if (!found.containsAll(OPTIONAL)) {
                var skipped = new HashSet<>(OPTIONAL);
                skipped.removeAll(found);
                System.getLogger("moreanimation").log(System.Logger.Level.WARNING, "当前 YSM 缺少对应签名，跳过 " + skipped);
            }
            return found;
        } catch (RuntimeException | LinkageError error) {
            System.getLogger("moreanimation").log(System.Logger.Level.WARNING, "无法核对 YSM，已跳过相关注入", error);
            return Set.of();
        }
    }

    // 绘制生命周期必须完整。视线、原生顶点和麻袋附层各自核对，某一附加接口缺失时不影响姿态播放。
    private static Set<String> compatible(Function<String, Path> source) {
        var base = read(source, BASE);
        var runtime = read(source, MODEL);
        var bone = read(source, BONE);
        if (method(base, ENTITY + "()Lnet/minecraft/world/entity/Entity;", false) == null
                || method(base, RUNTIME + "()L" + MODEL.replace('.', '/') + ";", false) == null
                || method(runtime, BONES + "()Lit/unimi/dsi/fastutil/ints/Int2ReferenceMap;", false) == null
                || method(bone, NAME + "()Ljava/lang/String;", false) == null) return Set.of();
        var renderer = read(source, RENDERER);
        var render = method(renderer, RENDER_METHOD, false);
        if (render == null) return Set.of();
        boolean pose = false, draw = false;
        for (var instruction : render.instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;
            String selector = "L" + call.owner + ";" + call.name + call.desc;
            if (CALCULATE_POSE.equals(selector)) pose = true;
            if (DRAW_MODEL.equals(selector) && pose) draw = true;
        }
        if (!draw) return Set.of();
        var result = new HashSet<String>();
        result.add("YsmRendererMixin");
        if (method(read(source, GAZE), GAZE_CTOR, false) != null) result.add("YsmLeanGazeMixin");
        if (method(read(source, VERTICES), DRAW_VERTICES, true) != null) result.add("SleepBlanketYsmNativeMixin");
        if (method(runtime, DRAW_ARRAY, false) != null) result.add("CollisionYsmDrawMixin");
        if (method(renderer, DRAW_LAYERS, false) != null) result.add("SackYsmLayersMixin");
        return Set.copyOf(result);
    }

    private static ClassNode read(Function<String, Path> source, String name) {
        String path = name.replace('.', '/');
        try (var input = Files.newInputStream(source.apply(path + ".class"))) {
            var node = new ClassNode();
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return path.equals(node.name) ? node : null;
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static MethodNode method(ClassNode owner, String selector, boolean isStatic) {
        if (owner == null) return null;
        for (var method : owner.methods) {
            if (((method.access & Opcodes.ACC_STATIC) != 0) == isStatic
                    && selector.equals(method.name + method.desc)) return method;
        }
        return null;
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetName, ClassNode target, String mixinName, IMixinInfo info) {
    }

    @Override
    public void postApply(String targetName, ClassNode target, String mixinName, IMixinInfo info) {
    }
}
