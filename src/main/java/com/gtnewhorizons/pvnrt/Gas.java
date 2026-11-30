package com.gtnewhorizons.pvnrt;

import static com.gtnewhorizons.pvnrt.thermo.GasUnits.GAS_CONSTANT;

import net.minecraft.util.StatCollector;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.gtnhlib.color.ImmutableColor;
import com.gtnewhorizons.pvnrt.registry.IRegistryKey;
import com.gtnewhorizons.pvnrt.registry.ObjectName;
import com.gtnewhorizons.pvnrt.registry.Registrable;
import com.gtnewhorizons.pvnrt.thermo.PengRobinson;

import lombok.Getter;

/// One registered singleton per chemical species. Holds the species' physical constants and the pure-species
/// correlations derived from them. Everything is SI.
///
/// The critical point and acentric factor are all the Peng-Robinson equation of state needs, and they also drive the
/// vapour pressure, latent heat and liquid density correlations, so a new gas only needs a handful of table values.
///
/// Registration happens in the constructor, so a subclass must not rely on the registry seeing its own fields
/// initialised.
public class Gas implements Registrable {

    @Getter
    private final IRegistryKey<Gas> registryKey;

    /// kg/mol
    @Getter
    private final double molarMass;

    /// K
    @Getter
    private final double criticalTemperature;

    /// Pa
    @Getter
    private final double criticalPressure;

    /// Dimensionless. How far the species' vapour pressure curve strays from a simple spherical molecule's: about 0
    /// for noble gases, higher for larger or polar molecules.
    @Getter
    private final double acentricFactor;

    /// Ideal-gas molar heat capacity at constant volume, J/(mol·K). Treated as constant across temperature.
    @Getter
    private final double heatCapacity;

    /// How the gas looks when it flows. Alpha is how visible it is: near 0 for clear gases like air, high for smoke and
    /// steam. Mixtures blend their gases' colours weighted by mole fraction and alpha.
    @Getter
    private final @NotNull ImmutableColor color;

    /// Ticks for half of any excess of this gas in the atmosphere to disappear, through rain, reactions or escaping to
    /// space. Infinite for gases that stay forever. Also how fast a shortage, like oxygen used up by burning, recovers.
    /// See [com.gtnewhorizons.pvnrt.atmosphere.PollutedAtmosphere].
    @Getter
    private double atmosphericHalfLife = Double.POSITIVE_INFINITY;

    /// Ticks for half of any excess of this gas to be washed out of the air while it's raining, on top of
    /// [#getAtmosphericHalfLife]. Infinite for gases rain doesn't dissolve. See
    /// [com.gtnewhorizons.pvnrt.atmosphere.PollutedAtmosphere].
    @Getter
    private double rainHalfLife = Double.POSITIVE_INFINITY;

    /// Peng-Robinson covolume `b`, m³/mol. Cached; derived from the critical point.
    @Getter
    private final double covolume;

    /// `√ac`, the square root of the attraction parameter at the critical temperature. Cached; derived from the critical
    /// point.
    private final double criticalAttractionRoot;

    /// Peng-Robinson's κ. Cached; derived from the acentric factor.
    private final double kappa;

    public Gas(@NotNull ObjectName id, double molarMass, double criticalTemperature, double criticalPressure,
               double acentricFactor, double heatCapacity, @NotNull ImmutableColor color) {
        this.molarMass = molarMass;
        this.color = color;
        this.criticalTemperature = criticalTemperature;
        this.criticalPressure = criticalPressure;
        this.acentricFactor = acentricFactor;
        this.heatCapacity = heatCapacity;

        this.covolume = PengRobinson.OMEGA_B * GAS_CONSTANT * criticalTemperature / criticalPressure;
        this.criticalAttractionRoot = Math.sqrt(PengRobinson.OMEGA_A) * GAS_CONSTANT * criticalTemperature
            / Math.sqrt(criticalPressure);
        this.kappa = 0.37464 + 1.54226 * acentricFactor - 0.26992 * acentricFactor * acentricFactor;

        this.registryKey = GasRegistry.INSTANCE.register(id, this);
    }

    /// Sets [#getAtmosphericHalfLife], in ticks. For setting up gases as they're created; returns this gas.
    @Contract("_ -> this")
    public @NotNull Gas setAtmosphericHalfLife(double ticks) {
        this.atmosphericHalfLife = ticks;

        return this;
    }

    /// Sets [#getRainHalfLife], in ticks. For setting up gases as they're created; returns this gas.
    @Contract("_ -> this")
    public @NotNull Gas setRainHalfLife(double ticks) {
        this.rainHalfLife = ticks;

        return this;
    }

    public ObjectName getId() {
        return registryKey.getKey();
    }

    /// The lang key for this gas's name: `gas.<domain>.<path>.name`, with slashes in the path replaced by periods.
    public @NotNull String getUnlocalizedName() {
        ObjectName id = getId();

        return "gas." + id.domain() + "." + id.path().replace('/', '.') + ".name";
    }

    /// This gas's name in the current language, or its lang key if it has no translation.
    public @NotNull String getLocalizedName() {
        return StatCollector.translateToLocal(getUnlocalizedName());
    }

    /// `√a(T)` for this species, in √(Pa·m⁶/mol²). Mixtures combine these linearly.
    @Contract(pure = true)
    public double getAttractionRoot(double temperature) {
        return criticalAttractionRoot * (1 + kappa * (1 - Math.sqrt(temperature / criticalTemperature)));
    }

    /// d[#getAttractionRoot]/dT.
    @Contract(pure = true)
    public double getAttractionRootSlope(double temperature) {
        return -criticalAttractionRoot * kappa / (2 * Math.sqrt(temperature * criticalTemperature));
    }

    /// Vapour pressure in Pa, from the Lee-Kesler correlation. Above the critical temperature the species can't condense,
    /// so this is infinite.
    @Contract(pure = true)
    public double getSaturationPressure(double temperature) {
        if (temperature >= criticalTemperature) return Double.POSITIVE_INFINITY;

        double reduced = temperature / criticalTemperature;
        double logReduced = Math.log(reduced);
        double reduced6 = Math.pow(reduced, 6);

        double simple = 5.92714 - 6.09648 / reduced - 1.28862 * logReduced + 0.169347 * reduced6;
        double correction = 15.2518 - 15.6875 / reduced - 13.4721 * logReduced + 0.43577 * reduced6;

        return criticalPressure * Math.exp(simple + acentricFactor * correction);
    }

    /// Enthalpy of vaporization in J/mol, from Pitzer's correlation. Zero at and above the critical temperature.
    /// Inaccurate far below the normal boiling point.
    @Contract(pure = true)
    public double getLatentHeat(double temperature) {
        if (temperature >= criticalTemperature) return 0;

        double distance = 1 - temperature / criticalTemperature;

        return GAS_CONSTANT * criticalTemperature
            * (7.08 * Math.pow(distance, 0.354) + 10.95 * acentricFactor * Math.pow(distance, 0.456));
    }

    /// Saturated liquid molar volume in m³/mol, from the Rackett equation. Clamped to the critical volume at and above
    /// the critical temperature.
    @Contract(pure = true)
    public double getLiquidMolarVolume(double temperature) {
        double distance = Math.max(0, 1 - temperature / criticalTemperature);
        double compressibility = 0.29056 - 0.08775 * acentricFactor;

        return GAS_CONSTANT * criticalTemperature / criticalPressure
            * Math.pow(compressibility, 1 + Math.pow(distance, 2.0 / 7.0));
    }

    @Override
    public String toString() {
        return "Gas[" + getId() + "]";
    }
}
