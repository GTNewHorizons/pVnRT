package com.gtnewhorizons.pvnrt.api;

import javax.annotation.Nonnegative;

/// A link made with [GasWorld#connect] or [GasWorld#attach].
///
/// Only use on the server thread, from machine ticks or events; never from a [PumpBehaviour].
public interface IGasLink {

    /// Removes the link. Its volumes are woken, since they may now settle differently.
    void remove();

    /// Makes sure the link is simulated next tick. Call after changing anything a [PumpBehaviour] reads, like a
    /// throttle, since a pump that moved nothing lets its volumes sleep.
    void wake();

    /// For pumps: adds `joules` to the energy the pump may put into the gas. Pay for it first, by converting power at a
    /// fixed rate; the pump never does more work than it has been given, and keeps whatever it doesn't spend.
    void addWorkBudget(@Nonnegative double joules);

    /// For pumps: the joules given and not yet spent, to save and restore with [#addWorkBudget].
    double getWorkBudget();

    /// For pumps: the joules of work the pump put into the gas last tick, all of which ended up as the gas's energy.
    double getLastWork();

    /// For heat-conducting walls: changes how many watts per kelvin cross the wall, like a radiator that only works
    /// while powered. Throws [UnsupportedOperationException] for other kinds of link.
    void setConductance(@Nonnegative double conductance);
}
