package pvnrt.gas;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.jetbrains.annotations.NotNull;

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
    public float mix(MutableGasList other, float ourVolume, float theirVolume) {
        // Single pass over this: total moles and mixture heat capacity (J/K for the whole voxel).
        // Cp_total = sum(n_i * shc_i * M_i), so T = energy / Cp_total via H = n*Cp*T.
        float nA = 0f, cpA = 0f;
        final int lenA = this.gasses.size();
        for (int i = 0; i < lenA; i++) {
            var s = this.gasses.get(i);
            nA += s.amount;
            cpA += s.amount * s.gas.getSpecificHeatCapacity() * s.gas.getMolarWeight();
        }

        // Single pass over other: same computation, dispatched by concrete type to avoid iterator allocation.
        float nB = 0f, cpB = 0f;
        if (other instanceof GasList list) {
            final int lenB = list.gasses.size();
            for (int i = 0; i < lenB; i++) {
                var s = list.gasses.get(i);
                nB += s.amount;
                cpB += s.amount * s.gas.getSpecificHeatCapacity() * s.gas.getMolarWeight();
            }
        } else if (other instanceof FixedGasList fixed) {
            final int lenB = fixed.base.gasses.size();
            for (int i = 0; i < lenB; i++) {
                var s = fixed.base.gasses.get(i);
                nB += s.amount;
                cpB += s.amount * s.gas.getSpecificHeatCapacity() * s.gas.getMolarWeight();
            }
        } else {
            for (var s : other) {
                nB += s.amount;
                cpB += s.amount * s.gas.getSpecificHeatCapacity() * s.gas.getMolarWeight();
            }
        }

        // T = H / Cp_total; fall back to DEFAULT_TEMPERATURE for empty or unheated voxels.
        float tA = cpA > 0f ? this.energy / cpA : DEFAULT_TEMPERATURE;
        float tB = cpB > 0f ? other.getEnergy() / cpB : DEFAULT_TEMPERATURE;
        if (tA < 1f) tA = 1f;
        if (tB < 1f) tB = 1f;

        // pV = nRT
        float pA = nA * R * tA / ourVolume;
        float pB = nB * R * tB / theirVolume;

        float dP   = pA - pB;
        float pSum = pA + pB;
        if (pSum == 0f || dP == 0f) return 0f;

        // Transfer fraction of the source's moles this tick.
        // frac = |dP| / (2*(pA+pB)) is derived so that after transfer pA' >= pB' (no overshoot).
        // This means the larger the pressure difference, the more is moved, converging in ~2 ticks
        // for a large step-change and approaching zero as the voxels equalize.
        float frac = Math.abs(dP) / (pSum * 2f);

        float moved = 0f;

        if (dP > 0f) {
            // Flow: this → other. Transfer each species by its fraction of this voxel.
            float ePerMol = nA > 0f ? this.energy / nA : 0f;
            for (int i = 0; i < lenA; i++) {
                var stack = this.gasses.get(i);
                float amount = stack.amount * frac;
                stack.amount -= amount;
                other.add(stack.gas, amount, ePerMol * amount);
                moved += amount;
            }
            this.energy -= ePerMol * moved;
        } else {
            // Flow: other → this.
            float ePerMolB = nB > 0f ? other.getEnergy() / nB : 0f;

            if (other instanceof GasList list) {
                final int lenB = list.gasses.size();
                for (int i = 0; i < lenB; i++) {
                    var stack = list.gasses.get(i);
                    float amount = stack.amount * frac;
                    stack.amount -= amount;
                    this.add(stack.gas, amount, ePerMolB * amount);
                    moved -= amount;
                }
                list.energy -= ePerMolB * (-moved);
            } else if (other instanceof FixedGasList fixed) {
                // Infinite reservoir: we receive gas at the reservoir's composition, but it never depletes.
                final int lenB = fixed.base.gasses.size();
                for (int i = 0; i < lenB; i++) {
                    var stack = fixed.base.gasses.get(i);
                    float amount = stack.amount * frac;
                    this.add(stack.gas, amount, ePerMolB * amount);
                    moved -= amount;
                }
            } else {
                for (var stack : other) {
                    float amount = stack.amount * frac;
                    other.remove(stack.gas, amount);
                    this.add(stack.gas, amount, ePerMolB * amount);
                    moved -= amount;
                }
                other.addEnergy(ePerMolB * moved);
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
                clone.gasses.add(this.gasses.get(i).clone());
            }

            return clone;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError();
        }
    }

    @Override
    public String toString() {
        return "GasList{" + "gasses=" + gasses + ", energy=" + energy + '}';
    }
}
