package pvnrt.gas;

/// Implemented on [net.minecraft.world.WorldProvider]s. Determines the ambient gas for a world.
public interface WorldGasProvider {

    FixedGasList getAtmosphericGasses();

}
