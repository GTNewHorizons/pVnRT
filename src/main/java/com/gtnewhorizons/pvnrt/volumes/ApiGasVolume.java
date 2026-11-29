package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.world.gen.ChunkProviderServer;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.api.GasStash;
import com.gtnewhorizons.pvnrt.api.IGasVolume;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/// [IGasVolume] over an [AttachedVolume]. Marks the volume's owners' chunks modified after every change, so the gas is
/// saved even when no gas crosses its links that tick.
@ApiStatus.Internal
final class ApiGasVolume implements IGasVolume {

    final AttachedVolume volume;
    private final ChunkProviderServer provider;

    /// The links touching this volume, removed along with it.
    final ObjectArrayList<ApiGasLink> links = new ObjectArrayList<>();

    ApiGasVolume(AttachedVolume volume, ChunkProviderServer provider) {
        this.volume = volume;
        this.provider = provider;
    }

    @Override
    public double getPressure() {
        return volume.mixture.getPressure();
    }

    @Override
    public double getTemperature() {
        return volume.mixture.getTemperature();
    }

    @Override
    public long getTotalAmount() {
        return volume.mixture.getTotalAmount();
    }

    @Override
    public long getAmount(@NotNull Gas gas) {
        return volume.mixture.getAmount(gas);
    }

    @Override
    public long getVolume() {
        return volume.mixture.getVolume();
    }

    @Override
    public boolean isEmpty() {
        return volume.mixture.isEmpty();
    }

    @Override
    public void setVolume(long litres) {
        volume.mixture.setVolume(litres);
        volume.wake();
        markModified();
    }

    @Override
    public void addOwner(int blockX, int blockZ) {
        volume.addOwner(blockX >> 4, blockZ >> 4);
    }

    @Override
    public void removeOwner(int blockX, int blockZ) {
        volume.removeOwner(blockX >> 4, blockZ >> 4);
    }

    @Override
    public @NotNull GasStash extract(@NotNull Gas gas, long amount) {
        GasStash stash = new GasStash(volume.extract(gas, amount));

        markModified();

        return stash;
    }

    @Override
    public @NotNull GasStash extractFraction(double fraction) {
        GasStash stash = new GasStash(volume.extractFraction(fraction, 0));

        markModified();

        return stash;
    }

    @Override
    public void absorb(@Nullable GasStash stash, long litres) {
        volume.absorb(stash == null ? null : stash.getMixture(), litres);
        markModified();
    }

    @Override
    public @NotNull GasStash splitOff(long litres) {
        GasStash stash = new GasStash(volume.splitOff(litres));

        markModified();

        return stash;
    }

    @Override
    public @NotNull GasStash copyShare(long litres) {
        return new GasStash(volume.copyShare(litres));
    }

    @Override
    public void wake() {
        volume.wake();
    }

    @Override
    public @NotNull GasStash remove() {
        for (ApiGasLink link : links.toArray(new ApiGasLink[0])) {
            link.remove();
        }

        if (volume.network != null) {
            volume.network.removeVolume(volume);
        }

        return new GasStash(volume.mixture);
    }

    private void markModified() {
        volume.markOwnersModified(provider);
    }
}
