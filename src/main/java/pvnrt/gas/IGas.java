package pvnrt.gas;

import net.minecraft.util.ResourceLocation;

public interface IGas {

    ResourceLocation getId();

    int getNumericId();
    void setNumericId(int id);

    String getDisplayName(GasStack stack);

    /// Calculates this gas's statistics (state of matter, temperature, pressure, etc) for a given amount of gas in a
    /// given volume.
    /// @param volume The volume in liters
    GasStats getStats(GasStack stack, float volume);

    /// g/mol
    float getMolarWeight();

    /// joules / (g*K)
    float getSpecificHeatCapacity();
}
