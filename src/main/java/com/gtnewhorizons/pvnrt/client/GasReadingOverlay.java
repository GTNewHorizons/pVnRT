package com.gtnewhorizons.pvnrt.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.client.event.RenderGameOverlayEvent;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizons.pvnrt.network.GasReadingCodec.GasReadingPacket;
import com.gtnewhorizons.pvnrt.readout.GasReading;
import com.gtnewhorizons.pvnrt.readout.ItemGasAnalyzer;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;

/// Draws the latest [ClientGasReading] in the top left of the screen while the player holds a gas analyzer.
@EventBusSubscriber(side = Side.CLIENT)
public final class GasReadingOverlay {

    private GasReadingOverlay() { }

    private static final int MARGIN = 4;
    private static final int PADDING = 3;
    private static final int LINE_HEIGHT = 10;
    private static final int BACKGROUND = 0x90000000;

    private static final double KELVIN_AT_ZERO_CELSIUS = 273.15;

    @SubscribeEvent
    public static void onRenderOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;

        Minecraft mc = Minecraft.getMinecraft();

        if (mc.gameSettings.hideGUI || mc.gameSettings.showDebugInfo || !isHoldingAnalyzer(mc)) return;

        GasReadingPacket packet = ClientGasReading.get();

        if (packet == null) return;

        draw(mc.fontRenderer, getLines(packet.reading()));
    }

    private static boolean isHoldingAnalyzer(Minecraft mc) {
        if (mc.thePlayer == null) return false;

        ItemStack held = mc.thePlayer.getHeldItem();

        return held != null && held.getItem() instanceof ItemGasAnalyzer;
    }

    private static @NotNull List<String> getLines(@Nullable GasReading reading) {
        List<String> lines = new ArrayList<>();

        lines.add(EnumChatFormatting.YELLOW + "Gas Analyzer");

        if (reading == null) {
            lines.add(EnumChatFormatting.GRAY + "No simulated gas here");
            return lines;
        }

        lines.add(String.format("Volume: %,d L", reading.volume()));

        if (reading.isVacuum()) {
            lines.add(EnumChatFormatting.GRAY + "Vacuum");
            return lines;
        }

        lines.add(String.format("Pressure: %.2f kPa", reading.pressure() / 1000));
        lines.add(String.format("Temperature: %.1f K (%.1f °C)", reading.temperature(),
            reading.temperature() - KELVIN_AT_ZERO_CELSIUS));
        lines.add(String.format("Amount: %.3f mol", reading.getTotalMoles()));

        for (GasReading.Species species : reading.species()) {
            lines.add(String.format("%s  %s: %.3f%%", EnumChatFormatting.GRAY, species.gas().getLocalizedName(),
                100 * reading.getFraction(species)));
        }

        return lines;
    }

    private static void draw(FontRenderer font, List<String> lines) {
        int width = 0;

        for (String line : lines) {
            width = Math.max(width, font.getStringWidth(line));
        }

        int right = MARGIN + PADDING * 2 + width;
        int bottom = MARGIN + PADDING * 2 + lines.size() * LINE_HEIGHT - 2;

        Gui.drawRect(MARGIN, MARGIN, right, bottom, BACKGROUND);

        for (int i = 0; i < lines.size(); i++) {
            font.drawStringWithShadow(lines.get(i), MARGIN + PADDING, MARGIN + PADDING + i * LINE_HEIGHT, 0xFFFFFF);
        }
    }
}
