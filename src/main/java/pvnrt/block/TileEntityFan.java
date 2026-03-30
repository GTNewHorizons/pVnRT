package pvnrt.block;

import net.minecraft.tileentity.TileEntity;

import net.minecraftforge.common.util.ForgeDirection;

import pvnrt.core.world.GasManager;

public class TileEntityFan extends TileEntity {

    private int i = 0;

    @Override
    public boolean canUpdate() {
        return super.canUpdate();
    }

    @Override
    public void updateEntity() {
        if (!worldObj.isRemote && i++ % 10 == 0) {
            ForgeDirection dir = BlockFan.FACING.getValue(worldObj, xCoord, yCoord, zCoord).getOpposite();

            var manager = GasManager.getGasManager(worldObj);

            var src = manager.getVoxelGas(xCoord + dir.offsetX, yCoord + dir.offsetY, zCoord + dir.offsetZ);
            var dest = manager.getVoxelGas(xCoord, yCoord, zCoord);

            src.ejectRatio(dest, 0.5f);
        }
    }
}
