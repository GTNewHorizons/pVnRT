package pvnrt.mixin.mixins.early;

import net.minecraft.block.Block;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.gtnewhorizon.gtnhlib.util.CoordinatePacker;
import pvnrt.core.world.EBSExt;
import pvnrt.core.world.GasManager;
import pvnrt.core.world.WorldExt;

@Mixin(World.class)
public class MixinWorld implements WorldExt {

    @Unique
    private GasManager pvnrt$manager;

    @Override
    public GasManager pvnrt$getGasManager() {
        return pvnrt$manager;
    }

    @Override
    public void pvnrt$setGasManager(GasManager manager) {
        pvnrt$manager = manager;
    }

    @Inject(method = "notifyBlocksOfNeighborChange(IIILnet/minecraft/block/Block;)V", at = @At("HEAD"))
    private void pvnrt$captureBlockUpdate(int x, int y, int z, Block block, CallbackInfo ci) {
        World world = (World) (Object) this;

        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        int ebsY   = y >> 4;

        if (!world.getChunkProvider().chunkExists(chunkX, chunkZ)) return;

        Chunk chunk = world.getChunkFromChunkCoords(chunkX, chunkZ);
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();

        if (ebsY < 0 || ebsY >= sections.length) return;

        ExtendedBlockStorage ebs = sections[ebsY];
        if (ebs == null) return;

        ((EBSExt) ebs).pvnrt$getPendingNeighborUpdates().add(CoordinatePacker.pack(x & 0xF, y & 0xF, z & 0xF));
    }

    @Inject(method = "notifyBlockOfNeighborChange", at = @At("HEAD"))
    private void pvnrt$captureNeighborUpdate(int x, int y, int z, Block block, CallbackInfo ci) {
        World world = (World) (Object) this;

        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        int ebsY   = y >> 4;

        if (!world.getChunkProvider().chunkExists(chunkX, chunkZ)) return;

        Chunk chunk = world.getChunkFromChunkCoords(chunkX, chunkZ);
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();

        if (ebsY < 0 || ebsY >= sections.length) return;

        ExtendedBlockStorage ebs = sections[ebsY];
        if (ebs == null) return;

        ((EBSExt) ebs).pvnrt$getPendingNeighborUpdates().add(CoordinatePacker.pack(x & 0xF, y & 0xF, z & 0xF));
    }
}
