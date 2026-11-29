package com.gtnewhorizons.pvnrt.devtools;

import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.BlockPistonBase;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;

import com.gtnewhorizons.pvnrt.PVnRT;
import com.gtnewhorizons.pvnrt.api.GasAwareBlock;
import com.gtnewhorizons.pvnrt.api.IGasLink;
import com.gtnewhorizons.pvnrt.api.IGasVolume;

import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/// A development fan; see [TileTestFan]. Faces away from the player who placed it, blowing out of its front. Right-click
/// to turn it on or off; sneak-right-click to switch between fan and compressor. It's solid, so gas only passes through
/// its links.
public class BlockTestFan extends BlockContainer implements GasAwareBlock {

    @SideOnly(Side.CLIENT)
    private IIcon front;

    public BlockTestFan() {
        super(Material.iron);

        setBlockName(PVnRT.MODID + ".test_fan");
        setBlockTextureName("iron_block");
        setHardness(1f);
        setCreativeTab(CreativeTabs.tabMisc);
    }

    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        return new TileTestFan();
    }

    @Override
    public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase placer, ItemStack stack) {
        world.setBlockMetadataWithNotify(x, y, z, BlockPistonBase.determineOrientation(world, x, y, z, placer), 2);
    }

    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player, int side, float hitX,
                                    float hitY, float hitZ) {
        if (world.isRemote || !(world.getTileEntity(x, y, z) instanceof TileTestFan fan)) return true;

        if (player.isSneaking()) {
            fan.toggleMode();
        } else {
            fan.toggleRunning();
        }

        describe(player, fan);

        return true;
    }

    @Override
    public void breakBlock(World world, int x, int y, int z, Block block, int meta) {
        if (!world.isRemote && world.getTileEntity(x, y, z) instanceof TileTestFan fan) {
            fan.onBroken();
        }

        super.breakBlock(world, x, y, z, block, meta);
    }

    @Override
    public int pvnrt$getBlockVolume(World world, int x, int y, int z, int meta) {
        return 0;
    }

    @Override
    public int pvnrt$getGasFlowMask(World world, int x, int y, int z, int meta) {
        return 0;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void registerBlockIcons(IIconRegister register) {
        super.registerBlockIcons(register);
        front = register.registerIcon("piston_top_normal");
    }

    @Override
    @SideOnly(Side.CLIENT)
    public IIcon getIcon(int side, int meta) {
        return side == meta ? front : blockIcon;
    }

    private static void describe(EntityPlayer player, TileTestFan fan) {
        IGasLink inlet = fan.getInlet();
        IGasVolume volume = fan.getVolume();

        player.addChatMessage(new ChatComponentText(String.format("%s, %s", fan.isCompressor() ? "Compressor" : "Fan",
            fan.isRunning() ? "running" : "stopped")));

        if (inlet != null && volume != null) {
            player.addChatMessage(new ChatComponentText(String.format("Inside: %.2f kPa, %.2f K; last work %.1f J",
                volume.getPressure() / 1000, volume.getTemperature(), inlet.getLastWork())));
        }
    }
}
