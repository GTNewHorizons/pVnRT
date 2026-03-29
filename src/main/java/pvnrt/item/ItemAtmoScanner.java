package pvnrt.item;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

import pvnrt.core.world.GasManager;
import pvnrt.core.world.WorldExt;

public class ItemAtmoScanner extends Item {

    public ItemAtmoScanner() {
        this.maxStackSize = 1;
        this.setCreativeTab(CreativeTabs.tabTools);
        setUnlocalizedName("atmoscanner");
    }

    @Override
    public ItemStack onItemRightClick(ItemStack itemStackIn, World worldIn, EntityPlayer player) {
        if (!worldIn.isRemote) {
            GasManager manager = ((WorldExt) worldIn).pvnrt$getGasManager();

            if (manager != null) {
                if (player.isSneaking()) {
                    player.addChatComponentMessage(new ChatComponentText(manager.populate(MathHelper.floor_double(player.posX),
                        MathHelper.floor_double(player.posY),
                        MathHelper.floor_double(player.posZ))));
                } else {
                    player.addChatComponentMessage(new ChatComponentText(manager.getVoxelStatus(
                            MathHelper.floor_double(player.posX),
                            MathHelper.floor_double(player.posY),
                            MathHelper.floor_double(player.posZ))
                        .toString()));
                    player.addChatComponentMessage(new ChatComponentText(manager.getGas(
                            MathHelper.floor_double(player.posX),
                            MathHelper.floor_double(player.posY),
                            MathHelper.floor_double(player.posZ))
                        .toString()));
                }
            } else {
                player.addChatComponentMessage(new ChatComponentText("missing"));
            }
        }

        return itemStackIn;
    }
}
