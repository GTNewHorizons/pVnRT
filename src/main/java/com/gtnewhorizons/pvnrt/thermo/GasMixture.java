package com.gtnewhorizons.pvnrt.thermo;

import static com.gtnewhorizons.pvnrt.thermo.GasUnits.GAS_CONSTANT;

import java.util.Arrays;

import javax.annotation.Nonnegative;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.api.GasState;

/// A well-mixed body of gas. Its stored state is only the conserved quantities: the amount of each species, the total
/// internal energy and the volume. Temperature and pressure are derived from them with the Peng-Robinson equation of
/// state, using the van der Waals one-fluid mixing rules without binary interaction parameters.
///
/// Amounts are fixed-point micromoles and energy is fixed-point millijoules (see [GasUnits]), so every transfer between
/// mixtures conserves both exactly. Internal energy is measured from an ideal gas at 0 K, so it can be negative for
/// cold, dense gas.
///
/// Not thread safe: temperature and pressure are memoized on the first query after a change.
public class GasMixture implements GasState {

    /// Temperatures are clamped to at least this, in K. Keeps the equation of state finite when energy is drained
    /// faster than the gas can physically lose it.
    public static final double MIN_TEMPERATURE = 1;

    private static final double INITIAL_TEMPERATURE = 300;
    private static final int MAX_TEMPERATURE_ITERATIONS = 16;
    private static final double TEMPERATURE_TOLERANCE = 1e-6;

    private Gas[] gases = new Gas[2];
    private long[] amounts = new long[2];
    private int speciesCount;

    private long energy;
    private long volume;

    /// Whether the memoized values below are up to date. Cleared by every change.
    private boolean solved;
    /// Memoized. Also the starting guess for the next solve, so it is kept while the mixture is empty.
    private double temperature = INITIAL_TEMPERATURE;
    private double pressure;
    /// Micromoles.
    private long solvedAmount;
    /// Σ nᵢ·Cvᵢ, J/K.
    private double solvedIdealHeatCapacity;
    private double solvedCovolume;
    /// Clamped away from the covolume.
    private double solvedMolarVolume;
    /// `a(T)` and its first two temperature derivatives, at the solved temperature once solved. [#solveTemperature]
    /// also uses them as scratch, so finding the temperature doesn't allocate.
    private double attraction;
    private double attractionSlope;
    private double attractionCurvature;

    public GasMixture(@Nonnegative long volume) {
        this.volume = volume;
    }

    /// A deep copy. Memoized values are recomputed when the copy is first queried.
    @Contract(" -> new")
    public @NotNull GasMixture copy() {
        GasMixture copy = new GasMixture(volume);

        copy.gases = gases.clone();
        copy.amounts = amounts.clone();
        copy.speciesCount = speciesCount;
        copy.energy = energy;
        copy.temperature = temperature;

        return copy;
    }

    /// Replaces this mixture's gas, energy and volume with a copy of `other`'s.
    public void set(@NotNull GasMixture other) {
        gases = other.gases.clone();
        amounts = other.amounts.clone();
        speciesCount = other.speciesCount;
        energy = other.energy;
        volume = other.volume;
        temperature = other.temperature;
        solved = false;
    }

    /// Litres.
    public long getVolume() {
        return volume;
    }

    /// Changes the volume without doing work, like a wall vanishing into vacuum. Real gases cool slightly when doing
    /// this. Requirement: must be positive while the mixture holds gas.
    public void setVolume(@Nonnegative long volume) {
        this.volume = volume;
        this.solved = false;
    }

    public int getSpeciesCount() {
        return speciesCount;
    }

    /// Requirement: `index < getSpeciesCount()`. Indices shift whenever a species runs out.
    public @NotNull Gas getGas(int index) {
        return gases[index];
    }

    /// Micromoles. Requirement: `index < getSpeciesCount()`.
    public long getAmount(int index) {
        return amounts[index];
    }

    /// Micromoles.
    public long getAmount(@NotNull Gas gas) {
        int index = indexOf(gas);

        return index < 0 ? 0 : amounts[index];
    }

    /// Micromoles.
    public long getTotalAmount() {
        return solved ? solvedAmount : sumAmounts();
    }

    public boolean isEmpty() {
        return speciesCount == 0;
    }

    /// Internal energy in millijoules.
    public long getEnergy() {
        return energy;
    }

    /// Adds gas that brings `energy` millijoules with it. Use [#getIdealEnergy] for gas arriving at a known temperature.
    public void add(@NotNull Gas gas, @Nonnegative long amount, long energy) {
        if (amount > 0) {
            addAmount(gas, amount);
        }

        addEnergy(energy);
    }

    /// Adds (or with a negative value, removes) heat in millijoules.
    public void addEnergy(long energy) {
        this.energy += energy;
        this.solved = false;
    }

    /// The internal energy, in millijoules, of `amount` micromoles of `gas` as an ideal gas at `temperature`.
    @Contract(pure = true)
    public static long getIdealEnergy(@NotNull Gas gas, @Nonnegative long amount, double temperature) {
        return GasUnits.toMillijoules(GasUnits.toMoles(amount) * gas.getHeatCapacity() * temperature);
    }

    /// K. An empty mixture reports 0.
    public double getTemperature() {
        solve();

        return isEmpty() ? 0 : temperature;
    }

    /// Pa. An empty mixture reports 0.
    public double getPressure() {
        solve();

        return pressure;
    }

    /// m³/mol, clamped away from the covolume. Requirement: not empty.
    public double getMolarVolume() {
        solve();

        return solvedMolarVolume;
    }

    /// J/mol. Requirement: not empty.
    public double getMolarEnergy() {
        return GasUnits.toJoules(energy) / GasUnits.toMoles(getTotalAmount());
    }

    /// `u + P·Vm` in J/mol: the energy each mole carries when it flows out, including the work done pushing it out.
    /// Requirement: not empty.
    public double getMolarEnthalpy() {
        return getMolarEnergy() + getPressure() * getMolarVolume();
    }

    /// Heat capacity at constant volume in J/K, including the non-ideal part. Requirement: not empty.
    public double getHeatCapacity() {
        solve();

        double departure = PengRobinson.getDepartureHeatCapacity(temperature, solvedMolarVolume, attractionCurvature,
            solvedCovolume);

        return solvedIdealHeatCapacity + GasUnits.toMoles(solvedAmount) * departure;
    }

    /// The ideal-gas heat capacity at constant volume per mole of the mixture, in J/(mol·K): the mole-weighted average
    /// of its gases' heat capacities. Requirement: not empty.
    public double getIdealMolarHeatCapacity() {
        solve();

        return solvedIdealHeatCapacity / GasUnits.toMoles(solvedAmount);
    }

    /// Estimates ∂P/∂n (Pa/mol) at constant temperature, volume and composition: how much the pressure rises per mole
    /// added. Never less than an ideal gas's, so it stays positive inside the unstable two-phase region. An empty
    /// mixture is estimated as an ideal gas at its last temperature.
    public double getPressureStiffness() {
        solve();

        double ideal = GAS_CONSTANT * temperature / GasUnits.toCubicMetres(volume);

        if (isEmpty()) return ideal;

        double slope = PengRobinson.getPressureSlope(temperature, solvedMolarVolume, attraction, solvedCovolume);
        double stiffness = -slope * solvedMolarVolume / GasUnits.toMoles(solvedAmount);

        return Math.max(stiffness, ideal);
    }

    /// Moves up to `amount` micromoles of this mixture, in its current proportions, into `destination`. The moved gas
    /// carries its enthalpy, so the gas left behind cools as it expands. Returns the micromoles actually moved, which
    /// may be slightly less than requested due to rounding.
    public long transferBulk(@NotNull GasMixture destination, @Nonnegative long amount) {
        long total = getTotalAmount();
        amount = Math.min(amount, total);

        if (amount <= 0) return 0;

        if (amount == total) {
            transferAll(destination);
            return total;
        }

        double enthalpy = getMolarEnthalpy();
        double fraction = (double) amount / total;
        long moved = 0;

        for (int i = speciesCount - 1; i >= 0; i--) {
            Gas gas = gases[i];
            long share = Math.min(amounts[i], (long) (amounts[i] * fraction));

            removeAmount(i, share);
            destination.addAmount(gas, share);
            moved += share;
        }

        transferEnergy(destination, GasUnits.toMillijoules(GasUnits.toMoles(moved) * enthalpy));

        return moved;
    }

    /// Moves up to `amount` micromoles of one species into `destination`, as diffusion would. The moved gas carries its
    /// share of the internal energy. Returns the micromoles actually moved.
    public long transferSpecies(@NotNull GasMixture destination, @NotNull Gas gas, @Nonnegative long amount) {
        int index = indexOf(gas);

        if (index < 0 || amount <= 0) return 0;

        amount = Math.min(amount, amounts[index]);

        if (speciesCount == 1 && amount == amounts[index]) {
            transferAll(destination);
            return amount;
        }

        double molarEnergy = getSpeciesMolarEnergy(gas);

        removeAmount(index, amount);
        destination.addAmount(gas, amount);
        transferEnergy(destination, GasUnits.toMillijoules(GasUnits.toMoles(amount) * molarEnergy));

        return amount;
    }

    /// Moves `fraction` of this mixture into `destination`: that share of every gas and of the energy. Unlike
    /// [#transferBulk], no flow work is done, so both parts keep the same temperature; this is splitting the gas, as when
    /// a wall appears through a room. A fraction of 1 or more moves everything.
    public void transferFraction(@NotNull GasMixture destination, double fraction) {
        if (fraction <= 0 || isEmpty()) return;

        if (fraction >= 1) {
            transferAll(destination);
            return;
        }

        long energyShare = Math.round(energy * fraction);

        for (int i = speciesCount - 1; i >= 0; i--) {
            Gas gas = gases[i];
            long share = (long) (amounts[i] * fraction);

            if (share == 0) continue;

            removeAmount(i, share);
            destination.addAmount(gas, share);
        }

        transferEnergy(destination, energyShare);
    }

    /// Adds `amount` micromoles of `gas`, or removes them if negative, without changing the energy. Requirement: doesn't
    /// remove more than the mixture holds.
    public void adjust(@NotNull Gas gas, long amount) {
        if (amount > 0) {
            addAmount(gas, amount);
        } else if (amount < 0) {
            removeAmount(indexOf(gas), -amount);
        }
    }

    /// The internal energy one mole of `gas` takes with it when it diffuses out, in J/mol. Requirement: not empty.
    public double getSpeciesMolarEnergy(@NotNull Gas gas) {
        solve();

        return gas.getHeatCapacity() * temperature
            + PengRobinson.getDepartureEnergy(temperature, solvedMolarVolume, attraction, attractionSlope,
                solvedCovolume);
    }

    /// Moves `energy` millijoules of heat into `destination`. Negative values move heat the other way.
    public void transferEnergy(@NotNull GasMixture destination, long energy) {
        this.addEnergy(-energy);
        destination.addEnergy(energy);
    }

    private void transferAll(GasMixture destination) {
        for (int i = 0; i < speciesCount; i++) {
            destination.addAmount(gases[i], amounts[i]);
        }

        Arrays.fill(gases, 0, speciesCount, null);
        speciesCount = 0;

        transferEnergy(destination, energy);
    }

    private int indexOf(Gas gas) {
        for (int i = 0; i < speciesCount; i++) {
            if (gases[i] == gas) return i;
        }

        return -1;
    }

    private void addAmount(Gas gas, long amount) {
        int index = indexOf(gas);

        if (index < 0) {
            index = appendSpecies(gas);
        }

        amounts[index] += amount;
        solved = false;
    }

    private int appendSpecies(Gas gas) {
        if (speciesCount == gases.length) {
            gases = Arrays.copyOf(gases, speciesCount * 2);
            amounts = Arrays.copyOf(amounts, speciesCount * 2);
        }

        gases[speciesCount] = gas;
        amounts[speciesCount] = 0;

        return speciesCount++;
    }

    /// Requirement: `amount <= amounts[index]`. Removing the last of a species moves the last species into its slot.
    private void removeAmount(int index, long amount) {
        amounts[index] -= amount;
        solved = false;

        if (amounts[index] == 0) {
            speciesCount--;
            gases[index] = gases[speciesCount];
            amounts[index] = amounts[speciesCount];
            gases[speciesCount] = null;
        }
    }

    /// Computes every memoized value. Each is computed once per change, however many getters read it afterwards.
    private void solve() {
        if (solved) return;

        solved = true;
        solvedAmount = sumAmounts();

        if (isEmpty()) {
            pressure = 0;
            return;
        }

        solvedIdealHeatCapacity = sumIdealHeatCapacity();
        solvedCovolume = computeCovolume();
        solvedMolarVolume = PengRobinson.clampMolarVolume(
            GasUnits.toCubicMetres(volume) / GasUnits.toMoles(solvedAmount), solvedCovolume);

        temperature = solveTemperature();
        computeAttraction(temperature);
        pressure = PengRobinson.getPressure(temperature, solvedMolarVolume, attraction, solvedCovolume);
    }

    /// Solves `U = Σ nᵢ·Cvᵢ·T + n·u_dep(T)` for T with Newton's method, starting from the last temperature. The
    /// right-hand side increases monotonically with T, so this converges in a few iterations. Requirement: called by
    /// [#solve] after the amount, heat capacity, covolume and molar volume are memoized.
    private double solveTemperature() {
        double moles = GasUnits.toMoles(solvedAmount);
        double targetEnergy = GasUnits.toJoules(energy);

        double current = Math.max(temperature, MIN_TEMPERATURE);

        for (int i = 0; i < MAX_TEMPERATURE_ITERATIONS; i++) {
            computeAttraction(current);

            double error = solvedIdealHeatCapacity * current
                + moles * PengRobinson.getDepartureEnergy(current, solvedMolarVolume, attraction, attractionSlope,
                    solvedCovolume)
                - targetEnergy;
            double slope = solvedIdealHeatCapacity
                + moles * PengRobinson.getDepartureHeatCapacity(current, solvedMolarVolume, attractionCurvature,
                    solvedCovolume);

            double next = Math.max(current - error / slope, MIN_TEMPERATURE);

            if (Math.abs(next - current) <= TEMPERATURE_TOLERANCE * current) return next;

            current = next;
        }

        return current;
    }

    private long sumAmounts() {
        long total = 0;

        for (int i = 0; i < speciesCount; i++) {
            total += amounts[i];
        }

        return total;
    }

    /// J/K. Σ nᵢ·Cvᵢ.
    private double sumIdealHeatCapacity() {
        double capacity = 0;

        for (int i = 0; i < speciesCount; i++) {
            capacity += GasUnits.toMoles(amounts[i]) * gases[i].getHeatCapacity();
        }

        return capacity;
    }

    /// Mixture covolume: `Σ xᵢ·bᵢ`. Requirement: `solvedAmount` is up to date.
    private double computeCovolume() {
        double total = solvedAmount;
        double covolume = 0;

        for (int i = 0; i < speciesCount; i++) {
            covolume += amounts[i] / total * gases[i].getCovolume();
        }

        return covolume;
    }

    /// Sets the attraction fields to the mixture's attraction at `temperature`: `a = (Σ xᵢ·√aᵢ)²`, the geometric-mean
    /// mixing rule with no binary interaction parameters. Requirement: `solvedAmount` is up to date.
    private void computeAttraction(double temperature) {
        double total = solvedAmount;
        double root = 0;
        double rootSlope = 0;

        for (int i = 0; i < speciesCount; i++) {
            double fraction = amounts[i] / total;

            root += fraction * gases[i].getAttractionRoot(temperature);
            rootSlope += fraction * gases[i].getAttractionRootSlope(temperature);
        }

        attraction = PengRobinson.getAttraction(root);
        attractionSlope = PengRobinson.getAttractionSlope(root, rootSlope);
        attractionCurvature = PengRobinson.getAttractionCurvature(root, rootSlope, temperature);
    }
}
