package com.gtnewhorizons.pvnrt.api;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;

/// A read-only view of a body of gas. Amounts are micromoles and volumes are litres; see
/// [com.gtnewhorizons.pvnrt.thermo.GasUnits] for conversions.
public interface GasState {

    /// Pa. 0 when empty.
    double getPressure();

    /// K. 0 when empty.
    double getTemperature();

    /// Micromoles of every gas together.
    long getTotalAmount();

    /// Micromoles of one gas.
    long getAmount(@NotNull Gas gas);

    /// Litres.
    long getVolume();

    boolean isEmpty();
}
