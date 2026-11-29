package com.gtnewhorizons.pvnrt.volumes;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.thermo.GasFlow;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasUnits;

/// Works out what passes across a [VolumeBorder] this tick: bulk flow, diffusion of each gas, and heat conduction.
///
/// Only reads the two mixtures, so borders can be computed in any order or in parallel. Assumptions: both mixtures have
/// been solved this tick (so reading them doesn't write their memoized state), and both volumes' borders are complete
/// (so neighbour counts are final).
public final class BorderFlows {

    private BorderFlows() { }

    /// Borders whose two sides differ by less than this fraction in pressure, temperature and each gas's concentration
    /// count as balanced and aren't computed. Once all of a volume's borders are balanced it sleeps until something
    /// changes it. Relative per gas, so trace gases like pollutants keep spreading while their own concentrations differ.
    public static final double SLEEP_THRESHOLD = 1e-4;

    /// Replaces the border's flows with this tick's.
    public static void compute(@NotNull VolumeBorder border) {
        border.clearFlows();

        GasMixture first = border.getFirst().mixture;
        GasMixture second = border.getSecond().mixture;

        if (first.isEmpty() && second.isEmpty()) return;

        int sharedFaces = border.getSharedFaces();
        int neighbourCount = Math.max(border.getFirst().getNeighbourCount(), border.getSecond().getNeighbourCount());

        addBulkFlow(border, first, second, sharedFaces, neighbourCount);
        addDiffusion(border, first, second, sharedFaces, neighbourCount);

        border.addEnergy(GasFlow.getConduction(first, second, sharedFaces, neighbourCount));
    }

    /// Whether the border's two sides are close enough to equal to skip it: see [#SLEEP_THRESHOLD]. Depends only on the
    /// two mixtures, not on how fast gas moves between them, so slow processes like diffusion still run to completion.
    /// Assumption: both mixtures have been solved this tick.
    public static boolean isBalanced(@NotNull VolumeBorder border) {
        GasMixture first = border.getFirst().mixture;
        GasMixture second = border.getSecond().mixture;

        if (first.isEmpty() && second.isEmpty()) return true;
        if (first.isEmpty() || second.isEmpty()) return false;

        if (!isClose(first.getPressure(), second.getPressure())) return false;
        if (!isClose(first.getTemperature(), second.getTemperature())) return false;

        for (int i = 0; i < first.getSpeciesCount(); i++) {
            if (!isClose(getConcentration(first, first.getGas(i)), getConcentration(second, first.getGas(i)))) {
                return false;
            }
        }

        for (int i = 0; i < second.getSpeciesCount(); i++) {
            if (first.getAmount(second.getGas(i)) == 0) return false;
        }

        return true;
    }

    private static boolean isClose(double a, double b) {
        return Math.abs(a - b) <= SLEEP_THRESHOLD * Math.max(Math.abs(a), Math.abs(b));
    }

    /// Micromoles per litre.
    private static double getConcentration(GasMixture mixture, Gas gas) {
        return (double) mixture.getAmount(gas) / mixture.getVolume();
    }

    /// Moves gas in the source's proportions, carrying the source's enthalpy.
    private static void addBulkFlow(VolumeBorder border, GasMixture first, GasMixture second, int sharedFaces,
                                    int neighbourCount) {
        long flow = GasFlow.getBulkFlow(first, second, sharedFaces, neighbourCount);

        if (flow == 0) return;

        GasMixture source = flow > 0 ? first : second;
        long sign = Long.signum(flow);
        double fraction = (double) Math.abs(flow) / source.getTotalAmount();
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
    }

    private static void addDiffusion(VolumeBorder border, GasMixture first, GasMixture second, int sharedFaces,
                                     int neighbourCount) {
        for (int i = 0; i < first.getSpeciesCount(); i++) {
            addSpeciesDiffusion(border, first.getGas(i), first, second, sharedFaces, neighbourCount);
        }

        for (int i = 0; i < second.getSpeciesCount(); i++) {
            Gas gas = second.getGas(i);

            if (first.getAmount(gas) == 0) {
                addSpeciesDiffusion(border, gas, first, second, sharedFaces, neighbourCount);
            }
        }
    }

    private static void addSpeciesDiffusion(VolumeBorder border, Gas gas, GasMixture first, GasMixture second,
                                            int sharedFaces, int neighbourCount) {
        long flow = GasFlow.getDiffusion(first, second, gas, sharedFaces, neighbourCount);

        if (flow == 0) return;

        GasMixture source = flow > 0 ? first : second;
        long sign = Long.signum(flow);
        long amount = Math.min(Math.abs(flow), GasFlow.getOutflowBudget(source.getAmount(gas), neighbourCount));

        if (amount == 0) return;

        border.addFlow(gas, sign * amount);
        border.addEnergy(sign * GasUnits.toMillijoules(GasUnits.toMoles(amount) * source.getSpeciesMolarEnergy(gas)));
    }
}
