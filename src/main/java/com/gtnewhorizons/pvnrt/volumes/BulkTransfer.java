package com.gtnewhorizons.pvnrt.volumes;

import com.gtnewhorizons.pvnrt.thermo.GasFlow;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasUnits;

/// Adds bulk flow to a border: gas moving in the source's proportions, carrying the source's enthalpy.
final class BulkTransfer {

    private BulkTransfer() { }

    /// Adds up to `requested` micromoles of `source`'s gas to the border's flows, in the direction of `sign` (+1 from the
    /// first side to the second). Each gas is capped by [GasFlow#getOutflowBudget], so the source can't be overdrawn.
    /// Returns the micromoles actually moved. Requirement: `source` is the side gas flows out of, and isn't empty.
    static long move(VolumeBorder border, GasMixture source, long sign, long requested, int neighbourCount) {
        double fraction = (double) requested / source.getTotalAmount();
        long moved = 0;

        for (int i = 0; i < source.getSpeciesCount(); i++) {
            long amount = source.getAmount(i);
            long share = Math.min((long) (amount * fraction), GasFlow.getOutflowBudget(amount, neighbourCount));

            if (share == 0) continue;

            border.addFlow(source.getGas(i), sign * share);
            moved += share;
        }

        border.addEnergy(sign * GasUnits.toMillijoules(GasUnits.toMoles(moved) * source.getMolarEnthalpy()));
        border.setBulkFlow(sign * moved);

        return moved;
    }
}
