package com.gtnewhorizons.pvnrt.volumes;

import javax.annotation.Nonnegative;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.thermo.GasFlow;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

/// A wall that heat crosses but gas doesn't, like a pipe's wall between the gas inside and the air around it.
///
/// The conductance is UA in watts per kelvin: the wall's area times how readily heat crosses each m² of it. Thicker or
/// insulated walls have less, finned radiators more. Each tick moves `UA · ΔT / 20` joules, capped like conduction
/// through an opening so the two sides settle instead of overshooting.
public class ThermalPhysics implements BorderPhysics {

    private double conductance;

    public ThermalPhysics(@Nonnegative double conductance) {
        this.conductance = conductance;
    }

    /// W/K.
    public double getConductance() {
        return conductance;
    }

    /// Changes the conductance, for walls that change, like a radiator that only works while powered. Assumption:
    /// called on the server thread outside the gas tick. Wake the border's volumes afterwards, since a balanced border
    /// is only rechecked once something changes.
    public void setConductance(@Nonnegative double conductance) {
        this.conductance = conductance;
    }

    /// Balanced when the temperatures match, or when either side is empty and so has nothing to exchange heat with.
    @Override
    public boolean isBalanced(@NotNull VolumeBorder border) {
        GasMixture first = border.getFirst().mixture;
        GasMixture second = border.getSecond().mixture;

        if (first.isEmpty() || second.isEmpty()) return true;

        return BorderPhysics.isClose(first.getTemperature(), second.getTemperature());
    }

    @Override
    public void compute(@NotNull VolumeBorder border, int neighbourCount) {
        border.addEnergy(GasFlow.getHeatFlow(border.getFirst().mixture, border.getSecond().mixture, conductance,
            neighbourCount));
    }
}
