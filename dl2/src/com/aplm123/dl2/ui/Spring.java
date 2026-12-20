package com.aplm123.dl2.ui;

/**
 * 闭式阻尼弹簧：x'' + 2ζω x' + ω²(x − target) = 0 的解析解。
 * 改目标时先结算到当前时刻，带着位置和速度换段（重定目标不跳变）。
 * 参数取自 Stringers 动效实测：数字滚轮 ω22/ζ0.84、抽屉 ω17/ζ0.8、分段胶囊 w20/ζ0.74。
 */
public final class Spring {

    private double x0, v0;          // 本段起点（aim 时快照）
    private double target, start, w = 22, z = 0.84;
    /** 当前采样位置与速度（单位同输入）。 */
    public double x, v;

    public Spring(double x) {
        this.x0 = this.x = x;
        this.v0 = this.v = 0;
        this.target = x;
    }

    /** 瞬移到某值（不带动画）。 */
    public void set(double value) {
        x0 = x = target = value;
        v0 = v = 0;
    }

    /**
     * 在时刻 t（秒）改目标：先把当前段结算到 t，再带着速度换段。
     * @param impulse 额外初速冲量（单位/秒），无则传 0
     */
    public void aim(double goal, double t, double omega, double damping, double impulse) {
        sample(t);
        x0 = x;
        v0 = v + impulse;
        target = goal;
        start = t;
        w = omega;
        z = damping;
    }

    /** 采样 t（秒）处的值与速度。 */
    public double sample(double t) {
        double dt = Math.max(0.0, t - start);
        double a = w * z;
        if (a * dt > 6.5) {             // 衰减到 <1‰，直接落位
            x = target;
            v = 0;
            return x;
        }
        double b = w * Math.sqrt(Math.max(1e-9, 1.0 - z * z));
        double u = x0 - target;
        double k = (v0 + a * u) / b;
        double c = Math.cos(b * dt), s = Math.sin(b * dt);
        double decay = Math.exp(-a * dt);
        double dx = decay * (u * c + k * s);
        x = target + dx;
        v = decay * b * (k * c - u * s) - a * dx;
        return x;
    }

    public double target() { return target; }
}
