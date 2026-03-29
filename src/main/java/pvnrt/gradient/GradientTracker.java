package pvnrt.gradient;

import net.minecraft.entity.player.EntityPlayer;

import pvnrt.PVNRT;
import pvnrt.networking.PVNRTActionWithPayload;

public class GradientTracker {

    public static final PVNRTActionWithPayload<GradientUpdate> UPDATE_GRADIENTS = PVNRTActionWithPayload.client(
        PVNRT.loc("update-gradients"),
        GradientTracker::onGradientsUpdated,
        (value, buffer) -> {
            buffer.writeInt(value.ebsX());
            buffer.writeInt(value.ebsY());
            buffer.writeInt(value.ebsZ());
            value.buffer().encode(buffer);
        },
        buffer -> {
            int x = buffer.readInt();
            int y = buffer.readInt();
            int z = buffer.readInt();
            GradientBuffer gradients = new GradientBuffer();
            gradients.decode(buffer);
            return new GradientUpdate(x, y, z, gradients);
        });

    private static void onGradientsUpdated(EntityPlayer ignored, GradientUpdate update) {
        GradientRenderer.instance.onGradientsUpdated(update);
    }
}
