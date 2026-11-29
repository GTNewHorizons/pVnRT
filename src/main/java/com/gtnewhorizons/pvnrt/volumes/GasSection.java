package com.gtnewhorizons.pvnrt.volumes;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.atmosphere.Atmosphere;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

public class GasSection {

    public final ObjectArrayList<GasVolume> volumes = new ObjectArrayList<>();

    /// Index into [#volumes] plus one, or 0 for voxels that can't hold gas. A short, since a section can hold up to
    /// 2048 isolated pockets.
    public final short[] voxelVolumeIds = new short[4096];

    /// Gas loaded from disk that hasn't been placed into [#volumes] yet. Volumes can only be allocated once the chunk
    /// is in the world, which is after it has been read, so loaded gas waits here until [#placeStoredGas].
    public final ObjectArrayList<StoredGas> storedGas = new ObjectArrayList<>();

    /// While the section is held, the temporary links between volumes that a block change has joined but whose pressures
    /// haven't evened out yet. Empty otherwise. Never saved or copied. See [PressureHolds].
    public final ObjectArrayList<VolumeBorder> holeLinks = new ObjectArrayList<>();

    /// A saved volume's gas, with a voxel the volume contained when it was saved.
    public record StoredGas(short voxel, @NotNull GasMixture mixture) {

        @Contract(" -> new")
        public @NotNull StoredGas copy() {
            return new StoredGas(voxel, mixture.copy());
        }
    }

    /// For each volume, by index into [#volumes], one voxel it contains. Scans the whole section once.
    @Contract(" -> new")
    public short @NotNull [] findVoxelPerVolume() {
        short[] voxels = new short[volumes.size()];
        boolean[] found = new boolean[volumes.size()];

        for (int voxel = 0; voxel < voxelVolumeIds.length; voxel++) {
            int volumeId = voxelVolumeIds[voxel];

            if (volumeId != 0 && !found[volumeId - 1]) {
                found[volumeId - 1] = true;
                voxels[volumeId - 1] = (short) voxel;
            }
        }

        return voxels;
    }

    /// Adds the atmosphere's air at this section's position to every volume, scaled to each volume's size.
    public void fillWithAir(@NotNull Atmosphere atmosphere, @NotNull SectionPos position) {
        for (GasVolume volume : volumes) {
            atmosphere.fill(volume.mixture, position.chunkX(), position.sectionY(), position.chunkZ());
        }
    }

    /// Moves each stored mixture into whichever volume now holds its voxel. Gas whose voxel can no longer hold gas is
    /// lost. Assumption: volumes have been allocated.
    public void placeStoredGas() {
        for (StoredGas stored : storedGas) {
            int volumeId = voxelVolumeIds[stored.voxel()];

            if (volumeId == 0) continue;

            GasMixture source = stored.mixture();

            source.transferBulk(volumes.get(volumeId - 1).mixture, source.getTotalAmount());
        }

        storedGas.clear();
    }

    /// A deep copy.
    @Contract(" -> new")
    public @NotNull GasSection copy() {
        GasSection copy = new GasSection();

        for (GasVolume volume : volumes) {
            copy.volumes.add(volume.copy());
        }

        System.arraycopy(voxelVolumeIds, 0, copy.voxelVolumeIds, 0, voxelVolumeIds.length);

        for (StoredGas stored : storedGas) {
            copy.storedGas.add(stored.copy());
        }

        return copy;
    }
}
