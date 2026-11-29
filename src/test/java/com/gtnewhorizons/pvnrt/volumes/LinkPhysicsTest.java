package com.gtnewhorizons.pvnrt.volumes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.api.GasState;
import com.gtnewhorizons.pvnrt.api.PumpBehaviour;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

class LinkPhysicsTest {

    /// Roughly 1 atm in 1000 L at 300 K.
    private static final long ONE_ATMOSPHERE = 40_600_000L;

    @BeforeAll
    static void registerGases() {
        Gases.init();
    }

    @Test
    void thermalWallEqualisesTemperatureWithoutMovingGas() {
        GasNetwork network = new GasNetwork();
        GasVolume hot = volume(network, 1000, ONE_ATMOSPHERE, 400);
        GasVolume cold = volume(network, 1000, ONE_ATMOSPHERE, 280);

        network.addBorder(hot, cold, new ThermalPhysics(5), null, null);

        long hotAmount = hot.mixture.getTotalAmount();
        long coldAmount = cold.mixture.getTotalAmount();
        long energy = hot.mixture.getEnergy() + cold.mixture.getEnergy();

        runUntilAsleep(network);

        assertEquals(hotAmount, hot.mixture.getTotalAmount());
        assertEquals(coldAmount, cold.mixture.getTotalAmount());
        assertEquals(energy, hot.mixture.getEnergy() + cold.mixture.getEnergy());
        assertEquals(hot.mixture.getTemperature(), cold.mixture.getTemperature(), 0.1);
    }

    @Test
    void pumpBuildsItsRatedPressureAndPaysForTheWork() {
        GasNetwork network = new GasNetwork();
        GasVolume inlet = volume(network, 1000, ONE_ATMOSPHERE, 300);
        GasVolume outlet = volume(network, 1000, ONE_ATMOSPHERE, 300);
        LinearPump pump = new LinearPump(1, 50_000, 0.7, true);
        VolumeBorder link = network.addBorder(inlet, outlet, new PumpPhysics(pump, plenty()), null, null);

        long amount = inlet.mixture.getTotalAmount() + outlet.mixture.getTotalAmount();
        long energy = inlet.mixture.getEnergy() + outlet.mixture.getEnergy();
        long work = 0;

        NetworkTick ticker = new NetworkTick();

        for (int tick = 0; tick < 2000; tick++) {
            ticker.run(network, null);
            work += link.getWork();
        }

        double rise = outlet.mixture.getPressure() - inlet.mixture.getPressure();

        assertEquals(50_000, rise, 1000, "settles near the curve's zero-flow pressure rise");
        assertEquals(amount, inlet.mixture.getTotalAmount() + outlet.mixture.getTotalAmount());
        assertEquals(energy + work, inlet.mixture.getEnergy() + outlet.mixture.getEnergy(),
            "the only energy added is the work the pump reports");
        assertTrue(work > 0);
        assertTrue(outlet.mixture.getTemperature() > inlet.mixture.getTemperature(), "compression heats the outlet");
    }

    @Test
    void checkValveStopsBackflow() {
        GasNetwork network = new GasNetwork();
        GasVolume inlet = volume(network, 1000, ONE_ATMOSPHERE, 300);
        GasVolume outlet = volume(network, 1000, 5 * ONE_ATMOSPHERE, 300);

        network.addBorder(inlet, outlet, new PumpPhysics(new LinearPump(1, 50_000, 0.7, false), plenty()), null, null);

        long inletAmount = inlet.mixture.getTotalAmount();

        runUntilAsleep(network);

        assertEquals(inletAmount, inlet.mixture.getTotalAmount());
    }

    @Test
    void stoppedPumpLetsTheNetworkSleep() {
        GasNetwork network = new GasNetwork();
        GasVolume inlet = volume(network, 1000, ONE_ATMOSPHERE, 300);
        GasVolume outlet = volume(network, 1000, ONE_ATMOSPHERE, 300);
        LinearPump pump = new LinearPump(1, 50_000, 0.7, true);

        network.addBorder(inlet, outlet, new PumpPhysics(pump, plenty()), null, null);

        NetworkTick ticker = new NetworkTick();

        for (int tick = 0; tick < 100; tick++) {
            ticker.run(network, null);
        }

        assertEquals(2, network.getAwakeVolumes().size(), "a running pump keeps its volumes awake");

        pump.throttle = 0;

        ticker.run(network, null);

        assertTrue(network.getAwakeVolumes().isEmpty());
    }

    @Test
    void pumpNeverDoesMoreWorkThanItWasPaidFor() {
        GasNetwork network = new GasNetwork();
        GasVolume inlet = volume(network, 1000, ONE_ATMOSPHERE, 300);
        GasVolume outlet = volume(network, 1000, 3 * ONE_ATMOSPHERE, 300);
        PumpBudget budget = new PumpBudget();
        VolumeBorder link = network.addBorder(inlet, outlet,
            new PumpPhysics(new LinearPump(10, 1_000_000, 0.7, false), budget), null, null);

        budget.add(5_000);

        long energy = inlet.mixture.getEnergy() + outlet.mixture.getEnergy();
        long outletAmount = outlet.mixture.getTotalAmount();
        long work = 0;

        NetworkTick ticker = new NetworkTick();

        for (int tick = 0; tick < 50; tick++) {
            ticker.run(network, null);
            work += link.getWork();
        }

        assertEquals(5_000 - budget.get(), work, "the work done is exactly what was spent");
        assertTrue(work <= 5_000);
        assertEquals(energy + work, inlet.mixture.getEnergy() + outlet.mixture.getEnergy());
        assertTrue(outlet.mixture.getTotalAmount() > outletAmount, "it pushed what it could afford");
    }

    @Test
    void unpaidPumpDoesNothingAgainstPressureButStillFlowsDownhill() {
        GasNetwork network = new GasNetwork();
        GasVolume high = volume(network, 1000, 3 * ONE_ATMOSPHERE, 300);
        GasVolume low = volume(network, 1000, ONE_ATMOSPHERE, 300);
        PumpBudget budget = new PumpBudget();

        network.addBorder(low, high, new PumpPhysics(new LinearPump(1, 1_000_000, 0.7, false), budget), null, null);

        long lowAmount = low.mixture.getTotalAmount();

        runUntilAsleep(network);

        assertEquals(lowAmount, low.mixture.getTotalAmount(), "pushing uphill needs a budget");

        GasNetwork downhill = new GasNetwork();
        GasVolume from = volume(downhill, 1000, 3 * ONE_ATMOSPHERE, 300);
        GasVolume to = volume(downhill, 1000, ONE_ATMOSPHERE, 300);
        long fromAmount = from.mixture.getTotalAmount();

        downhill.addBorder(from, to, new PumpPhysics(new LinearPump(1, 1_000_000, 0.7, false), new PumpBudget()), null,
            null);

        NetworkTick ticker = new NetworkTick();

        for (int tick = 0; tick < 20; tick++) {
            ticker.run(downhill, null);
        }

        assertTrue(from.mixture.getTotalAmount() < fromAmount, "flowing downhill takes no work");
    }

    private static PumpBudget plenty() {
        PumpBudget budget = new PumpBudget();

        budget.add(Long.MAX_VALUE / 2);

        return budget;
    }

    private static void runUntilAsleep(GasNetwork network) {
        NetworkTick ticker = new NetworkTick();

        for (int tick = 0; tick < 1_000_000 && !network.getAwakeVolumes().isEmpty(); tick++) {
            ticker.run(network, null);
        }

        assertTrue(network.getAwakeVolumes().isEmpty(), "settles");
    }

    private static GasVolume volume(GasNetwork network, long litres, long nitrogen, double temperature) {
        GasSection section = new GasSection();
        GasVolume volume = new GasVolume();

        volume.mixture.setVolume(litres);
        volume.mixture.add(Gases.NITROGEN, nitrogen, GasMixture.getIdealEnergy(Gases.NITROGEN, nitrogen, temperature));
        section.volumes.add(volume);
        network.addSection(section, 0, 0);

        return volume;
    }

    /// `Q = Q_max · throttle · (1 − ΔP / ΔP_max)`, optionally refusing to flow backwards.
    private static final class LinearPump implements PumpBehaviour {

        private final double maxFlow;
        private final double maxPressureRise;
        private final double efficiency;
        private final boolean allowsBackflow;
        volatile double throttle = 1;

        LinearPump(double maxFlow, double maxPressureRise, double efficiency, boolean allowsBackflow) {
            this.maxFlow = maxFlow;
            this.maxPressureRise = maxPressureRise;
            this.efficiency = efficiency;
            this.allowsBackflow = allowsBackflow;
        }

        @Override
        public double getFlow(GasState inlet, GasState outlet) {
            double rise = outlet.getPressure() - inlet.getPressure();
            double flow = maxFlow * throttle * (1 - rise / maxPressureRise);

            return allowsBackflow ? flow : Math.max(flow, 0);
        }

        @Override
        public double getEfficiency() {
            return efficiency;
        }
    }
}
