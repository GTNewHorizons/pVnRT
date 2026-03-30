package pvnrt.gas;

public interface IGasList extends Iterable<GasStack> {

    MutableGasList EMPTY = new FixedGasList(new GasList());

    float get(IGas gas);

    /// Gets the pressure if this amount of gas was in a given volume, in pascals
    float getPressure(float volume);

    /// Gets the pressure if this amount of gas was in a given volume, in pascals
    float getTemperature();

    float getEnergy();

    float totalAmount();

    GasList clone();
}
