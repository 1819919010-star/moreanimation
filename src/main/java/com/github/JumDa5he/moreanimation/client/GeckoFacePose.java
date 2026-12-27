package com.github.JumDa5he.moreanimation.client;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.AnimationProcessor;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.core.processor.IBone;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import static com.github.JumDa5he.moreanimation.client.FaceInteractionState.*;

/**
 * 近景输入和弹簧状态留在互动层。这里按当前人形头部的真实父链写入并恢复姿态。
 */
@SuppressWarnings("rawtypes")
public final class GeckoFacePose {
    private static final Map<AnimatedGeoModel, Map<String, EarTopology.Part>> EARS = new WeakHashMap<>();
    private static final String[] HEADS = {"Head", "MHead", "AllHead", "Head2"};

    public static void clear() {
        EARS.clear();
    }

    private static Map<String, EarTopology.Part> topology(AnimatedGeoModel model) {
        Map<String, String> parents = new LinkedHashMap<>();
        for (var part : model.bones().values()) {
            var parent = part.geoBone().parent();
            parents.put(part.getName(), parent == null ? "" : parent.name());
        }
        return EarTopology.resolve(parents);
    }

    static void apply(AnimationProcessor processor, EntityMaid maid, AnimatedGeoModel model, List<GeckoBoneValues> saved) {
        if (model == null || slapPlaying(maid.getId())) return;
        boolean interaction = faceOperationActive(maid.getId());
        PoseSnapshot pose = poseFor(maid.getId());
        if (!interaction && pose == null) return;
        for (String name : HEADS) {
            IBone head = processor.getBone(name);
            if (head == null) continue;
            saved.add(new GeckoBoneValues(head, ProtectedExpressionBones.ROTATION | ProtectedExpressionBones.POSITION));
            applyHeadBone(head, pose, interaction);
            break;
        }
        if (pose == null || pose.clickOnly()) return;
        var ears = EARS.computeIfAbsent(model, GeckoFacePose::topology);
        for (var entry : ears.entrySet()) {
            var part = entry.getValue();
            if (!ownsEar(maid.getId(), part.side())) continue;
            var bone = processor.getBone(entry.getKey());
            if (bone == null) continue;
            saved.add(new GeckoBoneValues(bone, ProtectedExpressionBones.ALL));
            boolean left = part.side() < 0;
            float segment = part.segment();
            applyEarBone(bone, left ? pose.left() : pose.right(), interaction,
                    earRotationWeight(segment, part.segmented()), earPositionWeight(segment, part.segmented()),
                    earStretchWeight(segment, part.segmented()), left, segment == 0);
        }
    }

    private static void applyHeadBone(IBone bone, PoseSnapshot pose, boolean reset) {
        if (reset) resetRotationAndPosition(bone);
        if (pose == null) return;
        Vector3f rotation = FaceInteractionMath.compose(bone.getRotationX(), bone.getRotationY(),
                bone.getRotationZ(), pose.headPitch(), pose.headYaw(), 0);
        bone.setRotationX(rotation.x);
        bone.setRotationY(rotation.y);
        bone.setRotationZ(rotation.z);

        bone.setPositionX(bone.getPositionX() - pose.headOffsetX());
        bone.setPositionY(bone.getPositionY() + pose.headOffsetY());
    }

    private static void applyEarBone(IBone bone, EarPoseSnapshot pose, boolean reset,
                                     float rotationWeight, float positionWeight, float stretchWeight,
                                     boolean left, boolean root) {
        if (reset) resetRotationAndPosition(bone);
        if (pose == null) return;
        var initial = bone.getInitialSnapshot();
        Vector3f rotation = FaceInteractionMath.compose(initial.rotationValueX, initial.rotationValueY,
                initial.rotationValueZ, pose.pitch() * rotationWeight,
                pose.yaw() * rotationWeight, pose.roll() * rotationWeight);
        bone.setRotationX(rotation.x);
        bone.setRotationY(rotation.y);
        bone.setRotationZ(rotation.z);

        bone.setPositionX(bone.getPositionX() - pose.offsetX() * positionWeight);
        bone.setPositionY(bone.getPositionY() + pose.offsetY() * positionWeight);
        bone.setPositionZ(bone.getPositionZ() + earDepthOffset(pose) * positionWeight);
        int axis = FaceInteractionMath.longitudinalAxis(initial.rotationValueX,
                initial.rotationValueY, initial.rotationValueZ);
        float scale = 1 + pose.stretch() * stretchWeight;
        if (root) {
            Vector3f compensation = FaceInteractionMath.earRootCompensation(left,
                    initial.rotationValueX, initial.rotationValueY, initial.rotationValueZ,
                    pose.pitch() * rotationWeight, pose.yaw() * rotationWeight,
                    pose.roll() * rotationWeight, scale);
            bone.setPositionX(bone.getPositionX() - compensation.x);
            bone.setPositionY(bone.getPositionY() + compensation.y);
            bone.setPositionZ(bone.getPositionZ() + compensation.z);
        }
        if (axis == 0) bone.setScaleX(bone.getScaleX() * scale);
        else if (axis == 1) bone.setScaleY(bone.getScaleY() * scale);
        else bone.setScaleZ(bone.getScaleZ() * scale);
    }


    private static void resetRotationAndPosition(IBone bone) {
        var initial = bone.getInitialSnapshot();
        bone.setRotationX(initial.rotationValueX);
        bone.setRotationY(initial.rotationValueY);
        bone.setRotationZ(initial.rotationValueZ);
        bone.setPositionX(initial.positionOffsetX);
        bone.setPositionY(initial.positionOffsetY);
        bone.setPositionZ(initial.positionOffsetZ);
    }

    private GeckoFacePose() {
    }
}
