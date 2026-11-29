package com.gtnewhorizons.pvnrt.devtools;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.api.GasLinks;
import com.gtnewhorizons.pvnrt.api.GasStash;
import com.gtnewhorizons.pvnrt.api.GasWorld;
import com.gtnewhorizons.pvnrt.api.IGasLink;
import com.gtnewhorizons.pvnrt.api.IGasVolume;

/// A development pipe for trying the gas API in game. Joins with neighbouring pipes into a [TestPipeNetwork] sharing one
/// volume, exchanges heat with the air at its block, and can open any face into the block beyond.
///
/// While it isn't in a network (before its first tick, after its chunk unloads) its share of the gas is kept in a
/// stash, which is what's saved.
public class TileTestPipe extends TileEntity {

    /// Litres inside the pipe. The pipe's block holds the rest of a block's worth as world gas.
    public static final long INTERNAL_LITRES = 100;

    /// W/K between the gas inside and the air around the pipe: roughly a bare 10 cm metal pipe.
    public static final double WALL_CONDUCTANCE = 3;

    /// m² of an open face: a 10 cm hole.
    public static final double OPENING_AREA = 0.0078;

    private static final String OPEN_SIDES = "openSides";
    private static final String GAS = "gas";

    /// Faces open to the block beyond, as bits by [ForgeDirection] ordinal.
    private int openSides;
    private GasStash stash = GasStash.empty();
    private boolean joined;
    private @Nullable IGasLink wallLink;
    private final IGasLink[] openings = new IGasLink[6];

    /// Set by [TestPipeNetwork].
    @Nullable
    TestPipeNetwork network;

    @Override
    public void updateEntity() {
        if (!joined && !worldObj.isRemote) {
            joined = true;
            TestPipeNetwork.join(this);
        }
    }

    /// Whether the pipe is part of the pipe graph: it has ticked once and hasn't been broken or unloaded since.
    boolean isJoined() {
        return joined;
    }

    @Override
    public void onChunkUnload() {
        leave();
    }

    /// Called when the block is broken: leaves the network and vents the pipe's share of the gas where it was.
    void onBroken() {
        leave();
        GasWorld.get(worldObj).vent(xCoord, yCoord, zCoord, stash);
    }

    private void leave() {
        if (!joined) return;

        joined = false;
        TestPipeNetwork.leave(this);
    }

    public boolean isOpen(@NotNull ForgeDirection side) {
        return (openSides & 1 << side.ordinal()) != 0;
    }

    /// Opens or closes a face, linking or unlinking it straight away if the pipe is in a network.
    void toggleSide(@NotNull ForgeDirection side) {
        openSides ^= 1 << side.ordinal();

        if (network != null) {
            removeOpening(side);
            addOpening(network.volume, side);
        }

        markDirty();
    }

    /// Hands over the pipe's stash, leaving an empty one.
    @NotNull
    GasStash takeStash() {
        GasStash taken = stash;

        stash = GasStash.empty();

        return taken;
    }

    void setStash(@NotNull GasStash stash) {
        this.stash = stash;
    }

    /// Links the pipe's wall and open faces to the network's volume.
    void attachLinks(@NotNull IGasVolume volume) {
        wallLink = GasWorld.get(worldObj).attach(volume, xCoord, yCoord, zCoord,
            GasLinks.thermal(WALL_CONDUCTANCE), false);

        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            addOpening(volume, side);
        }
    }

    void removeLinks() {
        if (wallLink != null) {
            wallLink.remove();
            wallLink = null;
        }

        for (ForgeDirection side : ForgeDirection.VALID_DIRECTIONS) {
            removeOpening(side);
        }
    }

    private void addOpening(IGasVolume volume, ForgeDirection side) {
        if (!isOpen(side)) return;

        openings[side.ordinal()] = GasWorld.get(worldObj).attach(volume, xCoord + side.offsetX, yCoord + side.offsetY,
            zCoord + side.offsetZ, GasLinks.opening(OPENING_AREA), false);
    }

    private void removeOpening(ForgeDirection side) {
        IGasLink opening = openings[side.ordinal()];

        if (opening != null) {
            opening.remove();
            openings[side.ordinal()] = null;
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);

        nbt.setInteger(OPEN_SIDES, openSides);
        nbt.setTag(GAS, network != null ? network.volume.copyShare(INTERNAL_LITRES).save() : stash.save());
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);

        openSides = nbt.getInteger(OPEN_SIDES);
        stash = GasStash.load(nbt.getCompoundTag(GAS));
    }
}
