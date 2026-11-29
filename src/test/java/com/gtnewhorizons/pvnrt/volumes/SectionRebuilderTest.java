package com.gtnewhorizons.pvnrt.volumes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

class SectionRebuilderTest {

    @BeforeAll
    static void registerGases() {
        Gases.init();
    }

    @Test
    void wallSplittingARoomKeepsPressureAndTemperatureOnBothSides() {
        GasSection old = new GasSection();
        GasVolume room = volume(old, 100_000);

        assign(old, 1, 0, 100);
        fill(room, 4_000_000_000L, 300);

        double pressure = room.mixture.getPressure();
        double temperature = room.mixture.getTemperature();
        long amount = room.mixture.getTotalAmount();
        long energy = room.mixture.getEnergy();

        GasSection rebuilt = new GasSection();
        GasVolume left = volume(rebuilt, 40_000);
        GasVolume right = volume(rebuilt, 40_000);

        assign(rebuilt, 1, 0, 40);
        assign(rebuilt, 2, 60, 100);

        SectionRebuilder.redistribute(old, rebuilt);

        assertEquals(amount, left.mixture.getTotalAmount() + right.mixture.getTotalAmount());
        assertEquals(energy, left.mixture.getEnergy() + right.mixture.getEnergy());

        assertEquals(left.mixture.getTemperature(), right.mixture.getTemperature(), 1e-6);
        assertEquals(left.mixture.getPressure(), right.mixture.getPressure(), pressure * 1e-6);

        // Squeezing the wall's gas into each side makes it denser, which shifts a real gas's temperature slightly.
        assertEquals(temperature, left.mixture.getTemperature(), 0.5);
        assertEquals(pressure * 100 / 80, left.mixture.getPressure(), pressure * 0.01);
    }

    @Test
    void openingAWallMergesBothRooms() {
        GasSection old = new GasSection();
        GasVolume left = volume(old, 50_000);
        GasVolume right = volume(old, 50_000);

        assign(old, 1, 0, 50);
        assign(old, 2, 51, 101);
        fill(left, 2_000_000_000L, 300);
        fill(right, 500_000_000L, 400);

        long amount = left.mixture.getTotalAmount() + right.mixture.getTotalAmount();
        long energy = left.mixture.getEnergy() + right.mixture.getEnergy();

        GasSection rebuilt = new GasSection();
        GasVolume merged = volume(rebuilt, 101_000);

        assign(rebuilt, 1, 0, 101);

        SectionRebuilder.redistribute(old, rebuilt);

        assertEquals(amount, merged.mixture.getTotalAmount());
        assertEquals(energy, merged.mixture.getEnergy());
    }

    @Test
    void filledInVolumeHandsBackItsGas() {
        GasSection old = new GasSection();
        GasVolume pocket = volume(old, 1000);

        assign(old, 1, 7, 8);
        fill(pocket, 40_000_000L, 300);

        GasSection rebuilt = new GasSection();
        long energy = pocket.mixture.getEnergy();

        var displaced = SectionRebuilder.redistribute(old, rebuilt);

        assertEquals(0, rebuilt.volumes.size());
        assertEquals(1, displaced.size(), "the gas is handed back to be vented, not lost");
        assertEquals(7, displaced.get(0).voxel());
        assertEquals(energy, displaced.get(0).mixture().getEnergy());
    }

    private static GasVolume volume(GasSection section, long litres) {
        GasVolume volume = new GasVolume();

        volume.mixture.setVolume(litres);
        section.volumes.add(volume);

        return volume;
    }

    private static void assign(GasSection section, int volumeId, int fromVoxel, int toVoxel) {
        for (int voxel = fromVoxel; voxel < toVoxel; voxel++) {
            section.voxelVolumeIds[voxel] = (short) volumeId;
        }
    }

    private static void fill(GasVolume volume, long amount, double temperature) {
        volume.mixture.add(Gases.NITROGEN, amount, GasMixture.getIdealEnergy(Gases.NITROGEN, amount, temperature));
    }
}
