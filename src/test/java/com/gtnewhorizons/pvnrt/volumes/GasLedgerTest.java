package com.gtnewhorizons.pvnrt.volumes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.api.GasStash;
import com.gtnewhorizons.pvnrt.api.GasState;
import com.gtnewhorizons.pvnrt.api.PumpBehaviour;
import com.gtnewhorizons.pvnrt.atmosphere.BaselineAtmosphere;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

class GasLedgerTest {

    @BeforeAll
    static void registerGases() {
        Gases.init();
    }

    private final GasWorldState state = new GasWorldState(BaselineAtmosphere.earth());
    private final GasNetwork network = state.network;
    private final Map<String, Object> world = new HashMap<>();
    private final BlockTargets.GasAtBlock lookup = (x, y, z) -> world.get(x + "," + y + "," + z);

    @Test
    void ledgerIsEnabledInTests() {
        assertTrue(GasLedger.ENABLED);
        assertNotNull(network.getLedger());
    }

    @Test
    void everyLegitimateOperationBalances() {
        GasVolume room = worldVolume(4096_000, 160_000_000_000L, 290);
        AttachedVolume tank = new AttachedVolume(1000);
        AttachedVolume duct = new AttachedVolume(100);

        network.addVolume(tank);
        network.addVolume(duct);
        world.put("0,64,0", room);
        world.put("0,200,0", new SectionPos(0, 12, 0));

        tank.absorb(GasStash.create(Gases.CARBON_DIOXIDE, 400_000_000L, 500).getMixture(), 0);
        network.addBorder(tank, duct, new OpeningPhysics(0.01), null, null);
        state.worldLinks.add(lookup, duct, 0, 64, 0, LinkSpec.thermal(30), false);

        LinkSpec exhaust = LinkSpec.pump(new ConstantFlow(0.5));

        ((LinkSpec.Pump) exhaust).budget().add(100_000_000L);
        state.worldLinks.add(lookup, tank, 0, 200, 0, exhaust, false);

        NetworkTick ticker = new NetworkTick();

        for (int tick = 0; tick < 200; tick++) {
            ticker.run(network, null);
        }

        GasMixture caught = tank.extract(Gases.CARBON_DIOXIDE, 1_000_000L);
        GasMixture pipe = tank.splitOff(100);

        duct.absorb(pipe, 100);
        state.vent(lookup, 0, 64, 0, caught);
        network.removeVolume(duct);

        for (int tick = 0; tick < 50; tick++) {
            ticker.run(network, null);
        }

        GasLedger ledger = network.getLedger();

        assertEquals(0, ledger.getMismatches());
        assertEquals(0, ledger.check(network));
        assertTrue(ledger.getPumpWork() > 0 || ledger.getFromSky() != 0, "the pump and the sky were both involved");
    }

    @Test
    void ledgerCatchesEnergyAppearingFromNowhere() {
        GasVolume room = worldVolume(1000, 40_000_000L, 300);

        room.mixture.addEnergy(12_345);

        assertEquals(12_345, network.getLedger().check(network));
        assertEquals(0, network.getLedger().check(network), "it resynchronizes after reporting");
    }

    @Test
    void ventingSharesGasAndEnclosedVentsAreCountedAsDiscarded() {
        GasVolume left = worldVolume(1000, 40_000_000L, 300);
        GasVolume right = worldVolume(1000, 40_000_000L, 300);

        world.put("4,5,5", left);
        world.put("6,5,5", right);
        world.put("5,5,4", right);

        GasMixture vented = GasStash.create(Gases.CARBON_DIOXIDE, 3_000_000L, 300).getMixture();

        state.vent(lookup, 5, 5, 5, vented);

        assertTrue(vented.isEmpty());
        assertEquals(3_000_000L, left.mixture.getAmount(Gases.CARBON_DIOXIDE)
            + right.mixture.getAmount(Gases.CARBON_DIOXIDE));
        assertEquals(2_000_000L, right.mixture.getAmount(Gases.CARBON_DIOXIDE), 1);

        long discarded = GasLedger.getDiscarded();
        GasMixture trapped = GasStash.create(Gases.CARBON_DIOXIDE, 1_000_000L, 300).getMixture();
        long energy = trapped.getEnergy();

        state.vent(lookup, 50, 50, 50, trapped);

        assertEquals(discarded + energy, GasLedger.getDiscarded());
        assertEquals(0, network.getLedger().check(network));
    }

    @Test
    void heatingSharesHeatSkipsSkyAndBalances() {
        GasVolume room = worldVolume(1000, 40_000_000L, 300);

        world.put("4,5,5", room);
        world.put("6,5,5", room);
        world.put("5,6,5", new SectionPos(0, 0, 0));

        long applied = state.heat(lookup, 5, 5, 5, 3_000_000L, 20);

        assertEquals(2_000_000L, applied, 1);
        assertTrue(room.mixture.getTemperature() > 300);
        assertEquals(0, network.getLedger().check(network));
    }

    @Test
    void coolingStopsAtTheFloor() {
        GasVolume room = worldVolume(1000, 40_000_000L, 300);

        world.put("0,0,0", room);

        state.heat(lookup, 0, 0, 0, -Long.MAX_VALUE / 4, 100);

        assertEquals(100, room.mixture.getTemperature(), 2);

        state.heat(lookup, 0, 0, 0, -1_000_000_000L, 100);

        assertEquals(100, room.mixture.getTemperature(), 2);
        assertEquals(0, network.getLedger().check(network));
    }

    private GasVolume worldVolume(long litres, long nitrogen, double temperature) {
        GasVolume volume = new GasVolume();

        volume.mixture.setVolume(litres);
        volume.mixture.add(Gases.NITROGEN, nitrogen, GasMixture.getIdealEnergy(Gases.NITROGEN, nitrogen, temperature));
        network.addVolume(volume);

        return volume;
    }

    private record ConstantFlow(double molesPerSecond) implements PumpBehaviour {

        @Override
        public double getFlow(GasState inlet, GasState outlet) {
            return molesPerSecond;
        }

        @Override
        public double getEfficiency() {
            return 0.6;
        }
    }
}
