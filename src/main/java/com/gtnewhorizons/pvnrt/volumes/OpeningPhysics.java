package com.gtnewhorizons.pvnrt.volumes;

import javax.annotation.Nonnegative;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.thermo.GasFlow;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasUnits;

/// An opening gas passes freely through, like the shared faces between two sections or a duct joining two machines:
/// bulk flow driven by pressure, and mixing as air churns through it, which evens out temperature and composition.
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
    /// Depends only on the two mixtures, not on how fast gas moves between them, so slow processes still run to
    /// completion, and relative per gas, so trace gases like pollutants keep spreading.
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
        addMixing(border, first, second, neighbourCount);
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

    /// Adds the net effect of swapping [GasFlow#getMixingExchange] micromoles each way: each gas moves by the exchange
    /// times the difference in its mole fraction, and energy by the exchange times the difference in molar enthalpy.
    /// That's the same as moving the gas both ways, but sides that already match come out at exactly zero, so mixing
    /// never keeps a settled border awake with rounding noise.
    private void addMixing(VolumeBorder border, GasMixture first, GasMixture second, int neighbourCount) {
        long exchange = GasFlow.getMixingExchange(first, second, area, neighbourCount);

        if (exchange == 0) return;

        for (int i = 0; i < first.getSpeciesCount(); i++) {
            addSpeciesMixing(border, first.getGas(i), first, second, exchange, neighbourCount);
        }

        for (int i = 0; i < second.getSpeciesCount(); i++) {
            Gas gas = second.getGas(i);

            if (first.getAmount(gas) == 0) {
                addSpeciesMixing(border, gas, first, second, exchange, neighbourCount);
            }
        }

        double enthalpyDifference = first.getMolarEnthalpy() - second.getMolarEnthalpy();

        border.addEnergy(GasUnits.toMillijoules(GasUnits.toMoles(exchange) * enthalpyDifference));
    }

    private static void addSpeciesMixing(VolumeBorder border, Gas gas, GasMixture first, GasMixture second,
                                         long exchange, int neighbourCount) {
        double fractionDifference = (double) first.getAmount(gas) / first.getTotalAmount()
            - (double) second.getAmount(gas) / second.getTotalAmount();
        long net = Math.round(exchange * fractionDifference);

        if (net == 0) return;

        GasMixture source = net > 0 ? first : second;
        long amount = Math.min(Math.abs(net), GasFlow.getOutflowBudget(source.getAmount(gas), neighbourCount));

        if (amount > 0) {
            border.addFlow(gas, Long.signum(net) * amount);
        }
    }
}
