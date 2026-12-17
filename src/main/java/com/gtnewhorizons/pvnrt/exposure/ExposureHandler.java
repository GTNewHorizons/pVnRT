package com.gtnewhorizons.pvnrt.exposure;

import static com.gtnewhorizons.pvnrt.exposure.ExposureLimits.*;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.DamageSource;
import net.minecraft.util.MathHelper;
import net.minecraft.world.WorldServer;

import org.jetbrains.annotations.NotNull;

import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import com.gtnewhorizons.pvnrt.Gases;
import com.gtnewhorizons.pvnrt.api.GasState;
import com.gtnewhorizons.pvnrt.api.GasWorld;
import com.gtnewhorizons.pvnrt.api.Hazard;
import com.gtnewhorizons.pvnrt.atmosphere.Atmosphere;
import com.gtnewhorizons.pvnrt.volumes.VolumeTicker;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent.Phase;
import cpw.mods.fml.common.gameevent.TickEvent.WorldTickEvent;

@EventBusSubscriber
public final class ExposureHandler {

    private static final int INTERVAL = 20;

    private static final int EFFECT_TICKS = 60;
    private static final int NAUSEA_TICKS = 160;
    private static final int IGNITION_SECONDS = 2;

    private static final double EYE_HEIGHT = 0.85;

    public static final DamageSource SUFFOCATION = new GasDamage("pvnrt.suffocation", false);
    public static final DamageSource PRESSURE = new GasDamage("pvnrt.pressure", false);
    public static final DamageSource HOT_AIR = new GasDamage("pvnrt.hot_air", true);
    public static final DamageSource FROSTBITE = new GasDamage("pvnrt.frostbite", false);
    public static final DamageSource SULFUR_DIOXIDE = new GasDamage("pvnrt.sulfur_dioxide", false);
    public static final DamageSource CARBON_MONOXIDE = new GasDamage("pvnrt.carbon_monoxide", false);

    private ExposureHandler() {}

    @SubscribeEvent
    public static void onWorldTick(WorldTickEvent event) {
        if (event.phase != Phase.END || !(event.world instanceof WorldServer world)) return;

        long time = world.getTotalWorldTime();

        if (time % INTERVAL == 0) {
            exposeEntities(world);
        }

        if (time % AcidRain.INTERVAL == 0) {
            AcidRain.tick(world);
        }
    }

    private static void exposeEntities(WorldServer world) {
        GasWorld gas = GasWorld.get(world);
        Atmosphere atmosphere = VolumeTicker.get(world).getState().atmosphere;
        List<EntityLivingBase> living = new ArrayList<>();

        for (Object entity : world.loadedEntityList) {
            if (entity instanceof EntityLivingBase alive && alive.isEntityAlive() && !isImmune(alive)) {
                living.add(alive);
            }
        }

        for (EntityLivingBase entity : living) {
            int x = MathHelper.floor_double(entity.posX);
            int y = MathHelper.floor_double(entity.posY + entity.height * EYE_HEIGHT);
            int z = MathHelper.floor_double(entity.posZ);
            GasState air = gas.getGasAt(x, y, z);

            if (air == null || air.isEmpty()) continue;

            GasState clean = atmosphere.getCleanAir(x >> 4, y >> 4, z >> 4);
            boolean inRain = isInRain(world, entity);
            double skySulfurDioxide = inRain ? skySulfurDioxidePpm(atmosphere, x, y, z) : 0;

            apply(entity, Exposure.of(air, clean, skySulfurDioxide, inRain));
        }
    }

    static double skySulfurDioxidePpm(@NotNull Atmosphere atmosphere, int x, int y, int z) {
        GasState sky = atmosphere.getAir(x >> 4, y >> 4, z >> 4);
        GasState clean = atmosphere.getCleanAir(x >> 4, y >> 4, z >> 4);

        return Exposure.ppm(sky, Gases.SULFUR_DIOXIDE) - Exposure.ppm(clean, Gases.SULFUR_DIOXIDE);
    }

    private static boolean isImmune(EntityLivingBase entity) {
        return entity instanceof EntityPlayer player && player.capabilities.disableDamage;
    }

    private static boolean isInRain(WorldServer world, Entity entity) {
        int x = MathHelper.floor_double(entity.posX);
        int z = MathHelper.floor_double(entity.posZ);

        return world.canLightningStrikeAt(x, MathHelper.floor_double(entity.posY), z)
            || world.canLightningStrikeAt(x, MathHelper.floor_double(entity.posY + entity.height), z);
    }

    static void apply(@NotNull EntityLivingBase entity, @NotNull Exposure exposure) {
        breathe(entity, exposure.oxygenRatio(), exposure.carbonDioxidePpm());
        pressure(entity, exposure.pressureRatio());
        temperature(entity, exposure.temperatureDifference());
        sulfurDioxide(entity, exposure.sulfurDioxidePpm());
        carbonMonoxide(entity, exposure.carbonMonoxidePpm());

        if (exposure.acidRain()) {
            effect(entity, Hazard.ACID_RAIN, Potion.poison, 0, EFFECT_TICKS);
        }
    }

    private static void breathe(EntityLivingBase entity, double oxygen, double carbonDioxide) {
        if (oxygen < HYPOXIA_OXYGEN || carbonDioxide >= HYPERCAPNIA_CARBON_DIOXIDE_PPM) {
            effect(entity, Hazard.SUFFOCATION, Potion.moveSlowdown, 0, EFFECT_TICKS);
        }

        if (oxygen < SUFFOCATION_OXYGEN || carbonDioxide >= SUFFOCATING_CARBON_DIOXIDE_PPM) {
            effect(entity, Hazard.SUFFOCATION, Potion.digSlowdown, 1, EFFECT_TICKS);
        }

        double severity = Math.max(
            ramp(oxygen, SUFFOCATION_OXYGEN, FULL_SUFFOCATION_OXYGEN),
            ramp(carbonDioxide, SUFFOCATING_CARBON_DIOXIDE_PPM, FULL_SUFFOCATING_CARBON_DIOXIDE_PPM));
        damage(entity, Hazard.SUFFOCATION, SUFFOCATION, severity);
    }

    private static void pressure(EntityLivingBase entity, double ratio) {
        if (ratio > UNCOMFORTABLE_PRESSURE) {
            effect(entity, Hazard.PRESSURE, Potion.moveSlowdown, 0, EFFECT_TICKS);
        }

        damage(entity, Hazard.PRESSURE, PRESSURE, ramp(ratio, HARMFUL_PRESSURE, CRUSHING_PRESSURE));
    }

    private static void temperature(EntityLivingBase entity, double difference) {
        if (difference > UNCOMFORTABLE_HEAT) {
            effect(entity, Hazard.HEAT, Potion.weakness, 0, EFFECT_TICKS);
        }

        damage(entity, Hazard.HEAT, HOT_AIR, ramp(difference, BURNING_HEAT, FULL_BURNING_HEAT));

        if (difference > IGNITING_HEAT && !rollProtection(entity, Hazard.HEAT)) {
            entity.setFire(IGNITION_SECONDS);
        }

        double cold = -difference;
        double slowingCold = entity instanceof EntityPlayer ? PLAYER_SLOWING_COLD : MOB_SLOWING_COLD;

        if (cold > slowingCold) {
            effect(entity, Hazard.COLD, Potion.moveSlowdown, cold > FREEZING_COLD ? 1 : 0, EFFECT_TICKS);
        }

        damage(entity, Hazard.COLD, FROSTBITE, ramp(cold, FREEZING_COLD, FULL_FREEZING_COLD));
    }

    private static void sulfurDioxide(EntityLivingBase entity, double ppm) {
        if (ppm >= IRRITATING_SULFUR_DIOXIDE_PPM) {
            effect(entity, Hazard.TOXIC_GAS, Potion.moveSlowdown, 0, EFFECT_TICKS);
        }

        if (ppm >= HARMFUL_SULFUR_DIOXIDE_PPM) {
            effect(entity, Hazard.TOXIC_GAS, Potion.confusion, 0, NAUSEA_TICKS);
        }

        damage(
            entity,
            Hazard.TOXIC_GAS,
            SULFUR_DIOXIDE,
            ramp(ppm, HARMFUL_SULFUR_DIOXIDE_PPM, LETHAL_SULFUR_DIOXIDE_PPM));
    }

    private static void carbonMonoxide(EntityLivingBase entity, double ppm) {
        if (ppm >= DIZZYING_CARBON_MONOXIDE_PPM) {
            effect(entity, Hazard.TOXIC_GAS, Potion.confusion, 0, NAUSEA_TICKS);
        }

        if (ppm >= HARMFUL_CARBON_MONOXIDE_PPM) {
            effect(entity, Hazard.TOXIC_GAS, Potion.weakness, 0, EFFECT_TICKS);
        }

        damage(
            entity,
            Hazard.TOXIC_GAS,
            CARBON_MONOXIDE,
            ramp(ppm, HARMFUL_CARBON_MONOXIDE_PPM, LETHAL_CARBON_MONOXIDE_PPM));
    }

    private static void damage(EntityLivingBase entity, Hazard hazard, DamageSource source, double severity) {
        if (severity <= 0) return;

        float scaled = (float) (FULL_DAMAGE * severity * (1 - GasProtections.get(entity, hazard)));

        if (scaled > 0) {
            entity.attackEntityFrom(source, scaled);
        }
    }

    private static void effect(EntityLivingBase entity, Hazard hazard, Potion potion, int amplifier, int ticks) {
        if (!rollProtection(entity, hazard)) {
            entity.addPotionEffect(new PotionEffect(potion.id, ticks, amplifier));
        }
    }

    private static boolean rollProtection(EntityLivingBase entity, Hazard hazard) {
        double protection = GasProtections.get(entity, hazard);

        return protection > 0 && entity.getRNG().nextDouble() < protection;
    }

    private static final class GasDamage extends DamageSource {

        private GasDamage(String type, boolean fire) {
            super(type);
            setDamageBypassesArmor();

            if (fire) {
                setFireDamage();
            }
        }
    }
}
