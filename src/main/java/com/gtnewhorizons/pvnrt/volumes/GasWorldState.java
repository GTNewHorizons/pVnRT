package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.world.gen.ChunkProviderServer;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.atmosphere.Atmosphere;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;

/// Everything pVnRT keeps about one world's gas besides what's stored in its chunks: the network of loaded volumes, the
/// atmosphere above it, and the links from attached volumes into the world. Must not reference the world, since it's
/// kept in a map keyed weakly by it.
///
/// Not thread safe. Only used on the server thread outside the gas tick.
public final class GasWorldState {

    public final GasNetwork network = new GasNetwork();
    public final Atmosphere atmosphere;
    public final BlockTargets blockTargets;
    public final WorldLinks worldLinks;

    public GasWorldState(@NotNull Atmosphere atmosphere) {
        this.atmosphere = atmosphere;
        this.blockTargets = new BlockTargets(network, atmosphere);
        this.worldLinks = new WorldLinks(network, blockTargets);
    }

    /// Releases `gas` into the world at a block: into the gas [BlockTargets] finds there, shared by how many of the
    /// open blocks each target holds, or into the sky. `gas` is left empty. If the block is completely enclosed, the gas
    /// has nowhere to go and is discarded, which the ledger counts.
    public void vent(@NotNull ChunkProviderServer provider, int x, int y, int z, @NotNull GasMixture gas) {
        vent(blockTargets.inWorld(provider), x, y, z, gas);
    }

    /// [#vent], finding the gas at blocks with `lookup`. Package-private so tests can supply a world.
    void vent(@NotNull BlockTargets.GasAtBlock lookup, int x, int y, int z, @NotNull GasMixture gas) {
        if (gas.isEmpty()) return;

        Object2IntOpenHashMap<Object> targets = BlockTargets.find(lookup, x, y, z);

        if (targets.isEmpty()) {
            GasLedger.recordDiscarded(gas.getEnergy());
            gas.transferFraction(new GasMixture(0), 1);
            return;
        }

        int remaining = 0;

        for (int count : targets.values()) {
            remaining += count;
        }

        for (Object2IntMap.Entry<Object> target : targets.object2IntEntrySet()) {
            GasMixture share = new GasMixture(0);

            gas.transferFraction(share, (double) target.getIntValue() / remaining);
            remaining -= target.getIntValue();

            release(target.getKey(), share);
        }
    }

    public long heat(@NotNull ChunkProviderServer provider, int x, int y, int z, long millijoules,
        double minTemperature) {
        return heat(blockTargets.inWorld(provider), x, y, z, millijoules, minTemperature);
    }

    long heat(@NotNull BlockTargets.GasAtBlock lookup, int x, int y, int z, long millijoules, double minTemperature) {
        if (millijoules == 0) return 0;

        Object2IntOpenHashMap<Object> targets = BlockTargets.find(lookup, x, y, z);
        int total = 0;

        for (int count : targets.values()) {
            total += count;
        }

        long applied = 0;

        for (Object2IntMap.Entry<Object> target : targets.object2IntEntrySet()) {
            if (!(target.getKey() instanceof GasVolume volume)) continue;

            long share = Math.round((double) millijoules * target.getIntValue() / total);

            if (share < 0) {
                share = Math.max(share, getEnergyAbove(volume.mixture, minTemperature));
            }

            if (share == 0) continue;

            if (share > 0) {
                GasLedger.recordCreated(share);
            } else {
                GasLedger.recordDiscarded(-share);
            }

            volume.mixture.addEnergy(share);
            volume.recordEnergy(share);
            volume.wake();
            applied += share;
        }

        return applied;
    }

    /// Negative: the energy that cools `mixture` to `temperature`.
    private static long getEnergyAbove(GasMixture mixture, double temperature) {
        if (mixture.isEmpty() || mixture.getTemperature() <= temperature) return 0;

        long floor = 0;

        for (int i = 0; i < mixture.getSpeciesCount(); i++) {
            floor += GasMixture.getIdealEnergy(mixture.getGas(i), mixture.getAmount(i), temperature);
        }

        return Math.min(0, floor - mixture.getEnergy());
    }

    public void wakeSkyWhereAirChanged() {
        Atmosphere.ChunkFilter changed = atmosphere.takeAirChanges();

        if (changed == null) return;

        for (VolumeBorder border : network.getBorders()) {
            if (border.getSecond() instanceof SkyVolume sky && sky.isIn(changed)) {
                network.wake(border.getFirst());
            } else if (border.getFirst() instanceof SkyVolume sky && sky.isIn(changed)) {
                network.wake(border.getSecond());
            }
        }
    }

    private void release(Object target, GasMixture share) {
        if (target instanceof SectionPos sky) {
            atmosphere.release(sky.chunkX(), sky.sectionY(), sky.chunkZ(), share);
        } else {
            ((GasVolume) target).absorb(share);
        }
    }
}
