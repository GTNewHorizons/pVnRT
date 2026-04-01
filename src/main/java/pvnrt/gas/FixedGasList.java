package pvnrt.gas;

import java.util.Iterator;

import org.jetbrains.annotations.NotNull;

/// A mutable [IGasList] that ignores any changes to it. This is useful for gas reservoirs that should interact with
/// other reservoirs, but never change (like the atmosphere).
public class FixedGasList implements MutableGasList {

    public final GasList base;

    private final Iter iter = new Iter();

    public FixedGasList(GasList base) {
        this.base = base;
    }

    @Override
    public void clear() {

    }

    @Override
    public MutableGasList add(IGas gas, float amount, float energy) {
        return this;
    }

    @Override
    public MutableGasList ejectAll(MutableGasList other) {
        return this;
    }

    @Override
    public MutableGasList ejectRatio(MutableGasList other, float ratio) {
        final var gasses = base.gasses;

        float nTotal = 0f;
        final int len = gasses.size();
        for (int i = 0; i < len; i++) nTotal += gasses.get(i).amount;

        float ePerMol = nTotal > 0f ? base.energy / nTotal : 0f;

        for (int i = 0; i < len; i++) {
            var stack = gasses.get(i);

            float xfer = stack.amount * ratio;

            other.add(stack.gas, xfer, ePerMol * xfer);
        }

        return this;
    }

    @Override
    public MutableGasList remove(IGas gas, float amount) {
        return this;
    }

    @Override
    public float mix(MutableGasList other, float ourVolume, float theirVolume, float pressureBias) {
        return 0;
    }

    @Override
    public void addEnergy(float delta) {

    }

    @Override
    public float get(IGas gas) {
        return base.get(gas);
    }

    @Override
    public float getPressure(float volume) {
        return base.getPressure(volume);
    }

    @Override
    public float getTemperature() {
        return base.getTemperature();
    }

    @Override
    public float getEnergy() {
        return base.getEnergy();
    }

    @Override
    public float totalAmount() {
        return base.totalAmount();
    }

    @Override
    public GasList clone() {
        return new GasList(base);
    }

    @Override
    public @NotNull Iterator<GasStack> iterator() {
        iter.reset();
        return iter;
    }

    @Override
    public String toString() {
        return "FixedGasList{" + "base=" + base + '}';
    }

    private class Iter implements Iterator<GasStack> {

        private int i = 0;
        private final GasStack stack = new GasStack(null, 0);

        public void reset() {
            i = 0;
        }

        @Override
        public boolean hasNext() {
            return i < base.gasses.size();
        }

        @Override
        public GasStack next() {
            var other = base.gasses.get(i++);

            stack.gas = other.gas;
            stack.amount = other.amount;

            return stack;
        }
    }
}
