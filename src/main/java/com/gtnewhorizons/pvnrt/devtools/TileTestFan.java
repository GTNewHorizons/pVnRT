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
import com.gtnewhorizons.pvnrt.volumes.LinkSpec;

/// A development fan or compressor for trying pumps in game. It has a small volume of its own: a pump link draws gas
/// into it from behind, and an opening lets it out of the front. Each end connects to a test pipe network if there's
/// one there, or the world otherwise.
///
/// It's powered for free while running, through its work budget like any real pump, so the energy ledger still
/// balances.
public class TileTestFan extends TileEntity {

    public static final long INTERNAL_LITRES = 10;
    public static final double OPENING_AREA = TileTestPipe.OPENING_AREA;

    /// Joules of free power per tick while running: 10 kW.
    public static final double POWER = 500;

    private static final String RUNNING = "running";
    private static final String COMPRESSOR = "compressor";
    private static final String GAS = "gas";

    private final TestPumpBehaviour behaviour = new TestPumpBehaviour();

    /// Kept across relinking, so the budget it holds isn't lost.
    private final LinkSpec pump = GasLinks.pump(behaviour);

    private boolean running;
    private GasStash stash = GasStash.empty();
    private @Nullable IGasVolume volume;
    private @Nullable IGasLink inlet;
    private @Nullable IGasLink outlet;

    @Override
    public void updateEntity() {
        if (worldObj.isRemote) return;

        if (volume == null) {
            volume = GasWorld.get(worldObj).createVolume(INTERNAL_LITRES, xCoord, zCoord);
            volume.absorb(stash, 0);
            relink();
        }

        if (running && inlet != null && inlet.getWorkBudget() < POWER) {
            inlet.addWorkBudget(POWER);
        }
    }

    @Override
    public void onChunkUnload() {
        if (volume != null) {
            stash = volume.remove();
            volume = null;
        }
    }

    /// Called when the block is broken: vents the fan's gas where it was.
    void onBroken() {
        onChunkUnload();
        GasWorld.get(worldObj).vent(xCoord, yCoord, zCoord, stash);
    }

    /// Relinks both ends, to a test pipe network if there's one there or the world otherwise. Called when placed,
    /// loaded, and whenever an adjacent pipe network changes.
    void relink() {
        if (volume == null) return;

        if (inlet != null) inlet.remove();
        if (outlet != null) outlet.remove();

        GasWorld gas = GasWorld.get(worldObj);
        ForgeDirection front = getFront();
        ForgeDirection back = front.getOpposite();

        TestPipeNetwork behind = getNetwork(back);
        TestPipeNetwork ahead = getNetwork(front);

        inlet = behind != null
            ? gas.connect(behind.volume, volume, pump)
            : gas.attach(volume, xCoord + back.offsetX, yCoord + back.offsetY, zCoord + back.offsetZ, pump, true);

        outlet = ahead != null
            ? gas.connect(volume, ahead.volume, GasLinks.opening(OPENING_AREA))
            : gas.attach(volume, xCoord + front.offsetX, yCoord + front.offsetY, zCoord + front.offsetZ,
                GasLinks.opening(OPENING_AREA), false);
    }

    void toggleRunning() {
        running = !running;
        behaviour.throttle = running ? 1 : 0;

        if (inlet != null) inlet.wake();

        markDirty();
    }

    void toggleMode() {
        behaviour.compressor = !behaviour.compressor;

        if (inlet != null) inlet.wake();

        markDirty();
    }

    boolean isRunning() {
        return running;
    }

    boolean isCompressor() {
        return behaviour.compressor;
    }

    @Nullable
    IGasLink getInlet() {
        return inlet;
    }

    @Nullable
    IGasVolume getVolume() {
        return volume;
    }

    private @NotNull ForgeDirection getFront() {
        return ForgeDirection.getOrientation(getBlockMetadata());
    }

    private @Nullable TestPipeNetwork getNetwork(ForgeDirection side) {
        TileTestPipe pipe = TestPipeNetwork.getJoinedPipe(worldObj, xCoord + side.offsetX, yCoord + side.offsetY,
            zCoord + side.offsetZ);

        return pipe == null ? null : pipe.network;
    }

    @Override
    public void writeToNBT(NBTTagCompound nbt) {
        super.writeToNBT(nbt);

        nbt.setBoolean(RUNNING, running);
        nbt.setBoolean(COMPRESSOR, behaviour.compressor);
        nbt.setTag(GAS, volume != null ? volume.copyShare(INTERNAL_LITRES).save() : stash.save());
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        super.readFromNBT(nbt);

        running = nbt.getBoolean(RUNNING);
        behaviour.compressor = nbt.getBoolean(COMPRESSOR);
        behaviour.throttle = running ? 1 : 0;
        stash = GasStash.load(nbt.getCompoundTag(GAS));
    }
}
