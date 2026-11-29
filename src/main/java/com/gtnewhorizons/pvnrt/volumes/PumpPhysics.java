package com.gtnewhorizons.pvnrt.volumes;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.api.PumpBehaviour;
import com.gtnewhorizons.pvnrt.thermo.GasFlow;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasUnits;

/// A pump driving gas from the border's first side (the inlet) to its second (the outlet), at a rate its
/// [PumpBehaviour] decides. The gas carries its enthalpy like any bulk flow.
///
/// Pushing gas into higher pressure takes the ideal compression work divided by the pump's efficiency. That work is
/// paid from the pump's [PumpBudget] before anything moves: the flow is cut to what the budget can pay for, the work is
/// taken out of the budget, and exactly that much is added to the outlet gas as heat. A pump can't create energy, and
/// one that can't afford to push against the pressure simply moves less. Gas flowing downhill, or pushed backwards when
/// a pump is overpowered, takes no work.
public class PumpPhysics implements BorderPhysics {

    /// Efficiencies are clamped to at least this, so a misbehaving pump can't ask for infinite work.
    private static final double MIN_EFFICIENCY = 0.01;

    private final PumpBehaviour behaviour;
    private final PumpBudget budget;

    public PumpPhysics(@NotNull PumpBehaviour behaviour, @NotNull PumpBudget budget) {
        this.behaviour = behaviour;
        this.budget = budget;
    }

    public @NotNull PumpBehaviour getBehaviour() {
        return behaviour;
    }

    public @NotNull PumpBudget getBudget() {
        return budget;
    }

    /// Never balanced: whether anything moves is up to the behaviour, so the pump is always computed while either side
    /// is awake. A pump with no flow has no flows, which lets its volumes sleep.
    @Override
    public boolean isBalanced(@NotNull VolumeBorder border) {
        return false;
    }

    @Override
    public void compute(@NotNull VolumeBorder border, int neighbourCount) {
        GasMixture inlet = border.getFirst().mixture;
        GasMixture outlet = border.getSecond().mixture;
        double flow = behaviour.getFlow(inlet, outlet);

        if (flow == 0 || !Double.isFinite(flow)) return;

        GasMixture source = flow > 0 ? inlet : outlet;

        if (source.isEmpty()) return;

        long requested = Math.round(GasFlow.getMicromolesPerTick(Math.abs(flow)));

        if (flow < 0) {
            BulkTransfer.move(border, source, -1, requested, neighbourCount);
            return;
        }

        double workPerMole = getWorkPerMole(inlet, outlet);

        if (workPerMole > 0) {
            requested = Math.min(requested, GasUnits.toMicromoles(GasUnits.toJoules(budget.get()) / workPerMole));
        }

        if (requested <= 0) return;

        long moved = BulkTransfer.move(border, source, 1, requested, neighbourCount);

        if (workPerMole > 0 && moved > 0) {
            long work = GasUnits.toMillijoules(GasUnits.toMoles(moved) * workPerMole);

            border.setWork(budget.spend(work));
        }
    }

    /// Joules per mole to push the inlet's gas up to the outlet's pressure, losses included.
    private double getWorkPerMole(GasMixture inlet, GasMixture outlet) {
        return GasFlow.getCompressionWork(inlet, outlet.getPressure(), 1)
            / Math.max(behaviour.getEfficiency(), MIN_EFFICIENCY);
    }
}
