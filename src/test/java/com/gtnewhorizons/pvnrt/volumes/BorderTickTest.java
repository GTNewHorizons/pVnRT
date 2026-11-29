package com.gtnewhorizons.pvnrt.volumes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import net.minecraftforge.common.util.ForgeDirection;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.api.GasStash;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

class BorderTickTest {

    @BeforeAll
    static void registerGases() {
        Gases.init();
    }

    @Test
    void linksOnlyVolumesWithMatchingOpenFaces() {
        GasSection lower = new GasSection();
        GasSection upper = new GasSection();

        GasVolume open = volume(lower, 4096_000);
        GasVolume sealed = volume(lower, 1000);
        GasVolume above = volume(upper, 4096_000);

        open.sideMasks[ForgeDirection.UP.ordinal()][0] = 0b1111;
        above.sideMasks[ForgeDirection.DOWN.ordinal()][0] = 0b0110;

        GasNetwork network = new GasNetwork();

        SectionAdjacency.link(network, lower, new SectionPos(0, 0, 0), upper, ForgeDirection.UP);

        assertEquals(1, network.getBorders().size());
        assertEquals(2, ((OpeningPhysics) network.getBorders().iterator().next().getPhysics()).getArea());
        assertEquals(1, open.getNeighbourCount());
        assertEquals(0, sealed.getNeighbourCount());
        assertEquals(1, above.getNeighbourCount());
    }

    @Test
    void chainConservesGasAndEnergyAndSettles() {
        GasSection a = new GasSection();
        GasSection b = new GasSection();
        GasSection c = new GasSection();

        GasVolume tank = volume(a, 1000);
        GasVolume middle = volume(b, 64_000);
        GasVolume room = volume(c, 4096_000);

        tank.mixture.add(Gases.NITROGEN, 4_000_000_000L, GasMixture.getIdealEnergy(Gases.NITROGEN, 4_000_000_000L, 300));
        room.mixture.add(Gases.HELIUM, 100_000_000L, GasMixture.getIdealEnergy(Gases.HELIUM, 100_000_000L, 300));

        open(tank, ForgeDirection.EAST);
        open(middle, ForgeDirection.WEST);
        open(middle, ForgeDirection.EAST);
        open(room, ForgeDirection.WEST);

        List<GasVolume> volumes = List.of(tank, middle, room);
        long totalAmount = totalAmount(volumes);
        long totalEnergy = totalEnergy(volumes);
        GasNetwork network = link(a, b, c);
        NetworkTick ticker = new NetworkTick();

        for (int tick = 0; tick < 20_000; tick++) {
            ticker.run(network, null);

            assertEquals(totalAmount, totalAmount(volumes));
            assertEquals(totalEnergy, totalEnergy(volumes));

            for (GasVolume volume : volumes) {
                for (int i = 0; i < volume.mixture.getSpeciesCount(); i++) {
                    assertTrue(volume.mixture.getAmount(i) > 0);
                }
            }
        }

        double pressure = room.mixture.getPressure();

        assertEquals(pressure, tank.mixture.getPressure(), pressure * 1e-3);
        assertEquals(pressure, middle.mixture.getPressure(), pressure * 1e-3);

        double heliumFraction = (double) room.mixture.getAmount(Gases.HELIUM) / room.mixture.getTotalAmount();
        double tankHeliumFraction = (double) tank.mixture.getAmount(Gases.HELIUM) / tank.mixture.getTotalAmount();

        assertEquals(heliumFraction, tankHeliumFraction, 1e-3);
    }

    @Test
    void removingASectionRemovesItsBordersFromNeighbours() {
        GasSection a = new GasSection();
        GasSection b = new GasSection();
        GasSection c = new GasSection();

        GasVolume first = volume(a, 1000);
        GasVolume middle = volume(b, 1000);
        GasVolume last = volume(c, 1000);

        open(first, ForgeDirection.EAST);
        open(middle, ForgeDirection.WEST);
        open(middle, ForgeDirection.EAST);
        open(last, ForgeDirection.WEST);

        GasNetwork network = link(a, b, c);

        assertEquals(2, network.getBorders().size());

        network.removeSection(b);

        assertEquals(0, network.getBorders().size());
        assertEquals(0, first.getNeighbourCount());
        assertEquals(0, last.getNeighbourCount());
        assertEquals(2, network.getVolumes().size());
    }

    @Test
    void settledNetworkSleepsAndWakesWhenChanged() {
        GasSection a = new GasSection();
        GasSection b = new GasSection();
        GasSection c = new GasSection();

        GasVolume first = volume(a, 1000);
        GasVolume middle = volume(b, 1000);
        GasVolume last = volume(c, 1000);

        for (GasVolume volume : List.of(first, middle, last)) {
            volume.mixture.add(Gases.NITROGEN, 40_000_000L, GasMixture.getIdealEnergy(Gases.NITROGEN, 40_000_000L, 300));
        }

        open(first, ForgeDirection.EAST);
        open(middle, ForgeDirection.WEST);
        open(middle, ForgeDirection.EAST);
        open(last, ForgeDirection.WEST);

        GasNetwork network = link(a, b, c);
        NetworkTick ticker = new NetworkTick();

        ticker.run(network, null);

        assertTrue(network.getAwakeVolumes().isEmpty(), "identical volumes are already balanced");

        first.absorb(GasStash.create(Gases.CARBON_DIOXIDE, 1_000_000L, 300).getMixture());

        assertEquals(1, network.getAwakeVolumes().size());

        ticker.run(network, null);

        assertTrue(network.getAwakeVolumes().contains(middle), "gas reaching a sleeping neighbour wakes it");

        int ticks = 0;

        while (!network.getAwakeVolumes().isEmpty() && ticks < 1_000_000) {
            ticker.run(network, null);
            ticks++;
        }

        assertTrue(network.getAwakeVolumes().isEmpty(), "settles again after " + ticks + " ticks");
        assertTrue(last.mixture.getAmount(Gases.CARBON_DIOXIDE) > 0, "carbon dioxide spread to the far end");
    }

    @Test
    void smoothedBulkFlowFollowsFlowAndDropsToZeroWhenSettled() {
        GasSection a = new GasSection();
        GasSection b = new GasSection();
        GasSection c = new GasSection();

        GasVolume tank = volume(a, 1000);
        GasVolume middle = volume(b, 1000);
        GasVolume room = volume(c, 1000);

        tank.mixture.add(Gases.NITROGEN, 400_000_000L, GasMixture.getIdealEnergy(Gases.NITROGEN, 400_000_000L, 300));
        room.mixture.add(Gases.NITROGEN, 40_000_000L, GasMixture.getIdealEnergy(Gases.NITROGEN, 40_000_000L, 300));

        open(tank, ForgeDirection.EAST);
        open(middle, ForgeDirection.WEST);
        open(middle, ForgeDirection.EAST);
        open(room, ForgeDirection.WEST);

        GasNetwork network = link(a, b, c);
        NetworkTick ticker = new NetworkTick();
        VolumeBorder fromTank = tank.borders.get(0);

        ticker.run(network, null);

        assertTrue(fromTank.getSmoothedBulkFlow() > 0, "gas flows out of the tank, the first side");
        assertEquals(ForgeDirection.EAST, fromTank.getSide());
        assertEquals(0xFFFF, fromTank.getFaceBits(0));

        while (!network.getAwakeVolumes().isEmpty()) {
            ticker.run(network, null);
        }

        for (VolumeBorder border : network.getBorders()) {
            assertEquals(0, border.getSmoothedBulkFlow());
        }
    }

    private static GasNetwork link(GasSection a, GasSection b, GasSection c) {
        GasNetwork network = new GasNetwork();

        network.addSection(a, 0, 0);
        network.addSection(b, 0, 0);
        network.addSection(c, 0, 0);

        SectionAdjacency.link(network, a, new SectionPos(0, 0, 0), b, ForgeDirection.EAST);
        SectionAdjacency.link(network, b, new SectionPos(1, 0, 0), c, ForgeDirection.EAST);

        return network;
    }

    private static GasVolume volume(GasSection section, long litres) {
        GasVolume volume = new GasVolume();

        volume.mixture.setVolume(litres);
        section.volumes.add(volume);

        return volume;
    }

    private static void open(GasVolume volume, ForgeDirection side) {
        volume.sideMasks[side.ordinal()][0] = 0xFFFF;
    }

    private static long totalAmount(List<GasVolume> volumes) {
        return volumes.stream().mapToLong(volume -> volume.mixture.getTotalAmount()).sum();
    }

    private static long totalEnergy(List<GasVolume> volumes) {
        return volumes.stream().mapToLong(volume -> volume.mixture.getEnergy()).sum();
    }
}
