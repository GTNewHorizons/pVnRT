package com.gtnewhorizons.pvnrt.volumes;

import javax.annotation.Nonnegative;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.api.GasState;
import com.gtnewhorizons.pvnrt.api.PumpBehaviour;

/// What kind of link to make, without the volumes it joins: an opening, a heat-conducting wall or a pump. A world link
/// may be spread over several world volumes, each getting a share of it; see [WorldLinks].
public sealed interface LinkSpec {

    /// The physics for one part of the link that carries `share` of it, in (0, 1]: a share of an opening's area, a
    /// wall's conductance, or a pump's flow.
    @Contract("_ -> new")
    @NotNull
    BorderPhysics create(double share);

    /// An opening with `area` m².
    static @NotNull LinkSpec opening(@Nonnegative double area) {
        return new Opening(area);
    }

    /// A wall conducting `conductance` W/K.
    static @NotNull LinkSpec thermal(@Nonnegative double conductance) {
        return new Thermal(conductance);
    }

    /// A pump driven by `behaviour`, with an empty budget of its own. Use a new spec for each pump, since every link made
    /// from one spec shares its budget.
    static @NotNull LinkSpec pump(@NotNull PumpBehaviour behaviour) {
        return new Pump(behaviour, new PumpBudget());
    }

    record Opening(double area) implements LinkSpec {

        @Override
        public @NotNull BorderPhysics create(double share) {
            return new OpeningPhysics(area * share);
        }
    }

    record Thermal(double conductance) implements LinkSpec {

        @Override
        public @NotNull BorderPhysics create(double share) {
            return new ThermalPhysics(conductance * share);
        }
    }

    /// Every part of a spread-out pump moves its share of the behaviour's flow, and they all spend the same budget.
    record Pump(@NotNull PumpBehaviour behaviour, @NotNull PumpBudget budget) implements LinkSpec {

        @Override
        public @NotNull BorderPhysics create(double share) {
            return new PumpPhysics(share == 1 ? behaviour : new SharedPump(behaviour, share), budget);
        }
    }

    /// One part of a pump spread over several world volumes.
    record SharedPump(@NotNull PumpBehaviour behaviour, double share) implements PumpBehaviour {

        @Override
        public double getFlow(@NotNull GasState inlet, @NotNull GasState outlet) {
            return behaviour.getFlow(inlet, outlet) * share;
        }

        @Override
        public double getEfficiency() {
            return behaviour.getEfficiency();
        }
    }
}
