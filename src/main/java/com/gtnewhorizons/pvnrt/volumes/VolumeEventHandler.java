package com.gtnewhorizons.pvnrt.volumes;

import java.util.ArrayList;
import java.util.concurrent.Future;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraftforge.event.world.ChunkEvent;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizons.pvnrt.atmosphere.Atmosphere;
import com.gtnewhorizons.pvnrt.atmosphere.Atmospheres;
import com.gtnewhorizons.pvnrt.atmosphere.PollutionSync;
import com.gtnewhorizons.pvnrt.atmosphere.RegionWeather;
import com.gtnewhorizons.pvnrt.flow.FlowSync;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent.Phase;
import cpw.mods.fml.common.gameevent.TickEvent.ServerTickEvent;
import cpw.mods.fml.common.gameevent.TickEvent.WorldTickEvent;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import lombok.SneakyThrows;

@EventBusSubscriber
public class VolumeEventHandler {

    /// Allocates every section's volumes, then fills them. Sections read from disk already have a [GasSection] holding
    /// their saved gas (see [GasVolumeDataManager]), which is placed back. Sections without one are newly generated, or
    /// were saved before this mod was installed, so they start full of the world's air. Sections that already have
    /// volumes belong to a chunk that was loaded before, like one restored from Forge's dormant chunk cache, and are
    /// kept as they are. The chunk is then linked into the world's [GasNetwork] so it gets ticked.
    ///
    /// Server only: clients don't simulate gas.
    @SubscribeEvent
    public static void onChunkLoaded(ChunkEvent.Load event) {
        if (!(event.world.getChunkProvider() instanceof ChunkProviderServer provider)) return;

        Chunk chunk = event.getChunk();
        Atmosphere atmosphere = Atmospheres.get(event.world);

        for (ExtendedBlockStorage ebs : chunk.getBlockStorageArray()) {
            if (ebs == null) continue;

            GasEBSExt ext = (GasEBSExt) ebs;
            GasSection section = ext.pvnrt$getGasSection();
            int sectionY = ebs.getYLocation() >> 4;

            if (section == null) {
                section = new GasSection();
                ext.pvnrt$setGasSection(section);

                SectionVolumeAllocator.allocateVolumes(event.world, chunk.xPosition, sectionY, chunk.zPosition, ebs, section);
                section.fillWithAir(atmosphere, new SectionPos(chunk.xPosition, sectionY, chunk.zPosition));
            } else if (section.volumes.isEmpty()) {
                SectionVolumeAllocator.allocateVolumes(event.world, chunk.xPosition, sectionY, chunk.zPosition, ebs, section);
                section.placeStoredGas();
            }
        }

        VolumeTicker.get(event.world).link(provider, chunk);
    }

    private static final int SKY_WAKE_INTERVAL = 20;

    private static final ReferenceOpenHashSet<World> tickingWorlds = new ReferenceOpenHashSet<>();

    @SubscribeEvent
    public static void onWorldTick(WorldTickEvent event) {
        if (event.phase == Phase.END) {
            tickingWorlds.add(event.world);
        }
    }

    /// Rebuilds sections whose blocks changed, ticks every world's gas in parallel, waits for all of them, then sends
    /// players the flows near them.
    @SneakyThrows
    @SubscribeEvent
    public static void onServerTickEnd(ServerTickEvent event) {
        if (event.phase == Phase.END) {
            ArrayList<World> worlds = new ArrayList<>(tickingWorlds);
            ArrayList<Future<?>> futures = new ArrayList<>();

            for (var world : worlds) {
                if (world instanceof WorldServer server) {
                    VolumeTicker.get(server).rebuildDirtySections(server);
                }
            }

            for (var world : worlds) {
                futures.add(VolumeTicker.submitTick(world));
            }

            tickingWorlds.clear();

            for (var task : futures) {
                task.get();
            }

            int tickCounter = MinecraftServer.getServer().getTickCounter();

            for (var world : worlds) {
                if (world instanceof WorldServer server) {
                    GasWorldState state = VolumeTicker.get(server).getState();

                    state.atmosphere.tick(RegionWeather.of(server));

                    if (tickCounter % SKY_WAKE_INTERVAL == 0) {
                        state.wakeSkyWhereAirChanged();
                    }

                    FlowSync.onServerTick(server, tickCounter);
                    PollutionSync.onServerTick(server, tickCounter);
                }
            }
        }
    }
}
