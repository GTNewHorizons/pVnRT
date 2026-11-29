package com.gtnewhorizons.pvnrt.volumes;

import javax.annotation.Nonnegative;

/// The energy a pump has been paid and not yet put into the gas, in millijoules. Its owner adds to it, typically by
/// converting power each tick; the pump spends it on compression work and never does more work than it holds. Unspent
/// energy carries over.
///
/// Added to on the server thread and spent on the gas thread, never at the same time, since the server thread waits for
/// the gas tick.
public final class PumpBudget {

    private long energy;

    public void add(@Nonnegative long millijoules) {
        energy += millijoules;
    }

    /// Millijoules available.
    public long get() {
        return energy;
    }

    /// Spends up to `millijoules`, returning how much was actually spent.
    long spend(@Nonnegative long millijoules) {
        long spent = Math.min(millijoules, energy);

        energy -= spent;

        return spent;
    }
}
