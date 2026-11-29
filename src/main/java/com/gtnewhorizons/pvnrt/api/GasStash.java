package com.gtnewhorizons.pvnrt.api;

import javax.annotation.Nonnegative;

import net.minecraft.nbt.NBTTagCompound;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasMixtureNBT;
import com.gtnewhorizons.pvnrt.volumes.GasLedger;

/// Gas and its energy outside any volume: what a filter caught, a pipe's share while it's between networks, or gas
/// about to be vented. Amounts are micromoles and energy is millijoules.
///
/// Everything that moves gas between stashes and volumes conserves it exactly. The only ways to create or destroy gas
/// are [#create] and [#discard], so every place that does is easy to find.
public final class GasStash {

    private final GasMixture mixture;

    @ApiStatus.Internal
    public GasStash(@NotNull GasMixture mixture) {
        this.mixture = mixture;
    }

    @Contract(" -> new")
    public static @NotNull GasStash empty() {
        return new GasStash(new GasMixture(0));
    }

    /// Creates gas from nothing: `amount` micromoles of `gas` at `temperature`, with the energy an ideal gas has at that
    /// temperature. A source of gas and energy, like a recipe's output; use it deliberately.
    @Contract("_, _, _ -> new")
    public static @NotNull GasStash create(@NotNull Gas gas, @Nonnegative long amount, double temperature) {
        GasMixture mixture = new GasMixture(0);
        long energy = GasMixture.getIdealEnergy(gas, amount, temperature);

        mixture.add(gas, amount, energy);
        GasLedger.recordCreated(energy);

        return new GasStash(mixture);
    }

    /// Reads a stash [#save] wrote. Not a source: the gas existed when it was saved.
    @Contract("_ -> new")
    public static @NotNull GasStash load(@NotNull NBTTagCompound tag) {
        return new GasStash(GasMixtureNBT.read(tag));
    }

    @Contract(" -> new")
    public @NotNull NBTTagCompound save() {
        return GasMixtureNBT.write(mixture);
    }

    /// Moves all of `other`'s gas and energy into this stash, leaving `other` empty.
    public void absorb(@NotNull GasStash other) {
        other.mixture.transferFraction(mixture, 1);
    }

    /// Destroys the gas and its energy, leaving the stash empty. A sink, like a recipe consuming gas; use it
    /// deliberately.
    public void discard() {
        GasLedger.recordDiscarded(mixture.getEnergy());
        mixture.transferFraction(new GasMixture(0), 1);
    }

    public boolean isEmpty() {
        return mixture.isEmpty();
    }

    /// Micromoles of one gas.
    public long getAmount(@NotNull Gas gas) {
        return mixture.getAmount(gas);
    }

    /// Micromoles of every gas together.
    public long getTotalAmount() {
        return mixture.getTotalAmount();
    }

    /// Millijoules.
    public long getEnergy() {
        return mixture.getEnergy();
    }

    /// The number of different gases.
    public int getGasCount() {
        return mixture.getSpeciesCount();
    }

    /// Requirement: `index < getGasCount()`.
    public @NotNull Gas getGas(int index) {
        return mixture.getGas(index);
    }

    @ApiStatus.Internal
    public @NotNull GasMixture getMixture() {
        return mixture;
    }
}
