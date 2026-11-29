package com.gtnewhorizons.pvnrt.flow;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.gtnhlib.color.ImmutableColor;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

/// Blends a mixture's gas colours into one colour for display.
public final class FlowColors {

    private FlowColors() { }

    /// The mixture's colour as ARGB. Each gas contributes in proportion to its mole fraction times its alpha, and the
    /// result's alpha is the mole-fraction-weighted alpha, so a trace of smoke in clear air shows as faint smoke.
    /// Transparent black for an empty mixture.
    @Contract(pure = true)
    public static int blend(@NotNull GasMixture mixture) {
        double total = mixture.getTotalAmount();
        double weight = 0;
        double red = 0;
        double green = 0;
        double blue = 0;

        for (int i = 0; i < mixture.getSpeciesCount(); i++) {
            ImmutableColor color = mixture.getGas(i).getColor();
            double gasWeight = mixture.getAmount(i) / total * color.getAlpha();

            weight += gasWeight;
            red += gasWeight * color.getRed();
            green += gasWeight * color.getGreen();
            blue += gasWeight * color.getBlue();
        }

        if (weight <= 0) return 0;

        return toArgb(weight, red / weight, green / weight, blue / weight);
    }

    private static int toArgb(double alpha, double red, double green, double blue) {
        return channel(alpha) << 24 | channel(red) << 16 | channel(green) << 8 | channel(blue);
    }

    private static int channel(double value) {
        return Math.max(0, Math.min(255, (int) Math.round(value)));
    }
}
