package com.gtnewhorizons.pvnrt.atmosphere;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants.NBT;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.GasRegistry;
import com.gtnewhorizons.pvnrt.PVnRT;
import com.gtnewhorizons.pvnrt.registry.IRegistryKey;
import com.gtnewhorizons.pvnrt.registry.ObjectName;

import it.unimi.dsi.fastutil.objects.Reference2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap;

/// How far one region's air has drifted from clean air: micromoles of each gas above (or, for gases used up, below)
/// what clean air would hold in the region's mixing layer. See [PollutedAtmosphere].
public final class PollutionRegion {

    private static final String GASES = "gases";
    private static final String GAS = "gas";
    private static final String AMOUNT = "amount";

    private final Reference2LongOpenHashMap<Gas> excess = new Reference2LongOpenHashMap<>();

    /// Micromoles of `gas` above clean air, negative if it's been used up.
    public long getExcess(@NotNull Gas gas) {
        return excess.getLong(gas);
    }

    /// Every gas with an excess, and how much. Must not be modified by callers.
    public @NotNull Reference2LongOpenHashMap<Gas> getExcesses() {
        return excess;
    }

    void add(@NotNull Gas gas, long amount) {
        if (amount != 0 && excess.addTo(gas, amount) + amount == 0) {
            excess.removeLong(gas);
        }
    }

    /// Lets each gas's excess decay for `ticks`, by its atmospheric half-life, and also by its rain half-life if it's
    /// been `raining`.
    void decay(int ticks, boolean raining) {
        var entries = excess.reference2LongEntrySet().fastIterator();

        while (entries.hasNext()) {
            Reference2LongMap.Entry<Gas> entry = entries.next();
            Gas gas = entry.getKey();
            double halfLives = ticks / gas.getAtmosphericHalfLife() + (raining ? ticks / gas.getRainHalfLife() : 0);
            long decayed = Math.round(entry.getLongValue() * Math.pow(0.5, halfLives));

            if (decayed == 0) {
                entries.remove();
            } else {
                entry.setValue(decayed);
            }
        }
    }

    /// Whether every gas's excess is smaller than `threshold` micromoles either way.
    boolean isNegligible(long threshold) {
        for (long amount : excess.values()) {
            if (Math.abs(amount) >= threshold) return false;
        }

        return true;
    }

    @Contract(" -> new")
    @NotNull
    NBTTagCompound write() {
        NBTTagList gases = new NBTTagList();

        for (Reference2LongMap.Entry<Gas> entry : excess.reference2LongEntrySet()) {
            NBTTagCompound tag = new NBTTagCompound();

            tag.setString(GAS, entry.getKey().getId().toString());
            tag.setLong(AMOUNT, entry.getLongValue());
            gases.appendTag(tag);
        }

        NBTTagCompound tag = new NBTTagCompound();

        tag.setTag(GASES, gases);

        return tag;
    }

    /// Reads a region [#write] wrote. Gases that are no longer registered are dropped.
    @Contract("_ -> new")
    static @NotNull PollutionRegion read(@NotNull NBTTagCompound tag) {
        PollutionRegion region = new PollutionRegion();
        NBTTagList gases = tag.getTagList(GASES, NBT.TAG_COMPOUND);

        for (int i = 0; i < gases.tagCount(); i++) {
            NBTTagCompound entry = gases.getCompoundTagAt(i);
            String name = entry.getString(GAS);
            ObjectName id = ObjectName.parse(name);
            IRegistryKey<Gas> key = id == null ? null : GasRegistry.INSTANCE.getKey(id);

            if (key == null) {
                PVnRT.LOG.warn("Dropping unknown gas '{}' from saved pollution", name);
                continue;
            }

            region.add(key.getObject(), entry.getLong(AMOUNT));
        }

        return region;
    }
}
