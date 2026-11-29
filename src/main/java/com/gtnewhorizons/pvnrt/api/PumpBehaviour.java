package com.gtnewhorizons.pvnrt.api;

import org.jetbrains.annotations.NotNull;

/// Decides how fast a pump link moves gas, so fans, compressors and anything in between can be modelled by whatever
/// owns the pump. pVnRT does the rest: it caps the flow so a volume can't be overdrawn, moves the gas with its enthalpy,
/// and adds the compression work to the outlet gas as heat.
///
/// Called on the gas simulation's worker thread, so implementations must only read their own fields and the states
/// they're given: never the world or a tile entity. Store anything the machine controls (a throttle, whether it's
/// powered) in volatile fields, and wake the link after changing them, since a pump with no flow lets its volumes sleep.
public interface PumpBehaviour {

    /// mol/s to move from `inlet` to `outlet`. Negative moves gas backwards, for pumps that can be overpowered; return
    /// 0 instead to act as a check valve.
    double getFlow(@NotNull GasState inlet, @NotNull GasState outlet);

    /// The fraction of the work put in that goes into raising the gas's pressure, in (0, 1]. The pump's losses also end
    /// up in the gas as heat, so lower efficiencies cost more power and heat the outlet more.
    double getEfficiency();
}
