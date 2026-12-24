package incari.client.mission;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * The orbital strike as it falls, in its scene: 1,169 TNT let go together seventy blocks up, in ten rings
 * thrown outward, each falling as lit TNT falls. The rings' sizes and speeds are those of the
 * Orbital Strike Cannon datapack by Shanahan_7, measured from it. Every one is drawn, and none of
 * them is an entity: the server has nothing to move and nothing to send. Client, render thread.
 */
public final class Orbital {

    private static final double[] SPEED = {0, 0.244, 0.488, 0.718, 0.945, 1.17, 1.385, 1.6, 1.81, 2.025};
    private static final int[] COUNT = {1, 48, 96, 118, 132, 142, 150, 154, 162, 166};
    private static final int FUSE = 80;
    private static final double[] FALL = new double[FUSE + 2], OUT = new double[FUSE + 2];
    private static final float[] ANGLES;
    private static final RenderType[] FACES = new RenderType[3];

    static {
        double vy = 0, y = 0, slide = 0, v = 1;
        for (int t = 0; t < FALL.length; t++) {
            FALL[t] = y;
            OUT[t] = slide;
            vy -= 0.04;
            y += vy;
            vy *= 0.98;
            slide += v;
            v *= 0.98;
        }
        int all = 0;
        for (int n : COUNT) {
            all += n;
        }
        ANGLES = new float[all];
        RandomSource random = RandomSource.create(1010);
        int at = 0;
        for (int n : COUNT) {
            for (int i = 0; i < n; i++) {
                ANGLES[at++] = (i + (random.nextFloat() - 0.5F) * 1.4F) * Mth.TWO_PI / n;
            }
        }
    }

    private Orbital() {}

    /** With the frame's other things to draw, the camera at the origin. */
    public static void submit(PoseStack poses, SubmitNodeCollector out, Vec3 camera) {
        double after = MissionClient.sceneTime(Cinema.ORBITAL, 3);
        if (after >= 0) {
            burst(poses, out, camera, after);
            return;
        }
        double seconds = MissionClient.sceneTime(Cinema.ORBITAL, 2);
        if (seconds < 0 || seconds * 20 >= FUSE) {
            return;
        }
        double ticks = seconds * 20;
        int whole = (int) ticks;
        double part = ticks - whole;
        double fall = Mth.lerp(part, FALL[whole], FALL[whole + 1]), slide = Mth.lerp(part, OUT[whole], OUT[whole + 1]);
        double floor = Council.MIDDLE.y;
        double y = Math.max(floor, floor + 70 + fall);
        float left = (float) (FUSE - ticks);
        // As a lit TNT: swelling at the very end, and white every other five ticks.
        float g = 1 - Mth.clamp((left + 1) / 10.0F, 0, 1);
        float swell = 1 + g * g * g * g * 0.3F;
        int overlay = whole / 5 % 2 == 0 ? OverlayTexture.pack(OverlayTexture.u(1.0F), 10) : OverlayTexture.NO_OVERLAY;
        if (FACES[0] == null) {
            String[] names = {"tnt_side", "tnt_top", "tnt_bottom"};
            for (int i = 0; i < 3; i++) {
                FACES[i] = RenderTypes.entityCutout(Identifier.withDefaultNamespace("textures/block/" + names[i] + ".png"));
            }
        }
        poses.pushPose();
        poses.translate(Council.MIDDLE.x - camera.x, y - camera.y, Council.MIDDLE.z - camera.z);
        for (int face = 0; face < 3; face++) {
            int which = face;
            out.submitCustomGeometry(poses, FACES[face], (pose, to) -> {
                int at = 0;
                float r = 0.49F * swell;
                for (int ring = 0; ring < COUNT.length; ring++) {
                    double away = SPEED[ring] * slide;
                    for (int i = 0; i < COUNT[ring]; i++) {
                        float a = ANGLES[at++];
                        float x = (float) (Math.cos(a) * away), z = (float) (Math.sin(a) * away);
                        // A little of each one's own height, so the rings aren't flat sheets.
                        float low = (at * 37 % 11 - 5) * 0.06F;
                        box(pose, to, which, x - r, low, z - r, x + r, low + 2 * r, z + r, overlay);
                    }
                }
            });
        }
        poses.popPose();
    }

    private static final RenderType[] BLAST = new RenderType[16], SMOKE = new RenderType[12];
    private static final int BLASTS = 420, PUFFS = 620;

    /** What it does when it lands: every ring going up at once, outward from the middle, and the cloud over it. */
    private static void burst(PoseStack poses, SubmitNodeCollector out, Vec3 camera, double seconds) {
        if (BLAST[0] == null) {
            for (int i = 0; i < 16; i++) {
                BLAST[i] = RenderTypes.entityTranslucentEmissive(Identifier.withDefaultNamespace("textures/particle/explosion_" + i + ".png"));
            }
            for (int i = 0; i < 12; i++) {
                SMOKE[i] = RenderTypes.entityTranslucent(Identifier.withDefaultNamespace("textures/particle/big_smoke_" + i + ".png"));
            }
        }
        // Every puff faces the camera.
        Vec3 middle = Council.MIDDLE;
        poses.pushPose();
        poses.translate(middle.x - camera.x, middle.y - camera.y, middle.z - camera.z);
        for (int frame = 0; frame < 12; frame++) {
            int which = frame;
            out.submitCustomGeometry(poses, SMOKE[frame], (pose, to) -> {
                RandomSource random = RandomSource.create(77);
                for (int i = 0; i < PUFFS; i++) {
                    float a = random.nextFloat() * Mth.TWO_PI, far = random.nextFloat(), lift = random.nextFloat(), turn = random.nextFloat();
                    boolean cap = i % 5 < 3;
                    double t = seconds - 0.12 - (cap ? 0.25 : far * 0.5);
                    if (t < 0 || i % 12 != which) {
                        continue;
                    }
                    double rise = 1 - Math.exp(-t * 0.75);
                    double r, y, size;
                    if (cap) {
                        r = (6 + 34 * Math.sqrt(far)) * rise * (0.55 + 0.45 * Math.min(1, t / 3));
                        y = 58 * rise + (lift - 0.4) * 22 * rise - r * 0.12;
                        size = 9 + 13 * rise;
                    } else if (i % 5 == 3) {
                        r = 9 * (0.4 + far) * (1.4 - lift * 0.6);
                        y = lift * 56 * rise;
                        size = 8 + 7 * rise;
                    } else {
                        r = (18 + 62 * far) * rise;
                        y = 2 + lift * 7 * rise;
                        size = 6 + 9 * rise;
                    }
                    double heat = Mth.clamp(1.3 - t * 0.33 - lift * 0.45 * t, 0, 1);
                    float shade = 0.26F + 0.2F * turn;
                    int red = (int) (255 * Mth.lerp(heat, shade, 1.0)), green = (int) (255 * Mth.lerp(heat, shade, 0.62)), blue = (int) (255 * Mth.lerp(heat, shade, 0.2));
                    int alpha = (int) (245 * Math.min(1, t * 6));
                    puff(pose, to, camera, Math.cos(a + t * 0.05) * r, y, Math.sin(a + t * 0.05) * r, size, alpha << 24 | red << 16 | green << 8 | blue);
                }
            });
        }
        for (int frame = 0; frame < 16; frame++) {
            int which = frame;
            out.submitCustomGeometry(poses, BLAST[frame], (pose, to) -> {
                RandomSource random = RandomSource.create(1169);
                for (int i = 0; i < BLASTS; i++) {
                    float a = random.nextFloat() * Mth.TWO_PI;
                    double r = 82 * Math.sqrt(random.nextFloat()), size = 8 + random.nextFloat() * 11, y = random.nextFloat() * 5;
                    double t = seconds - r * 0.009 - random.nextFloat() * 0.35;
                    int now = (int) (t / 0.055);
                    if (t < 0 || now != which) {
                        continue;
                    }
                    puff(pose, to, camera, Math.cos(a) * r, y + size * 0.4, Math.sin(a) * r, size, i % 3 == 0 ? 0xFFFFFFFF : i % 3 == 1 ? 0xFFFFD27A : 0xFFFF9A3C);
                }
            });
        }
        poses.popPose();
    }

    private static void puff(PoseStack.Pose pose, VertexConsumer to, Vec3 camera, double x, double y, double z, double size, int colour) {
        double dx = camera.x - Council.MIDDLE.x - x, dy = camera.y - Council.MIDDLE.y - y, dz = camera.z - Council.MIDDLE.z - z;
        double flat = Math.max(1.0E-3, Math.hypot(dx, dz)), all = Math.sqrt(flat * flat + dy * dy), h = size * 0.5;
        // Right and up of a square turned to the camera.
        double rx = dz / flat * h, rz = -dx / flat * h;
        double ux = -dx / flat * dy / all * h, uy = flat / all * h, uz = -dz / flat * dy / all * h;
        point(pose, to, x - rx + ux, y + uy, z - rz + uz, 0, 0, colour);
        point(pose, to, x - rx - ux, y - uy, z - rz - uz, 0, 1, colour);
        point(pose, to, x + rx - ux, y - uy, z + rz - uz, 1, 1, colour);
        point(pose, to, x + rx + ux, y + uy, z + rz + uz, 1, 0, colour);
    }

    private static void point(PoseStack.Pose pose, VertexConsumer to, double x, double y, double z, float u, float v, int colour) {
        to.addVertex(pose, (float) x, (float) y, (float) z).setColor(colour).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(15 << 20 | 15 << 4).setNormal(pose, 0, 1, 0);
    }

    private static void box(PoseStack.Pose pose, VertexConsumer to, int face, float x0, float y0, float z0, float x1, float y1, float z1, int overlay) {
        if (face == 1) {
            quad(pose, to, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, 0, 1, 0, overlay);
        } else if (face == 2) {
            quad(pose, to, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, 0, -1, 0, overlay);
        } else {
            quad(pose, to, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1, -1, 0, 0, overlay);
            quad(pose, to, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0, 1, 0, 0, overlay);
            quad(pose, to, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0, 0, 0, -1, overlay);
            quad(pose, to, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1, 0, 0, 1, overlay);
        }
    }

    static void quad(PoseStack.Pose pose, VertexConsumer to, float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz,
            float dx, float dy, float dz, float nx, float ny, float nz, int overlay) {
        int light = 15 << 20 | 15 << 4;
        to.addVertex(pose, ax, ay, az).setColor(-1).setUv(0, 0).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        to.addVertex(pose, bx, by, bz).setColor(-1).setUv(0, 1).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        to.addVertex(pose, cx, cy, cz).setColor(-1).setUv(1, 1).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        to.addVertex(pose, dx, dy, dz).setColor(-1).setUv(1, 0).setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
