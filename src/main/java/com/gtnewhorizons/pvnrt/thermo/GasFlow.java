package com.gtnewhorizons.pvnrt.thermo;

import javax.annotation.Nonnegative;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;

/// Per-tick exchange rates between two touching mixtures: bulk flow driven by pressure, diffusion of each species
/// driven by concentration, heat conduction driven by temperature, and the work a pump does compressing gas.
///
/// Every rate is capped to a fraction of what would bring the pair into balance, split between the volume's
/// neighbours, so a tiny pocket next to a large volume settles instead of oscillating. Callers should compute every
/// rate for a tick before applying any of them, so the result doesn't depend on the order volumes are visited in.
///
/// Rates are signed: positive means from `first` to `second`. `neighbourCount` is the larger of the two mixtures'
/// neighbour counts. Areas are in m². Requirement: both mixtures have a positive volume.
public final class GasFlow {

    private GasFlow() { }

    /// Micromoles per pascal of pressure difference, per m² of opening, per tick.
    public static final double BULK_CONDUCTANCE = 400;

    /// Micromoles per (micromole/litre) of concentration difference, per m² of opening, per tick, for a species as
    /// heavy as [#REFERENCE_MOLAR_MASS]. Lighter species diffuse faster, scaling with `1/√M`.
    public static final double DIFFUSION_CONDUCTANCE = 0.5;

    /// kg/mol. Roughly air.
    public static final double REFERENCE_MOLAR_MASS = 0.029;

    /// Watts per kelvin of temperature difference, per m² of opening: how readily heat crosses an opening between two
    /// bodies of gas.
    public static final double OPENING_HEAT_TRANSFER = 10;

    private static final double TICKS_PER_SECOND = 20;

    /// The fraction of the way to balance a single exchange may go in one tick. Requirement: at most 0.5, since bulk flow
    /// and diffusion may each take this fraction of a mixture (see [#getOutflowBudget]).
    public static final double RELAXATION = 0.5;

    /// The most of `amount` micromoles that one border may take out of a mixture in one tick, for one kind of flow.
    /// Bulk flow and diffusion each stay within this, so together they never take more than the mixture holds, whatever
    /// order the flows are applied in. Requirement: `neighbourCount` is at least the mixture's own neighbour count.
    @Contract(pure = true)
    public static long getOutflowBudget(@Nonnegative long amount, @Nonnegative int neighbourCount) {
        return (long) (amount * RELAXATION) / Math.max(neighbourCount, 1);
    }

    /// Micromoles of bulk gas to move this tick. Apply with [GasMixture#transferBulk].
    @Contract(pure = true)
    public static long getBulkFlow(@NotNull GasMixture first, @NotNull GasMixture second, @Nonnegative double area,
                                   @Nonnegative int neighbourCount) {
        if (first.isEmpty() && second.isEmpty()) return 0;

        double pressureDifference = first.getPressure() - second.getPressure();
        double balancingMoles = pressureDifference / (first.getPressureStiffness() + second.getPressureStiffness());

        double flow = BULK_CONDUCTANCE * area * pressureDifference;
        double limit = getLimit(GasUnits.MICROMOLES_PER_MOLE * balancingMoles, neighbourCount);

        return Math.round(clampTowards(flow, limit));
    }

    /// Micromoles of `gas` to diffuse this tick. Apply with [GasMixture#transferSpecies].
    @Contract(pure = true)
    public static long getDiffusion(@NotNull GasMixture first, @NotNull GasMixture second, @NotNull Gas gas,
                                    @Nonnegative double area, @Nonnegative int neighbourCount) {
        double firstConcentration = (double) first.getAmount(gas) / first.getVolume();
        double secondConcentration = (double) second.getAmount(gas) / second.getVolume();
        double concentrationDifference = firstConcentration - secondConcentration;

        double balancingAmount = concentrationDifference / (1.0 / first.getVolume() + 1.0 / second.getVolume());

        double speed = Math.sqrt(REFERENCE_MOLAR_MASS / gas.getMolarMass());
        double flow = DIFFUSION_CONDUCTANCE * speed * area * concentrationDifference;

        return Math.round(clampTowards(flow, getLimit(balancingAmount, neighbourCount)));
    }

    /// Millijoules of heat to conduct this tick through `conductance` watts per kelvin. Apply with
    /// [GasMixture#transferEnergy]. Zero if either side is empty.
    @Contract(pure = true)
    public static long getHeatFlow(@NotNull GasMixture first, @NotNull GasMixture second,
                                   @Nonnegative double conductance, @Nonnegative int neighbourCount) {
        if (first.isEmpty() || second.isEmpty()) return 0;

        double temperatureDifference = first.getTemperature() - second.getTemperature();

        double balancingJoules = temperatureDifference
            / (1 / first.getHeatCapacity() + 1 / second.getHeatCapacity());

        double flow = GasUnits.MILLIJOULES_PER_JOULE * conductance * temperatureDifference / TICKS_PER_SECOND;
        double limit = getLimit(GasUnits.MILLIJOULES_PER_JOULE * balancingJoules, neighbourCount);

        return Math.round(clampTowards(flow, limit));
    }

    /// Micromoles a pump moving `molesPerSecond` moves in one tick.
    @Contract(pure = true)
    public static double getMicromolesPerTick(double molesPerSecond) {
        return GasUnits.MICROMOLES_PER_MOLE * molesPerSecond / TICKS_PER_SECOND;
    }

    /// Joules to compress `moles` of `inlet`'s gas to `outletPressure` without losing heat, treating it as an ideal gas:
    /// `n·cp·T·((P₂/P₁)^(R/cp) − 1)`. Zero when the outlet isn't at a higher pressure, since gas flowing downhill needs no
    /// compressing. Requirement: `inlet` isn't empty.
    @Contract(pure = true)
    public static double getCompressionWork(@NotNull GasMixture inlet, double outletPressure, double moles) {
        double inletPressure = inlet.getPressure();

        if (outletPressure <= inletPressure || inletPressure <= 0) return 0;

        double molarHeatCapacity = inlet.getIdealMolarHeatCapacity() + GasUnits.GAS_CONSTANT;
        double ratio = Math.pow(outletPressure / inletPressure, GasUnits.GAS_CONSTANT / molarHeatCapacity);

        return moles * molarHeatCapacity * inlet.getTemperature() * (ratio - 1);
    }

    private static double getLimit(double balancingAmount, int neighbourCount) {
        return RELAXATION * balancingAmount / Math.max(neighbourCount, 1);
    }

    /// Clamps `flow` to `limit`'s magnitude. Both always share a sign, since both follow the same difference.
    private static double clampTowards(double flow, double limit) {
        return flow >= 0 ? Math.min(flow, limit) : Math.max(flow, limit);
    }
}
