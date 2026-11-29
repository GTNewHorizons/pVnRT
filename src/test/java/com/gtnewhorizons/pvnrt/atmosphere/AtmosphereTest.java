package com.gtnewhorizons.pvnrt.atmosphere;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import net.minecraftforge.common.util.ForgeDirection;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.volumes.BorderTestAccess;
import com.gtnewhorizons.pvnrt.volumes.GasSection;
import com.gtnewhorizons.pvnrt.volumes.GasNetwork;
import com.gtnewhorizons.pvnrt.volumes.GasVolume;
import com.gtnewhorizons.pvnrt.volumes.SectionAdjacency;
import com.gtnewhorizons.pvnrt.volumes.SectionPos;
import com.gtnewhorizons.pvnrt.volumes.SkyVolume;
import com.gtnewhorizons.pvnrt.volumes.VolumeBorder;

class AtmosphereTest {

    @BeforeAll
    static void registerGases() {
        Gases.init();
    }

    @Test
    void airExistsAtAnyHeightAndThinsWithAltitude() {
        BaselineAtmosphere atmosphere = BaselineAtmosphere.earth();

        assertEquals(101325, atmosphere.getAir(0, 3, 0).getPressure(), 101325 * 0.01);

        double previous = Double.POSITIVE_INFINITY;

        for (int sectionY : new int[] { -1_000_000, -64, -1, 0, 15, 16, 17, 64, 1_000_000 }) {
            double pressure = atmosphere.getAir(0, sectionY, 0).getPressure();

            assertTrue(pressure <= previous, "pressure should fall with height at section " + sectionY);
            assertTrue(Double.isFinite(pressure));

            previous = pressure;
        }
    }

    @Test
    void fillScalesAirToTheTargetVolume() {
        BaselineAtmosphere atmosphere = BaselineAtmosphere.earth();
        GasMixture room = new GasMixture(4096_000);

        atmosphere.fill(room, 0, 4, 0);

        GasMixture air = atmosphere.getAir(0, 4, 0);

        assertEquals(air.getPressure(), room.getPressure(), air.getPressure() * 1e-6);
        assertEquals(air.getTemperature(), room.getTemperature(), 1e-3);
    }

    @Test
    void ventedVolumeApproachesAtmosphereWithoutChangingIt() {
        RecordingAtmosphere atmosphere = new RecordingAtmosphere();
        GasMixture air = atmosphere.getAir(0, 6, 0);
        long airAmount = air.getTotalAmount();
        long airEnergy = air.getEnergy();

        GasSection section = new GasSection();
        GasVolume smoke = new GasVolume();

        smoke.mixture.setVolume(4096_000);
        smoke.mixture.add(Gases.CARBON_DIOXIDE, 400_000_000_000L,
            GasMixture.getIdealEnergy(Gases.CARBON_DIOXIDE, 400_000_000_000L, 500));
        Arrays.fill(smoke.sideMasks[ForgeDirection.UP.ordinal()], -1L);
        section.volumes.add(smoke);

        GasNetwork network = new GasNetwork();

        network.addSection(section, 0, 0);
        SectionAdjacency.linkSky(network, section, new SectionPos(0, 5, 0), new SkyVolume(atmosphere, 0, 6, 0),
            ForgeDirection.UP);

        Runnable ticker = BorderTestAccess.ticker(network);

        for (int tick = 0; tick < 2000; tick++) {
            ticker.run();
        }

        assertEquals(airAmount, air.getTotalAmount());
        assertEquals(airEnergy, air.getEnergy());
        assertTrue(atmosphere.ventedCarbonDioxide > 0);

        assertEquals(air.getPressure(), smoke.mixture.getPressure(), air.getPressure() * 1e-3);

        double temperature = smoke.mixture.getTemperature();
        double carbonDioxide = (double) smoke.mixture.getAmount(Gases.CARBON_DIOXIDE) / smoke.mixture.getTotalAmount();

        assertTrue(temperature < 500 && temperature > air.getTemperature(), "cools towards the air: " + temperature);
        assertTrue(carbonDioxide < 1 && smoke.mixture.getAmount(Gases.NITROGEN) > 0, "mixes with the air");
    }

    /// Clean air that keeps a running total of the carbon dioxide vented into it.
    private static class RecordingAtmosphere implements Atmosphere {

        private final BaselineAtmosphere air = BaselineAtmosphere.earth();
        long ventedCarbonDioxide;

        @Override
        public GasMixture getAir(int chunkX, int sectionY, int chunkZ) {
            return air.getAir(chunkX, sectionY, chunkZ);
        }

        @Override
        public void absorb(int chunkX, int sectionY, int chunkZ, VolumeBorder border, int sign) {
            for (int i = 0; i < border.getFlowCount(); i++) {
                if (border.getFlowGas(i) == Gases.CARBON_DIOXIDE) {
                    ventedCarbonDioxide += sign * border.getFlowAmount(i);
                }
            }
        }
    }
}
