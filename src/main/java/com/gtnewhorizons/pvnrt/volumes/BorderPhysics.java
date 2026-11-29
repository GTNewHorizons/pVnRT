package com.gtnewhorizons.pvnrt.volumes;

import org.jetbrains.annotations.NotNull;

/// How gas and heat cross one kind of [VolumeBorder]: an opening, a heat-conducting wall, a pump.
///
/// Implementations only read the two mixtures and write the border, so borders can be computed in any order or in
/// parallel. Assumptions for every method: both mixtures have been solved this tick, and both volumes' borders are
/// complete, so neighbour counts are final.
public interface BorderPhysics {

    /// Sides that differ by less than this fraction of the larger value count as equal. Once all of a volume's borders
    /// are balanced it sleeps until something changes it.
    double SLEEP_THRESHOLD = 1e-4;

    /// Whether nothing would cross the border this tick, so it can be skipped. Returning false is always safe; it only
    /// costs computing a border that turns out to have no flows.
    boolean isBalanced(@NotNull VolumeBorder border);

    /// Adds this tick's flows to the border. `neighbourCount` is the larger of the two volumes' neighbour counts, for
    /// [com.gtnewhorizons.pvnrt.thermo.GasFlow]'s caps. Requirement: the border's flows are clear.
    void compute(@NotNull VolumeBorder border, int neighbourCount);

    /// Whether `a` and `b` are equal to within [#SLEEP_THRESHOLD] of the larger.
    static boolean isClose(double a, double b) {
        return Math.abs(a - b) <= SLEEP_THRESHOLD * Math.max(Math.abs(a), Math.abs(b));
    }
}
