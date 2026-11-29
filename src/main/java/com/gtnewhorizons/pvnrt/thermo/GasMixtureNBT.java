package com.gtnewhorizons.pvnrt.thermo;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.GasRegistry;
import com.gtnewhorizons.pvnrt.PVnRT;
import com.gtnewhorizons.pvnrt.registry.IRegistryKey;
import com.gtnewhorizons.pvnrt.registry.ObjectName;

/// Saves a [GasMixture]'s contents and energy to NBT. Gases are saved by name, so saves survive registry ids changing.
/// The volume isn't saved: it belongs to whatever holds the mixture.
public final class GasMixtureNBT {

    private GasMixtureNBT() { }

    private static final String GASES = "gases";
    private static final String GAS = "gas";
    private static final String AMOUNT = "amount";
    private static final String ENERGY = "energy";

    @Contract("_ -> new")
    public static @NotNull NBTTagCompound write(@NotNull GasMixture mixture) {
        NBTTagList gases = new NBTTagList();

        for (int i = 0; i < mixture.getSpeciesCount(); i++) {
            NBTTagCompound entry = new NBTTagCompound();

            entry.setString(GAS, mixture.getGas(i).getId().toString());
            entry.setLong(AMOUNT, mixture.getAmount(i));

            gases.appendTag(entry);
        }

        NBTTagCompound tag = new NBTTagCompound();

        tag.setTag(GASES, gases);
        tag.setLong(ENERGY, mixture.getEnergy());

        return tag;
    }

    /// Reads a mixture [#write] wrote, with a volume of 0. Gases that are no longer registered are dropped along with
    /// their share of the energy.
    @Contract("_ -> new")
    public static @NotNull GasMixture read(@NotNull NBTTagCompound tag) {
        NBTTagList gases = tag.getTagList(GASES, NBT.TAG_COMPOUND);
        GasMixture mixture = new GasMixture(0);

        long savedAmount = 0;

        for (int i = 0; i < gases.tagCount(); i++) {
            NBTTagCompound entry = gases.getCompoundTagAt(i);
            long amount = entry.getLong(AMOUNT);
            Gas gas = findGas(entry.getString(GAS));

            savedAmount += amount;

            if (gas != null) {
                mixture.add(gas, amount, 0);
            }
        }

        mixture.addEnergy(getKeptEnergy(tag.getLong(ENERGY), mixture.getTotalAmount(), savedAmount));

        return mixture;
    }

    private static @Nullable Gas findGas(String name) {
        ObjectName id = ObjectName.parse(name);
        IRegistryKey<Gas> key = id == null ? null : GasRegistry.INSTANCE.getKey(id);

        if (key == null) {
            PVnRT.LOG.warn("Dropping unknown gas '{}' from saved mixture", name);
            return null;
        }

        return key.getObject();
    }

    private static long getKeptEnergy(long energy, long keptAmount, long savedAmount) {
        if (keptAmount == savedAmount) return energy;
        if (savedAmount == 0) return 0;

        return Math.round(energy * ((double) keptAmount / savedAmount));
    }
}
