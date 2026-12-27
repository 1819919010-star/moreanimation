package com.github.JumDa5he.moreanimation.collision.client;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 独立渲染器在所有基础动画写入后、提交顶点前调用。只允许客户端渲染线程使用。
 */
public interface ExternalPoseAdapter {
    /**
     * 实际模型实例或等价的稳定标识。模型、轴系或骨架替换时必须换标识。
     */
    Object modelKey(EntityMaid maid);

    String source();

    /**
     * 建立关节映射。关节读取当前局部姿态，可分别提供父旋转和两个写入权重。
     */
    CollisionModelOverlay.Rig bind(EntityMaid maid, Object modelKey);

    default void invalidated(Object modelKey) {
    }

    /**
     * 返回可复用的绘制会话。调用方在所有写入之后检查一次，在 finally 中关闭。
     */
    default Pass begin(EntityMaid maid, PoseStack stack, float partial) {
        if (maid == null || stack == null) return Pass.EMPTY;
        var pose = CollisionForceState.sample(maid, partial);
        if (pose == null) return Pass.EMPTY;
        var key = modelKey(maid);
        if (key == null) return Pass.EMPTY;
        var slot = Cache.entries.get(maid.getUUID());
        if (slot != null && slot.open) return Pass.EMPTY;
        if (slot == null || slot.adapter != this || slot.key != key) {
            if (slot != null) slot.invalidate();
            var rig = bind(maid, key);
            if (rig == null) return Pass.EMPTY;
            slot = new Pass(this, key, rig);
            Cache.entries.put(maid.getUUID(), slot);
        }
        slot.rig.render(maid, pose, source(), stack, partial);
        slot.open = true;
        return slot;
    }

    final class Pass implements AutoCloseable {
        private static final Pass EMPTY = new Pass(null, null, null);
        private final ExternalPoseAdapter adapter;
        private final Object key;
        private final CollisionModelOverlay.Rig rig;
        private boolean open;

        private Pass(ExternalPoseAdapter adapter, Object key, CollisionModelOverlay.Rig rig) {
            this.adapter = adapter;
            this.key = key;
            this.rig = rig;
        }

        public void beforeVertices() {
            if (open) rig.beforeDraw();
        }

        @Override
        public void close() {
            if (open) {
                try {
                    rig.beforeDraw();
                } finally {
                    rig.restore();
                    open = false;
                }
            }
        }

        private void invalidate() {
            close();
            adapter.invalidated(key);
        }
    }

    final class Cache {
        private Cache() {
        }

        private static final Map<UUID, Pass> entries = new LinkedHashMap<>(16, .75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<UUID, Pass> eldest) {
                if (size() <= 64 || eldest.getValue().open) return false;
                eldest.getValue().invalidate();
                return true;
            }
        };
    }

    static void forget(UUID id) {
        var old = Cache.entries.remove(id);
        if (old != null) old.invalidate();
    }

    static void clearBindings() {
        Cache.entries.values().forEach(Pass::invalidate);
        Cache.entries.clear();
    }
}
