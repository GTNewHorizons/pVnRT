package com.gtnewhorizons.pvnrt.volumes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.nbt.NBTTagCompound;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.thermo.GasMixture;
import com.gtnewhorizons.pvnrt.thermo.GasMixtureNBT;

class GasPersistenceTest {

    @BeforeAll
    static void registerGases() {
        Gases.init();
    }

    @Test
    void mixtureRoundTripsThroughNbt() {
        GasMixture original = new GasMixture(1000);

        original.add(Gases.NITROGEN, 31_000_000, 193_000_000);
        original.add(Gases.OXYGEN, 8_000_000, 50_000_000);

        GasMixture read = GasMixtureNBT.read(GasMixtureNBT.write(original));

        assertEquals(original.getAmount(Gases.NITROGEN), read.getAmount(Gases.NITROGEN));
        assertEquals(original.getAmount(Gases.OXYGEN), read.getAmount(Gases.OXYGEN));
        assertEquals(original.getEnergy(), read.getEnergy());
    }

    @Test
    void unknownGasDropsItsShareOfEnergy() {
        GasMixture original = new GasMixture(1000);

        original.add(Gases.NITROGEN, 3_000_000, 900);
        original.add(Gases.ARGON, 1_000_000, 0);

        NBTTagCompound tag = GasMixtureNBT.write(original);

        tag.getTagList("gases", 10).getCompoundTagAt(1).setString("gas", "pvnrt:removed-gas");

        GasMixture read = GasMixtureNBT.read(tag);

        assertEquals(3_000_000, read.getTotalAmount());
        assertEquals(675, read.getEnergy());
    }

    @Test
    void storedGasIsPlacedIntoTheVolumeHoldingItsVoxel() {
        GasMixture saved = new GasMixture(0);

        saved.add(Gases.HELIUM, 5_000_000, 18_000_000);

        GasSection section = new GasSection();
        GasVolume volume = new GasVolume();

        volume.mixture.setVolume(2000);
        section.volumes.add(volume);
        section.voxelVolumeIds[42] = 1;
        section.storedGas.add(new GasSection.StoredGas((short) 42, saved));
        section.storedGas.add(new GasSection.StoredGas((short) 7, saved.copy()));

        section.placeStoredGas();

        assertEquals(5_000_000, volume.mixture.getAmount(Gases.HELIUM));
        assertEquals(18_000_000, volume.mixture.getEnergy());
        assertEquals(0, section.storedGas.size());
    }
}
