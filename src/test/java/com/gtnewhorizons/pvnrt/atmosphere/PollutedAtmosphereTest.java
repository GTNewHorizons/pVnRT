package com.gtnewhorizons.pvnrt.atmosphere;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.common.util.ForgeDirection;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizon.gtnhlib.color.RGBColor;
import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.api.GasStash;
import com.gtnewhorizons.pvnrt.registry.ObjectName;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.volumes.BorderTestAccess;
import com.gtnewhorizons.pvnrt.volumes.GasNetwork;
import com.gtnewhorizons.pvnrt.volumes.GasSection;
import com.gtnewhorizons.pvnrt.volumes.GasVolume;
import com.gtnewhorizons.pvnrt.volumes.SectionAdjacency;
import com.gtnewhorizons.pvnrt.volumes.SectionPos;
import com.gtnewhorizons.pvnrt.volumes.SkyVolume;

class PollutedAtmosphereTest {

    private static final long MOLE = 1_000_000L;

    /// A gas that never leaves the air, so spreading can be checked without decay getting in the way.
    private static Gas inert;

    @BeforeAll
    static void registerGases() {
        Gases.init();

        inert = new Gas(new ObjectName("test", "inert"), 0.04, 150, 5e6, 0, 12.47, RGBColor.fromRGBA(0))
            .setAtmosphericHalfLife(Double.POSITIVE_INFINITY);
    }

    private final PollutionData data = new PollutionData(PollutionData.NAME);
    private final PollutedAtmosphere atmosphere = new PollutedAtmosphere(BaselineAtmosphere.earth(), data);

    @Test
    void cleanAirLeavesNoPollution() {
        GasMixture clean = BaselineAtmosphere.earth().getAir(0, 4, 0).copy();

        atmosphere.release(0, 4, 0, clean);

        PollutionRegion region = atmosphere.getPollution(0, 0);

        assertNotNull(region);

        for (long excess : region.getExcesses().values()) {
            assertTrue(Math.abs(excess) < 10, "only rounding is left: " + excess);
        }
    }

    @Test
    void ventedGasShowsInTheSkysAirAtTheSamePressure() {
        GasMixture air = atmosphere.getAir(0, 4, 0);
        double pressure = air.getPressure();

        atmosphere.release(0, 4, 0, GasStash.create(Gases.SULFUR_DIOXIDE, 1_000 * MOLE, 300).getMixture());
        atmosphere.tick(RegionWeather.DRY);

        assertSame(air, atmosphere.getAir(0, 4, 0), "sky volumes keep the same mixture");

        double fraction = (double) air.getAmount(Gases.SULFUR_DIOXIDE) / air.getTotalAmount();

        assertEquals(1_000 / atmosphere.getLayerMoles(), fraction, 1e-9);
        assertEquals(pressure, air.getPressure(), pressure * 1e-6, "pollution changes the air, not how much there is");
    }

    @Test
    void removingExcessTakesOnlyWhatIsAboveCleanAir() {
        atmosphere.release(0, 4, 0, GasStash.create(Gases.SULFUR_DIOXIDE, 1_000 * MOLE, 300).getMixture());

        assertEquals(400 * MOLE, atmosphere.removeExcess(0, 0, Gases.SULFUR_DIOXIDE, 400 * MOLE));
        assertEquals(600 * MOLE, atmosphere.getPollution(0, 0).getExcess(Gases.SULFUR_DIOXIDE));

        assertEquals(600 * MOLE, atmosphere.removeExcess(0, 0, Gases.SULFUR_DIOXIDE, 5_000 * MOLE));
        assertEquals(0, atmosphere.getPollution(0, 0).getExcess(Gases.SULFUR_DIOXIDE));

        for (long excess : atmosphere.getPollution(0, 0).getExcesses().values()) {
            assertTrue(Math.abs(excess) < 10, "clean air took the removed gas's place: " + excess);
        }
    }

    @Test
    void airChangesAreTakenOnceForTheWholeRegion() {
        atmosphere.getAir(0, 4, 0);
        atmosphere.release(0, 4, 0, GasStash.create(Gases.SULFUR_DIOXIDE, 1_000 * MOLE, 300).getMixture());
        atmosphere.tick(RegionWeather.DRY);

        Atmosphere.ChunkFilter changed = atmosphere.takeAirChanges();

        assertNotNull(changed);
        assertTrue(changed.contains(PollutedAtmosphere.REGION_CHUNKS - 1, 3));
        assertFalse(changed.contains(PollutedAtmosphere.REGION_CHUNKS, 0));
        assertNull(atmosphere.takeAirChanges());
    }

    @Test
    void removingFromACleanRegionTakesNothing() {
        assertEquals(0, atmosphere.removeExcess(0, 0, Gases.SULFUR_DIOXIDE, MOLE));
    }

    @Test
    void spreadingConservesPollutionAndReachesNeighbours() {
        atmosphere.release(0, 4, 0, GasStash.create(inert, 100_000 * MOLE, 300).getMixture());

        long before = totalExcess(inert);

        tickUpdates(1);

        assertEquals(before, totalExcess(inert), "the gas never decays, and spreading only moves it");
        assertEquals(Math.round(100_000 * MOLE * PollutedAtmosphere.SPREAD_FRACTION),
            atmosphere.getPollution(PollutedAtmosphere.REGION_CHUNKS, 0).getExcess(inert));
    }

    @Test
    void decayHalvesPollutionOverAHalfLife() {
        atmosphere.release(0, 4, 0, GasStash.create(Gases.SULFUR_DIOXIDE, 100_000 * MOLE, 300).getMixture());

        long before = totalExcess(Gases.SULFUR_DIOXIDE);

        tickUpdates((int) (Gases.SULFUR_DIOXIDE.getAtmosphericHalfLife() / PollutedAtmosphere.UPDATE_INTERVAL));

        assertEquals(before / 2.0, totalExcess(Gases.SULFUR_DIOXIDE), before * 0.01);
    }

    @Test
    void rainWashesOutSulfurDioxide() {
        atmosphere.release(0, 4, 0, GasStash.create(Gases.SULFUR_DIOXIDE, 100_000 * MOLE, 300).getMixture());

        long before = totalExcess(Gases.SULFUR_DIOXIDE);
        double halfLives = PollutedAtmosphere.UPDATE_INTERVAL / Gases.SULFUR_DIOXIDE.getAtmosphericHalfLife()
            + PollutedAtmosphere.UPDATE_INTERVAL / Gases.SULFUR_DIOXIDE.getRainHalfLife();

        for (int tick = 0; tick < PollutedAtmosphere.UPDATE_INTERVAL; tick++) {
            atmosphere.tick((regionX, regionZ) -> true);
        }

        assertEquals(before * Math.pow(0.5, halfLives), totalExcess(Gases.SULFUR_DIOXIDE), before * 1e-4);
    }

    @Test
    void rainLeavesInsolubleGasesAlone() {
        atmosphere.release(0, 4, 0, GasStash.create(Gases.CARBON_MONOXIDE, 100_000 * MOLE, 300).getMixture());

        long before = totalExcess(Gases.CARBON_MONOXIDE);
        double halfLives = PollutedAtmosphere.UPDATE_INTERVAL / Gases.CARBON_MONOXIDE.getAtmosphericHalfLife();

        for (int tick = 0; tick < PollutedAtmosphere.UPDATE_INTERVAL; tick++) {
            atmosphere.tick((regionX, regionZ) -> true);
        }

        assertEquals(before * Math.pow(0.5, halfLives), totalExcess(Gases.CARBON_MONOXIDE), before * 1e-4);
    }

    @Test
    void savedPollutionLoadsTheSame() {
        atmosphere.release(5 * PollutedAtmosphere.REGION_CHUNKS, 4, -3 * PollutedAtmosphere.REGION_CHUNKS,
            GasStash.create(Gases.CARBON_MONOXIDE, 500 * MOLE, 300).getMixture());

        NBTTagCompound nbt = new NBTTagCompound();
        PollutionData loaded = new PollutionData(PollutionData.NAME);

        data.writeToNBT(nbt);
        loaded.readFromNBT(nbt);

        long key = PollutedAtmosphere.getRegionKey(5 * PollutedAtmosphere.REGION_CHUNKS,
            -3 * PollutedAtmosphere.REGION_CHUNKS);

        assertEquals(data.getRegion(key).getExcesses(), loaded.getRegion(key).getExcesses());
    }

    @Test
    void roomOpenToPollutedSkyDrawsItIn() {
        atmosphere.release(0, 6, 0, GasStash.create(Gases.CARBON_MONOXIDE, 1_000_000 * MOLE, 300).getMixture());
        atmosphere.tick(RegionWeather.DRY);

        long pollution = atmosphere.getPollution(0, 0).getExcess(Gases.CARBON_MONOXIDE);
        GasNetwork network = new GasNetwork();
        GasSection section = new GasSection();
        GasVolume room = new GasVolume();

        room.mixture.setVolume(64_000);
        atmosphere.fill(room.mixture, 0, 5, 0);
        room.mixture.adjust(Gases.CARBON_MONOXIDE, -room.mixture.getAmount(Gases.CARBON_MONOXIDE));
        Arrays.fill(room.sideMasks[ForgeDirection.UP.ordinal()], 0xFFFFL);
        section.volumes.add(room);
        network.addSection(section, 0, 0);
        SectionAdjacency.linkSky(network, section, new SectionPos(0, 5, 0), new SkyVolume(atmosphere, 0, 6, 0),
            ForgeDirection.UP);

        Runnable ticker = BorderTestAccess.ticker(network);

        for (int tick = 0; tick < 200; tick++) {
            ticker.run();
        }

        long drawnIn = room.mixture.getAmount(Gases.CARBON_MONOXIDE);

        assertTrue(drawnIn > 0, "the room breathes in polluted air");
        assertEquals(pollution, atmosphere.getPollution(0, 0).getExcess(Gases.CARBON_MONOXIDE) + drawnIn,
            "what the room took in, the region lost");
    }

    private void tickUpdates(int updates) {
        for (int tick = 0; tick < updates * PollutedAtmosphere.UPDATE_INTERVAL; tick++) {
            atmosphere.tick(RegionWeather.DRY);
        }
    }

    private long totalExcess(Gas gas) {
        long total = 0;

        for (PollutionRegion region : data.getRegions().values()) {
            total += region.getExcess(gas);
        }

        return total;
    }
}
