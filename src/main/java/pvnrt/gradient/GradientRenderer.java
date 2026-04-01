package pvnrt.gradient;

import java.nio.ByteBuffer;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.util.ForgeDirection;

import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;

import com.gtnewhorizon.gtnhlib.client.renderer.CapturingTessellator;
import com.gtnewhorizon.gtnhlib.client.renderer.TessellatorManager;
import com.gtnewhorizon.gtnhlib.client.renderer.vertex.DefaultVertexFormat;
import com.gtnewhorizon.gtnhlib.eventbus.EventBusSubscriber;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.Side;
import pvnrt.core.data.SparseSet;
import pvnrt.gradient.GradientBuffer.GradientView;

@EventBusSubscriber(side = Side.CLIENT)
public class GradientRenderer {

    public static GradientRenderer instance = new GradientRenderer();

    private final SparseSet<DrawBatch> draws = new SparseSet<>();

    public void onGradientsUpdated(GradientUpdate update) {
        draws.insert(new DrawBatch(new Vector3f(update.ebsX() * 16, update.ebsY() * 16, update.ebsZ() * 16), update.buffer()));
    }

    private static double lerp(double k, double a, double b) {
        return a * (1 - k) + b * k;
    }

    private static float map(float x, float in_min, float in_max, float out_min, float out_max) {
        return (x - in_min) * (out_max - out_min) / (in_max - in_min) + out_min;
    }

    private static float clamp(float x, float min, float max) {
        return Math.max(min, Math.min(max, x));
    }

    private static float linearCurve(float x, float x1, float y1, float x2, float y2) {
        x = clamp(x, Math.min(x1, x2), Math.max(x1, x2));

        return map(x, x2, x2, y1, y2);
    }

    @SubscribeEvent
    public static void drawStatic(RenderWorldLastEvent event) {
        instance.draw(event);
    }

    public void draw(RenderWorldLastEvent event) {
        draws.removeIf(batch -> {
            if (!batch.render(event.partialTicks)) {
                batch.close();
                return true;
            } else {
                return false;
            }
        });
    }

    private static class DrawBatch {
        public final SparseSet<GradientParticle> particles = new SparseSet<>();
        public final StreamingVertexBuffer vbo = new StreamingVertexBuffer(DefaultVertexFormat.POSITION_TEXTURE_COLOR, GL11.GL_QUADS);

        public final Vector3f basePos;

        public DrawBatch(Vector3f basePos, GradientBuffer gradients) {
            this.basePos = basePos;

            long now = System.nanoTime();

            Random rng = ThreadLocalRandom.current();

            gradients.forEachFast((int ignored, GradientView g) -> {
                ForgeDirection dir = g.getDirection();

                int dx = dir.offsetX;
                int dy = dir.offsetY;
                int dz = dir.offsetZ;

                double x = g.x() + 0.5;
                double y = g.y() + 0.5;
                double z = g.z() + 0.5;

                double mag = g.getMagnitude();

                int count = mag >= 1f ? 4 : 2;

                for (int i = 0; i < count; i++) {
                    double x2 = x + rng.nextFloat() * 0.8 - 0.4;
                    double y2 = y + rng.nextFloat() * 0.8 - 0.4;
                    double z2 = z + rng.nextFloat() * 0.8 - 0.4;

                    particles.insert(new GradientParticle(
                        x2,
                        y2,
                        z2,
                        x2 + dx * mag + (rng.nextFloat() * 0.1 - 0.05),
                        y2 + dy * mag + (rng.nextFloat() * 0.1 - 0.05),
                        z2 + dz * mag + (rng.nextFloat() * 0.1 - 0.05),
                        now + rng.nextLong() % 500_000_000));
                }

                return true;
            });
        }

        public void close() {
            vbo.close();
        }

        public boolean render(float partialTicks) {
            if (vbo.vertexCount > 0) {
                var player = Minecraft.getMinecraft().renderViewEntity;

                var playerPos = player.getPosition(partialTicks);

                double relX = this.basePos.x - playerPos.xCoord;
                double relY = this.basePos.y - playerPos.yCoord;
                double relZ = this.basePos.z - playerPos.zCoord;

                GL11.glPushMatrix();
                GL11.glTranslated(relX, relY, relZ);

                GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                GL11.glDepthMask(false);
                GL11.glDisable(GL11.GL_TEXTURE_2D);

                vbo.render();

                GL11.glEnable(GL11.GL_TEXTURE_2D);
                GL11.glDepthMask(true);

                GL11.glPopMatrix();
            }

            CapturingTessellator tessellator = TessellatorManager.startCapturingAndGet();
            tessellator.startDrawingQuads();

            float rotX = ActiveRenderInfo.rotationX;
            float rotZ = ActiveRenderInfo.rotationZ;
            float rotYZ = ActiveRenderInfo.rotationYZ;
            float rotXY = ActiveRenderInfo.rotationXY;
            float rotXZ = ActiveRenderInfo.rotationXZ;

            long now = System.nanoTime();

            particles.removeIf(particle -> {
                float life = (now - particle.start) / 1000000000f * 0.5f;

                double x = lerp(life, particle.x1, particle.x2);
                double y = lerp(life, particle.y1, particle.y2);
                double z = lerp(life, particle.z1, particle.z2);

                float scale = 0.005F;

                tessellator.setColorRGBA_F(0.5f, 0.5f, 0.5f, 1f);
                tessellator.addVertex(x - rotX * scale - rotYZ * scale, y - rotXZ * scale, z - rotZ * scale - rotXY * scale);
                tessellator.addVertex(x - rotX * scale + rotYZ * scale, y + rotXZ * scale, z - rotZ * scale + rotXY * scale);
                tessellator.addVertex(x + rotX * scale + rotYZ * scale, y + rotXZ * scale, z + rotZ * scale + rotXY * scale);
                tessellator.addVertex(x + rotX * scale - rotYZ * scale, y - rotXZ * scale, z + rotZ * scale - rotXY * scale);

                return life > 1f;
            });

            ByteBuffer buffer = TessellatorManager.stopCapturingToBuffer(DefaultVertexFormat.POSITION_TEXTURE_COLOR);

            vbo.upload(GL15.GL_STREAM_DRAW, buffer, particles.size() * 4);

            return !particles.isEmpty();
        }
    }

    private static class GradientParticle {

        public double x1, y1, z1, x2, y2, z2;
        public final long start;

        public GradientParticle(double x1, double y1, double z1, double x2, double y2, double z2, long start) {
            this.x1 = x1;
            this.y1 = y1;
            this.z1 = z1;
            this.x2 = x2;
            this.y2 = y2;
            this.z2 = z2;
            this.start = start;
        }
    }
}
