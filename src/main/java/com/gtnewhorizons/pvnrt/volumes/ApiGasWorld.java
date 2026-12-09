package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.world.World;
import net.minecraft.world.gen.ChunkProviderServer;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.api.GasStash;
import com.gtnewhorizons.pvnrt.api.GasState;
import com.gtnewhorizons.pvnrt.api.GasWorld;
import com.gtnewhorizons.pvnrt.api.IGasLink;
import com.gtnewhorizons.pvnrt.api.IGasVolume;

/// [GasWorld] for a server world. A light wrapper made on each [GasWorld#get]; the state lives in [GasWorldState].
@ApiStatus.Internal
public final class ApiGasWorld implements GasWorld {

    private final GasWorldState state;
    private final ChunkProviderServer provider;

    private ApiGasWorld(GasWorldState state, ChunkProviderServer provider) {
        this.state = state;
        this.provider = provider;
    }

    public static @NotNull GasWorld get(@NotNull World world) {
        if (!(world.getChunkProvider() instanceof ChunkProviderServer provider)) {
            throw new IllegalArgumentException("Gas is only simulated in server worlds");
        }

        return new ApiGasWorld(VolumeTicker.get(world).getState(), provider);
    }

    @Override
    public @NotNull IGasVolume createVolume(long litres) {
        AttachedVolume volume = new AttachedVolume(litres);

        state.network.addVolume(volume);

        return new ApiGasVolume(volume, provider);
    }

    @Override
    public @NotNull IGasVolume createVolume(long litres, int ownerX, int ownerZ) {
        IGasVolume volume = createVolume(litres);

        volume.addOwner(ownerX, ownerZ);

        return volume;
    }

    @Override
    public @NotNull IGasLink connect(@NotNull IGasVolume first, @NotNull IGasVolume second, @NotNull LinkSpec link) {
        ApiGasVolume firstVolume = (ApiGasVolume) first;
        ApiGasVolume secondVolume = (ApiGasVolume) second;
        VolumeBorder border = state.network.addBorder(firstVolume.volume, secondVolume.volume, link.create(1), null,
            null);

        return new ApiGasLink(state, provider, link, border, null, firstVolume, secondVolume);
    }

    @Override
    public @NotNull IGasLink attach(@NotNull IGasVolume volume, int x, int y, int z, @NotNull LinkSpec link,
                                    boolean worldIsFirst) {
        ApiGasVolume owner = (ApiGasVolume) volume;
        WorldLink worldLink = state.worldLinks.add(provider, owner.volume, x, y, z, link, worldIsFirst);

        return new ApiGasLink(state, provider, link, null, worldLink, owner);
    }

    @Override
    public void vent(int x, int y, int z, @NotNull GasStash stash) {
        state.vent(provider, x, y, z, stash.getMixture());
    }

    @Override
    public @Nullable GasState getGasAt(int x, int y, int z) {
        Object target = state.blockTargets.inWorld(provider).find(x, y, z);

        if (target instanceof SectionPos sky) return state.atmosphere.getAir(sky.chunkX(), sky.sectionY(), sky.chunkZ());

        return target == null ? null : ((GasVolume) target).mixture;
    }

    @Override
    public @NotNull GasState getAir(int x, int y, int z) {
        return state.atmosphere.getAir(x >> 4, y >> 4, z >> 4);
    }

    @Override
    public long getPollution(int x, int z, @NotNull Gas gas) {
        return state.atmosphere.getExcess(x >> 4, z >> 4, gas);
    }

    @Override
    public double getPollutionLayerMoles(int x, int z) {
        return state.atmosphere.getLayerMoles(x >> 4, z >> 4);
    }

    @Override
    public long removePollution(int x, int z, @NotNull Gas gas, long amount) {
        return state.atmosphere.removeExcess(x >> 4, z >> 4, gas, amount);
    }

    @Override
    public long heat(int x, int y, int z, long millijoules) {
        return state.heat(provider, x, y, z, millijoules, MIN_COOLED_KELVIN);
    }
}
