package pvnrt.gas;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;

@SuppressWarnings("ForLoopReplaceableByForEach")
public class GasList implements Cloneable, MutableGasList {

    private static final float R = 8.314f;             // J/(mol·K)
    private static final float DEFAULT_TEMPERATURE = 293f; // K, fallback for empty voxels

    public List<GasStack> gasses = new ArrayList<>();

    /// Amount of energy (in joules)
    public float energy;

    public GasList() {
    }

    public GasList(IGasList other) {
        this.gasses = new ArrayList<>(0);

        for (var gas : other) {
            this.gasses.add(gas.clone());
        }

        this.energy = other.getEnergy();
    }

    @Override
    public void clear() {
        this.gasses.clear();
        this.energy = 0;
    }

    @Override
    public GasList add(IGas gas, float amount, float energy) {
        this.energy += energy;

        final int len = this.gasses.size();

        for (int i = 0; i < len; i++) {
            var stack = this.gasses.get(i);

            if (stack.gas == gas) {
                stack.amount += amount;
                return this;
            }
        }

        this.gasses.add(new GasStack(gas, amount));

        return this;
    }

    @Override
    public GasList addAt(IGas gas, float amount, float temperature) {
        return (GasList) MutableGasList.super.addAt(gas, amount, temperature);
    }

    @Override
    public GasList ejectAll(MutableGasList other) {
        float nTotal = 0f;
        final int len = this.gasses.size();
        for (int i = 0; i < len; i++) nTotal += this.gasses.get(i).amount;

        float ePerMol = nTotal > 0f ? this.energy / nTotal : 0f;

        for (int i = 0; i < len; i++) {
            var stack = this.gasses.get(i);
            other.add(stack.gas, stack.amount, ePerMol * stack.amount);
        }

        this.clear();

        return this;
    }

    @Override
    public MutableGasList ejectRatio(MutableGasList other, float ratio) {
        float nTotal = 0f;
        final int len = this.gasses.size();
        for (int i = 0; i < len; i++) nTotal += this.gasses.get(i).amount;

        float ePerMol = nTotal > 0f ? this.energy / nTotal : 0f;

        for (int i = 0; i < len; i++) {
            var stack = this.gasses.get(i);

            float xfer = stack.amount * ratio;

            stack.amount -= xfer;
            this.energy -= ePerMol * xfer;
            other.add(stack.gas, xfer, ePerMol * xfer);
        }

        return this;
    }

    @Override
    public void addEnergy(float delta) {
        this.energy += delta;
    }

    @Override
    public GasList remove(IGas gas, float amount) {
        final int len = this.gasses.size();

        for (int i = 0; i < len; i++) {
            var stack = this.gasses.get(i);

            if (stack.gas == gas) {
                stack.amount -= amount;

                if (stack.isEmpty()) {
                    this.gasses.remove(i);
                }

                return this;
            }
        }

        return this;
    }

    @Override
    public float getPressure(float volume) {
        float mols = 0f, heatCapacity = 0f;

        final int lenA = this.gasses.size();
        for (int i = 0; i < lenA; i++) {
            var s = this.gasses.get(i);
            mols += s.amount;
            heatCapacity += s.amount * s.gas.getSpecificHeatCapacity() * s.gas.getMolarWeight();
        }

        float temp = heatCapacity > 0f ? this.energy / heatCapacity : DEFAULT_TEMPERATURE;

        return mols * R * temp / volume;
    }

    @Override
    public float getTemperature() {
        float heatCapacity = 0f;

        final int lenA = this.gasses.size();
        for (int i = 0; i < lenA; i++) {
            var s = this.gasses.get(i);
            heatCapacity += s.amount * s.gas.getSpecificHeatCapacity() * s.gas.getMolarWeight();
        }

        return heatCapacity > 0f ? this.energy / heatCapacity : DEFAULT_TEMPERATURE;
    }

    @Override
    public float mix(MutableGasList other, float ourVolume, float theirVolume, float pressureBias) {
        // Single pass over this: total moles and mixture heat capacity (J/K for the whole voxel).
        // Cp_total = sum(n_i * shc_i * M_i), so T = energy / Cp_total via H = n*Cp*T.
        float molsA = 0f, heatCapA = 0f;
        final int lenA = this.gasses.size();
        for (int i = 0; i < lenA; i++) {
            var s = this.gasses.get(i);
            molsA += s.amount;
            heatCapA += s.amount * s.gas.getSpecificHeatCapacity() * s.gas.getMolarWeight();
        }

        // Single pass over other: same computation, dispatched by concrete type to avoid iterator allocation.
        float molsB = 0f, heatCapB = 0f;
        if (other instanceof GasList list) {
            final int lenB = list.gasses.size();
            for (int i = 0; i < lenB; i++) {
                var s = list.gasses.get(i);
                molsB += s.amount;
                heatCapB += s.amount * s.gas.getSpecificHeatCapacity() * s.gas.getMolarWeight();
            }
        } else if (other instanceof FixedGasList fixed) {
            final int lenB = fixed.base.gasses.size();
            for (int i = 0; i < lenB; i++) {
                var s = fixed.base.gasses.get(i);
                molsB += s.amount;
                heatCapB += s.amount * s.gas.getSpecificHeatCapacity() * s.gas.getMolarWeight();
            }
        } else {
            for (var s : other) {
                molsB += s.amount;
                heatCapB += s.amount * s.gas.getSpecificHeatCapacity() * s.gas.getMolarWeight();
            }
        }

        // T = H / Cp_total; fall back to DEFAULT_TEMPERATURE for empty or unheated voxels.
        float tempA = heatCapA > 0f ? this.energy / heatCapA : DEFAULT_TEMPERATURE;
        float tempB = heatCapB > 0f ? other.getEnergy() / heatCapB : DEFAULT_TEMPERATURE;
        if (tempA < 1f) tempA = 1f;
        if (tempB < 1f) tempB = 1f;

        // pV = nRT
        float pressureA = molsA * R * tempA / ourVolume + pressureBias;
        float pressureB = molsB * R * tempB / theirVolume;

        float deltaP = pressureA - pressureB;
        float totalP = pressureA + pressureB;
        if (totalP == 0f || deltaP == 0f) return 0f;

        // Transfer fraction of the source's moles this tick.
        // frac = |deltaP| / (2*(pressureA+pressureB)) is derived so that after transfer pressureA' >= pressureB' (no overshoot).
        // This means the larger the pressure difference, the more is moved, converging in ~2 ticks
        // for a large step-change and approaching zero as the voxels equalize.
        float frac = Math.abs(deltaP) / (totalP * 2f);

        float moved = 0f;

        if (deltaP > 0f) {
            // Flow: this → other. Transfer each species by its fraction of this voxel.
            float energyDensityA = molsA > 0f ? this.energy / molsA : 0f;
            for (int i = 0; i < lenA; i++) {
                var stack = this.gasses.get(i);
                float amount = stack.amount * frac;
                stack.amount -= amount;
                other.add(stack.gas, amount, energyDensityA * amount);
                moved += amount;
            }
            this.energy -= energyDensityA * moved;
        } else {
            // Flow: other → this.
            float energyDensityB = molsB > 0f ? other.getEnergy() / molsB : 0f;

            if (other instanceof GasList list) {
                final int lenB = list.gasses.size();
                for (int i = 0; i < lenB; i++) {
                    var stack = list.gasses.get(i);
                    float amount = stack.amount * frac;
                    stack.amount -= amount;
                    this.add(stack.gas, amount, energyDensityB * amount);
                    moved -= amount;
                }
                list.energy -= energyDensityB * (-moved);
            } else if (other instanceof FixedGasList fixed) {
                // Infinite reservoir: we receive gas at the reservoir's composition, but it never depletes.
                final int lenB = fixed.base.gasses.size();
                for (int i = 0; i < lenB; i++) {
                    var stack = fixed.base.gasses.get(i);
                    float amount = stack.amount * frac;
                    this.add(stack.gas, amount, energyDensityB * amount);
                    moved -= amount;
                }
            } else {
                for (var stack : other) {
                    float amount = stack.amount * frac;
                    other.remove(stack.gas, amount);
                    this.add(stack.gas, amount, energyDensityB * amount);
                    moved -= amount;
                }
                other.addEnergy(energyDensityB * moved);
            }
        }

        return moved;
    }

    @Override
    public float get(IGas gas) {
        final int len = this.gasses.size();

        for (int i = 0; i < len; i++) {
            var stack = this.gasses.get(i);

            if (stack.gas == gas) {
                return stack.amount;
            }
        }

        return 0;
    }

    @Override
    public float getEnergy() {
        return energy;
    }

    @Override
    public @NotNull Iterator<GasStack> iterator() {
        return this.gasses.iterator();
    }

    @Override
    public float totalAmount() {
        float amount = 0;

        final int len = this.gasses.size();

        for (int i = 0; i < len; i++) {
            amount += this.gasses.get(i).amount;
        }

        return amount;
    }

    @Override
    public GasList clone() {
        try {
            GasList clone = (GasList) super.clone();

            final int len = this.gasses.size();

            clone.gasses = new ArrayList<>(len);

            for (int i = 0; i < len; i++) {
                clone.gasses.add(this.gasses.get(i)
                    .clone());
            }

            return clone;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError();
        }
    }

    @Override
    public String toString() {
        return "GasList{" + "gasses=" + gasses + ", energy=" + NumberFormatUtil.formatNumber(energy) + "J}";
    }
}
