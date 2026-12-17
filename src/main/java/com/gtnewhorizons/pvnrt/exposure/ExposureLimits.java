package com.gtnewhorizons.pvnrt.exposure;

/// Relative to clean air: ratios for oxygen and pressure, K for temperature, ppm above it for gases.
public final class ExposureLimits {

    public static final double HYPOXIA_OXYGEN = 0.5;
    public static final double SUFFOCATION_OXYGEN = 0.35;
    public static final double FULL_SUFFOCATION_OXYGEN = 0.1;

    /// Exhaust adds carbon dioxide without taking oxygen, so this is what suffocates in a sealed room.
    public static final double HYPERCAPNIA_CARBON_DIOXIDE_PPM = 50_000;
    public static final double SUFFOCATING_CARBON_DIOXIDE_PPM = 100_000;
    public static final double FULL_SUFFOCATING_CARBON_DIOXIDE_PPM = 250_000;

    public static final double UNCOMFORTABLE_PRESSURE = 2;
    public static final double HARMFUL_PRESSURE = 3;
    public static final double CRUSHING_PRESSURE = 8;

    public static final double UNCOMFORTABLE_HEAT = 40;
    public static final double BURNING_HEAT = 80;
    public static final double FULL_BURNING_HEAT = 200;
    public static final double IGNITING_HEAT = 250;

    public static final double MOB_SLOWING_COLD = 25;
    public static final double PLAYER_SLOWING_COLD = 40;
    public static final double FREEZING_COLD = 80;
    public static final double FULL_FREEZING_COLD = 150;

    public static final double IRRITATING_SULFUR_DIOXIDE_PPM = 100;
    public static final double HARMFUL_SULFUR_DIOXIDE_PPM = 300;
    public static final double LETHAL_SULFUR_DIOXIDE_PPM = 1_000;

    public static final double DIZZYING_CARBON_MONOXIDE_PPM = 400;
    public static final double HARMFUL_CARBON_MONOXIDE_PPM = 1_600;
    public static final double LETHAL_CARBON_MONOXIDE_PPM = 6_400;

    /// Sky sulfur dioxide above which rain sets crops back.
    public static final double ACID_RAIN_PPM = 2;
    /// Sky sulfur dioxide above which rain also poisons whoever stands in it.
    public static final double CAUSTIC_RAIN_PPM = 20;

    /// Per hazard, per second, at the full level and beyond.
    public static final float FULL_DAMAGE = 4;

    private ExposureLimits() {}

    /// 0 at `start`, 1 at `full` and beyond, quadratic in between. `full` may lie below `start` for falling values.
    static double ramp(double value, double start, double full) {
        double t = (value - start) / (full - start);

        if (t <= 0) return 0;
        if (t >= 1) return 1;
        return t * t;
    }
}
