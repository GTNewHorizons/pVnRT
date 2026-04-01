package pvnrt.block;

import net.minecraft.world.World;

import org.jetbrains.annotations.Nullable;

import pvnrt.core.world.EBSGasTracker;
import pvnrt.gradient.GradientBuffer;

public interface GasAwareBlock {

    int getVolume(World world, int x, int y, int z);

    int getOcclusionMask(World world, int x, int y, int z);

    default boolean processesGasTicks(World world, int x, int y, int z) {
        return false;
    }

    default void doGasTick(World world, int x, int y, int z, EBSGasTracker tracker, @Nullable GradientBuffer gradients) {

    }
}
