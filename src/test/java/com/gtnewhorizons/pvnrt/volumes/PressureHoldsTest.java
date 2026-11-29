package com.gtnewhorizons.pvnrt.volumes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraftforge.common.util.ForgeDirection;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

class PressureHoldsTest {

    /// Roughly 1 atm in 1000 L at 300 K.
    private static final long ONE_ATMOSPHERE = 40_600_000L;

    @BeforeAll
    static void registerGases() {
        Gases.init();
    }

    @Test
    void openingAPressurisedRoomHoldsTheSection() {
        GasSection old = roomAndOutside(4, 1);

        ObjectArrayList<PressureHolds.Split> splits = PressureHolds.findSplits(old, merged());

        assertEquals(1, splits.size());

        PressureHolds.Split split = splits.get(0);

        assertEquals(0, split.high(), "the room has the higher pressure");
        assertEquals(1, split.others().size());
        assertEquals(1, split.others().getInt(0));
        assertEquals(1, split.opened().size());
        assertEquals(50, split.opened().getInt(0));
    }

    @Test
    void closePressuresMergeStraightAway() {
        GasSection old = roomAndOutside(1.03, 1);

        assertTrue(PressureHolds.findSplits(old, merged()).isEmpty());
    }

    @Test
    void heldRoomVentsThroughTheHoleUntilItCanMerge() {
        GasSection old = roomAndOutside(4, 1);
        GasNetwork network = new GasNetwork();

        network.addSection(old, 0, 0);

        PressureHolds.hold(network, old, new SectionPos(0, 0, 0), PressureHolds.findSplits(old, merged()));

        assertEquals(1, old.holeLinks.size());

        VolumeBorder link = old.holeLinks.get(0);
        HoleSite hole = link.getHole();

        assertNotNull(hole);
        assertEquals(2, hole.x());
        assertEquals(0, hole.y());
        assertEquals(3, hole.z());
        assertEquals(ForgeDirection.EAST, hole.side(), "the hole leads from the room into the outside air");
        assertEquals(1, ((OpeningPhysics) link.getPhysics()).getArea());

        GasMixture room = old.volumes.get(0).mixture;
        double roomPressure = room.getPressure();
        NetworkTick ticker = new NetworkTick();

        ticker.run(network, null);

        assertTrue(room.getPressure() < roomPressure, "gas starts rushing out");
        assertFalse(PressureHolds.isSettled(old), "but not all at once");

        int ticks = 1;

        while (!PressureHolds.isSettled(old) && ticks < 10_000) {
            ticker.run(network, null);
            ticks++;
        }

        assertTrue(PressureHolds.isSettled(old), "settles after " + ticks + " ticks");
        assertTrue(ticks > 2, "takes more than a moment: " + ticks + " ticks");
        assertTrue(PressureHolds.findSplits(old, merged()).isEmpty(), "and can then merge");
        assertEquals(0, network.getLedger().check(network));
    }

    /// One layer of a section: a 32-block room at x < 2 at `roomAtmospheres`, a wall at x = 2, and 208 blocks of
    /// outside air at x > 2 at `outsideAtmospheres`. The wall block at z = 3 (voxel 50) is the one that gets broken.
    private static GasSection roomAndOutside(double roomAtmospheres, double outsideAtmospheres) {
        GasSection section = new GasSection();

        section.volumes.add(volume(32_000, Math.round(32 * ONE_ATMOSPHERE * roomAtmospheres)));
        section.volumes.add(volume(208_000, Math.round(208 * ONE_ATMOSPHERE * outsideAtmospheres)));

        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                if (x != 2) {
                    section.voxelVolumeIds[z << 4 | x] = (short) (x < 2 ? 1 : 2);
                }
            }
        }

        return section;
    }

    /// The same layer after the wall block at z = 3 is broken: the room and the outside are one volume.
    private static GasSection merged() {
        GasSection section = new GasSection();

        section.volumes.add(new GasVolume());

        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                if (x != 2 || z == 3) {
                    section.voxelVolumeIds[z << 4 | x] = 1;
                }
            }
        }

        return section;
    }

    private static GasVolume volume(long litres, long nitrogen) {
        GasVolume volume = new GasVolume();

        volume.mixture.setVolume(litres);
        volume.mixture.add(Gases.NITROGEN, nitrogen, GasMixture.getIdealEnergy(Gases.NITROGEN, nitrogen, 300));

        return volume;
    }
}
