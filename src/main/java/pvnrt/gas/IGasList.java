package pvnrt.gas;

public interface IGasList extends Iterable<GasStack> {

    MutableGasList EMPTY = new FixedGasList(new GasList());

    float get(IGas gas);

    float getEnergy();

    float totalAmount();

    GasList clone();
}
