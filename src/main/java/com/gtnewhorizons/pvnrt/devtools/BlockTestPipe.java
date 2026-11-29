package com.gtnewhorizons.pvnrt.devtools;

import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizons.pvnrt.PVnRT;
import com.gtnewhorizons.pvnrt.api.GasAwareBlock;
import com.gtnewhorizons.pvnrt.api.IGasVolume;

/// A development pipe; see [TileTestPipe]. Right-click a face to open or close it; sneak-right-click to read the gas
/// inside. It sits in the air, leaving most of its block for world gas.
public class BlockTestPipe extends BlockContainer implements GasAwareBlock {

    public BlockTestPipe() {
        super(Material.glass);

        setBlockName(PVnRT.MODID + ".test_pipe");
        setBlockTextureName("glass");
        setHardness(0.3f);
        setCreativeTab(CreativeTabs.tabMisc);
    }

    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        return new TileTestPipe();
    }

    @Override
    public boolean isOpaqueCube() {
        return false;
    }

    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player, int side, float hitX,
                                    float hitY, float hitZ) {
        if (world.isRemote || !(world.getTileEntity(x, y, z) instanceof TileTestPipe pipe)) return true;

        if (player.isSneaking()) {
            describe(player, pipe);
        } else {
            ForgeDirection face = ForgeDirection.getOrientation(side);

            pipe.toggleSide(face);
            player.addChatMessage(new ChatComponentText(face + " face " + (pipe.isOpen(face) ? "opened" : "closed")));
        }

        return true;
    }

    @Override
    public void breakBlock(World world, int x, int y, int z, Block block, int meta) {
        if (!world.isRemote && world.getTileEntity(x, y, z) instanceof TileTestPipe pipe) {
            pipe.onBroken();
        }

        super.breakBlock(world, x, y, z, block, meta);
    }

    @Override
    public int pvnrt$getBlockVolume(World world, int x, int y, int z, int meta) {
        return (int) (1000 - TileTestPipe.INTERNAL_LITRES);
    }

    @Override
    public int pvnrt$getGasFlowMask(World world, int x, int y, int z, int meta) {
        return 0b111111;
    }

    private static void describe(EntityPlayer player, TileTestPipe pipe) {
        if (pipe.network == null) {
            player.addChatMessage(new ChatComponentText("Not in a network yet"));
            return;
        }

        IGasVolume volume = pipe.network.volume;

        player.addChatMessage(new ChatComponentText(String.format("%d pipes, %d L, %.2f kPa, %.2f K",
            pipe.network.size(), volume.getVolume(), volume.getPressure() / 1000, volume.getTemperature())));
    }
}
