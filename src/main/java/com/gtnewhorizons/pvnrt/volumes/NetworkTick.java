package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.world.gen.ChunkProviderServer;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/// Ticks a [GasNetwork], skipping volumes that are asleep. Each tick runs in phases, each finishing before the next
/// starts:
///
/// 1. Solve every awake mixture, so later phases only read them.
/// 2. Compute the flows of every border touching an awake volume. Balanced borders (see [BorderPhysics#isBalanced]) are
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

    /// Ticks the network. If `provider` is given, the chunks holding every volume whose gas changed are marked modified,
    /// so autosave writes them; tests that tick a network by hand pass null. Assumption: nothing else is using `provider`
    /// meanwhile, since the server thread waits for the gas tick.
    void run(@NotNull GasNetwork network, @Nullable ChunkProviderServer provider) {
        ReferenceOpenHashSet<GasVolume> awake = network.getAwakeVolumes();

        if (awake.isEmpty()) return;

        tickCount++;

        solveVolumes(awake);
        computeFlows(awake, network.ledger);
        applyFlows();
        reportSkyFlows();

        if (network.ledger != null) {
            network.ledger.check(network);
        }

        if (provider != null) {
            markChangedChunks(provider);
        }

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

    private void computeFlows(ReferenceOpenHashSet<GasVolume> awake, @Nullable GasLedger ledger) {
        for (GasVolume volume : awake) {
            touched.add(volume);

            for (VolumeBorder border : volume.borders) {
                if (border.lastComputedTick == tickCount) continue;

                border.lastComputedTick = tickCount;

                if (border.isBalanced()) {
                    border.clearFlows();
                } else {
                    border.compute();
                }

                border.updateSmoothedBulkFlow();

                if (border.hasFlows()) {
                    markActive(border);

                    if (ledger != null) {
                        recordEnergyCrossing(border, ledger);
                    }
                }
            }
        }
    }

    /// Records the energy a flowing border adds to the network's volumes as a whole. Borders between two volumes only
    /// move energy around, except for pump work, which comes from outside. Borders with the sky move energy in or out.
    private static void recordEnergyCrossing(VolumeBorder border, GasLedger ledger) {
        if (border.getSecond() instanceof SkyVolume) {
            ledger.recordFromSky(-border.getEnergyFlow());
        } else if (border.getFirst() instanceof SkyVolume) {
            ledger.recordFromSky(border.getEnergyFlow() + border.getWork());
        } else {
            ledger.recordPumpWork(border.getWork());
        }
    }

    /// Wakes both sides of a border with flows. Sky isn't ticked; its borders are reported to the atmosphere instead.
    private void markActive(VolumeBorder border) {
        if (border.getFirst() instanceof SkyVolume || border.getSecond() instanceof SkyVolume) {
            skyBorders.add(border);
        }

        markActive(border.getFirst());
        markActive(border.getSecond());
    }

    private void markActive(GasVolume volume) {
        if (volume instanceof SkyVolume) return;

        touched.add(volume);
        stillAwake.add(volume);
    }

    private void applyFlows() {
        for (GasVolume volume : touched) {
            volume.applyBorderFlows();
        }
    }

    /// The volumes still awake are exactly those that had gas or heat cross a border this tick.
    private void markChangedChunks(ChunkProviderServer provider) {
        for (GasVolume volume : stillAwake) {
            volume.markOwnersModified(provider);
        }
    }

    private void reportSkyFlows() {
        for (VolumeBorder border : skyBorders) {
            SkyVolume sky = border.getFirst() instanceof SkyVolume first ? first : (SkyVolume) border.getSecond();

            sky.report(border);
        }
    }
}
