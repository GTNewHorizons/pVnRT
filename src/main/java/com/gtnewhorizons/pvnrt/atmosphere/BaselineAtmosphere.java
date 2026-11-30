package com.gtnewhorizons.pvnrt.atmosphere;

import static com.gtnewhorizons.pvnrt.thermo.GasUnits.GAS_CONSTANT;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasUnits;
import com.gtnewhorizons.pvnrt.volumes.VolumeBorder;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

/// Clean air that never changes: anything vented into it is lost. The composition is fixed, the temperature is
/// constant, and the pressure falls with height following the barometric formula.
public class BaselineAtmosphere implements Atmosphere {

    /// m/s²
    private static final double GRAVITY = 9.80665;

    /// Limits how dense the air gets far below sea level, where the barometric formula grows without bound. Only
    /// reachable with Cubic Chunks.
    private static final double MAX_PRESSURE_RATIO = 100;

    private final Gas[] gases;
    private final double[] fractions;
    private final double seaLevelHeight;
    private final double seaLevelPressure;
    private final double temperature;

    private final Int2ObjectOpenHashMap<GasMixture> airBySectionY = new Int2ObjectOpenHashMap<>();

    /// `fractions` are mole fractions summing to 1, matching `gases` by index. Heights are in blocks, pressure in Pa
    /// and temperature in K.
    public BaselineAtmosphere(Gas @NotNull [] gases, double @NotNull [] fractions, double seaLevelHeight,
                              double seaLevelPressure, double temperature) {
        this.gases = gases.clone();
        this.fractions = fractions.clone();
        this.seaLevelHeight = seaLevelHeight;
        this.seaLevelPressure = seaLevelPressure;
        this.temperature = temperature;
    }

    /// Dry air at 1 atm and 15 °C at the overworld's sea level.
    @Contract(" -> new")
    public static @NotNull BaselineAtmosphere earth() {
        return new BaselineAtmosphere(
            new Gas[] { Gases.NITROGEN, Gases.OXYGEN, Gases.ARGON, Gases.CARBON_DIOXIDE },
            new double[] { 0.78084, 0.20946, 0.00928, 0.00042 },
            63,
            101325,
            288.15);
    }

    @Contract(" -> new")
    public static @NotNull BaselineAtmosphere the_nether() {
        return new BaselineAtmosphere(
            new Gas[] { Gases.NITROGEN, Gases.CARBON_DIOXIDE, Gases.OXYGEN, Gases.METHANE, Gases.SULFUR_DIOXIDE },
            new double[] { 0.6, 0.2, 0.1, 0.05, 0.05 },
            63,
            101325,
            273.15 + 80);
    }

    @Contract(" -> new")
    public static @NotNull BaselineAtmosphere the_end() {
        return new BaselineAtmosphere(
            new Gas[] { Gases.NITROGEN, Gases.OXYGEN, Gases.ARGON, Gases.HELIUM },
            new double[] { 0.6, 0.2, 0.1, 0.1 },
            63,
            101325,
            273.15 + 80);
    }

    @Override
    public @NotNull GasMixture getAir(int chunkX, int sectionY, int chunkZ) {
        GasMixture air = airBySectionY.get(sectionY);

        if (air == null) {
            air = createAir(sectionY);
            airBySectionY.put(sectionY, air);
        }

        return air;
    }

    /// Clean air is infinite, so anything vented into it simply disappears. [PollutedAtmosphere] keeps track of it.
    @Override
    public void absorb(int chunkX, int sectionY, int chunkZ, @NotNull VolumeBorder border, int sign) {}

    /// The mole fraction of `gas` in this air, 0 if it has none.
    @Contract(pure = true)
    public double getFraction(@NotNull Gas gas) {
        for (int i = 0; i < gases.length; i++) {
            if (gases[i] == gas) return fractions[i];
        }

        return 0;
    }

    public int getGasCount() {
        return gases.length;
    }

    /// Requirement: `index < getGasCount()`.
    public @NotNull Gas getGas(int index) {
        return gases[index];
    }

    /// Pa.
    public double getSeaLevelPressure() {
        return seaLevelPressure;
    }

    /// K.
    public double getTemperature() {
        return temperature;
    }

    /// Pa, at the middle of the section.
    @Contract(pure = true)
    public double getPressure(int sectionY) {
        double height = sectionY * 16.0 + 8 - seaLevelHeight;
        double scaleHeight = GAS_CONSTANT * temperature / (getMolarMass() * GRAVITY);

        return seaLevelPressure * Math.min(Math.exp(-height / scaleHeight), MAX_PRESSURE_RATIO);
    }

    /// kg/mol, averaged over the composition.
    @Contract(pure = true)
    public double getMolarMass() {
        double molarMass = 0;

        for (int i = 0; i < gases.length; i++) {
            molarMass += fractions[i] * gases[i].getMolarMass();
        }

        return molarMass;
    }

    private GasMixture createAir(int sectionY) {
        double moles = getPressure(sectionY) * GasUnits.toCubicMetres(SKY_VOLUME) / (GAS_CONSTANT * temperature);
        GasMixture air = new GasMixture(SKY_VOLUME);

        for (int i = 0; i < gases.length; i++) {
            long amount = GasUnits.toMicromoles(moles * fractions[i]);

            air.add(gases[i], amount, GasMixture.getIdealEnergy(gases[i], amount, temperature));
        }

        // Solve now, so reading the shared mixture later never writes its memoized state.
        air.getPressure();

        return air;
    }
}
