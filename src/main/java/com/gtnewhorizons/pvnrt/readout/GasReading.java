package com.gtnewhorizons.pvnrt.readout;

import java.util.Arrays;
import java.util.Comparator;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasUnits;

/// A snapshot of one volume's gas, as shown by the gas analyzer.
///
/// @param volume Litres.
/// @param pressure Pa.
/// @param temperature K. 0 for a vacuum.
/// @param species Each gas in the volume, most abundant first. Must not be modified.
public record GasReading(long volume, double pressure, double temperature, @NotNull Species @NotNull [] species) {

    /// One gas in a reading.
    ///
    /// @param amount Micromoles.
    public record Species(@NotNull Gas gas, long amount) { }

    private static final Species[] NO_SPECIES = new Species[0];

    /// Reads the mixture's current state. Assumption: the mixture isn't being changed on another thread.
    @Contract("_ -> new")
    public static @NotNull GasReading of(@NotNull GasMixture mixture) {
        Species[] species = NO_SPECIES;

        if (!mixture.isEmpty()) {
            species = new Species[mixture.getSpeciesCount()];

            for (int i = 0; i < species.length; i++) {
                species[i] = new Species(mixture.getGas(i), mixture.getAmount(i));
            }

            Arrays.sort(species, Comparator.comparingLong(Species::amount).reversed());
        }

        return new GasReading(mixture.getVolume(), mixture.getPressure(), mixture.getTemperature(), species);
    }

    /// Micromoles.
    public long getTotalAmount() {
        long total = 0;

        for (Species entry : species) {
            total += entry.amount();
        }

        return total;
    }

    public boolean isVacuum() {
        return species.length == 0;
    }

    /// The share of the gas that is `entry`, from 0 to 1. Requirement: not a vacuum.
    public double getFraction(@NotNull Species entry) {
        return (double) entry.amount() / getTotalAmount();
    }

    public double getTotalMoles() {
        return GasUnits.toMoles(getTotalAmount());
    }
}
