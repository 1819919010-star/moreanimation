package com.github.JumDa5he.moreanimation.collision;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** 水平接触法线从玩家指向女仆，速度统一为格/刻。 */
public record ContactImpact(double normalX, double normalZ, float localX, float localZ,
                            double closingSpeed, float strength, float torqueRight, float torqueUp, float torqueForward) {
    static final double CONTACT_SLOP = .005, RELEASE_SLOP = .06;
    private static final double EPSILON = 1e-8;

    static boolean touching(AABB player, AABB maid, double slop) {
        return player.maxY > maid.minY && player.minY < maid.maxY
                && player.maxX + slop >= maid.minX && player.minX - slop <= maid.maxX
                && player.maxZ + slop >= maid.minZ && player.minZ - slop <= maid.maxZ;
    }

    /** 对两实体各自的六个盒面作线性扫掠，同时裁剪三个轴上的有效时间，允许盒子变高或变矮。 */
    static final class Sweep {
        private double enter, exit;

        double first(AABB p0, AABB p1, AABB m0, AABB m1) {
            enter = 0;
            exit = 1;
            if (clip(p0.maxX - m0.minX + CONTACT_SLOP, p1.maxX - m1.minX + CONTACT_SLOP)
                    && clip(m0.maxX - p0.minX + CONTACT_SLOP, m1.maxX - p1.minX + CONTACT_SLOP)
                    && clip(p0.maxZ - m0.minZ + CONTACT_SLOP, p1.maxZ - m1.minZ + CONTACT_SLOP)
                    && clip(m0.maxZ - p0.minZ + CONTACT_SLOP, m1.maxZ - p1.minZ + CONTACT_SLOP)
                    && clip(p0.maxY - m0.minY - EPSILON, p1.maxY - m1.minY - EPSILON)
                    && clip(m0.maxY - p0.minY - EPSILON, m1.maxY - p1.minY - EPSILON)) return enter;
            return Double.NaN;
        }

        private boolean clip(double first, double last) {
            if (first < 0) {
                if (last < 0) return false;
                enter = Math.max(enter, -first / (last - first));
            } else if (last < 0) {
                exit = Math.min(exit, first / (first - last));
            }
            return enter <= exit;
        }
    }

    static AABB at(AABB a, AABB b, double t) {
        if (t == 0) return a;
        if (t == 1) return b;
        return new AABB(a.minX + (b.minX - a.minX) * t, a.minY + (b.minY - a.minY) * t,
                a.minZ + (b.minZ - a.minZ) * t, a.maxX + (b.maxX - a.maxX) * t,
                a.maxY + (b.maxY - a.maxY) * t, a.maxZ + (b.maxZ - a.maxZ) * t);
    }

    /** 先累加所有独立冲量，再对总向量做一次限幅，避免同时从两侧撞来时偏向先到的玩家。 */
    static final class Sum {
        private double right, forward, torqueX, torqueY, torqueZ, weight;
        private int count;
        private double sprintRight, sprintForward;
        private boolean walk;
        void clear() { right = forward = torqueX = torqueY = torqueZ = weight = sprintRight = sprintForward = 0; count = 0; walk = false; }
        void add(ContactImpact hit, CollisionImpactPacket.Grade grade) {
            if (grade == CollisionImpactPacket.Grade.SPRINT) {
                sprintRight += hit.localX * hit.strength;
                sprintForward += hit.localZ * hit.strength;
            }
            walk |= grade != CollisionImpactPacket.Grade.LIGHT;
            add(hit);
        }
        CollisionImpactPacket.Grade grade(double length) {
            double along = (sprintRight * right + sprintForward * forward) / Math.max(EPSILON, length);
            return along >= .68 && length >= .68 ? CollisionImpactPacket.Grade.SPRINT
                    : walk ? CollisionImpactPacket.Grade.WALK : CollisionImpactPacket.Grade.LIGHT;
        }
        void add(ContactImpact hit) {
            if (hit.strength <= 0) return;
            right += (double) hit.localX * hit.strength;
            forward += (double) hit.localZ * hit.strength;
            torqueX += hit.torqueRight;
            torqueY += hit.torqueUp;
            torqueZ += hit.torqueForward;
            weight += hit.strength;
            count++;
        }
        int count() { return count; }
        // 合力截断时等比例约束力矩，多个玩家不能无限叠加扭转。
        private double torqueScale() { return 1 / Math.max(1, Math.max(weight, Math.sqrt(torqueX*torqueX + torqueY*torqueY + torqueZ*torqueZ))); }
        float torqueRight() { return (float)(torqueX * torqueScale()); }
        float torqueUp() { return (float)(torqueY * torqueScale()); }
        float torqueForward() { return (float)(torqueZ * torqueScale()); }
        double length() { return Math.hypot(right, forward); }
        float right(double length) { return (float) (right / length); }
        float forward(double length) { return (float) (forward / length); }
    }

    static ContactImpact calculate(AABB player, AABB maid, Vec3 playerVelocity, Vec3 maidVelocity,
                                   float bodyYaw, double minimum, double full) {
        double rx = playerVelocity.x - maidVelocity.x;
        double rz = playerVelocity.z - maidVelocity.z;
        double nx = ((maid.minX - player.minX) + (maid.maxX - player.maxX)) * .5;
        double nz = ((maid.minZ - player.minZ) + (maid.maxZ - player.maxZ)) * .5;
        double distance = Math.hypot(nx, nz);
        if (distance <= EPSILON) {
            nx = rx;
            nz = rz;
        } else {
            nx /= distance;
            nz /= distance;
            // 明确的接触面占主导，角碰撞连续过渡到中心连线，保留斜向分量。
            double depthX = Math.min(player.maxX - maid.minX, maid.maxX - player.minX);
            double depthZ = Math.min(player.maxZ - maid.minZ, maid.maxZ - player.minZ);
            double faceWeight = Math.min(.8, Math.abs(depthX - depthZ)
                    / Math.max(EPSILON, Math.abs(depthX) + Math.abs(depthZ)));
            if (depthX < depthZ && Math.abs(nx) > EPSILON) {
                nx = nx * (1 - faceWeight) + Math.signum(nx) * faceWeight;
                nz *= 1 - faceWeight;
            } else if (depthZ < depthX && Math.abs(nz) > EPSILON) {
                nz = nz * (1 - faceWeight) + Math.signum(nz) * faceWeight;
                nx *= 1 - faceWeight;
            }
        }
        double length = Math.hypot(nx, nz);
        if (!Double.isFinite(length) || length <= EPSILON || !Float.isFinite(bodyYaw)) return null;
        nx /= length;
        nz /= length;
        double speed = Math.max(0, rx * nx + rz * nz);
        if (!Double.isFinite(speed)) return null;
        double t = Math.max(0, Math.min(1, (speed - minimum) / Math.max(EPSILON, full - minimum)));
        float strength = (float) (t * t * (3 - 2 * t));
        // 进入面重叠区域的中心近似接触点。以身高六成为躯干支点，以半身高归一化力臂。
        double height = maid.getYsize(), scale = Math.max(.05, height * .5);
        double leverX = (contactMid(player.minX, player.maxX, maid.minX, maid.maxX) - (maid.minX + maid.maxX) * .5) / scale;
        double leverY = (contactMid(player.minY, player.maxY, maid.minY, maid.maxY) - maid.minY - height * .60) / scale;
        double leverZ = (contactMid(player.minZ, player.maxZ, maid.minZ, maid.maxZ) - (maid.minZ + maid.maxZ) * .5) / scale;
        return resolve(nx, nz, speed, strength, bodyYaw, leverX, leverY, leverZ);
    }

    /** 真实碰撞与主动接触均在世界空间求力矩，再转换到发力瞬间的身体坐标。 */
    static ContactImpact resolve(double nx, double nz, double speed, float strength, float bodyYaw,
                                 double leverX, double leverY, double leverZ) {
        return resolve(nx, 0, nz, speed, strength, bodyYaw, leverX, leverY, leverZ);
    }

    static ContactImpact resolve(double nx, double ny, double nz, double speed, float strength, float bodyYaw,
                                 double leverX, double leverY, double leverZ) {
        double yaw = Math.toRadians(bodyYaw);
        double sin = Math.sin(yaw), cos = Math.cos(yaw);
        double tx = (leverY * nz - leverZ * ny) * strength;
        double ty = (leverZ * nx - leverX * nz) * strength;
        double tz = (leverX * ny - leverY * nx) * strength;
        return new ContactImpact(nx, nz, (float) (-nx * cos - nz * sin),
                (float) (-nx * sin + nz * cos), speed, strength,
                (float)(-tx*cos - tz*sin), (float)ty, (float)(-tx*sin + tz*cos));
    }

    ContactImpact rescale(float amount) {
        double ratio = strength <= 0 ? 0 : amount / strength;
        return new ContactImpact(normalX,normalZ,localX,localZ,closingSpeed,amount,
                (float)(torqueRight*ratio),(float)(torqueUp*ratio),(float)(torqueForward*ratio));
    }

    private static double contactMid(double a, double b, double c, double d) {
        return Math.max(c, Math.min(d, (Math.max(a,c) + Math.min(b,d)) * .5));
    }
}
