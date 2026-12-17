package com.gtnewhorizons.pvnrt.exposure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.atmosphere.BaselineAtmosphere;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

class ExposureTest {

    @BeforeAll
    static void registerGases() {
        Gases.init();
    }

    @Test
    void aDimensionsOwnAirIsHarmless() {
        GasMixture nether = BaselineAtmosphere.the_nether().getAir(0, 4, 0);
        Exposure exposure = Exposure.of(nether, nether, 0, true);

        assertEquals(1, exposure.oxygenRatio(), 1e-9);
        assertEquals(1, exposure.pressureRatio(), 1e-9);
        assertEquals(0, exposure.temperatureDifference(), 1e-9);
        assertEquals(0, exposure.sulfurDioxidePpm(), 1e-9);
        assertFalse(exposure.acidRain());
    }

    @Test
    void aSealedRoomFullOfExhaustIsMeasuredAgainstCleanAir() {
        GasMixture clean = BaselineAtmosphere.earth().getAir(0, 4, 0);
        GasMixture room = new GasMixture(1000);
        long oxygen = 2_000_000L;
        long carbonDioxide = 30_000_000L;
        long carbonMonoxide = 100_000L;

        room.add(Gases.OXYGEN, oxygen, GasMixture.getIdealEnergy(Gases.OXYGEN, oxygen, 400));
        room.add(Gases.CARBON_DIOXIDE, carbonDioxide,
            GasMixture.getIdealEnergy(Gases.CARBON_DIOXIDE, carbonDioxide, 400));
        room.add(Gases.CARBON_MONOXIDE, carbonMonoxide,
            GasMixture.getIdealEnergy(Gases.CARBON_MONOXIDE, carbonMonoxide, 400));

        Exposure exposure = Exposure.of(room, clean, 25, true);

        assertTrue(exposure.oxygenRatio() < ExposureLimits.SUFFOCATION_OXYGEN, "mostly CO2: " + exposure.oxygenRatio());
        assertTrue(exposure.carbonDioxidePpm() > ExposureLimits.FULL_SUFFOCATING_CARBON_DIOXIDE_PPM);
        assertTrue(exposure.temperatureDifference() > ExposureLimits.BURNING_HEAT);
        assertTrue(exposure.carbonMonoxidePpm() > ExposureLimits.HARMFUL_CARBON_MONOXIDE_PPM);
        assertTrue(exposure.acidRain());
    }
}
