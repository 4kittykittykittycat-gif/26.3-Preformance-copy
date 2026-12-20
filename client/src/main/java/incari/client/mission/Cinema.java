package incari.client.mission;

import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The briefing's camera (Story.md): about 18 seconds. The map table with maz_35; a match cut to the
 * real vault entrance; the red cloth on the oak and the barrel under its root; back to the map; then
 * the camera settles behind the player and blends into their own view. Client, render thread.
 */
public final class Cinema {

    /** Seconds. */
    static final double LENGTH = 18.0;

    /** A shot: from one position to another, looking from one point to another, over its time. */
    private record Shot(double start, double end, Vec3 from, Vec3 to, Vec3 lookFrom, Vec3 lookTo) {}

    private static final Vec3 TABLE = new Vec3(-1.5, 66.2, 140.6);
    private static final Shot[] SHOTS = {
        new Shot(0.0, 5.2, new Vec3(-5.6, 67.9, 135.4), new Vec3(-4.6, 67.6, 136.6), TABLE, TABLE.add(0.3, 0, 0)),
        new Shot(5.2, 9.6, new Vec3(0.5, 69.4, 62.0), new Vec3(0.5, 68.6, 52.0), new Vec3(0.5, 68.5, 23.5), new Vec3(0.5, 70.0, 23.5)),
        new Shot(9.6, 14.0, new Vec3(112.5, 67.8, 4.5), new Vec3(114.5, 67.2, 7.0), new Vec3(116.5, 68.6, 15.0), new Vec3(116.5, 65.8, 14.0)),
        new Shot(14.0, 16.4, new Vec3(-4.6, 67.6, 136.6), new Vec3(-3.8, 67.4, 137.6), TABLE, TABLE),
    };
    /** The last stretch eases from the table shot to the player's eyes. */
    private static final double SETTLE = 16.4;

    private static long started;
    private static boolean active;
    private static @Nullable Vec3 eye;
    private static float eyeYaw;
    private static float eyePitch;

    private Cinema() {}

    static void start() {
        started = Util.getMillis();
        heldAt = 0;
        active = true;
    }

    static void stop() {
        active = false;
    }

    static boolean active() {
        return active;
    }

    private static long heldAt;

    /** Seconds since the start, not counting holds. */
    static double time() {
        long now = heldAt != 0 ? heldAt : Util.getMillis();
        return (now - started) / 1000.0;
    }

    /** Stops the clock (the next shot's terrain is still loading); the picture is under black. */
    static void hold() {
        if (heldAt == 0) {
            heldAt = Util.getMillis();
        }
    }

    static boolean held() {
        return heldAt != 0;
    }

    /** Starts the clock again where it stopped. */
    static void resume() {
        if (heldAt != 0) {
            started += Util.getMillis() - heldAt;
            heldAt = 0;
        }
    }

    /** How many shots there are (the settle isn't one). */
    static int shots() {
        return SHOTS.length;
    }

    static double shotStart(int shot) {
        return SHOTS[shot].start;
    }

    /** The point shot {@code shot} looks at first: its terrain must be drawn before it plays. */
    static Vec3 shotTarget(int shot) {
        return SHOTS[shot].lookFrom;
    }

    static boolean done() {
        return time() >= LENGTH;
    }

    /** Where the player's own view will be, for the settle. */
    static void settleTo(Vec3 playerEye, float yaw, float pitch) {
        eye = playerEye;
        eyeYaw = yaw;
        eyePitch = pitch;
    }

    /** Camera.alignWithEntity's hook: during the briefing, the shot's pose instead of the player's. */
    public static void camera(Camera camera, float partialTicks) {
        if (!active) {
            return;
        }
        double t = time();
        Shot shot = SHOTS[SHOTS.length - 1];
        for (Shot candidate : SHOTS) {
            if (t < candidate.end) {
                shot = candidate;
                break;
            }
        }
        double k = Mth.clamp((t - shot.start) / (shot.end - shot.start), 0.0, 1.0);
        k = k * k * (3 - 2 * k);
        Vec3 at = shot.from.lerp(shot.to, k);
        Vec3 look = shot.lookFrom.lerp(shot.lookTo, k);
        float yaw = yaw(at, look);
        float pitch = pitch(at, look);
        Vec3 target = eye;
        if (t >= SETTLE && target != null) {
            double s = Mth.clamp((t - SETTLE) / (LENGTH - SETTLE), 0.0, 1.0);
            s = s * s * (3 - 2 * s);
            Vec3 behind = target.add(Mth.sin(eyeYaw * Mth.DEG_TO_RAD) * 2.4, 0.5, -Mth.cos(eyeYaw * Mth.DEG_TO_RAD) * 2.4);
            Vec3 from = s < 0.6 ? at.lerp(behind, s / 0.6) : behind.lerp(target, (s - 0.6) / 0.4);
            at = from;
            yaw = Mth.rotLerp((float) s, yaw, eyeYaw);
            pitch = Mth.lerp((float) s, pitch, eyePitch);
        }
        camera.incariPose(at.x, at.y, at.z, yaw, pitch);
    }

    private static float yaw(Vec3 from, Vec3 to) {
        return (float) (Mth.atan2(-(to.x - from.x), to.z - from.z) * Mth.RAD_TO_DEG);
    }

    private static float pitch(Vec3 from, Vec3 to) {
        double horizontal = Math.hypot(to.x - from.x, to.z - from.z);
        return (float) (-Mth.atan2(to.y - from.y, horizontal) * Mth.RAD_TO_DEG);
    }
}
