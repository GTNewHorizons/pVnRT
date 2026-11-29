package com.gtnewhorizons.pvnrt.readout;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import com.gtnewhorizons.pvnrt.PVnRT;

/// While held, shows the pressure, temperature, size and composition of the gas the player is standing in. The server
/// sends readings every [#READING_INTERVAL] ticks; the client draws them with
/// [com.gtnewhorizons.pvnrt.client.GasReadingOverlay].
public class ItemGasAnalyzer extends Item {

    /// Ticks between readings.
    public static final int READING_INTERVAL = 10;

    public ItemGasAnalyzer() {
        setUnlocalizedName(PVnRT.MODID + ".gas_analyzer");
        setTextureName(PVnRT.MODID + ":gas_analyzer");
        setMaxStackSize(1);
        setCreativeTab(CreativeTabs.tabTools);
    }

    @Override
    public void onUpdate(ItemStack stack, World world, Entity holder, int slot, boolean isHeld) {
        if (!isHeld || !(holder instanceof EntityPlayerMP player)) return;
        if (world.getTotalWorldTime() % READING_INTERVAL != 0) return;

        GasReadingSync.sendReading(player);
    }
}
