package pvnrt.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockPistonBase;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import org.jetbrains.annotations.Nullable;

import com.gtnewhorizon.gtnhlib.blockstate.properties.DirectionBlockProperty;
import com.gtnewhorizon.gtnhlib.blockstate.properties.DirectionBlockProperty.AbstractDirectionBlockProperty;
import com.gtnewhorizon.gtnhlib.blockstate.registry.BlockPropertyRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import pvnrt.core.world.EBSGasTracker;
import pvnrt.core.world.GasManager;
import pvnrt.gradient.GradientBuffer;

public class BlockFan extends Block implements GasAwareBlock {

    public static final AbstractDirectionBlockProperty FACING = (AbstractDirectionBlockProperty) DirectionBlockProperty.facing();

    public static final BlockFan FAN = new BlockFan();

    @SideOnly(Side.CLIENT)
    private IIcon iconFront;

    public BlockFan() {
        super(Material.iron);

        setBlockName("fan");

        BlockPropertyRegistry.registerProperty(this, FACING);
    }

    @SideOnly(Side.CLIENT)
    public IIcon getIcon(int side, int meta) {
        if (FACING.getValue(meta)
            .ordinal() == side) {
            return this.iconFront;
        } else {
            return this.blockIcon;
        }
    }

    @SideOnly(Side.CLIENT)
    public void registerBlockIcons(IIconRegister reg) {
        this.blockIcon = reg.registerIcon("furnace_side");
        this.iconFront = reg.registerIcon("furnace_front_on");
    }

    @Override
    public void onBlockPlacedBy(World worldIn, int x, int y, int z, EntityLivingBase placer, ItemStack itemIn) {
        int orientation = BlockPistonBase.determineOrientation(worldIn, x, y, z, placer);

        FACING.setValue(worldIn, x, y, z, ForgeDirection.getOrientation(orientation));
    }

    @Override
    public int getVolume(World world, int x, int y, int z) {
        return 1000;
    }

    @Override
    public int getOcclusionMask(World world, int x, int y, int z) {
        return FACING.getValue(world, x, y, z).flag;
    }

    @Override
    public boolean processesGasTicks(World world, int x, int y, int z) {
        return true;
    }

    @Override
    public void doGasTick(World world, int x, int y, int z, EBSGasTracker tracker, @Nullable GradientBuffer gradients) {
        ForgeDirection dir = BlockFan.FACING.getValue(world, x, y, z);

        var manager = GasManager.getGasManager(world);

        var src = manager.getVoxelGas(x, y, z);
        var dest = manager.getVoxelGas(x + dir.offsetX, y + dir.offsetY, z + dir.offsetZ);

        float delta = src.mix(
            dest,
            manager.getVoxelVolume(x, y, z),
            manager.getVoxelVolume(x + dir.offsetX, y + dir.offsetY, z + dir.offsetZ),
            100_000f);

        if (gradients != null && delta > 0.01) {
            gradients.addGradient(x, y, z, dir.offsetX * 1.75f, dir.offsetY * 1.75f, dir.offsetZ * 1.75f);
        }
    }
}
