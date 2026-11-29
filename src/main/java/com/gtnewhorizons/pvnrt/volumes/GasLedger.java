package com.gtnewhorizons.pvnrt.volumes;

import java.util.Map;

import net.minecraft.launchwrapper.Launch;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.PVnRT;

/// A development-only check that no calculation creates or deletes energy. Each network keeps a running total of the
/// energy its volumes should hold, updated at every event that legitimately moves energy in or out: volumes being added
/// or removed, stashes being absorbed or extracted, pump work, and exchange with the sky. After each tick the total is
/// compared with what the volumes actually hold, and any difference is logged.
///
/// Gas created or destroyed outside a network, by [com.gtnewhorizons.pvnrt.api.GasStash#create] and
/// [com.gtnewhorizons.pvnrt.api.GasStash#discard], is counted globally, so it can be seen with `/gas ledger`.
///
/// Only enabled in development environments, since summing every volume each tick isn't free. Unit tests, which run
/// without the launcher, count as development.
public final class GasLedger {

    public static final boolean ENABLED = isDevelopmentEnvironment();

    /// Millijoules of gas energy created by stashes, across every world.
    private static long created;

    /// Millijoules of gas energy discarded by stashes or lost while venting, across every world.
    private static long discarded;

    private long expected;
    private long pumpWork;
    private long fromSky;
    private long mismatches;

    private static boolean isDevelopmentEnvironment() {
        Map<String, Object> blackboard = Launch.blackboard;

        return blackboard == null || Boolean.TRUE.equals(blackboard.get("fml.deobfuscatedEnvironment"));
    }

    /// Records energy entering (positive) or leaving (negative) the network's volumes.
    void record(long energy) {
        expected += energy;
    }

    /// Records pump work put into one of the network's volumes.
    void recordPumpWork(long energy) {
        expected += energy;
        pumpWork += energy;
    }

    /// Records energy a network volume gained from the sky (negative when it lost energy to the sky).
    void recordFromSky(long energy) {
        expected += energy;
        fromSky += energy;
    }

    /// Compares the running total with the energy the network's volumes actually hold, logs any difference, and
    /// resynchronizes so one error isn't reported every tick. Returns the difference in millijoules.
    long check(@NotNull GasNetwork network) {
        long actual = sumEnergy(network);
        long difference = actual - expected;

        if (difference != 0) {
            mismatches++;
            PVnRT.LOG.error("Gas energy ledger is off by {} mJ: something created or deleted energy", difference);
            expected = actual;
        }

        return difference;
    }

    private static long sumEnergy(GasNetwork network) {
        long total = 0;

        for (GasVolume volume : network.getVolumes()) {
            total += volume.mixture.getEnergy();
        }

        return total;
    }

    /// Millijoules the network's volumes should hold.
    public long getExpected() {
        return expected;
    }

    public long getPumpWork() {
        return pumpWork;
    }

    public long getFromSky() {
        return fromSky;
    }

    /// How many ticks have found a difference.
    public long getMismatches() {
        return mismatches;
    }

    public static void recordCreated(long energy) {
        if (ENABLED) created += energy;
    }

    public static void recordDiscarded(long energy) {
        if (ENABLED) discarded += energy;
    }

    public static long getCreated() {
        return created;
    }

    public static long getDiscarded() {
        return discarded;
    }
}
