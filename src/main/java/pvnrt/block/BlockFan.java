package pvnrt.block;

import net.minecraft.block.BlockContainer;
import net.minecraft.block.BlockPistonBase;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnewhorizon.gtnhlib.blockstate.properties.DirectionBlockProperty;
import com.gtnewhorizon.gtnhlib.blockstate.properties.DirectionBlockProperty.AbstractDirectionBlockProperty;
import com.gtnewhorizon.gtnhlib.blockstate.registry.BlockPropertyRegistry;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

public class BlockFan extends BlockContainer implements GasAwareBlock {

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
        if (FACING.getValue(meta).ordinal() == side) {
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
    public int getVolume(World world, int x, int y, int z) {
        return 1000;
    }

    @Override
    public int getOcclusionMask(World world, int x, int y, int z) {
        return ~FACING.getValue(world, x, y, z).flag;
    }

    @Override
    public void onBlockPlacedBy(World worldIn, int x, int y, int z, EntityLivingBase placer, ItemStack itemIn) {
        int orientation = BlockPistonBase.determineOrientation(worldIn, x, y, z, placer);

        FACING.setValue(worldIn, x, y, z, ForgeDirection.getOrientation(orientation));
    }

    @Override
    public TileEntity createNewTileEntity(World worldIn, int meta) {
        return new TileEntityFan();
    }
}
