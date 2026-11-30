package com.gtnewhorizons.pvnrt.atmosphere;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.storage.MapStorage;
import net.minecraftforge.common.util.Constants.NBT;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/// One world's pollution, by region, saved with the world. Regions are keyed by
/// [ChunkCoordIntPair#chunkXZ2Int] of their region coordinates, and only exist while they have a noticeable excess.
///
/// Not thread safe. Only used by the world's [PollutedAtmosphere], on the server thread or the gas tick while the server
/// thread waits for it.
public class PollutionData extends WorldSavedData {

    public static final String NAME = "pvnrt_pollution";

    private static final String REGIONS = "regions";
    private static final String X = "x";
    private static final String Z = "z";

    private final Long2ObjectOpenHashMap<PollutionRegion> regions = new Long2ObjectOpenHashMap<>();

    /// Called by [MapStorage] when loading, and by [#get].
    public PollutionData(String name) {
        super(name);
    }

    /// The world's pollution, loaded from its save or created empty. Stored per dimension.
    public static @NotNull PollutionData get(@NotNull World world) {
        MapStorage storage = world.perWorldStorage;
        PollutionData data = (PollutionData) storage.loadData(PollutionData.class, NAME);

        if (data == null) {
            data = new PollutionData(NAME);
            storage.setData(NAME, data);
        }

        return data;
    }

    public @Nullable PollutionRegion getRegion(long key) {
        return regions.get(key);
    }

    @NotNull
    PollutionRegion getOrCreateRegion(long key) {
        return regions.computeIfAbsent(key, k -> new PollutionRegion());
    }

    /// Every region, keyed like [#getRegion]. Must not be modified by callers.
    @NotNull
    Long2ObjectOpenHashMap<PollutionRegion> getRegions() {
        return regions;
    }

    void removeRegion(long key) {
        regions.remove(key);
    }

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        regions.clear();

        NBTTagList list = nbt.getTagList(REGIONS, NBT.TAG_COMPOUND);

        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound tag = list.getCompoundTagAt(i);

            regions.put(ChunkCoordIntPair.chunkXZ2Int(tag.getInteger(X), tag.getInteger(Z)), PollutionRegion.read(tag));
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound nbt) {
        NBTTagList list = new NBTTagList();

        for (Long2ObjectMap.Entry<PollutionRegion> entry : regions.long2ObjectEntrySet()) {
            NBTTagCompound tag = entry.getValue().write();

            tag.setInteger(X, (int) entry.getLongKey());
            tag.setInteger(Z, (int) (entry.getLongKey() >>> 32));
            list.appendTag(tag);
        }

        nbt.setTag(REGIONS, list);
    }
}
