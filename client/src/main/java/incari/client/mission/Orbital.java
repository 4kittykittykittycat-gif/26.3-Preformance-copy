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
 * The orbital strike as it falls, in its scene: three times over, 471 TNT let go together seventy blocks up, in ten rings
 * thrown outward, each falling as lit TNT falls. The rings are the Orbital
 * Strike Cannon datapack's by Shanahan_7, measured from it and drawn in to sixty blocks across. Every one is drawn, and none of
 * them is an entity: the server has nothing to move and nothing to send. Client, render thread.
 */
public final class Orbital {

    private static final double[] SPEED = {0, 0.0815, 0.163, 0.2445, 0.326, 0.4075, 0.489, 0.5705, 0.652, 0.7335};
    private static final int[] COUNT = {1, 44, 40, 44, 46, 50, 52, 56, 58, 60};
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
        double time = MissionClient.sceneTime(Cinema.ORBITAL, 0);
        if (time < 0) {
            int one = MissionClient.nuke();
            if (one >= 0) {
                drop(poses, out, camera, one, MissionClient.nukeTime());
            }
            return;
        }
        for (int n = 0; n < Council.DROPS.length; n++) {
            drop(poses, out, camera, n, time - Council.DROPS[n]);
        }
    }

    /** How far under the yard's floor each TNT comes down, by strike: where there's been one before, there's a hole. */
    private static final float[][] UNDER = new float[Scars.STRIKES.length][];
    private static final double[] SEEN = new double[Scars.STRIKES.length];

    private static float[] under(int n, double since) {
        if (UNDER[n] == null || since < SEEN[n]) {
            double[] all = new double[Scars.STRIKES.length];
            java.util.Arrays.fill(all, 200);
            String times = MissionClient.struck();
            // In its scene they fall one after another on a yard nothing's been dropped on yet.
            int[] holes = MissionClient.sceneTime(Cinema.ORBITAL, 0) >= 0 ? new int[Scars.SIDE * Scars.SIDE] : Scars.field(times, all);
            float[] under = new float[ANGLES.length];
            int at = 0;
            for (int ring = 0; ring < COUNT.length; ring++) {
                double away = SPEED[ring] * OUT[FUSE];
                for (int i = 0; i < COUNT[ring]; i++, at++) {
                    int x = Mth.floor(Scars.STRIKES[n].x + Math.cos(ANGLES[at]) * away) + Scars.AREA, z = Mth.floor(Scars.STRIKES[n].z + Math.sin(ANGLES[at]) * away) + Scars.AREA;
                    under[at] = x < 0 || z < 0 || x >= Scars.SIDE || z >= Scars.SIDE ? 0 : holes[z * Scars.SIDE + x];
                }
            }
            UNDER[n] = under;
        }
        SEEN[n] = since;
        return UNDER[n];
    }

    private static void drop(PoseStack poses, SubmitNodeCollector out, Vec3 camera, int n, double since) {
        if (since < 0) {
            SEEN[n] = 1.0E9; // looked at afresh as it falls
            return;
        }
        Vec3 middle = Council.MIDDLE.add(Scars.STRIKES[n]);
        float[] under = under(n, since);
        if (since >= FUSE / 20.0) {
            burst(poses, out, camera, middle, under, since - FUSE / 20.0);
        } else if (since >= 0) {
            fall(poses, out, camera, middle, under, since);
        }
    }

    private static void fall(PoseStack poses, SubmitNodeCollector out, Vec3 camera, Vec3 middle, float[] under, double seconds) {
        double ticks = seconds * 20;
        int whole = (int) ticks;
        double part = ticks - whole;
        double fall = Mth.lerp(part, FALL[whole], FALL[whole + 1]), slide = Mth.lerp(part, OUT[whole], OUT[whole + 1]);
        float high = (float) (70 + fall);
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
        poses.translate(middle.x - camera.x, middle.y - camera.y, middle.z - camera.z);
        for (int face = 0; face < 3; face++) {
            int which = face;
            out.submitCustomGeometry(poses, FACES[face], (pose, to) -> {
                int at = 0;
                float r = 0.49F * swell;
                for (int ring = 0; ring < COUNT.length; ring++) {
                    double away = SPEED[ring] * slide;
                    for (int i = 0; i < COUNT[ring]; i++) {
                        float deep = under[at], a = ANGLES[at++];
                        float x = (float) (Math.cos(a) * away), z = (float) (Math.sin(a) * away);
                        // A little of each one's own height, so the rings aren't flat sheets.
                        float low = Math.max(-deep, high) + (at * 37 % 11 - 5) * 0.06F;
                        box(pose, to, which, x - r, low, z - r, x + r, low + 2 * r, z + r, overlay);
                    }
                }
            });
        }
        poses.popPose();
    }

    private static final RenderType[] BLAST = new RenderType[16];
    /** Puffs of each TNT's explosion that are drawn, and ticks they go on starting for. */
    private static final int PUFFS = 5, GOING = 8;

    /** Each puff: where, when it begins, how long it lasts, how grey it is. */
    private static float[] thrown = new float[0];

    /** Up to four blocks either way, mostly less. */
    private static float scatter(RandomSource random) {
        float one = random.nextFloat(), other = random.nextFloat();
        return (one - other) * 4;
    }

    private static float[] puffs() {
        if (thrown.length == 0) {
            float[] all = new float[ANGLES.length * PUFFS * 6];
            RandomSource random = RandomSource.create(1169);
            int at = 0, put = 0;
            for (int ring = 0; ring < COUNT.length; ring++) {
                double away = SPEED[ring] * OUT[FUSE];
                for (int i = 0; i < COUNT[ring]; i++) {
                    float a = ANGLES[at++];
                    for (int p = 0; p < PUFFS; p++) {
                        all[put++] = (float) (Math.cos(a) * away) + scatter(random);
                        all[put++] = 0.5F + scatter(random);
                        all[put++] = (float) (Math.sin(a) * away) + scatter(random);
                        all[put++] = (float) (away / Council.WAVE) + random.nextFloat() * GOING;
                        all[put++] = 6 + random.nextInt(4);
                        all[put++] = (random.nextFloat() * 0.6F + 0.4F) * 255;
                    }
                }
            }
            thrown = all;
        }
        return thrown;
    }

    /**
     * What each does where it lands: the game's own explosion, no more (its sixteen pictures, greys, sizes and
     * lifetimes, scattered up to four blocks round it over eight ticks), drawn together since the game's
     * particles can't hold a thousand explosions. Outward from the middle, as the floor goes ({@link Council#WAVE}).
     */
    private static void burst(PoseStack poses, SubmitNodeCollector out, Vec3 camera, Vec3 middle, float[] under, double seconds) {
        double ticks = seconds * 20;
        if (ticks > SPEED[SPEED.length - 1] * OUT[FUSE] / Council.WAVE + GOING + 12) {
            return;
        }
        float[] all = puffs();
        if (BLAST[0] == null) {
            for (int i = 0; i < 16; i++) {
                BLAST[i] = RenderTypes.entityCutout(Identifier.withDefaultNamespace("textures/particle/explosion_" + i + ".png"));
            }
        }
        // Every puff faces the camera.
        Vec3 eye = camera.subtract(middle);
        poses.pushPose();
        poses.translate(middle.x - camera.x, middle.y - camera.y, middle.z - camera.z);
        for (int frame = 0; frame < 16; frame++) {
            int which = frame;
            out.submitCustomGeometry(poses, BLAST[frame], (pose, to) -> {
                for (int at = 0; at < all.length; at += 6) {
                    double t = ticks - all[at + 3];
                    float life = all[at + 4];
                    if (t >= 0 && t < life && (int) (t * 16 / life) == which) {
                        int c = (int) all[at + 5];
                        puff(pose, to, eye, all[at], all[at + 1] - under[at / (6 * PUFFS)], all[at + 2], 4.0, 0xFF000000 | c << 16 | c << 8 | c);
                    }
                }
            });
        }
        poses.popPose();
    }

    private static void puff(PoseStack.Pose pose, VertexConsumer to, Vec3 eye, double x, double y, double z, double size, int colour) {
        double dx = eye.x - x, dy = eye.y - y, dz = eye.z - z;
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
