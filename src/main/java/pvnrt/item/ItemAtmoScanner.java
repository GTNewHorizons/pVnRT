package pvnrt.item;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

import com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil;
import pvnrt.core.world.GasManager;
import pvnrt.core.world.WorldExt;
import pvnrt.gas.IGasList;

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

            int x = MathHelper.floor_double(player.posX);
            int y = MathHelper.floor_double(player.posY);
            int z = MathHelper.floor_double(player.posZ);
            if (player.isSneaking()) {
                sendChat(player, manager.populate(x, y, z));
            } else {
                sendChat(
                    player,
                    manager.getVoxelStatus(x, y, z)
                        .toString());
                IGasList gas = manager.getVoxelGas(x, y, z);
                sendChat(player, gas.toString());
                sendChat(
                    player,
                    "Pressure: " + NumberFormatUtil.formatNumber(gas.getPressure(manager.getVoxelVolume(x, y, z))
                        / 1000f) + " kPa");
                sendChat(
                    player,
                    "Temperature: " + NumberFormatUtil.formatNumber(gas.getTemperature() - 273) + " C");
            }
        }

        return itemStackIn;
    }

    private static void sendChat(EntityPlayer player, String message) {
        player.addChatComponentMessage(new ChatComponentText(message));
    }
}
