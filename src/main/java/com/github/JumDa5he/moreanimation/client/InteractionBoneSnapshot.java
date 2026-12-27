package com.github.JumDa5he.moreanimation.client;

import com.github.JumDa5he.moreanimation.collision.client.CollisionModelOverlay;
import com.github.JumDa5he.moreanimation.compat.animation.InteractionAnimationGuard;
import com.github.JumDa5he.moreanimation.groom.GroomingGeometry;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.AnimatableEntity;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 同一渲染器可在绘制层内再次用于预览。每一层只保存本次绘制的角色和临时骨骼修改。
 */
public final class InteractionBoneSnapshot {
    private static final ThreadLocal<ArrayDeque<Scope>> SCOPES = ThreadLocal.withInitial(ArrayDeque::new);

    private record Frame(UUID maidId, UUID token, Object level, long tick, long resources,
                         AnimatedGeoModel model, Object revision, List<GeckoBoneValues> values) {
        void apply(EntityMaid maid, AnimatedGeoModel current, List<GeckoBoneValues> undo) {
            if (current != model || current.geoModel() != revision || maid.isRemoved() || !maidId.equals(maid.getUUID())
                    || level != maid.level() || tick != maid.level().getGameTime()
                    || resources != ProtectedExpressionBones.resourceGeneration()
                    || !token.equals(InteractionAnimationGuard.session(maid)))
                return;
            for (var value : values) {
                if (model.bones().get(value.bone().getName()) != value.bone()) return;
            }
            for (var value : values) {
                int changed = value.changed(ProtectedExpressionBones.channels(maid, value.bone().getName()));
                if (changed == 0) continue;
                // 本体求值后其他渲染层也可能修改了局部姿态，退出时交还重申前的实际值。
                undo.add(new GeckoBoneValues(value.bone(), changed));
                value.apply(changed);
            }
        }
    }

    public static final class Scope {
        private final Object renderer;
        private final LivingEntity entity;
        private final AnimatableEntity<?> animatable;
        private final List<GeckoBoneValues> saved = new ArrayList<>();
        private AnimatedGeoModel model;
        private Frame frame;
        private boolean pending;
        private float partial;
        private MultiBufferSource buffers;

        private Scope(Object renderer, LivingEntity entity, AnimatableEntity<?> animatable) {
            this.renderer = renderer;
            this.entity = entity;
            this.animatable = animatable;
        }

        public EntityMaid maid() {
            return (EntityMaid) entity;
        }

        public AnimatedGeoModel model() {
            return model;
        }

        public void pinTail() {
            if (!TailStepClient.active()) return;
            com.github.JumDa5he.moreanimation.collision.client.BoneHitPicker.pin(maid(), model, (name, delta) -> {
                var bone = model.bones().get(name);
                if (bone == null) return false;
                saved.add(new GeckoBoneValues(bone, ProtectedExpressionBones.POSITION));
                bone.setPositionX(bone.getPositionX() + delta.x);
                bone.setPositionY(bone.getPositionY() + delta.y);
                bone.setPositionZ(bone.getPositionZ() + delta.z);
                return true;
            });
        }

        public float partial() {
            return partial;
        }

        public MultiBufferSource buffers() {
            return buffers;
        }

        public Object texture() {
            return animatable.getTextureLocation();
        }

        private void restore() {
            if (model == null) return;
            pending = false;
            CollisionModelOverlay.restore(model);
            GroomingGeometry.restore(model);
            GeckoForm.restore(model);
            for (int i = saved.size() - 1; i >= 0; i--) saved.get(i).apply();
            saved.clear();
            model = null;
            buffers = null;
        }
    }

    private InteractionBoneSnapshot() {
    }

    public static void begin(Object renderer, LivingEntity entity, AnimatableEntity<?> animatable) {
        var scopes = SCOPES.get();
        if (scopes.size() >= 32) clear();
        scopes.push(new Scope(renderer, entity, animatable));
    }

    public static void capture(EntityMaid maid, AnimatedGeoModel model) {
        var scope = SCOPES.get().peek();
        if (scope == null || scope.entity != maid || model == null || maid.isRemoved()) return;
        scope.frame = null;
        var session = InteractionAnimationGuard.session(maid);
        if (session == null) return;
        List<GeckoBoneValues> values = new ArrayList<>();
        for (var bone : model.bones().values()) {
            int mask = ProtectedExpressionBones.channels(maid, bone.getName());
            if (mask != 0) values.add(new GeckoBoneValues(bone, mask));
        }
        scope.frame = new Frame(maid.getUUID(), session, maid.level(), maid.level().getGameTime(),
                ProtectedExpressionBones.resourceGeneration(), model, model.geoModel(), values);
    }

    public static void prepare(Object renderer, EntityMaid maid, PoseStack stack, float partial, MultiBufferSource buffers) {
        var scope = SCOPES.get().peek();
        if (scope == null || scope.renderer != renderer || scope.entity != maid || scope.animatable == null) return;
        scope.restore();
        var model = scope.animatable.getCurrentModel();
        if (model == null) return;
        scope.model = model;
        scope.partial = partial;
        scope.buffers = buffers;
        CollisionModelOverlay.restore(model);
        GroomingGeometry.restore(model);
        // 本体允许跳过控制器求值，换装或交互刚结束时不能沿用上一次的保护范围。
        if (scope.animatable instanceof com.github.tartaricacid.touhoulittlemaid.client.entity.GeckoMaidEntity<?> gecko)
            ProtectedExpressionBones.gecko(maid, gecko);
        if (scope.frame != null) scope.frame.apply(maid, model, scope.saved);

        // TLM 会按帧率跳过控制器更新，交互叠加必须按绘制成对应用和撤回。
        var processor = scope.animatable.getAnimationProcessor();
        GeckoTailPose.height(processor, maid, scope.saved);
        GeckoTailPose.apply(processor, maid.getId(), model, scope.saved);
        if (TailStepClient.active()) GeckoTailPose.step(processor, maid, model, partial, scope.saved);
        GeckoFacePose.apply(processor, maid, model, scope.saved);
        GeckoForm.apply(maid, model);
        GroomingGeometry.gecko(maid, model, stack);
        scope.pending = true;
    }

    public static Scope takeRoot(Object renderer) {
        var scope = SCOPES.get().peek();
        if (scope == null || scope.renderer != renderer || !scope.pending) return null;
        scope.pending = false;
        return scope;
    }

    public static AnimatableEntity<?> end(Object renderer, LivingEntity entity) {
        var scopes = SCOPES.get();
        var scope = scopes.peek();
        if (scope == null || scope.renderer != renderer || scope.entity != entity) {
            clear();
            return null;
        }
        scopes.pop().restore();
        for (var parent : scopes) {
            if (parent.renderer == renderer) return parent.animatable;
        }
        return null;
    }

    public static void clear() {
        var scopes = SCOPES.get();
        while (!scopes.isEmpty()) scopes.pop().restore();
    }
}
