package pvnrt.gas;

public interface MutableGasList extends IGasList {

    void clear();

    /// Adds gas and the given energy to the list.
    MutableGasList add(IGas gas, float amount, float energy);

    /// Adds gas initialised to the given temperature.
    default MutableGasList addAt(IGas gas, float amount, float temperature) {
        return add(gas, amount, amount * gas.getSpecificHeatCapacity() * gas.getMolarWeight() * temperature);
    }

    MutableGasList ejectAll(MutableGasList other);

    MutableGasList ejectRatio(MutableGasList other, float ratio);

    MutableGasList remove(IGas gas, float amount);

    float mix(MutableGasList other, float ourVolume, float theirVolume, float pressureBias);

    void addEnergy(float delta);
}
