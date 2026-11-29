package com.gtnewhorizons.pvnrt.volumes;

import org.jetbrains.annotations.NotNull;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/// Ticks a [GasNetwork], skipping volumes that are asleep. Each tick runs in phases, each finishing before the next
/// starts:
///
/// 1. Solve every awake mixture, so later phases only read them.
/// 2. Compute the flows of every border touching an awake volume. Balanced borders (see [BorderFlows#isBalanced]) are
///    cleared without computing them; borders with flows wake both sides, so a sleeping neighbour that receives gas is
///    applied this tick and ticked next tick.
/// 3. Apply the flows to every volume touched by phase 2. Each volume reads its borders and writes only itself.
/// 4. Report flows into the sky to the atmosphere, which is the only shared write.
///
/// Volumes with no flowing border this tick fall asleep. A sleeping volume's borders always have no flows: a border
/// with flows wakes both its sides, so it's recomputed next tick.
///
/// Holds scratch collections reused between ticks, so one instance should tick one network. They're emptied at the end
/// of every tick.
final class NetworkTick {

    private long tickCount;

    /// Volumes to apply flows to this tick.
    private final ReferenceOpenHashSet<GasVolume> touched = new ReferenceOpenHashSet<>();
    /// Volumes with a flowing border this tick, which stay awake next tick.
    private ReferenceOpenHashSet<GasVolume> stillAwake = new ReferenceOpenHashSet<>();
    private final ObjectArrayList<VolumeBorder> skyBorders = new ObjectArrayList<>();

    void run(@NotNull GasNetwork network) {
        ReferenceOpenHashSet<GasVolume> awake = network.getAwakeVolumes();

        if (awake.isEmpty()) return;

        tickCount++;

        solveVolumes(awake);
        computeFlows(awake);
        applyFlows();
        reportSkyFlows();

        stillAwake = network.replaceAwake(stillAwake);

        clearScratch();
    }

    /// Empties the scratch collections, so they don't keep volumes alive after their chunks unload, even if the network
    /// stays asleep for a long time.
    private void clearScratch() {
        touched.clear();
        stillAwake.clear();
        skyBorders.clear();
    }

    /// Solving memoizes each mixture's temperature and pressure, so the flow phase never writes to a mixture while
    /// reading it. Sleeping mixtures haven't changed since they were last solved, and sky mixtures are solved when the
    /// atmosphere creates them.
    private static void solveVolumes(ReferenceOpenHashSet<GasVolume> awake) {
        for (GasVolume volume : awake) {
            volume.mixture.getPressure();
        }
    }

    private void computeFlows(ReferenceOpenHashSet<GasVolume> awake) {
        for (GasVolume volume : awake) {
            touched.add(volume);

            for (VolumeBorder border : volume.borders) {
                if (border.lastComputedTick == tickCount) continue;

                border.lastComputedTick = tickCount;

                if (BorderFlows.isBalanced(border)) {
                    border.clearFlows();
                } else {
                    BorderFlows.compute(border);
                }

                border.updateSmoothedBulkFlow();

                if (border.hasFlows()) {
                    markActive(border);
                }
            }
        }
    }

    private void markActive(VolumeBorder border) {
        markActive(border.getFirst());

        if (border.getSecond() instanceof SkyVolume) {
            skyBorders.add(border);
        } else {
            markActive(border.getSecond());
        }
    }

    private void markActive(GasVolume volume) {
        touched.add(volume);
        stillAwake.add(volume);
    }

    private void applyFlows() {
        for (GasVolume volume : touched) {
            volume.applyBorderFlows();
        }
    }

    private void reportSkyFlows() {
        for (VolumeBorder border : skyBorders) {
            ((SkyVolume) border.getSecond()).report(border);
        }
    }
}
