package com.gtnewhorizons.pvnrt.exposure;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.api.GasState;

/// The air an entity breathes, relative to the dimension's clean air.
public record Exposure(double oxygenRatio, double pressureRatio, double temperatureDifference, double carbonDioxidePpm,
    double sulfurDioxidePpm, double carbonMonoxidePpm, boolean acidRain) {

    private static final double PARTS_PER_MILLION = 1_000_000;

    @Contract("_, _, _, _ -> new")
    public static @NotNull Exposure of(@NotNull GasState air, @NotNull GasState clean, double skySulfurDioxidePpm,
        boolean inRain) {
        double cleanOxygen = oxygenPressure(clean);

        return new Exposure(
            cleanOxygen <= 0 ? 1 : oxygenPressure(air) / cleanOxygen,
            clean.getPressure() <= 0 ? 1 : air.getPressure() / clean.getPressure(),
            air.getTemperature() - clean.getTemperature(),
            ppm(air, Gases.CARBON_DIOXIDE) - ppm(clean, Gases.CARBON_DIOXIDE),
            ppm(air, Gases.SULFUR_DIOXIDE) - ppm(clean, Gases.SULFUR_DIOXIDE),
            ppm(air, Gases.CARBON_MONOXIDE) - ppm(clean, Gases.CARBON_MONOXIDE),
            inRain && skySulfurDioxidePpm >= ExposureLimits.CAUSTIC_RAIN_PPM);
    }

    public static double ppm(@NotNull GasState air, @NotNull Gas gas) {
        long total = air.getTotalAmount();

        return total == 0 ? 0 : PARTS_PER_MILLION * air.getAmount(gas) / total;
    }

    private static double oxygenPressure(GasState air) {
        long total = air.getTotalAmount();

        return total == 0 ? 0 : air.getPressure() * air.getAmount(Gases.OXYGEN) / total;
    }
}
