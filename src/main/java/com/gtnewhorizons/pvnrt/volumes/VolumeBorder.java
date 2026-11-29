package com.gtnewhorizons.pvnrt.volumes;

import java.util.Arrays;

import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;

/// Two volumes in neighbouring sections that gas can pass between, and what passes between them this tick. Lives as
/// long as both volumes are loaded; see [GasNetwork].
///
/// Flows are signed: positive amounts and energy move from [#getFirst] to [#getSecond]. Both volumes apply the same
/// numbers with opposite signs, so a border conserves gas and energy exactly.
public class VolumeBorder {

    /// How much of each tick's bulk flow feeds into [#getSmoothedBulkFlow]. Smooths out tick-to-tick wobble so flow
    /// particles don't flicker.
    public static final double BULK_FLOW_SMOOTHING = 0.2;

    private final GasVolume first;
    private final GasVolume second;
    private final int sharedFaces;
    private final SectionPos position;
    private final ForgeDirection side;

    /// The last tick this border's flows were computed on, so a border shared by two awake volumes is only computed
    /// once. Owned by [NetworkTick].
    long lastComputedTick = -1;

    private Gas[] gases = new Gas[2];
    private long[] amounts = new long[2];
    private int gasCount;
    private long energy;
    private long bulkFlow;
    private double smoothedBulkFlow;

    /// `position` is the first volume's section, and `side` points from it towards the second volume.
    VolumeBorder(@NotNull GasVolume first, @NotNull GasVolume second, int sharedFaces, @NotNull SectionPos position,
                 @NotNull ForgeDirection side) {
        this.first = first;
        this.second = second;
        this.sharedFaces = sharedFaces;
        this.position = position;
        this.side = side;
    }

    /// Forgets the previous tick's flows.
    void clearFlows() {
        gasCount = 0;
        energy = 0;
        bulkFlow = 0;
    }

    public @NotNull GasVolume getFirst() {
        return first;
    }

    public @NotNull GasVolume getSecond() {
        return second;
    }

    public int getSharedFaces() {
        return sharedFaces;
    }

    /// The first volume's section.
    public @NotNull SectionPos getPosition() {
        return position;
    }

    /// The face of [#getPosition]'s section the border lies on, pointing from the first volume towards the second.
    public @NotNull ForgeDirection getSide() {
        return side;
    }

    /// One 64-voxel word of the border's shared face mask, indexed like [GasVolume#sideMasks]. Requirement:
    /// `word < 4`.
    public long getFaceBits(int word) {
        return first.sideMasks[side.ordinal()][word] & second.sideMasks[side.getOpposite().ordinal()][word];
    }

    /// Micromoles moved by bulk flow this tick, signed. Part of the flows in [#getFlowAmount], which also include
    /// diffusion.
    public long getBulkFlow() {
        return bulkFlow;
    }

    /// A running average of [#getBulkFlow] in micromoles per tick, for display. 0 once nothing flows.
    public double getSmoothedBulkFlow() {
        return smoothedBulkFlow;
    }

    void setBulkFlow(long bulkFlow) {
        this.bulkFlow = bulkFlow;
    }

    /// Updates [#getSmoothedBulkFlow]. Drops straight to 0 once nothing flows, since the border may not be computed
    /// again until something changes. Called once per tick for every border computed or cleared.
    void updateSmoothedBulkFlow() {
        smoothedBulkFlow = hasFlows() ? smoothedBulkFlow + (bulkFlow - smoothedBulkFlow) * BULK_FLOW_SMOOTHING : 0;
    }

    /// The number of gases flowing this tick.
    public int getFlowCount() {
        return gasCount;
    }

    /// Requirement: `index < getFlowCount()`.
    public @NotNull Gas getFlowGas(int index) {
        return gases[index];
    }

    /// Micromoles, signed. Requirement: `index < getFlowCount()`.
    public long getFlowAmount(int index) {
        return amounts[index];
    }

    /// Millijoules, signed.
    public long getEnergyFlow() {
        return energy;
    }

    /// Adds a flow of `amount` micromoles of `gas`, merging it with any earlier flow of the same gas.
    void addFlow(@NotNull Gas gas, long amount) {
        for (int i = 0; i < gasCount; i++) {
            if (gases[i] == gas) {
                amounts[i] += amount;
                return;
            }
        }

        if (gasCount == gases.length) {
            gases = Arrays.copyOf(gases, gasCount * 2);
            amounts = Arrays.copyOf(amounts, gasCount * 2);
        }

        gases[gasCount] = gas;
        amounts[gasCount] = amount;
        gasCount++;
    }

    /// Adds a flow of `energy` millijoules.
    void addEnergy(long energy) {
        this.energy += energy;
    }

    /// Applies this tick's flows to one side of the border. Requirement: `volume` is [#getFirst] or [#getSecond].
    /// Whether anything crosses this border this tick.
    public boolean hasFlows() {
        return gasCount > 0 || energy != 0;
    }

    void applyTo(@NotNull GasVolume volume) {
        if (!hasFlows()) return;

        long sign = volume == first ? -1 : 1;

        for (int i = 0; i < gasCount; i++) {
            volume.mixture.adjust(gases[i], sign * amounts[i]);
        }

        volume.mixture.addEnergy(sign * energy);
    }
}
