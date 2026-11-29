package com.gtnewhorizons.pvnrt.volumes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

class AttachedVolumeTest {

    @BeforeAll
    static void registerGases() {
        Gases.init();
    }

    @Test
    void splitOffShareHasTheSamePressureAndTemperature() {
        AttachedVolume pipes = filled(3000, 360_000_000L, 350);

        double pressure = pipes.mixture.getPressure();
        double temperature = pipes.mixture.getTemperature();
        long amount = pipes.mixture.getTotalAmount();
        long energy = pipes.mixture.getEnergy();

        GasMixture share = pipes.splitOff(1000);

        assertEquals(2000, pipes.mixture.getVolume());
        assertEquals(1000, share.getVolume());
        assertEquals(amount, pipes.mixture.getTotalAmount() + share.getTotalAmount());
        assertEquals(energy, pipes.mixture.getEnergy() + share.getEnergy());

        for (GasMixture part : new GasMixture[] { pipes.mixture, share }) {
            assertEquals(pressure, part.getPressure(), pressure * 1e-6);
            assertEquals(temperature, part.getTemperature(), 1e-3);
        }

        pipes.absorb(share, 1000);

        assertEquals(3000, pipes.mixture.getVolume());
        assertEquals(amount, pipes.mixture.getTotalAmount());
        assertEquals(energy, pipes.mixture.getEnergy());
        assertTrue(share.isEmpty(), "absorbing empties the stash");
    }

    @Test
    void pipeNetworkSplitAndMergedThroughStashesConservesGas() {
        AttachedVolume network = filled(500, 60_000_000L, 300);
        long amount = network.mixture.getTotalAmount();
        long energy = network.mixture.getEnergy();
        double pressure = network.mixture.getPressure();

        // Five 100 L pipes; the middle one breaks, leaving two pipes on each side. The grid removes the smaller clump's
        // pipes one at a time and adds them to a new network.
        GasMixture broken = network.splitOff(100);
        AttachedVolume split = new AttachedVolume(0);

        for (int pipe = 0; pipe < 2; pipe++) {
            split.absorb(network.splitOff(100), 100);
        }

        assertEquals(200, network.mixture.getVolume());
        assertEquals(200, split.mixture.getVolume());
        assertEquals(pressure, split.mixture.getPressure(), pressure * 1e-6);

        // The pipe is replaced, and the two networks merge again.
        network.absorb(broken, 100);

        for (int pipe = 0; pipe < 2; pipe++) {
            network.absorb(split.splitOff(100), 100);
        }

        assertEquals(500, network.mixture.getVolume());
        assertEquals(amount, network.mixture.getTotalAmount());
        assertEquals(energy, network.mixture.getEnergy());
    }

    @Test
    void copyShareLeavesTheVolumeUnchanged() {
        AttachedVolume pipes = filled(400, 40_000_000L, 300);
        long amount = pipes.mixture.getTotalAmount();

        GasMixture saved = pipes.copyShare(100);

        assertEquals(amount, pipes.mixture.getTotalAmount());
        assertEquals(amount / 4, saved.getTotalAmount(), 2);
    }

    @Test
    void attachedVolumesTickThroughLinksAndCleanUpWhenRemoved() {
        GasNetwork network = new GasNetwork();
        AttachedVolume tank = filled(1000, 400_000_000L, 300);
        AttachedVolume duct = filled(100, 4_000_000L, 300);

        network.addVolume(tank);
        network.addVolume(duct);
        network.addBorder(tank, duct, new OpeningPhysics(0.01), null, null);

        NetworkTick ticker = new NetworkTick();

        for (int tick = 0; tick < 1_000_000 && !network.getAwakeVolumes().isEmpty(); tick++) {
            ticker.run(network, null);
        }

        assertEquals(tank.mixture.getPressure(), duct.mixture.getPressure(), tank.mixture.getPressure() * 1e-3);

        network.removeVolume(duct);

        assertEquals(0, tank.getNeighbourCount());
        assertEquals(0, network.getBorders().size());
        assertTrue(network.getAwakeVolumes().contains(tank), "losing a border wakes the volume on the other side");
    }

    private static AttachedVolume filled(long litres, long nitrogen, double temperature) {
        AttachedVolume volume = new AttachedVolume(litres);

        volume.mixture.add(Gases.NITROGEN, nitrogen, GasMixture.getIdealEnergy(Gases.NITROGEN, nitrogen, temperature));

        return volume;
    }
}
