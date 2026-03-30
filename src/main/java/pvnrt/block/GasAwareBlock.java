package pvnrt.block;

import net.minecraft.world.World;

public interface GasAwareBlock {

    int getVolume(World world, int x, int y, int z);

    int getOcclusionMask(World world, int x, int y, int z);

}
