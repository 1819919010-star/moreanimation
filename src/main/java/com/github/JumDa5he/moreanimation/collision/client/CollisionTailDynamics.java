package com.github.JumDa5he.moreanimation.collision.client;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;

import java.util.Arrays;

/**
 * 只保存当前女仆的一次短时响应。弹簧角度相对于正在播放的动画，零值就是还原。
 */
public final class CollisionTailDynamics {
    static final int HISTORY = 32, MAX_CHAINS = 24, MAX_LINKS = 32;
    final AppendageSprings external = new AppendageSprings();
    private static final double DT = .025, ANGLE_LIMIT = .62, SPEED_LIMIT = 5.5;
    private static final double REST = .00025, REST_SPEED = .0018;

    /**
     * 扇面的横向、前向投影来自各尾链在绑定姿势下的真实方向。
     */
    record Chain(String id, int links, float length, float right, float forward) {
    }

    private Chain[] profile;
    private ChainMotion[] motions;
    private final float[] driveX = new float[HISTORY], driveZ = new float[HISTORY], gravity = new float[HISTORY];
    private long tick = Long.MIN_VALUE, first, advanced, event;
    private float lastX, lastZ, lastVX, lastVZ, hitX, hitZ;
    private boolean atRest = true;

    public void impact(long sequence, float right, float forward) {
        if (sequence <= event || !Float.isFinite(right) || !Float.isFinite(forward)) return;
        event = sequence;
        hitX = right;
        hitZ = forward;
        rank();
    }

    void sustainedDirection(double right, double forward) {
        double length = Math.hypot(right, forward);
        if (length < .11) return;
        float x = (float) (right / length), z = (float) (forward / length);
        if (Math.abs(hitX - x) + Math.abs(hitZ - z) < .3) return;
        hitX = x;
        hitZ = z;
        rank();
    }

    void bind(Chain[] next) {
        if (profile == next) return;
        profile = next;
        motions = new ChainMotion[next.length];
        for (int i = 0; i < next.length; i++) motions[i] = new ChainMotion(next[i]);
        advanced = tick == Long.MIN_VALUE ? Long.MIN_VALUE : Math.max(first - 1, tick - HISTORY + 1);
        rank();
    }

    private void rank() {
        if (motions == null) return;
        for (int i = 0; i < motions.length; i++) {
            double depth = projected(i);
            int rank = 0;
            for (int k = 0; k < motions.length; k++) {
                double other = projected(k);
                if (other < depth || other == depth && k < i) rank++;
            }
            ChainMotion m = motions[i];
            // 撞击侧的尾链先感到躯干推动，扇面另一侧稍迟；相邻相位可以落在两刻之间。
            m.delay = .65 + 6.2 * rank / Math.max(1, motions.length - 1);
            m.gain = 1.12 - .25 * rank / Math.max(1, motions.length - 1);
        }
    }

    private double projected(int i) {
        Chain c = profile[i];
        return c.right * hitX + c.forward * hitZ;
    }

    /**
     * 输入为同一固定刻的实际躯干角（弧度），这里不再重复使用一次撞击冲量。
     */
    public void tick(EntityMaid maid, long now, double roll, double pitch) {
        tick(maid, now, roll, pitch, null);
    }

    void tick(EntityMaid maid, long now, double roll, double pitch, SuspensionMotion suspension) {
        if (tick == now) return;
        external.step(maid);
        if (tick != Long.MIN_VALUE && (now < tick || now - tick > HISTORY)) {
            Arrays.fill(driveX, 0);
            Arrays.fill(driveZ, 0);
            Arrays.fill(gravity, 0);
            if (motions != null) for (ChainMotion m : motions) m.zero();
            lastX = lastZ = lastVX = lastVZ = 0;
            tick = Long.MIN_VALUE;
        }
        if (tick == Long.MIN_VALUE) {
            first = now;
            advanced = now - 1;
        }
        if (!Double.isFinite(roll) || !Double.isFinite(pitch)) {
            roll = 0;
            pitch = 0;
        }
        float vx = (float) ((roll - lastX) * 20), vz = (float) ((pitch - lastZ) * 20);
        int slot = (int) now & (HISTORY - 1);
        // 速度项产生拖曳，速度变化项产生短时惯性；两者都由已计算出的躯干运动驱动。
        driveX[slot] = input(vx, lastVX);
        driveZ[slot] = input(vz, lastVZ);
        // 升力通过骨盆传入，游离尾链在空中受重力下坠；松手自由落体时只剩惯性和落地回弹。
        gravity[slot] = suspension == null ? 0 : suspension.tailWeight();
        lastX = (float) roll;
        lastZ = (float) pitch;
        lastVX = vx;
        lastVZ = vz;
        tick = now;
        atRest = true;
        if (motions == null || motions.length == 0) return;
        for (ChainMotion motion : motions) {
            boolean held = maid != null && CollisionTailRig.held(maid, motion.chain.id);
            if (held) {
                motion.suspend();
                continue;
            }
            motion.held = false;
            motion.weight = Math.min(1, motion.weight + .20f);
            for (int i = motion.reserved + 1; i < motion.release.length; i++)
                motion.release[i] = Math.min(1, motion.release[i] + .20f);
            for (long t = Math.max(advanced + 1, first); t <= now; t++) {
                double x = delayed(driveX, t, motion.delay), z = delayed(driveZ, t, motion.delay);
                double down = delayed(gravity, t, motion.delay * .45);
                if (motion.advance(x * motion.gain, z * motion.gain, down)) atRest = false;
            }
        }
        // 近侧已经回稳时，远侧的输入仍可能在传播队列里。
        for (int k = 0; k < 8 && atRest && now - k >= first; k++) {
            int s = (int) (now - k) & (HISTORY - 1);
            if (Math.abs(driveX[s]) + Math.abs(driveZ[s]) + Math.abs(gravity[s]) > REST) atRest = false;
        }
        advanced = now;
    }

    private static float input(float velocity, float previous) {
        return (float) Math.max(-ANGLE_LIMIT, Math.min(ANGLE_LIMIT, -.130 * velocity - .034 * (velocity - previous)));
    }

    private double delayed(float[] buffer, long t, double delay) {
        int whole = (int) delay;
        long a = t - whole;
        double f = delay - whole;
        float x = a >= first && tick - a < HISTORY ? buffer[(int) a & (HISTORY - 1)] : 0;
        float y = a - 1 >= first && tick - a + 1 < HISTORY ? buffer[(int) (a - 1) & (HISTORY - 1)] : 0;
        return x + (y - x) * f;
    }

    public boolean resting() {
        return atRest && !external.active();
    }

    public long eventId() {
        return event;
    }

    public int chainCount() {
        return motions == null ? 0 : motions.length;
    }

    private static final class ChainMotion {
        final Chain chain;
        final float[] x, z, prevX, prevZ, vx, vz, k, c, weights, release;
        final float[] y, prevY, vy;
        int reserved = -1;
        double delay, gain;
        float weight = 1;
        boolean held;

        ChainMotion(Chain chain) {
            this.chain = chain;
            int n = chain.links;
            x = new float[n];
            z = new float[n];
            prevX = new float[n];
            prevZ = new float[n];
            vx = new float[n];
            vz = new float[n];
            y = new float[n];
            prevY = new float[n];
            vy = new float[n];
            k = new float[n];
            c = new float[n];
            weights = new float[n];
            release = new float[n];
            Arrays.fill(release, 1);
            double lengthFactor = Math.max(.82, Math.min(1.18, Math.sqrt(42 / Math.max(8, chain.length))));
            for (int i = 0; i < n; i++) {
                double u = (i + .5) / n, omega = 2 * Math.PI * (3.7 - 1.8 * u) * lengthFactor;
                k[i] = (float) (omega * omega);
                c[i] = (float) (2 * (.79 - .10 * u) * omega);
                // 越靠尖端越柔软；限制整根尾链可叠加的弯角，短链不会冒出折点。
                weights[i] = (float) (Math.min(.52, (.16 + .96 * u) / Math.sqrt(n)));
            }
        }

        void zero() {
            Arrays.fill(x, 0);
            Arrays.fill(z, 0);
            Arrays.fill(prevX, 0);
            Arrays.fill(prevZ, 0);
            Arrays.fill(vx, 0);
            Arrays.fill(vz, 0);
            Arrays.fill(y, 0);
            Arrays.fill(prevY, 0);
            Arrays.fill(vy, 0);
        }

        void suspend() {
            if (!held) zero();
            held = true;
            weight = 0;
        }

        boolean advance(double targetX, double targetZ, double down) {
            int n = x.length;
            System.arraycopy(x, 0, prevX, 0, n);
            System.arraycopy(z, 0, prevZ, 0, n);
            System.arraycopy(y, 0, prevY, 0, n);
            boolean moving = false;
            for (int step = 0; step < 2; step++) {
                // 从尖端向根部推进，子节读取的是本子步开始时的父节状态。
                for (int i = n - 1; i >= 0; i--) {
                    double tx = i == 0 ? targetX : x[i - 1], tz = i == 0 ? targetZ : z[i - 1];
                    double ty = i == 0 ? down : y[i - 1];
                    double sx = vx[i] + (k[i] * (tx - x[i]) - c[i] * vx[i]) * DT;
                    double sz = vz[i] + (k[i] * (tz - z[i]) - c[i] * vz[i]) * DT;
                    double sy = vy[i] + (k[i] * (ty - y[i]) - c[i] * vy[i]) * DT;
                    double scale = Math.min(1, SPEED_LIMIT / Math.max(1e-6, Math.sqrt(sx * sx + sy * sy + sz * sz)));
                    sx *= scale;
                    sz *= scale;
                    sy *= scale;
                    double px = x[i] + sx * DT, pz = z[i] + sz * DT, py = y[i] + sy * DT;
                    scale = Math.min(1, ANGLE_LIMIT / Math.max(1e-6, Math.sqrt(px * px + py * py + pz * pz)));
                    x[i] = (float) (px * scale);
                    z[i] = (float) (pz * scale);
                    y[i] = (float) (py * scale);
                    vx[i] = (float) sx;
                    vz[i] = (float) sz;
                    vy[i] = (float) sy;
                    moving |= Math.abs(x[i]) + Math.abs(z[i]) + Math.abs(y[i]) > REST || Math.abs(sx) + Math.abs(sz) + Math.abs(sy) > REST_SPEED;
                }
            }
            if (!moving && Math.abs(targetX) + Math.abs(targetZ) + Math.abs(down) < REST) zero();
            return moving;
        }
    }

    void protect(int group, int through) {
        var m = motions[group];
        if (through == m.reserved) return;
        for (int i = 0; i <= through; i++) m.release[i] = 0;
        m.reserved = through;
    }

    void suspend(int group) {
        motions[group].suspend();
    }

    float value(int group, int link, boolean right, float partial) {
        ChainMotion m = motions[group];
        float[] a = right ? m.prevX : m.prevZ, b = right ? m.x : m.z;
        return (a[link] + (b[link] - a[link]) * partial) * m.weights[link] * m.weight * m.release[link];
    }

    float droop(int group, int link, float partial) {
        ChainMotion m = motions[group];
        return (m.prevY[link] + (m.y[link] - m.prevY[link]) * partial) * m.weights[link] * m.weight * m.release[link];
    }

    public String diagnostics() {
        if (motions == null || motions.length == 0) return "尾链 0";
        var s = new StringBuilder("尾链 ").append(motions.length).append(" 根/中/尖 °");
        for (int g = 0; g < motions.length; g++) {
            ChainMotion m = motions[g];
            int n = m.chain.links;
            s.append(' ').append(m.chain.id).append('[').append(n).append(']');
            for (int j : new int[]{0, n / 2, n - 1})
                s.append('/').append(Math.round(Math.toDegrees(Math.hypot(value(g, j, true, 1), value(g, j, false, 1))) * 10) / 10.);
            if (m.held) s.append("抓取");
        }
        return s.toString();
    }
}
