package com.gtnewhorizons.pvnrt.client;

import net.minecraft.block.Block;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

import com.gtnewhorizons.pvnrt.api.GasAwareBlock;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/// A speck of dust carried by flowing gas. Moves in a straight line at a fixed speed, with no gravity or drag, fades
/// in and out, and disappears if it drifts into a block gas can't enter.
@SideOnly(Side.CLIENT)
public class GasFlowParticle extends EntityFX {

    /// Ticks at the start and end of the particle's life spent fading.
    private static final int FADE_TICKS = 5;

    private final float baseAlpha;

    /// `color` is ARGB; its alpha is the particle's opacity at full strength.
    public GasFlowParticle(World world, double x, double y, double z, double motionX, double motionY, double motionZ,
                           int color, int maxAge) {
        super(world, x, y, z);

        this.motionX = motionX;
        this.motionY = motionY;
        this.motionZ = motionZ;
        this.noClip = true;
        this.particleGravity = 0;
        this.particleMaxAge = maxAge;
        this.particleScale *= 0.6f;
        this.baseAlpha = (color >>> 24) / 255f;

        setRBGColorF((color >> 16 & 0xFF) / 255f, (color >> 8 & 0xFF) / 255f, (color & 0xFF) / 255f);
        setAlphaF(0);
        setParticleTextureIndex(7);
    }

    @Override
    public void onUpdate() {
        prevPosX = posX;
        prevPosY = posY;
        prevPosZ = posZ;

        if (particleAge++ >= particleMaxAge || isInGasTightBlock()) {
            setDead();
            return;
        }

        posX += motionX;
        posY += motionY;
        posZ += motionZ;

        int fade = Math.min(particleAge, particleMaxAge - particleAge);

        setAlphaF(baseAlpha * Math.min(1f, fade / (float) FADE_TICKS));
        setParticleTextureIndex(7 - particleAge * 8 / particleMaxAge);
    }

    private boolean isInGasTightBlock() {
        int x = MathHelper.floor_double(posX);
        int y = MathHelper.floor_double(posY);
        int z = MathHelper.floor_double(posZ);
        Block block = worldObj.getBlock(x, y, z);

        return ((GasAwareBlock) block).pvnrt$getBlockVolume(worldObj, x, y, z, worldObj.getBlockMetadata(x, y, z)) == 0;
    }
}
