package com.gtnewhorizons.pvnrt.volumes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.api.GasState;
import com.gtnewhorizons.pvnrt.api.PumpBehaviour;
import com.gtnewhorizons.pvnrt.atmosphere.Atmosphere;
import com.gtnewhorizons.pvnrt.atmosphere.BaselineAtmosphere;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

class WorldLinksTest {

    @BeforeAll
    static void registerGases() {
        Gases.init();
    }

    private final GasNetwork network = new GasNetwork();
    private final Map<String, Object> world = new HashMap<>();
    private final BlockTargets.GasAtBlock lookup = (x, y, z) -> world.get(x + "," + y + "," + z);

    @Test
    void openBlockGetsTheWholeLink() {
        GasVolume room = worldVolume();
        AttachedVolume duct = attached(100);
        WorldLinks links = links(BaselineAtmosphere.earth());

        place(room, 5, 5, 5);

        WorldLink link = links.add(lookup, duct, 5, 5, 5, LinkSpec.opening(0.01), false);

        assertEquals(1, link.borders.size());

        VolumeBorder border = link.borders.get(0);

        assertSame(duct, border.getFirst());
        assertSame(room, border.getSecond());
        assertEquals(0.01, ((OpeningPhysics) border.getPhysics()).getArea(), 1e-12);
    }

    @Test
    void solidBlockSharesTheLinkBetweenTheGasBesideIt() {
        GasVolume big = worldVolume();
        GasVolume small = worldVolume();
        AttachedVolume pipe = attached(20);
        WorldLinks links = links(BaselineAtmosphere.earth());

        place(big, 5, 4, 5);
        place(big, 5, 6, 5);
        place(big, 5, 5, 4);
        place(big, 5, 5, 6);
        place(small, 4, 5, 5);
        place(small, 6, 5, 5);

        WorldLink link = links.add(lookup, pipe, 5, 5, 5, LinkSpec.thermal(30), false);

        assertEquals(2, link.borders.size());

        for (VolumeBorder border : link.borders) {
            double conductance = ((ThermalPhysics) border.getPhysics()).getConductance();

            assertEquals(border.getSecond() == big ? 20 : 10, conductance, 1e-9);
        }
    }

    @Test
    void enclosedLinkHasNoBorders() {
        WorldLinks links = links(BaselineAtmosphere.earth());
        WorldLink link = links.add(lookup, attached(20), 5, 5, 5, LinkSpec.thermal(30), false);

        assertEquals(0, link.borders.size());
        assertEquals(0, network.getBorders().size());
    }

    @Test
    void resolvingAgainReplacesBordersAndRemovingCleansUp() {
        GasVolume room = worldVolume();
        WorldLinks links = links(BaselineAtmosphere.earth());

        place(room, 5, 5, 5);

        WorldLink link = links.add(lookup, attached(100), 5, 5, 5, LinkSpec.opening(0.01), false);

        links.resolve(lookup, link);
        links.resolve(lookup, link);

        assertEquals(1, network.getBorders().size());
        assertEquals(1, room.getNeighbourCount());

        links.remove(link);

        assertEquals(0, network.getBorders().size());
        assertEquals(0, room.getNeighbourCount());
    }

    @Test
    void fanDrawingFromTheSkyFillsTheTankAndTellsTheAtmosphere() {
        RecordingAtmosphere atmosphere = new RecordingAtmosphere();
        WorldLinks links = links(atmosphere);
        AttachedVolume tank = attached(1000);

        world.put("5,100,5", new SectionPos(0, 6, 0));

        LinkSpec fan = LinkSpec.pump(new Fan());

        ((LinkSpec.Pump) fan).budget().add(1_000_000_000L);
        links.add(lookup, tank, 5, 100, 5, fan, true);

        NetworkTick ticker = new NetworkTick();

        for (int tick = 0; tick < 200; tick++) {
            ticker.run(network, null);
        }

        long drawn = tank.mixture.getAmount(Gases.NITROGEN);

        assertTrue(drawn > 0);
        assertEquals(-drawn, atmosphere.nitrogen, "the atmosphere records the air drawn out of it");
    }

    private WorldLinks links(Atmosphere atmosphere) {
        return new WorldLinks(network, new BlockTargets(network, atmosphere));
    }

    private GasVolume worldVolume() {
        GasVolume volume = new GasVolume();

        volume.mixture.setVolume(4096_000);
        volume.mixture.add(Gases.NITROGEN, 160_000_000_000L,
            GasMixture.getIdealEnergy(Gases.NITROGEN, 160_000_000_000L, 300));
        network.addVolume(volume);

        return volume;
    }

    private AttachedVolume attached(long litres) {
        AttachedVolume volume = new AttachedVolume(litres);

        network.addVolume(volume);

        return volume;
    }

    private void place(GasVolume volume, int x, int y, int z) {
        world.put(x + "," + y + "," + z, volume);
    }

    /// Moves 1 mol/s until the outlet reaches 2 atm.
    private static final class Fan implements PumpBehaviour {

        @Override
        public double getFlow(GasState inlet, GasState outlet) {
            return outlet.getPressure() < 2 * 101325 ? 1 : 0;
        }

        @Override
        public double getEfficiency() {
            return 0.5;
        }
    }

    /// Clean air that keeps a signed total of the nitrogen that crosses into it.
    private static final class RecordingAtmosphere implements Atmosphere {

        private final BaselineAtmosphere air = BaselineAtmosphere.earth();
        long nitrogen;

        @Override
        public GasMixture getAir(int chunkX, int sectionY, int chunkZ) {
            return air.getAir(chunkX, sectionY, chunkZ);
        }

        @Override
        public void absorb(int chunkX, int sectionY, int chunkZ, VolumeBorder border, int sign) {
            for (int i = 0; i < border.getFlowCount(); i++) {
                if (border.getFlowGas(i) == Gases.NITROGEN) {
                    nitrogen += sign * border.getFlowAmount(i);
                }
            }
        }
    }
}
