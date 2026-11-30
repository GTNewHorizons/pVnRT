package com.gtnewhorizons.pvnrt;

import com.gtnewhorizon.gtnhlib.color.ImmutableColor;
import com.gtnewhorizon.gtnhlib.color.RGBColor;
import com.gtnewhorizons.pvnrt.registry.ObjectName;

/// Built-in gases. Heat capacities are ideal-gas values near 300 K. Colours are what the gas looks like when it flows;
/// clear gases get a low alpha so moving air shows as faint dust.
///
/// Atmospheric half-lives are in Minecraft days, and measure how long a gas stays in the air near the ground, where
/// pollution matters, rather than in the atmosphere as a whole. They're chosen so pollution is a slow, long-term
/// problem: water rains out within hours, sulfur dioxide in days, and carbon dioxide lingers for years. Gases much
/// lighter than air, like hydrogen and helium, rise out of the ground layer within hours, and methane, lighter than air
/// but less so, within weeks. Rain also washes out gases that dissolve in it, like sulfur dioxide, several times
/// faster than they'd go on their own.
public final class Gases {

    private Gases() { }

    public static final Gas NITROGEN = create("nitrogen", 0.028014, 126.2, 3.398e6, 0.037, 20.8,
        RGBColor.fromRGBA(0xE1E6F01E))
        .setAtmosphericHalfLife(days(1));
    public static final Gas OXYGEN = create("oxygen", 0.031998, 154.58, 5.043e6, 0.022, 21.0,
        RGBColor.fromRGBA(0xD2E1FF1E))
        .setAtmosphericHalfLife(days(1));
    public static final Gas ARGON = create("argon", 0.039948, 150.86, 4.898e6, 0.0, 12.47,
        RGBColor.fromRGBA(0xE6D7FF1E))
        .setAtmosphericHalfLife(days(1));
    public static final Gas CARBON_DIOXIDE = create("carbon-dioxide", 0.044010, 304.13, 7.377e6, 0.225, 28.8,
        RGBColor.fromRGBA(0x96969B5A))
        .setAtmosphericHalfLife(days(1000));
    public static final Gas WATER = create("water", 0.018015, 647.1, 22.064e6, 0.345, 25.3,
        RGBColor.fromRGBA(0xF5F5FAA0))
        .setAtmosphericHalfLife(days(0.25));
    public static final Gas HYDROGEN = create("hydrogen", 0.002016, 33.19, 1.313e6, -0.216, 20.4,
        RGBColor.fromRGBA(0xF0F5FF0F))
        .setAtmosphericHalfLife(days(0.5));
    public static final Gas HELIUM = create("helium", 0.004003, 5.19, 0.2275e6, -0.390, 12.47,
        RGBColor.fromRGBA(0xFFF0E10F))
        .setAtmosphericHalfLife(days(0.5));
    public static final Gas METHANE = create("methane", 0.016043, 190.56, 4.599e6, 0.011, 27.4,
        RGBColor.fromRGBA(0xC8E1C32D))
        .setAtmosphericHalfLife(days(30));
    public static final Gas CARBON_MONOXIDE = create("carbon-monoxide", 0.028010, 132.9, 3.499e6, 0.045, 20.8,
        RGBColor.fromRGBA(0x6E69646E))
        .setAtmosphericHalfLife(days(20));
    public static final Gas SULFUR_DIOXIDE = create("sulfur-dioxide", 0.064066, 430.75, 7.884e6, 0.245, 31.5,
        RGBColor.fromRGBA(0x89731C6E))
        .setAtmosphericHalfLife(days(3))
        .setRainHalfLife(days(0.5));

    private static double days(double days) {
        return days * 24_000;
    }

    /// Touching this method forces class loading, which registers the gases.
    public static void init() {}

    private static Gas create(String name, double molarMass, double criticalTemperature, double criticalPressure,
                              double acentricFactor, double heatCapacity, ImmutableColor color) {
        return new Gas(new ObjectName(PVnRT.MODID, name), molarMass, criticalTemperature, criticalPressure,
            acentricFactor, heatCapacity, color);
    }
}
