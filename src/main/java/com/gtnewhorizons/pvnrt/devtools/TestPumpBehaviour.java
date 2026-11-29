package com.gtnewhorizons.pvnrt.devtools;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.api.GasState;
import com.gtnewhorizons.pvnrt.api.PumpBehaviour;

/// A linear pump curve, `Q = Q_max · throttle · (1 − ΔP / ΔP_max)`, switchable between a fan (lots of flow, little
/// pressure) and a compressor (little flow, lots of pressure, and a check valve).
///
/// Its fields are written by the test fan's tile entity on the server thread and read on the gas thread, hence
/// volatile.
final class TestPumpBehaviour implements PumpBehaviour {

    volatile boolean compressor;
    volatile double throttle;

    @Override
    public double getFlow(@NotNull GasState inlet, @NotNull GasState outlet) {
        double maxFlow = compressor ? 0.2 : 2;
        double maxPressureRise = compressor ? 2_000_000 : 2_000;
        double rise = outlet.getPressure() - inlet.getPressure();
        double flow = maxFlow * throttle * (1 - rise / maxPressureRise);

        return compressor ? Math.max(flow, 0) : flow;
    }

    @Override
    public double getEfficiency() {
        return compressor ? 0.75 : 0.5;
    }
}
