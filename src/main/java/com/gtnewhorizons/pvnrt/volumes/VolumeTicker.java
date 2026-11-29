package com.gtnewhorizons.pvnrt.volumes;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.ChunkProviderServer;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.atmosphere.Atmosphere;
import com.gtnewhorizons.pvnrt.atmosphere.Atmospheres;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/// Ticks the gas in one world on a worker thread. The world's volumes and borders are kept in a [GasNetwork] that's
/// updated as chunks load and unload, and each tick is run by a [NetworkTick], which skips volumes that have settled.
public class VolumeTicker {

    private static final ExecutorService WORKER = Executors.newCachedThreadPool();

    /// Weak keys, so a ticker is dropped with its world. Only touched on the server thread. Tickers must not reference
    /// their world, or it would never be collected.
    private static final Map<World, VolumeTicker> TICKERS = new WeakHashMap<>();

    private final GasWorldState state;
    private final NetworkTick tick = new NetworkTick();

    /// Sections whose blocks changed since the last tick, as section Ys keyed by [ChunkCoordIntPair#chunkXZ2Int].
    private final Long2ObjectOpenHashMap<IntOpenHashSet> dirtySections = new Long2ObjectOpenHashMap<>();

    /// Sections held while gas rushes between volumes a block change joined, keyed like [#dirtySections]. See
    /// [PressureHolds].
    private final Long2ObjectOpenHashMap<IntOpenHashSet> heldSections = new Long2ObjectOpenHashMap<>();

    private VolumeTicker(Atmosphere atmosphere) {
        this.state = new GasWorldState(atmosphere);
    }

    /// The world's gas: its network, atmosphere and world links.
    public @NotNull GasWorldState getState() {
        return state;
    }

    /// The world's ticker. Assumption: called on the server thread.
    public static @NotNull VolumeTicker get(@NotNull World world) {
        return TICKERS.computeIfAbsent(world, w -> new VolumeTicker(Atmospheres.get(w)));
    }

    /// Starts ticking `world`'s gas on a worker thread. Assumption: called on the server thread, which must not touch
    /// `world`'s chunks or gas until the returned future completes.
    public static Future<?> submitTick(@NotNull World world) {
        VolumeTicker ticker = get(world);

        ChunkProviderServer provider = world.getChunkProvider() instanceof ChunkProviderServer server ? server : null;

        return WORKER.submit(() -> ticker.tick.run(ticker.state.network, provider));
    }

    /// Adds a newly loaded chunk to the network. Assumptions: called on the server thread outside the gas tick, after
    /// the chunk's sections have been allocated.
    public void link(@NotNull ChunkProviderServer provider, @NotNull Chunk chunk) {
        ChunkLinker.link(state, provider, chunk);
    }

    /// Marks a section for rebuilding before the next tick, because its blocks changed. Assumption: called on the server
    /// thread outside the gas tick.
    public void markDirty(int chunkX, int sectionY, int chunkZ) {
        dirtySections.computeIfAbsent(ChunkCoordIntPair.chunkXZ2Int(chunkX, chunkZ), key -> new IntOpenHashSet())
            .add(sectionY);
    }

    /// Rebuilds every section marked dirty since the last call, keeping its gas. Sections whose chunk has unloaded since
    /// are skipped; they're allocated from their blocks when they load again. Assumption: called on the server thread
    /// outside the gas tick.
    public void rebuildDirtySections(@NotNull WorldServer world) {
        releaseSettledHolds(world);

        if (dirtySections.isEmpty()) return;

        for (Long2ObjectMap.Entry<IntOpenHashSet> entry : dirtySections.long2ObjectEntrySet()) {
            long key = entry.getLongKey();
            Chunk chunk = Sections.getLoadedChunk(world.theChunkProviderServer, (int) key, (int) (key >>> 32));

            if (chunk == null) continue;

            IntSet held = SectionRebuilder.rebuild(state, world, chunk, entry.getValue());

            if (!held.isEmpty()) {
                heldSections.computeIfAbsent(key, k -> new IntOpenHashSet()).addAll(held);
            }
        }

        dirtySections.clear();
    }

    /// Marks held sections whose gas has evened out dirty, so they're rebuilt and their volumes merge. Holds on chunks
    /// that have unloaded are dropped; those sections merge when they're allocated on loading.
    private void releaseSettledHolds(WorldServer world) {
        if (heldSections.isEmpty()) return;

        var entries = heldSections.long2ObjectEntrySet().fastIterator();

        while (entries.hasNext()) {
            Long2ObjectMap.Entry<IntOpenHashSet> entry = entries.next();
            long key = entry.getLongKey();
            Chunk chunk = Sections.getLoadedChunk(world.theChunkProviderServer, (int) key, (int) (key >>> 32));
            var ys = entry.getValue().iterator();

            while (ys.hasNext()) {
                int y = ys.nextInt();
                GasSection section = chunk == null ? null : Sections.getSection(Sections.getStorage(chunk, y));

                if (section == null || section.holeLinks.isEmpty()) {
                    ys.remove();
                } else if (PressureHolds.isSettled(section)) {
                    ys.remove();
                    markDirty((int) key, y, (int) (key >>> 32));
                }
            }

            if (entry.getValue().isEmpty()) {
                entries.remove();
            }
        }
    }

    /// Removes an unloading chunk from the network. Assumption: called on the server thread outside the gas tick, while
    /// the chunk is still in the provider's loaded chunks.
    public void unlink(@NotNull ChunkProviderServer provider, @NotNull Chunk chunk) {
        ChunkLinker.unlink(state, provider, chunk);
    }
}
