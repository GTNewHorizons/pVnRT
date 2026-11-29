package com.gtnewhorizons.pvnrt.api;

import javax.annotation.Nonnegative;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.volumes.LinkSpec;

/// The kinds of link [GasWorld] can make.
public final class GasLinks {

    private GasLinks() { }

    /// An opening gas passes freely through, `area` m² across. A block face is 1 m². Gas flows with pressure, diffuses
    /// with concentration, and carries heat.
    @Contract("_ -> new")
    public static @NotNull LinkSpec opening(@Nonnegative double area) {
        return LinkSpec.opening(area);
    }

    /// A wall heat crosses but gas doesn't, conducting `conductance` watts per kelvin: its area times how readily heat
    /// crosses each m². A plain 10 cm pipe is about 3 W/K per block; a finned radiator many times that.
    @Contract("_ -> new")
    public static @NotNull LinkSpec thermal(@Nonnegative double conductance) {
        return LinkSpec.thermal(conductance);
    }

    /// A pump moving gas from the link's first side to its second at the rate `behaviour` decides, paid for with
    /// [IGasLink#addWorkBudget]. Use a new spec for each pump.
    @Contract("_ -> new")
    public static @NotNull LinkSpec pump(@NotNull PumpBehaviour behaviour) {
        return LinkSpec.pump(behaviour);
    }
}
