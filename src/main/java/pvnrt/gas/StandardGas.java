package pvnrt.gas;

import net.minecraft.util.ResourceLocation;

public class StandardGas implements IGas {

    private final ResourceLocation id;
    private final float molarWeight;
    private final float specificHeatCapacity;

    private int numericId;

    public StandardGas(ResourceLocation id, float molarWeight, float specificHeatCapacity) {
        this.id = id;
        this.molarWeight = molarWeight;
        this.specificHeatCapacity = specificHeatCapacity;

        GasRegistry.register(this);
    }

    @Override
    public ResourceLocation getId() {
        return id;
    }

    @Override
    public int getNumericId() {
        return numericId;
    }

    @Override
    public void setNumericId(int numericId) {
        this.numericId = numericId;
    }

    @Override
    public String getDisplayName(GasStack stack) {
        return "something";
    }

    @Override
    public GasStats getStats(GasStack stack, float volume) {
        return new GasStats(GasState.GAS, 101000f, 293f);
    }

    @Override
    public float getMolarWeight() {
        return molarWeight;
    }

    @Override
    public float getSpecificHeatCapacity() {
        return specificHeatCapacity;
    }

    @Override
    public String toString() {
        return id.toString();
    }
}
