package incari.client.mission;

import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The missions' live in-engine camera. A briefing is a {@link Script} of shots, after which the
 * camera settles behind the player and blends into their own view: Mission 01's (the south bridge,
 * the Law gate, the vault chest, the red awning) and Mission 02's (over the station, down Market
 * Street, the potion shop). A conversation holds the camera on whoever speaks ({@link #talk}).
 * Client, render thread.
 */
public final class Cinema {

    /** A shot: from one position to another, looking from one point to another, over its time. */
    record Shot(double start, double end, Vec3 from, Vec3 to, Vec3 lookFrom, Vec3 lookTo) {}

    /** A briefing: its shots, when the settle begins and ends, its lines and when each shows, and its title. */
    record Script(Shot[] shots, double settle, double length, double[][] times, String[] lines, String title) {}

    private static Vec3 city(double x, double y, double z) {
        return new Vec3(CityMap.CITY + x, y, CityMap.CITY + z);
    }

    static final Script OUTPOST = new Script(new Shot[] {
        new Shot(0.0, 4.4, new Vec3(7.5, 69.5, 161.0), new Vec3(4.5, 68.8, 156.0), new Vec3(0.5, 66.5, 136.0), new Vec3(0.5, 68.0, 118.0)),
        new Shot(4.4, 8.8, new Vec3(0.5, 69.5, 106.0), new Vec3(0.5, 68.6, 96.0), new Vec3(0.5, 68.5, 76.0), new Vec3(0.5, 68.0, 72.0)),
        new Shot(8.8, 13.2, new Vec3(3.5, 68.4, -1.0), new Vec3(1.5, 67.6, -4.5), new Vec3(0.5, 66.6, -8.5), new Vec3(0.5, 66.4, -8.5)),
        new Shot(13.2, 16.8, new Vec3(-50.0, 68.6, -19.0), new Vec3(-51.0, 68.2, -23.5), new Vec3(-52.0, 69.6, -33.0), new Vec3(-52.0, 69.0, -34.5)),
        new Shot(16.8, 17.6, new Vec3(6.5, 68.2, 178.0), new Vec3(6.0, 68.0, 177.4), new Vec3(1.5, 66.4, 150.0), new Vec3(1.5, 66.4, 150.0)),
    }, 17.6, 19.0, new double[][] {{0.3, 4.3}, {4.7, 8.7}, {9.1, 13.1}, {13.5, 16.7}}, new String[] {
        "The Law took our friend last night. I lost them at the bridge.",
        "Two guards at the gate. Take them out, and take everything they carry.",
        "Grab the book from the vault chest. It\u2019s got the prison coords.",
        "Back left, under the red awning. Leave it in the marked barrel.",
    }, "THE PRISON BOOK");

    static final Script CITY = new Script(new Shot[] {
        new Shot(0.0, 5.6, city(640, 88, 1118), city(604, 74, 1096), city(578, 63, 1039), city(537, 57, 1022)),
        new Shot(5.6, 10.8, city(600, 46, 1030.5), city(655, 45, 1032.5), city(690, 43, 1040), city(745, 43, 1040)),
        new Shot(10.8, 15.0, city(779.5, 47.5, 1033), city(779.5, 45.0, 1040), city(779.5, 44, 1056), city(779.5, 43.6, 1056)),
        new Shot(15.0, 15.8, city(566, 45, 1123), city(565.4, 44.6, 1122.4), city(560.5, 45, 1070), city(560.5, 45, 1070)),
    }, 15.8, 17.6, new double[][] {{0.3, 5.4}, {5.9, 10.6}, {11.1, 14.9}, {15.1, 17.4}}, new String[] {
        "Capital City. We\u2019re not breaking into a prison dressed like this.",
        "You\u2019ve got two guards\u2019 worth of gear. Trade it down Market Street, shop by shop.",
        "Armor, a real sword, apples, pearls. Potions last.",
        "And keep your sword down. Hit someone twice and the whole garrison comes.",
    }, "THE MARKET RUN");
    /** The most shots a briefing has. */
    static final int SHOT_COUNT = 5;

    private static Script script = OUTPOST;

    static Script script() {
        return script;
    }

    private static long started;
    private static boolean active;
    private static @Nullable Vec3 eye;
    private static float eyeYaw;
    private static float eyePitch;

    private Cinema() {}

    static void start(Script next) {
        script = next;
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
        return script.shots.length;
    }

    static double shotStart(int shot) {
        return script.shots[shot].start;
    }

    /** The point shot {@code shot} looks at first: its terrain must be drawn before it plays. */
    static Vec3 shotTarget(int shot) {
        return script.shots[shot].lookFrom;
    }

    static boolean done() {
        return time() >= script.length;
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
            Vec3 from = talkFrom;
            Vec3 at = talkAt;
            if (from != null && at != null) {
                // A slow push in, so a conversation never looks frozen.
                double push = Math.min(0.35, (Util.getMillis() - talkSince) / 1000.0 * 0.03);
                Vec3 eased = from.lerp(at, push * 0.5);
                camera.incariPose(eased.x, eased.y, eased.z, yaw(eased, at), pitch(eased, at));
            }
            return;
        }
        double t = time();
        Shot shot = script.shots[script.shots.length - 1];
        for (Shot candidate : script.shots) {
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
        if (t >= script.settle && target != null) {
            double s = Mth.clamp((t - script.settle) / (script.length - script.settle), 0.0, 1.0);
            s = s * s * (3 - 2 * s);
            Vec3 behind = target.add(Mth.sin(eyeYaw * Mth.DEG_TO_RAD) * 2.4, 0.5, -Mth.cos(eyeYaw * Mth.DEG_TO_RAD) * 2.4);
            Vec3 from = s < 0.6 ? at.lerp(behind, s / 0.6) : behind.lerp(target, (s - 0.6) / 0.4);
            at = from;
            yaw = Mth.rotLerp((float) s, yaw, eyeYaw);
            pitch = Mth.lerp((float) s, pitch, eyePitch);
        }
        camera.incariPose(at.x, at.y, at.z, yaw, pitch);
    }

    private static @Nullable Vec3 talkFrom;
    private static @Nullable Vec3 talkAt;
    private static long talkSince;

    /** Holds the camera on someone speaking, from a place, until {@link #talkOver}. */
    static void talk(Vec3 from, Vec3 at) {
        talkFrom = from;
        talkAt = at;
        talkSince = Util.getMillis();
    }

    static void talkOver() {
        talkFrom = null;
        talkAt = null;
    }

    private static float yaw(Vec3 from, Vec3 to) {
        return (float) (Mth.atan2(-(to.x - from.x), to.z - from.z) * Mth.RAD_TO_DEG);
    }

    private static float pitch(Vec3 from, Vec3 to) {
        double horizontal = Math.hypot(to.x - from.x, to.z - from.z);
        return (float) (-Mth.atan2(to.y - from.y, horizontal) * Mth.RAD_TO_DEG);
    }
}
