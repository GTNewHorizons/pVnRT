package com.gtnewhorizons.pvnrt.flow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

class FlowColorsTest {

    @BeforeAll
    static void registerGases() {
        Gases.init();
    }

    @Test
    void pureGasKeepsItsColour() {
        GasMixture steam = new GasMixture(1000);

        steam.add(Gases.WATER, 1_000_000, 0);

        assertEquals(Gases.WATER.getColor().toIntARGB(), FlowColors.blend(steam));
    }

    @Test
    void smokeShowsThroughClearAir() {
        GasMixture smoky = new GasMixture(1000);

        smoky.add(Gases.NITROGEN, 800_000, 0);
        smoky.add(Gases.CARBON_MONOXIDE, 200_000, 0);

        int color = FlowColors.blend(smoky);
        int alpha = color >>> 24;
        int red = color >> 16 & 0xFF;

        assertEquals(Math.round(0.8 * 30 + 0.2 * 110), alpha);
        assertTrue(red < 225 && red > 110, "red is between nitrogen's and carbon monoxide's: " + red);
    }

    @Test
    void emptyMixtureIsInvisible() {
        assertEquals(0, FlowColors.blend(new GasMixture(1000)));
    }
}
