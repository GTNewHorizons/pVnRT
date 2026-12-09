package com.gtnewhorizons.pvnrt.api;

import javax.annotation.Nonnegative;

import net.minecraft.world.World;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.volumes.ApiGasWorld;
import com.gtnewhorizons.pvnrt.volumes.LinkSpec;

/// A world's gas, as machines and pipes see it.
///
/// Only use on the server thread, from machine ticks or events; never from a [PumpBehaviour].
public interface GasWorld {

    /// Requirement: `world` is a server world.
    static @NotNull GasWorld get(@NotNull World world) {
        return ApiGasWorld.get(world);
    }

    /// Creates an empty volume of `litres` and starts simulating it.
    @Contract("_ -> new")
    @NotNull
    IGasVolume createVolume(@Nonnegative long litres);

    /// Creates an empty volume of `litres` with one owner at a block, like a machine's tank.
    @Contract("_, _, _ -> new")
    @NotNull
    IGasVolume createVolume(@Nonnegative long litres, int ownerX, int ownerZ);

    /// Links two volumes. `first` is a pump's inlet.
    @NotNull
    IGasLink connect(@NotNull IGasVolume first, @NotNull IGasVolume second, @NotNull LinkSpec link);

    /// Links a volume to the world's gas at a block: the gas there, or failing that the gas in the open blocks beside
    /// it, or the sky. The link follows the world's gas as blocks change and chunks load. `worldIsFirst` makes the world
    /// a pump's inlet.
    @NotNull
    IGasLink attach(@NotNull IGasVolume volume, int x, int y, int z, @NotNull LinkSpec link, boolean worldIsFirst);

    /// Releases a stash into the world at a block: into the gas there or beside it, or the sky. The stash is left
    /// empty. If the block is completely enclosed, the gas has nowhere to go and is lost.
    void vent(int x, int y, int z, @NotNull GasStash stash);

    /// The world's gas at a block, or null if the block can't hold gas, isn't loaded, or is underground with no
    /// section. Open sky reports the atmosphere's air. Read-only.
    @Nullable
    GasState getGasAt(int x, int y, int z);

    /// The sky's air at a block's height, pollution included. Read-only.
    @NotNull
    GasState getAir(int x, int y, int z);

    /// Micromoles of `gas` above clean air in a block's region, negative when used up.
    long getPollution(int x, int z, @NotNull Gas gas);

    double getPollutionLayerMoles(int x, int z);

    long removePollution(int x, int z, @NotNull Gas gas, @Nonnegative long amount);

    /// Heats the gas at or beside a block, cooling no lower than `MIN_COOLED_KELVIN`. Returns what was applied.
    long heat(int x, int y, int z, long millijoules);

    double MIN_COOLED_KELVIN = 20;
}
