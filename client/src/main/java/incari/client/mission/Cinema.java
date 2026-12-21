package incari.client.mission;

import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The briefing's live in-engine camera (Prison-Intro.html's storyboard), about 19 seconds: the
 * south bridge where maz_35 lost the trail; the Law gate and its two guards; the vault chest; the
 * red awning at the back left; back to maz_35, then the camera settles behind the player and blends
 * into their own view. Client, render thread.
 */
public final class Cinema {

    /** Seconds. */
    static final double LENGTH = 19.0;

    /** A shot: from one position to another, looking from one point to another, over its time. */
    private record Shot(double start, double end, Vec3 from, Vec3 to, Vec3 lookFrom, Vec3 lookTo) {}

    private static final Vec3 MAZ = new Vec3(-1.5, 66.6, 168.5);
    private static final Shot[] SHOTS = {
        new Shot(0.0, 4.4, new Vec3(7.5, 69.5, 161.0), new Vec3(4.5, 68.8, 156.0), new Vec3(0.5, 66.5, 136.0), new Vec3(0.5, 68.0, 118.0)),
        new Shot(4.4, 8.8, new Vec3(0.5, 69.5, 106.0), new Vec3(0.5, 68.6, 96.0), new Vec3(0.5, 68.5, 76.0), new Vec3(0.5, 68.0, 72.0)),
        new Shot(8.8, 13.2, new Vec3(3.5, 68.4, -1.0), new Vec3(1.5, 67.6, -4.5), new Vec3(0.5, 66.6, -8.5), new Vec3(0.5, 66.4, -8.5)),
        new Shot(13.2, 16.8, new Vec3(-55.5, 70.0, -16.5), new Vec3(-55.0, 69.0, -21.0), new Vec3(-54.0, 67.8, -31.0), new Vec3(-54.0, 67.4, -32.0)),
        new Shot(16.8, 17.6, new Vec3(4.5, 67.8, 164.0), new Vec3(4.0, 67.7, 164.6), MAZ, MAZ),
    };
    /** How many shots the server anchors (the settle isn't one). */
    static final int SHOT_COUNT = 5;
    /** The last stretch eases from maz_35 to the player's eyes. */
    private static final double SETTLE = 17.6;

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
