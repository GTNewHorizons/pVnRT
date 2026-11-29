package com.gtnewhorizons.pvnrt.thermo;

import static com.gtnewhorizons.pvnrt.thermo.GasUnits.GAS_CONSTANT;

import org.jetbrains.annotations.Contract;

/// The Peng-Robinson equation of state, in terms of molar volume and the mixture's attraction parameter `a(T)` and
/// covolume `b`. Everything is SI and per mole.
///
/// Volume is always known (it's the space the gas fills), so pressure is explicit and no cubic needs solving.
public final class PengRobinson {

    private PengRobinson() { }

    public static final double OMEGA_A = 0.45724;
    public static final double OMEGA_B = 0.07780;

    private static final double SQRT_2 = Math.sqrt(2);

    /// Gas packed tighter than this fraction above its covolume is treated as being at this limit. The equation of
    /// state diverges at `Vm = b`, so this stands in for incompressible matter: the pressure is huge, but finite.
    private static final double MIN_FREE_VOLUME_FRACTION = 1e-3;

    /// The attraction parameter `a(T)`, from `√a`.
    @Contract(pure = true)
    public static double getAttraction(double root) {
        return root * root;
    }

    /// da/dT, from `√a` and its temperature derivative.
    @Contract(pure = true)
    public static double getAttractionSlope(double root, double rootSlope) {
        return 2 * root * rootSlope;
    }

    /// d²a/dT², from `√a` and its temperature derivative. Each species' `√a` is linear in `√T`, so
    /// `d²√a/dT² = -(d√a/dT) / 2T` for any mixture of them.
    @Contract(pure = true)
    public static double getAttractionCurvature(double root, double rootSlope, double temperature) {
        double rootCurvature = -rootSlope / (2 * temperature);

        return 2 * rootSlope * rootSlope + 2 * root * rootCurvature;
    }

    /// Clamps the molar volume away from the covolume. See [#MIN_FREE_VOLUME_FRACTION].
    @Contract(pure = true)
    public static double clampMolarVolume(double molarVolume, double covolume) {
        return Math.max(molarVolume, covolume * (1 + MIN_FREE_VOLUME_FRACTION));
    }

    /// Pa. Assumption: `molarVolume` has been clamped.
    @Contract(pure = true)
    public static double getPressure(double temperature, double molarVolume, double attraction, double covolume) {
        return GAS_CONSTANT * temperature / (molarVolume - covolume) - attraction / getAttractionDenominator(molarVolume, covolume);
    }

    /// ∂P/∂Vm at constant temperature, in Pa·mol/m³. Positive in the unstable region between the liquid and vapour
    /// branches. Assumption: `molarVolume` has been clamped.
    @Contract(pure = true)
    public static double getPressureSlope(double temperature, double molarVolume, double attraction, double covolume) {
        double free = molarVolume - covolume;
        double denominator = getAttractionDenominator(molarVolume, covolume);

        return -GAS_CONSTANT * temperature / (free * free)
            + attraction * 2 * (molarVolume + covolume) / (denominator * denominator);
    }

    /// Internal energy relative to an ideal gas at the same temperature, in J/mol. Always negative: attraction between
    /// molecules lowers the energy. Assumption: `molarVolume` has been clamped.
    @Contract(pure = true)
    public static double getDepartureEnergy(double temperature, double molarVolume, double attraction,
                                            double attractionSlope, double covolume) {
        return (temperature * attractionSlope - attraction) * getDepartureLog(molarVolume, covolume)
            / (2 * SQRT_2 * covolume);
    }

    /// ∂[#getDepartureEnergy]/∂T at constant volume, in J/(mol·K). Never negative. Assumption: `molarVolume` has been
    /// clamped.
    @Contract(pure = true)
    public static double getDepartureHeatCapacity(double temperature, double molarVolume,
                                                  double attractionCurvature, double covolume) {
        return temperature * attractionCurvature * getDepartureLog(molarVolume, covolume) / (2 * SQRT_2 * covolume);
    }

    private static double getAttractionDenominator(double molarVolume, double covolume) {
        return molarVolume * molarVolume + 2 * covolume * molarVolume - covolume * covolume;
    }

    private static double getDepartureLog(double molarVolume, double covolume) {
        return Math.log((molarVolume + (1 + SQRT_2) * covolume) / (molarVolume + (1 - SQRT_2) * covolume));
    }
}
