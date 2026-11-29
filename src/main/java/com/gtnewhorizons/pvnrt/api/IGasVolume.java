package com.gtnewhorizons.pvnrt.api;

import javax.annotation.Nonnegative;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.Gas;

/// A body of gas owned by a machine or a network of pipes, simulated alongside the world's gas. Create one with
/// [GasWorld#createVolume] and join it to other volumes or the world with [GasWorld#connect] and [GasWorld#attach].
///
/// Every change wakes the volume and marks its owners' chunks modified, so their tile entities are saved with the new
/// gas. Gas only moves between this volume and stashes, so nothing here creates or destroys it.
///
/// Only use on the server thread, from machine ticks or events; never from a [PumpBehaviour].
public interface IGasVolume extends GasState {

    /// Grows or shrinks the volume without changing its gas, so its pressure changes. Prefer [#absorb] and [#splitOff]
    /// for pipes joining and leaving, which keep the pressure.
    void setVolume(@Nonnegative long litres);

    /// Records an owner at a block, whose chunk is marked modified when the gas changes. Call once per owning block,
    /// like once per pipe.
    void addOwner(int blockX, int blockZ);

    /// Requirement: an owner was added at a block in the same chunk and not removed since.
    void removeOwner(int blockX, int blockZ);

    /// Takes up to `amount` micromoles of `gas` out, with the energy it carries.
    @Contract("_, _ -> new")
    @NotNull
    GasStash extract(@NotNull Gas gas, @Nonnegative long amount);

    /// Takes `fraction` of everything out, each gas and the energy alike, so it leaves at the same temperature.
    @Contract("_ -> new")
    @NotNull
    GasStash extractFraction(double fraction);

    /// Grows by `litres` and takes in all of `stash`'s gas, leaving it empty. With `litres` 0 this just adds the gas.
    void absorb(@Nullable GasStash stash, @Nonnegative long litres);

    /// Shrinks by `litres` and returns that share of the gas, at the same pressure and temperature, as when a pipe
    /// leaves a network. Requirement: `litres` is at most the volume.
    @Contract("_ -> new")
    @NotNull
    GasStash splitOff(@Nonnegative long litres);

    /// A copy of the share of the gas `litres` of this volume hold, without taking it out, for saving.
    @Contract("_ -> new")
    @NotNull
    GasStash copyShare(@Nonnegative long litres);

    /// Makes sure the volume is simulated next tick. Changes made through this interface do this already; call it after
    /// changing something the simulation reads indirectly.
    void wake();

    /// Stops simulating the volume, removes all of its links, and returns its gas. Vent the gas to release it into the
    /// world, or keep it to restore later; dropping it destroys it.
    @Contract(" -> new")
    @NotNull
    GasStash remove();
}
