package com.gtnewhorizons.pvnrt.volumes;

import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.thermo.GasMixture;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public class GasVolume {

    /// Holds this volume's size in litres, so there is no separate volume field.
    public final GasMixture mixture;

    public final long[][] sideMasks;

    /// This tick's borders with volumes in neighbouring sections. Rebuilt every tick by [VolumeTicker]; never saved or
    /// copied.
    public final ObjectArrayList<VolumeBorder> borders = new ObjectArrayList<>();

    /// The network this volume is ticked by, or null while its chunk isn't linked. Set by [GasNetwork].
    @Nullable
    GasNetwork network;

    public GasVolume() {
        this(new GasMixture(0), new long[6][4]);
    }

    protected GasVolume(GasMixture mixture, long[][] sideMasks) {
        this.mixture = mixture;
        this.sideMasks = sideMasks;
    }

    /// A deep copy.
    @Contract(" -> new")
    public @NotNull GasVolume copy() {
        long[][] masksCopy = new long[sideMasks.length][];

        for (int i = 0; i < sideMasks.length; i++) {
            masksCopy[i] = sideMasks[i].clone();
        }

        return new GasVolume(mixture.copy(), masksCopy);
    }

    /// Makes sure this volume is ticked next tick. Call after changing its mixture from outside the gas tick, since a
    /// settled volume is otherwise skipped until a neighbour sends it gas.
    public void wake() {
        if (network != null) {
            network.wake(this);
        }
    }

    public int getNeighbourCount() {
        return borders.size();
    }

    /// Whether any voxel on the given section face lets gas through.
    public boolean hasOpenSide(@NotNull ForgeDirection side) {
        for (long bits : sideMasks[side.ordinal()]) {
            if (bits != 0) return true;
        }

        return false;
    }

    /// The number of voxels on the given section face that let gas through.
    public int getOpenFaceCount(@NotNull ForgeDirection side) {
        int count = 0;

        for (long bits : sideMasks[side.ordinal()]) {
            count += Long.bitCount(bits);
        }

        return count;
    }

    /// Applies every border's flows for this tick to this volume. Only writes to this volume.
    public void applyBorderFlows() {
        for (int i = 0, bordersSize = borders.size(); i < bordersSize; i++) {
            VolumeBorder border = borders.get(i);
            border.applyTo(this);
        }
    }

    public int getSharedVoxelCount(GasVolume neighbour, ForgeDirection selfSide, ForgeDirection neighbourSide) {
        int count = 0;

        for (int i = 0; i < 4; i++) {
            long shared = neighbour.sideMasks[neighbourSide.ordinal()][i] & this.sideMasks[selfSide.ordinal()][i];

            count += Long.bitCount(shared);
        }

        return count;
    }
}
