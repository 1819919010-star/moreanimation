package com.github.JumDa5he.moreanimation.collision;

/** 单个转动自由度。位置为弧度，角速度为弧度/秒。精确求解线性弹簧，避免高频弹簧的欧拉积分失稳。 */
public final class CollisionSpring {
    public static final double TICK_SECONDS = .05;
    private static final double REST_POSITION = .00012, REST_VELOCITY = .002;
    private double position, velocity;
    public double position() { return position; }

    public boolean resting() {
        return Math.abs(position) < REST_POSITION && Math.abs(velocity) < REST_VELOCITY;
    }

    /** 只增加初速度。单次满强度冲量使连续解的第一个峰值达到角度上限。 */
    public void impulse(double signedStrength, double limit, double omega, double ratio) {
        double peakFactor = ratio >= .99999 ? Math.E :
                Math.exp(ratio * Math.acos(ratio) / Math.sqrt(1 - ratio * ratio));
        velocity += signedStrength * limit * omega * peakFactor;
        bound(limit, omega);
    }

    public void advance(double seconds, double limit, double omega, double ratio) {
        if (seconds <= 0) return;
        double a = ratio * omega;
        double decay = Math.exp(-a * seconds);
        double damped = omega * Math.sqrt(Math.max(0, 1 - ratio * ratio));
        double cosine = Math.cos(damped * seconds);
        double sineOverFrequency = damped < .00001 ? seconds : Math.sin(damped * seconds) / damped;
        integrate(limit, omega, 0, a, decay, cosine, sineOverFrequency);
    }

    private void integrate(double limit, double omega, double equilibrium, double a,
                           double decay, double cosine, double sineOverFrequency) {
        double old = position - equilibrium;
        position = equilibrium + decay * (old * cosine + (velocity + a * old) * sineOverFrequency);
        velocity = decay * (velocity * cosine - (omega * omega * old + a * velocity) * sineOverFrequency);
        bound(limit, omega);
    }

    private void bound(double limit, double omega) {
        if (!Double.isFinite(position) || !Double.isFinite(velocity)) {
            position = velocity = 0;
            return;
        }
        double maxVelocity = 3 * omega * limit;
        velocity = Math.max(-maxVelocity, Math.min(maxVelocity, velocity));
        if (Math.abs(position) >= limit) {
            position = Math.copySign(limit, position);
            if (position * velocity > 0) velocity = 0;
        }
    }

    private void axisBounds(double lower, double upper, double maxSpeed) {
        velocity = Math.max(-maxSpeed, Math.min(maxSpeed, velocity));
        if (position < lower) { position = lower; velocity = Math.max(0, velocity); }
        if (position > upper) { position = upper; velocity = Math.min(0, velocity); }
    }

    /** 在服务端冲量时刻结算限幅，独立维护显示时钟。两份状态之间不保存逐刻历史。 */
    public static final class Timeline {
        private final CollisionSpring anchor = new CollisionSpring(), display = new CollisionSpring();
        private double limit, omega, ratio;
        private double damping, decay, cosine, sineOverFrequency;
        private final double lower, upper, maxSpeed;
        private long parameterEpoch = Long.MIN_VALUE;
        private long anchorTick, displayTick;
        private double anchorPrevious, previous;
        private CollisionSpring load;
        private long loadTick;
        private double loadPrevious;
        private boolean changed;

        public Timeline(long start, double limit, double omega, double ratio) {
            this(start, limit, omega, ratio, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);
        }

        /** 关节可额外指定独立的解剖边界和角速度，单位为弧度和弧度每秒。 */
        public Timeline(long start, double limit, double omega, double ratio, double lower, double upper, double maxSpeed) {
            anchorTick = displayTick = start;
            configure(limit, omega, ratio);
            this.lower = lower;
            this.upper = upper;
            this.maxSpeed = maxSpeed;
        }

        /** 客户端的物理步长固定为一刻，只在切换姿态参数时更新解析解系数。 */
        private void configure(double limit, double omega, double ratio) {
            this.limit = limit;
            this.omega = omega;
            this.ratio = ratio;
            damping = ratio * omega;
            decay = Math.exp(-damping * TICK_SECONDS);
            double damped = omega * Math.sqrt(Math.max(0, 1 - ratio * ratio));
            cosine = Math.cos(damped * TICK_SECONDS);
            sineOverFrequency = damped < .00001 ? TICK_SECONDS : Math.sin(damped * TICK_SECONDS) / damped;
        }

        /** 每步仍独立限角、限速。状态完全不再变化后，相同参数下的剩余步才可合并。 */
        private double advanceTo(CollisionSpring spring, long from, long to, double target) {
            double before;
            do {
                before = spring.position;
                double velocity = spring.velocity;
                if (before == target && velocity == 0 && before >= lower && before <= upper && Math.abs(before) <= limit)
                    break;
                spring.integrate(limit, omega, target, damping, decay, cosine, sineOverFrequency);
                spring.axisBounds(lower, upper, maxSpeed);
                if (spring.position == before && spring.velocity == velocity) break;
            } while (++from < to);
            return before;
        }

        /** 姿态改变时先用旧参数结算到分界刻，继承位移与速度，再按新姿态限幅。 */
        public void configureAt(long boundary, double limit, double omega, double ratio) {
            if (this.limit == limit && this.omega == omega && this.ratio == ratio) return;
            boundary = Math.max(boundary, anchorTick);
            sampleThrough(boundary);
            anchor.position = display.position;
            anchor.velocity = display.velocity;
            anchorPrevious = previous;
            anchorTick = parameterEpoch = boundary;
            configure(limit, omega, ratio);
            anchor.bound(limit, omega);
            anchor.axisBounds(lower, upper, maxSpeed);
            changed = true;
        }

        /** 床向或承重面改变时，同时换算两个水平分量，保持原来的世界位移和速度。 */
        public void rotateBasis(Timeline forward, long boundary, double cosine, double sine) {
            boundary = Math.max(boundary, Math.max(anchorTick, forward.anchorTick));
            sampleThrough(boundary);
            forward.sampleThrough(boundary);
            double r = display.position, f = forward.display.position, vr = display.velocity, vf = forward.display.velocity;
            double pr = previous, pf = forward.previous;
            if(load!=null || forward.load!=null){
                if(load==null)load=new CollisionSpring();
                if(forward.load==null)forward.load=new CollisionSpring();
                double x=load.position,z=forward.load.position,vx=load.velocity,vz=forward.load.velocity,old=loadPrevious;
                load.position=x*cosine-z*sine;forward.load.position=x*sine+z*cosine;
                load.velocity=vx*cosine-vz*sine;forward.load.velocity=vx*sine+vz*cosine;
                loadPrevious=old*cosine-forward.loadPrevious*sine;
                forward.loadPrevious=old*sine+forward.loadPrevious*cosine;
                loadTick=forward.loadTick=boundary;
            }
            install(boundary, r*cosine - f*sine, vr*cosine - vf*sine, pr*cosine - pf*sine);
            forward.install(boundary, r*sine + f*cosine, vr*sine + vf*cosine, pr*sine + pf*cosine);
        }

        private void install(long boundary, double position, double speed, double prior) {
            anchor.position = position;
            anchor.velocity = speed;
            anchor.bound(limit, omega);
            anchor.axisBounds(lower, upper, maxSpeed);
            anchorPrevious = prior;
            anchorTick = parameterEpoch = boundary;
            changed = true;
        }

        /** 包按照服务端序号送达。同刻依次施力，单轴每次限速、每步限角。 */
        public void impulseAt(long eventTick, double strength) {
            // 过渡边界前的迟到包不能倒退到旧姿态，从最近的参数分界刻接续。
            eventTick = Math.max(eventTick, parameterEpoch);
            if (eventTick < anchorTick) return;
            // 显示时钟尚未越过事件时，直接接续已结算的冲量部分。迟到包仍从上次冲量重放。
            if (!changed && displayTick > anchorTick && displayTick <= eventTick) {
                anchor.position = display.position;
                anchor.velocity = display.velocity;
                anchorPrevious = previous;
                anchorTick = displayTick;
            }
            if (anchorTick < eventTick) {
                anchorPrevious = advanceTo(anchor, anchorTick, eventTick, 0);
                anchorTick = eventTick;
            }
            anchor.impulse(strength, limit, omega, ratio);
            anchor.axisBounds(lower, upper, maxSpeed);
            changed = true;
        }

        /** 持续压力改变当刻平衡点，单次碰撞的历史时钟和速度冲量独立保存。 */
        public void driveAt(long tick, double fraction) {
            if(!Double.isFinite(fraction))return;
            if(load==null){
                if(Math.abs(fraction)<1e-7)return;
                load=new CollisionSpring();loadTick=tick-1;
            }
            if(tick<=loadTick)return;
            advanceLoad(tick-1,0);
            advanceLoad(tick,Math.max(lower,Math.min(upper,limit*Math.max(-1,Math.min(1,fraction)))));
        }

        private void advanceLoad(long now,double target){
            if (loadTick < now) {
                loadPrevious = advanceTo(load, loadTick, now, target);
                loadTick = now;
            }
        }

        public void sampleThrough(long now) {
            if(load!=null && now>loadTick){
                advanceLoad(now,0);
                if(load.resting() && Math.abs(loadPrevious)<REST_POSITION){load=null;loadPrevious=0;}
            }
            if (changed) {
                display.position = anchor.position;
                display.velocity = anchor.velocity;
                displayTick = anchorTick;
                previous = anchorPrevious;
                changed = false;
            }
            if (displayTick < now) {
                previous = advanceTo(display, displayTick, now, 0);
                displayTick = now;
            }
        }

        private double bounded(double value){return Math.max(Math.max(lower,-limit),Math.min(Math.min(upper,limit),value));}
        public double previous() { return load==null?previous:bounded(previous+loadPrevious); }
        public double current() { return load==null?display.position:bounded(display.position+load.position); }
        public double impulseVelocity() { return anchor.velocity; }
        public double velocity() { return load==null?display.velocity:Math.max(-maxSpeed,Math.min(maxSpeed,display.velocity+load.velocity)); }
        public boolean resting() { return display.resting() && (load==null || load.resting()); }
    }
}
