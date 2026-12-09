package com.gtnewhorizons.pvnrt.exposure;

/// Relative to clean air: ratios for oxygen and pressure, K for temperature, ppm above it for gases.
public final class ExposureLimits {

    public static final double HYPOXIA_OXYGEN = 0.6;
    public static final double SUFFOCATION_OXYGEN = 0.4;
    public static final double FAST_SUFFOCATION_OXYGEN = 0.2;

    /// Exhaust adds carbon dioxide without taking oxygen, so this is what suffocates in a sealed room.
    public static final double HYPERCAPNIA_CARBON_DIOXIDE_PPM = 30_000;
    public static final double SUFFOCATING_CARBON_DIOXIDE_PPM = 80_000;
    public static final double FAST_SUFFOCATING_CARBON_DIOXIDE_PPM = 150_000;

    public static final double HARMFUL_PRESSURE = 2;
    public static final double CRUSHING_PRESSURE = 4;

    public static final double BURNING_HEAT = 40;
    public static final double KELVIN_PER_BURN_DAMAGE = 30;
    public static final double IGNITING_HEAT = 130;

    public static final double MOB_SLOWING_COLD = 25;
    public static final double PLAYER_SLOWING_COLD = 40;
    public static final double FREEZING_COLD = 55;
    public static final double KELVIN_PER_FROSTBITE_DAMAGE = 20;

    public static final double POISONING_SULFUR_DIOXIDE_PPM = 20;
    public static final double SEVERE_SULFUR_DIOXIDE_PPM = 100;

    public static final double DIZZYING_CARBON_MONOXIDE_PPM = 200;
    public static final double HARMFUL_CARBON_MONOXIDE_PPM = 800;
    public static final double LETHAL_CARBON_MONOXIDE_PPM = 3_200;

    public static final double ACID_RAIN_PPM = 2;

    /// Per hazard, per second.
    public static final float MAX_DAMAGE = 10;

    private ExposureLimits() {}
}
