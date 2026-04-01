package pvnrt.item;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

import pvnrt.PVNRT;
import pvnrt.core.world.GasManager;
import pvnrt.core.world.WorldExt;
import pvnrt.gas.GasList;

public class ItemGasDebugger extends Item {

    public ItemGasDebugger() {
        this.maxStackSize = 1;
        this.setCreativeTab(CreativeTabs.tabTools);
        setUnlocalizedName("gasdebugger");
    }

    @Override
    public ItemStack onItemRightClick(ItemStack itemStackIn, World worldIn, EntityPlayer player) {
        if (!worldIn.isRemote) {
            GasManager manager = ((WorldExt) worldIn).pvnrt$getGasManager();

            int x = MathHelper.floor_double(player.posX);
            int y = MathHelper.floor_double(player.posY);
            int z = MathHelper.floor_double(player.posZ);

            if (manager != null) {
                if (player.isSneaking()) {
                    player.addChatComponentMessage(new ChatComponentText(manager.populate(x, y, z)));
                } else {
                    GasList gas = new GasList();
                    gas.addAt(PVNRT.OXYGEN, 1000, 293);
                    player.addChatComponentMessage(new ChatComponentText("Ejecting " + gas));
                    manager.addGas(x, y, z, gas);
                }
            } else {
                player.addChatComponentMessage(new ChatComponentText("missing"));
            }
        }

        return itemStackIn;
    }
}
