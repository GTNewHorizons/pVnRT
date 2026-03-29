package pvnrt.core.world;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/// A 3d array of EBSes, centered around one primary one. Coordinate system is relative to the central EBS's 0,0,0
/// corner.
public class EBSArray {

    private final ExtendedBlockStorage[] ebses = new ExtendedBlockStorage[27];

    public void set(World world, int cx, int cy, int cz) {
        for (int z = -1; z <= 1; z++) {
            for (int x = -1; x <= 1; x++) {
                Chunk chunk = world.getChunkFromChunkCoords(cx + x, cz + z);

                for (int y = -1; y <= 1; y++) {
                    int yy = cy + y;

                    if (yy < 0 || yy >= 16) continue;

                    ebses[index(x, y, z)] = chunk.getBlockStorageArray()[yy];
                }
            }
        }
    }

    private static int index(int x, int y, int z) {
        return (x + 1) + (y + 1) * 3 + (z + 1) * 9;
    }

    public Block getBlock(int x, int y, int z) {
        int cx = x >> 4;
        int cy = y >> 4;
        int cz = z >> 4;

        ExtendedBlockStorage ebs = ebses[index(cx, cy, cz)];

        if (ebs == null) return Blocks.air;

        return ebs.getBlockByExtId(x & 0xF, y & 0xF, z & 0xF);
    }

    public int getMeta(int x, int y, int z) {
        int cx = x >> 4;
        int cy = y >> 4;
        int cz = z >> 4;

        ExtendedBlockStorage ebs = ebses[index(cx, cy, cz)];

        if (ebs == null) return 0;

        return ebs.getExtBlockMetadata(x & 0xF, y & 0xF, z & 0xF);
    }
}
