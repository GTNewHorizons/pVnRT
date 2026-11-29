package com.gtnewhorizons.pvnrt.volumes;

import net.minecraft.world.gen.ChunkProviderServer;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.pvnrt.api.IGasLink;
import com.gtnewhorizons.pvnrt.thermo.GasUnits;

/// [IGasLink] over either a single border between two attached volumes, or a [WorldLink].
@ApiStatus.Internal
final class ApiGasLink implements IGasLink {

    private final GasWorldState state;
    private final ChunkProviderServer provider;
    private final @Nullable VolumeBorder border;
    private final @Nullable WorldLink worldLink;
    private final ApiGasVolume[] volumes;
    private LinkSpec spec;

    /// Exactly one of `border` and `worldLink` is given. `volumes` are the attached volumes the link touches, which
    /// remove it when they're removed.
    ApiGasLink(GasWorldState state, ChunkProviderServer provider, LinkSpec spec, @Nullable VolumeBorder border,
               @Nullable WorldLink worldLink, ApiGasVolume... volumes) {
        this.state = state;
        this.provider = provider;
        this.spec = spec;
        this.border = border;
        this.worldLink = worldLink;
        this.volumes = volumes;

        for (ApiGasVolume volume : volumes) {
            volume.links.add(this);
        }
    }

    @Override
    public void remove() {
        if (border != null) {
            state.network.removeBorder(border);
        } else if (worldLink != null) {
            state.worldLinks.remove(worldLink);
        }

        for (ApiGasVolume volume : volumes) {
            volume.links.remove(this);
        }
    }

    @Override
    public void wake() {
        if (border != null) {
            border.getFirst().wake();
            border.getSecond().wake();
        } else if (worldLink != null) {
            worldLink.getVolume().wake();

            for (VolumeBorder part : worldLink.borders) {
                part.getFirst().wake();
                part.getSecond().wake();
            }
        }
    }

    /// Rounds down, so the pump is never given more energy than was paid for.
    @Override
    public void addWorkBudget(double joules) {
        getBudget().add((long) Math.floor(joules * GasUnits.MILLIJOULES_PER_JOULE));
        wake();
    }

    @Override
    public double getWorkBudget() {
        return GasUnits.toJoules(getBudget().get());
    }

    @Override
    public double getLastWork() {
        long work = border != null ? border.getWork() : worldLink != null ? worldLink.getWork() : 0;

        return GasUnits.toJoules(work);
    }

    @Override
    public void setConductance(double conductance) {
        if (!(spec instanceof LinkSpec.Thermal)) {
            throw new UnsupportedOperationException("Only heat-conducting walls have a conductance");
        }

        spec = LinkSpec.thermal(conductance);

        if (border != null) {
            ((ThermalPhysics) border.getPhysics()).setConductance(conductance);
            wake();
        } else if (worldLink != null) {
            state.worldLinks.setSpec(provider, worldLink, spec);
        }
    }

    private PumpBudget getBudget() {
        if (!(spec instanceof LinkSpec.Pump pump)) {
            throw new UnsupportedOperationException("Only pumps have a work budget");
        }

        return pump.budget();
    }
}
