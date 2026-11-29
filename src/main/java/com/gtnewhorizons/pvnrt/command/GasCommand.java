package com.gtnewhorizons.pvnrt.command;

import java.util.List;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizons.pvnrt.Gas;
import com.gtnewhorizons.pvnrt.GasRegistry;
import com.gtnewhorizons.pvnrt.PVnRT;
import com.gtnewhorizons.pvnrt.registry.IRegistryKey;
import com.gtnewhorizons.pvnrt.registry.ObjectName;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasUnits;
import com.gtnewhorizons.pvnrt.volumes.GasEBSExt;
import com.gtnewhorizons.pvnrt.volumes.GasSection;
import com.gtnewhorizons.pvnrt.volumes.GasVolume;

/// Debug commands for the gas simulation. Positions default to the sender's and accept `~` for relative coordinates.
///
/// - `/gas inject <gas> <moles> [temperature] [x y z]` adds gas to the volume at a position, as an ideal gas at the
///   given temperature (20 °C by default).
/// - `/gas info [x y z]` shows the size, pressure, temperature and composition of the volume at a position.
public class GasCommand extends CommandBase {

    private static final double DEFAULT_TEMPERATURE = 293.15;

    @Override
    public String getCommandName() {
        return "gas";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/gas inject <gas> <moles> [temperature] [x y z] | /gas info [x y z]";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 2;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length == 0) throw new WrongUsageException(getCommandUsage(sender));

        switch (args[0]) {
            case "inject" -> inject(sender, args);
            case "info" -> info(sender, args);
            default -> throw new WrongUsageException(getCommandUsage(sender));
        }
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 1) return getListOfStringsMatchingLastWord(args, "inject", "info");

        if (args.length == 2 && args[0].equals("inject")) {
            String[] names = GasRegistry.INSTANCE.getIds().stream()
                .map(id -> id.left().toString())
                .toArray(String[]::new);

            return getListOfStringsMatchingLastWord(args, names);
        }

        return null;
    }

    private void inject(ICommandSender sender, String[] args) {
        if (args.length != 3 && args.length != 4 && args.length != 6 && args.length != 7) {
            throw new WrongUsageException(getCommandUsage(sender));
        }

        Gas gas = parseGas(args[1]);
        long amount = GasUnits.toMicromoles(parseDoubleWithMin(sender, args[2], 0));
        double temperature = args.length == 4 || args.length == 7
            ? parseDoubleWithMin(sender, args[3], GasMixture.MIN_TEMPERATURE)
            : DEFAULT_TEMPERATURE;

        GasVolume volume = findVolume(sender, args, args.length == 6 ? 3 : 4);

        volume.mixture.add(gas, amount, GasMixture.getIdealEnergy(gas, amount, temperature));
        volume.wake();

        sender.addChatMessage(new ChatComponentText(String.format("Injected %s mol of %s at %.1f K",
            args[2], gas.getId(), temperature)));

        describe(sender, volume);
    }

    private void info(ICommandSender sender, String[] args) {
        if (args.length != 1 && args.length != 4) throw new WrongUsageException(getCommandUsage(sender));

        describe(sender, findVolume(sender, args, 1));
    }

    private static void describe(ICommandSender sender, GasVolume volume) {
        GasMixture mixture = volume.mixture;

        if (mixture.isEmpty()) {
            sender.addChatMessage(new ChatComponentText(String.format("Volume: %d L, vacuum", mixture.getVolume())));
            return;
        }

        sender.addChatMessage(new ChatComponentText(String.format("Volume: %d L, %.2f kPa, %.2f K",
            mixture.getVolume(), mixture.getPressure() / 1000, mixture.getTemperature())));

        double total = mixture.getTotalAmount();

        for (int i = 0; i < mixture.getSpeciesCount(); i++) {
            long amount = mixture.getAmount(i);

            sender.addChatMessage(new ChatComponentText(String.format("  %s: %.4f%% (%.3f mol)",
                mixture.getGas(i).getId(), 100 * amount / total, GasUnits.toMoles(amount))));
        }
    }

    /// Accepts a full id, or just the path for this mod's gases.
    private static @NotNull Gas parseGas(String name) {
        ObjectName id = name.indexOf(':') < 0 ? new ObjectName(PVnRT.MODID, name) : ObjectName.parse(name);
        IRegistryKey<Gas> key = GasRegistry.INSTANCE.getKey(id);

        if (key == null) throw new CommandException("Unknown gas '" + name + "'");

        return key.getObject();
    }

    /// The volume at the coordinates starting at `args[coordinateIndex]`, or at the sender if there aren't any.
    private static @NotNull GasVolume findVolume(ICommandSender sender, String[] args, int coordinateIndex) {
        ChunkCoordinates position = sender.getPlayerCoordinates();
        int x = position.posX;
        int y = position.posY;
        int z = position.posZ;

        if (args.length >= coordinateIndex + 3) {
            x = MathHelper.floor_double(func_110666_a(sender, x, args[coordinateIndex]));
            y = MathHelper.floor_double(func_110666_a(sender, y, args[coordinateIndex + 1]));
            z = MathHelper.floor_double(func_110666_a(sender, z, args[coordinateIndex + 2]));
        }

        return findVolume(sender.getEntityWorld(), x, y, z);
    }

    private static @NotNull GasVolume findVolume(World world, int x, int y, int z) {
        Chunk chunk = world.getChunkFromBlockCoords(x, z);
        ExtendedBlockStorage[] column = chunk.getBlockStorageArray();
        int sectionY = y >> 4;

        if (sectionY < 0 || sectionY >= column.length || column[sectionY] == null) {
            throw new CommandException("No simulated gas at " + x + " " + y + " " + z + " (open sky or empty section)");
        }

        GasSection section = ((GasEBSExt) column[sectionY]).pvnrt$getGasSection();

        if (section == null) {
            throw new CommandException("Section at " + x + " " + y + " " + z + " has no gas volumes yet");
        }

        int volumeId = section.voxelVolumeIds[(y & 15) << 8 | (z & 15) << 4 | (x & 15)];

        if (volumeId == 0) throw new CommandException("Block at " + x + " " + y + " " + z + " can't hold gas");

        return section.volumes.get(volumeId - 1);
    }
}
