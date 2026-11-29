package com.gtnewhorizons.pvnrt.mixins.early;

import net.minecraft.block.Block;
import net.minecraft.world.chunk.Chunk;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnewhorizons.pvnrt.api.GasAwareBlock;
import com.gtnewhorizons.pvnrt.mixins.AutoMixin;
import com.gtnewhorizons.pvnrt.volumes.VolumeTicker;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;

/// Marks a section's gas volumes for rebuilding when one of its blocks changes in a way that matters to gas: its volume
/// or which sides it lets gas through. Only for loaded chunks on the server; chunks are allocated when they load, so
/// changes made while generating them don't need tracking.
@Mixin(Chunk.class)
@AutoMixin(description = "Rebuilds gas volumes when a loaded chunk's blocks change")
public abstract class MixinChunk_GasRebuild {

    /// Shared between the head and return injectors when the block's gas behaviour wasn't read.
    @Unique
    private static final int pvnrt$NOT_READ = -1;

    @Inject(method = "func_150807_a", at = @At("HEAD"))
    private void pvnrt$beforeSetBlock(int x, int y, int z, Block block, int meta, CallbackInfoReturnable<Boolean> cir,
                                      @Share("volume") LocalIntRef volume, @Share("mask") LocalIntRef mask) {
        pvnrt$readGasBehaviour(x, y, z, volume, mask);
    }

    @Inject(method = "func_150807_a", at = @At("RETURN"))
    private void pvnrt$afterSetBlock(int x, int y, int z, Block block, int meta, CallbackInfoReturnable<Boolean> cir,
                                     @Share("volume") LocalIntRef volume, @Share("mask") LocalIntRef mask) {
        pvnrt$markDirtyIfChanged(x, y, z, cir.getReturnValueZ(), volume, mask);
    }

    @Inject(method = "setBlockMetadata", at = @At("HEAD"))
    private void pvnrt$beforeSetMetadata(int x, int y, int z, int meta, CallbackInfoReturnable<Boolean> cir,
                                         @Share("volume") LocalIntRef volume, @Share("mask") LocalIntRef mask) {
        pvnrt$readGasBehaviour(x, y, z, volume, mask);
    }

    @Inject(method = "setBlockMetadata", at = @At("RETURN"))
    private void pvnrt$afterSetMetadata(int x, int y, int z, int meta, CallbackInfoReturnable<Boolean> cir,
                                        @Share("volume") LocalIntRef volume, @Share("mask") LocalIntRef mask) {
        pvnrt$markDirtyIfChanged(x, y, z, cir.getReturnValueZ(), volume, mask);
    }

    /// Records the block's gas volume and flow mask, or [#pvnrt$NOT_READ] if changes here aren't tracked.
    @Unique
    private void pvnrt$readGasBehaviour(int x, int y, int z, LocalIntRef volume, LocalIntRef mask) {
        Chunk self = (Chunk) (Object) this;

        if (self.worldObj.isRemote || !self.isChunkLoaded) {
            volume.set(pvnrt$NOT_READ);
            return;
        }

        volume.set(pvnrt$getVolume(self, x, y, z));
        mask.set(pvnrt$getMask(self, x, y, z));
    }

    @Unique
    private void pvnrt$markDirtyIfChanged(int x, int y, int z, boolean changed, LocalIntRef volume, LocalIntRef mask) {
        if (!changed || volume.get() == pvnrt$NOT_READ) return;

        Chunk self = (Chunk) (Object) this;

        if (pvnrt$getVolume(self, x, y, z) == volume.get() && pvnrt$getMask(self, x, y, z) == mask.get()) return;

        VolumeTicker.get(self.worldObj).markDirty(self.xPosition, y >> 4, self.zPosition);
    }

    @Unique
    private static int pvnrt$getVolume(Chunk chunk, int x, int y, int z) {
        GasAwareBlock block = (GasAwareBlock) chunk.getBlock(x, y, z);

        return block.pvnrt$getBlockVolume(chunk.worldObj, chunk.xPosition * 16 + x, y, chunk.zPosition * 16 + z,
            chunk.getBlockMetadata(x, y, z));
    }

    @Unique
    private static int pvnrt$getMask(Chunk chunk, int x, int y, int z) {
        GasAwareBlock block = (GasAwareBlock) chunk.getBlock(x, y, z);

        return block.pvnrt$getGasFlowMask(chunk.worldObj, chunk.xPosition * 16 + x, y, chunk.zPosition * 16 + z,
            chunk.getBlockMetadata(x, y, z));
    }
}
