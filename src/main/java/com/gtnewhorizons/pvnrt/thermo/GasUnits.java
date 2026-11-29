package com.gtnewhorizons.pvnrt.thermo;

/// Physical constants and conversions between the fixed-point units gas is stored in and SI.
///
/// Amounts are stored as micromoles and energy as millijoules, both in `long`s, so transfers conserve them exactly.
/// Volumes are stored in litres to match [com.gtnewhorizons.pvnrt.api.GasAwareBlock]. Calculations use SI doubles.
public final class GasUnits {

    private GasUnits() { }

    /// J/(mol·K)
    public static final double GAS_CONSTANT = 8.314462618;

    public static final double MICROMOLES_PER_MOLE = 1e6;
    public static final double MILLIJOULES_PER_JOULE = 1e3;
    public static final double LITRES_PER_CUBIC_METRE = 1e3;

    public static double toMoles(long micromoles) {
        return micromoles / MICROMOLES_PER_MOLE;
    }

    public static long toMicromoles(double moles) {
        return Math.round(moles * MICROMOLES_PER_MOLE);
    }

    public static double toJoules(long millijoules) {
        return millijoules / MILLIJOULES_PER_JOULE;
    }

    public static long toMillijoules(double joules) {
        return Math.round(joules * MILLIJOULES_PER_JOULE);
    }

    public static double toCubicMetres(long litres) {
        return litres / LITRES_PER_CUBIC_METRE;
    }
}
