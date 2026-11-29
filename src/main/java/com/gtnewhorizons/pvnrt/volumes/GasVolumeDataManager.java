package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.common.util.Constants.NBT;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.falsepattern.chunk.api.DataManager;
import com.falsepattern.chunk.api.DataManager.SubChunkDataManager;
import com.gtnewhorizons.pvnrt.PVnRT;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasMixtureNBT;
import com.gtnewhorizons.pvnrt.volumes.GasSection.StoredGas;

public class GasVolumeDataManager implements DataManager, SubChunkDataManager {

    private static final String VOLUMES = "volumes";
    private static final String VOXEL = "voxel";
    private static final String MIXTURE = "mixture";

    @Contract(pure = true)
    @Override
    public String domain() {
        return PVnRT.MODID;
    }

    @Contract(pure = true)
    @Override
    public String id() {
        return "gas-volumes";
    }

    @Contract(pure = true)
    @Override
    public @NotNull String version() {
        return "1.0";
    }

    @Contract(pure = true)
    @Override
    public @Nullable String newInstallDescription() {
        return null;
    }

    @Contract(pure = true)
    @Override
    public @NotNull String uninstallMessage() {
        return "Gas data will be lost";
    }

    @Contract(pure = true)
    @Override
    public @Nullable String versionChangeMessage(String priorVersion) {
        return null;
    }

    /// Saves each volume's gas with one voxel it contains. The volume layout itself isn't saved: it's rebuilt from the
    /// blocks when the chunk loads, and the gas is placed back by voxel. See [GasSection#placeStoredGas].
    @Contract(mutates = "param3")
    @Override
    public void writeSubChunkToNBT(Chunk chunk, ExtendedBlockStorage ebs, NBTTagCompound nbt) {
        GasSection section = ((GasEBSExt) ebs).pvnrt$getGasSection();

        if (section == null) return;

        NBTTagList volumes = new NBTTagList();
        short[] voxels = section.findVoxelPerVolume();

        for (int i = 0; i < section.volumes.size(); i++) {
            GasMixture mixture = section.volumes.get(i).mixture;

            if (!mixture.isEmpty()) {
                volumes.appendTag(writeStoredGas(voxels[i], mixture));
            }
        }

        for (StoredGas stored : section.storedGas) {
            volumes.appendTag(writeStoredGas(stored.voxel(), stored.mixture()));
        }

        nbt.setTag(VOLUMES, volumes);
    }

    /// Reads saved gas into the section's [GasSection#storedGas]. It's placed into volumes when the chunk finishes
    /// loading.
    @Contract(mutates = "param2")
    @Override
    public void readSubChunkFromNBT(Chunk chunk, ExtendedBlockStorage ebs, NBTTagCompound nbt) {
        if (nbt == null || !nbt.hasKey(VOLUMES, NBT.TAG_LIST)) return;

        GasSection section = new GasSection();
        NBTTagList volumes = nbt.getTagList(VOLUMES, NBT.TAG_COMPOUND);

        for (int i = 0; i < volumes.tagCount(); i++) {
            section.storedGas.add(readStoredGas(volumes.getCompoundTagAt(i)));
        }

        ((GasEBSExt) ebs).pvnrt$setGasSection(section);
    }

    /// Deep copies the section, so the copy can be used without affecting the original.
    @Contract(mutates = "param3")
    @Override
    public void cloneSubChunk(Chunk fromChunk, ExtendedBlockStorage from, ExtendedBlockStorage to) {
        GasSection section = ((GasEBSExt) from).pvnrt$getGasSection();

        ((GasEBSExt) to).pvnrt$setGasSection(section == null ? null : section.copy());
    }

    private static NBTTagCompound writeStoredGas(short voxel, GasMixture mixture) {
        NBTTagCompound tag = new NBTTagCompound();

        tag.setShort(VOXEL, voxel);
        tag.setTag(MIXTURE, GasMixtureNBT.write(mixture));

        return tag;
    }

    private static StoredGas readStoredGas(NBTTagCompound tag) {
        return new StoredGas(tag.getShort(VOXEL), GasMixtureNBT.read(tag.getCompoundTag(MIXTURE)));
    }
}
