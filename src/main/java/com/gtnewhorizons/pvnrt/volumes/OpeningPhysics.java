package com.gtnewhorizons.pvnrt.volumes;

import javax.annotation.Nonnegative;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.thermo.GasFlow;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasUnits;

/// An opening gas passes freely through, like the shared faces between two sections or a duct joining two machines:
/// bulk flow driven by pressure, diffusion of each gas driven by concentration, and heat conduction.
public class OpeningPhysics implements BorderPhysics {

    private final double area;

    /// `area` in m². A block face is 1 m².
    public OpeningPhysics(@Nonnegative double area) {
        this.area = area;
    }

    /// m².
    public double getArea() {
        return area;
    }

    /// Balanced when pressure, temperature and each gas's concentration match: see [BorderPhysics#SLEEP_THRESHOLD].
    /// Depends only on the two mixtures, not on how fast gas moves between them, so slow processes like diffusion still
    /// run to completion, and relative per gas, so trace gases like pollutants keep spreading.
    @Override
    public boolean isBalanced(@NotNull VolumeBorder border) {
        GasMixture first = border.getFirst().mixture;
        GasMixture second = border.getSecond().mixture;

        if (first.isEmpty() && second.isEmpty()) return true;
        if (first.isEmpty() || second.isEmpty()) return false;

        if (!BorderPhysics.isClose(first.getPressure(), second.getPressure())) return false;
        if (!BorderPhysics.isClose(first.getTemperature(), second.getTemperature())) return false;

        for (int i = 0; i < first.getSpeciesCount(); i++) {
            Gas gas = first.getGas(i);

            if (!BorderPhysics.isClose(getConcentration(first, gas), getConcentration(second, gas))) return false;
        }

        for (int i = 0; i < second.getSpeciesCount(); i++) {
            if (first.getAmount(second.getGas(i)) == 0) return false;
        }

        return true;
    }

    @Override
    public void compute(@NotNull VolumeBorder border, int neighbourCount) {
        GasMixture first = border.getFirst().mixture;
        GasMixture second = border.getSecond().mixture;

        if (first.isEmpty() && second.isEmpty()) return;

        addBulkFlow(border, first, second, neighbourCount);
        addDiffusion(border, first, second, neighbourCount);

        border.addEnergy(GasFlow.getHeatFlow(first, second, GasFlow.OPENING_HEAT_TRANSFER * area, neighbourCount));
    }

    /// Micromoles per litre.
    private static double getConcentration(GasMixture mixture, Gas gas) {
        return (double) mixture.getAmount(gas) / mixture.getVolume();
    }

    private void addBulkFlow(VolumeBorder border, GasMixture first, GasMixture second, int neighbourCount) {
        long flow = GasFlow.getBulkFlow(first, second, area, neighbourCount);

        if (flow == 0) return;

        BulkTransfer.move(border, flow > 0 ? first : second, Long.signum(flow), Math.abs(flow), neighbourCount);
    }

    private void addDiffusion(VolumeBorder border, GasMixture first, GasMixture second, int neighbourCount) {
        for (int i = 0; i < first.getSpeciesCount(); i++) {
            addSpeciesDiffusion(border, first.getGas(i), first, second, neighbourCount);
        }

        for (int i = 0; i < second.getSpeciesCount(); i++) {
            Gas gas = second.getGas(i);

            if (first.getAmount(gas) == 0) {
                addSpeciesDiffusion(border, gas, first, second, neighbourCount);
            }
        }
    }

    private void addSpeciesDiffusion(VolumeBorder border, Gas gas, GasMixture first, GasMixture second,
                                     int neighbourCount) {
        long flow = GasFlow.getDiffusion(first, second, gas, area, neighbourCount);

        if (flow == 0) return;

        GasMixture source = flow > 0 ? first : second;
        long sign = Long.signum(flow);
        long amount = Math.min(Math.abs(flow), GasFlow.getOutflowBudget(source.getAmount(gas), neighbourCount));

        if (amount == 0) return;

        border.addFlow(gas, sign * amount);
        border.addEnergy(sign * GasUnits.toMillijoules(GasUnits.toMoles(amount) * source.getSpeciesMolarEnergy(gas)));
    }
}
