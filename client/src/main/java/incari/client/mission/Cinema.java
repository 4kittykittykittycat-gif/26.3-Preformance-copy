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
    record Shot(double start, double end, Vec3 from, Vec3 to, Vec3 lookFrom, Vec3 lookTo, @Nullable String on) {
        Shot(double start, double end, Vec3 from, Vec3 to, Vec3 lookFrom, Vec3 lookTo) {
            this(start, end, from, to, lookFrom, lookTo, null);
        }

        /** Where the positions are counted from: someone of the story, wherever they go, if the shot's on them. */
        @Nullable Vec3 base(float partialTicks) {
            if (this.on == null) {
                return origin;
            }
            net.minecraft.world.entity.Entity one = find(this.on);
            return one == null ? null : one.getPosition(partialTicks);
        }
    }

    private static @Nullable Shot arrived;

    /** Whether whoever a fixed shot opens on has got to where it looks (only the few that open on someone arriving). */
    static boolean there(Shot shot) {
        String who = null;
        if (who == null || shot == arrived) {
            return true;
        }
        net.minecraft.world.entity.Entity one = find(who);
        if (one != null && Math.hypot(one.getX() - shot.lookFrom.x, one.getZ() - shot.lookFrom.z) < 5) {
            arrived = shot; // he may walk off again
        }
        return shot == arrived;
    }

    static net.minecraft.world.entity.@Nullable Entity find(String name) {
        net.minecraft.client.multiplayer.ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
        if (level != null) {
            for (net.minecraft.world.entity.Entity one : level.entitiesForRendering()) {
                if (one.getName().getString().equals(name)) {
                    return one;
                }
            }
        }
        return null;
    }

    /**
     * A scene: its shots, when the settle begins and ends, its lines ("Who|words", maz_35's own when nobody's
     * named) and when each shows, and its title. {@code travels}: its shots are far apart, so the ground of each is
     * waited for under black. {@code near}: positions are counted from where the player stands.
     */
    record Script(Shot[] shots, double settle, double length, double[][] times, String[] lines, String title, boolean travels, boolean near) {
        Script(Shot[] shots, double settle, double length, double[][] times, String[] lines, String title) {
            this(shots, settle, length, times, lines, title, true, false);
        }

        String who(int line) {
            int bar = this.lines[line].indexOf('|');
            return bar < 0 ? "maz_35" : this.lines[line].substring(0, bar);
        }

        String words(int line) {
            return this.lines[line].substring(this.lines[line].indexOf('|') + 1);
        }
    }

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
        new Shot(0.0, 6.4, city(700, 190, 1330), city(610, 118, 1190), city(500, 60, 760), city(470, 62, 820)),
        new Shot(6.4, 11.0, city(600, 46, 1030.5), city(655, 45, 1032.5), city(690, 43, 1040), city(745, 43, 1040)),
        new Shot(11.0, 15.0, city(779.5, 47.5, 1033), city(779.5, 45.0, 1040), city(779.5, 44, 1056), city(779.5, 43.6, 1056)),
        new Shot(15.0, 15.8, city(566, 45, 1123), city(565.4, 44.6, 1122.4), city(560.5, 45, 1070), city(560.5, 45, 1070)),
    }, 15.8, 17.6, new double[][] {{0.4, 6.1}, {6.6, 10.8}, {11.2, 14.9}, {15.1, 17.4}}, new String[] {
        "Capital City. We\u2019re not breaking into a prison dressed like this.",
        "You\u2019ve got two guards\u2019 worth of gear. Trade it down Market Street, shop by shop.",
        "Armor, a real sword, totems, pearls, potions. And TNT. LOTS of TNT.",
        "And keep your sword down. Hit someone twice where people can see, and the whole garrison comes.",
    }, "THE MARKET RUN");
    private static Vec3 jail(double x, double y, double z) {
        return Prison.at(x, y, z);
    }

    private static Vec3 snow(double x, double y, double z) {
        return Council.at(x, y, z);
    }

    private static Vec3 mid(double x, double y, double z) {
        return Council.MIDDLE.add(x, y, z);
    }

    private static Vec3 by(double x, double y, double z) {
        return new Vec3(x, y, z);
    }

    /** Mission 03's opening: over the sea to the prison, its road, and the cell far under it. */
    private static final Script JAIL = new Script(new Shot[] {
        new Shot(0.0, 6.2, jail(330, 184, -170), jail(300, 166, -30), jail(270, 128, 320), jail(270, 138, 320)),
        new Shot(6.2, 11.0, jail(286, 152, 118), jail(281, 146, 168), jail(270, 138, 330), jail(270, 142, 330)),
        new Shot(11.0, 16.4, jail(419.5, 20.5, 296.6), jail(418.7, 19.8, 297.3), jail(416.3, 19.0, 299.8), jail(416.4, 19.2, 299.7)),
        new Shot(16.4, 21.0, jail(301.5, 121.0, 38.0), jail(300.5, 120.6, 38.8), jail(296.5, 119.2, 45), jail(296.5, 119.4, 60)),
    }, 21.0, 22.4, new double[][] {{0.4, 5.9}, {6.4, 10.8}, {11.3, 16.2}, {16.6, 20.8}}, new String[] {
        "The Law\u2019s prison. Nobody\u2019s ever walked out of it. We\u2019re about to.",
        "Guards on every street. Drink invisibility before the gate and don\u2019t bump into anyone.",
        "Wemmbu\u2019s in solitary, right at the bottom. There\u2019s an old vent straight above him.",
        "Take this shulker. Do NOT open it. Drop it for Wemmbu, he\u2019ll know what to do.",
    }, "BREAKING WEMMBU OUT");

    private static final Script FREED = new Script(new Shot[] {
        new Shot(0.0, 5.4, jail(419.6, 19.3, 297.0), jail(419.0, 19.8, 297.3), jail(416.2, 19.1, 300.0), jail(416.4, 19.3, 299.8)),
        new Shot(5.4, 10.2, jail(413.6, 19.9, 297.2), jail(414.2, 19.5, 297.6), jail(417.0, 19.0, 300.0), jail(416.6, 19.4, 299.7)),
    }, 10.2, 11.2, new double[][] {{0.3, 2.9}, {3.1, 5.3}, {5.6, 7.8}, {7.9, 10.8}}, new String[] {
        "Wemmbu|You didn\u2019t open it, right? ...Good. It was a test.",
        "Wemmbu|Full netherite. Oh, I missed you.",
        "Wemmbu|And now, my ender chest.",
        "Wemmbu|Density. Wind Burst. And this one\u2019s for anybody hiding in armor. Let\u2019s go.",
    }, "", false, false);

    private static final Script AWAY = new Script(new Shot[] {
        new Shot(0.0, 3.6, jail(300.9, 120.0, 39.0), jail(300.1, 119.8, 40.0), jail(297.4, 119.4, 45), jail(297.4, 119.4, 45)),
        new Shot(3.6, 6.6, jail(292.5, 119.6, 50.0), jail(292.0, 120.4, 52.0), jail(299, 126, 28), jail(300, 152, -30)),
        new Shot(6.6, 10.6, jail(322, 142, -20), jail(330, 158, -60), jail(296, 122, 60), jail(292, 128, 120)),
    }, 10.6, 11.6, new double[][] {{0.3, 3.4}, {6.8, 10.4}}, new String[] {
        "Wemmbu|We did it. We actually DID it! I owe you one. A BIG one.",
        "Get to the northern council. Everybody\u2019s meeting us there. This ends today.",
    }, "", false, false);

    /** Mission 04's opening: all twelve of them in at the gate together, and what's waiting. */
    static final Script SUMMIT = new Script(new Shot[] {
        new Shot(0.0, 5.6, snow(700, 120, 318), snow(622, 52, 300), snow(380, 40, 286), snow(540, 8, 286)),
        new Shot(5.6, 11.0, by(-6.4, 0.7, 2.4), by(-5.0, 1.3, -2.2), by(1, 1.0, 0), by(1.5, 1.2, 0), "Wemmbu"),
        new Shot(11.0, 15.6, snow(531.5, 9.4, 290.5), snow(534.0, 16.5, 290.0), snow(505, 9.0, 285), snow(430, 5.0, 286)),
        new Shot(15.6, 20.4, snow(323.6, 33.2, 285.4), snow(322.6, 33.6, 284.4), snow(319.4, 33.4, 282.6), snow(319.4, 33.5, 282.6)),
        new Shot(20.4, 24.6, snow(515.8, 8.2, 276.0), snow(515.8, 8.8, 296.0), snow(521.5, 8.5, 279.0), snow(521.5, 8.6, 293.0)),
    }, 24.6, 24.61, new double[][] {{0.4, 5.4}, {5.9, 10.8}, {11.3, 15.4}, {15.9, 20.2}, {20.7, 22.4}, {22.6, 24.5}}, new String[] {
        "The northern council. The Law\u2019s whole army\u2019s in there. And this time nobody\u2019s late.",
        "Wemmbu|Everybody stay together. Nobody dies. That\u2019s the plan, that\u2019s the WHOLE plan.",
        "FlameFrags|That is... a lot of diamond armor.",
        "LettuceK|Three thousand of us. And you brought, what, TWELVE?",
        "ParrotX2|Is he counting us?",
        "Wemmbu|Watch the sky.",
    }, "THE NORTHERN COUNCIL");

    private static double strike(int shot) {
        return Council.STRIKE_AT[shot];
    }

    /** From where he stands on the roof. */
    private static Vec3 roof(double x, double y, double z) {
        return Council.PERCH.add(x, y, z);
    }

    private static final Script STRIKE = new Script(new Shot[] {
        new Shot(strike(0), strike(1), mid(171, 43.5, 3.5), mid(158, 40.5, 0.5), mid(60, 14, -1), mid(60, 12, -2)),
        new Shot(strike(1), strike(2), roof(5.4, 2.6, 2.1), roof(4.0, 2.3, 1.7), roof(-20, -4.2, 0), roof(-20, -4.6, 0)),
        new Shot(strike(2), strike(3), mid(-20, 1.6, 9), mid(-22, 1.5, 8), mid(-46, 34, 0), mid(-46, 18, 0)),
        new Shot(strike(3), strike(4), mid(12, 40, 0), mid(4, 34, 0), mid(-46, 0, 0), mid(-48, 0, 0)),
        new Shot(strike(4), strike(5), roof(-3.0, 0.9, 1.7), roof(-2.4, 1.2, 1.3), roof(0, 1.35, 0), roof(0, 1.4, 0)),
        new Shot(strike(5), 19.4, mid(4, 2.4, 7), mid(20, 6, 4), mid(-24, 1.2, 0), mid(-6, 1, 0)),
    }, 19.4, 19.41, new double[][] {{0.6, 3.9}, {4.5, 7.7}, {8.0, 9.6}, {13.1, 16.0}, {16.4, 19.2}}, new String[] {
        "Wemmbu|HEYYY! Lettuce! LOOK UP!",
        "Wemmbu|One for you. One for you. And one for YOU.",
        "Law captain|What IS that?",
        "Wemmbu|That\u2019s about thirteen hundred of you. Gone.",
        "FlameFrags|GO GO GO, before they get up!",
    }, "", false, false);

    private static Vec3 end(double x, double y, double z) {
        return Council.FINALE.add(x, y, z);
    }

    /** Ten left. LettuceK runs for the gate, and everybody's already standing in it. */
    private static final Script YIELD = new Script(new Shot[] {
        new Shot(0.0, 3.8, by(5.6, 0.7, 2.6), by(4.4, 1.2, 1.9), by(0, 1.0, 0), by(-0.5, 1.1, 0), "LettuceK"),
        new Shot(3.8, 8.0, end(-4.6, 2.5, -2.1), end(-3.4, 2.2, -1.5), end(4, 1.4, 0.4), end(5, 1.3, 0.2)),
        new Shot(8.0, 12.0, end(2.6, 1.7, 1.5), end(2.2, 1.65, 1.1), end(0, 1.5, 0), end(-0.4, 1.5, 0)),
        new Shot(12.0, 18.6, end(2.2, 2.6, 6.2), end(-0.6, 2.0, 7.0), end(-3.6, 1.0, 0), end(-5.4, 0.8, -0.4)),
        new Shot(18.6, 23.6, end(2.4, 1.3, -1.6), end(1.75, 1.5, -1.1), end(0, 1.5, 0), end(0, 1.45, 0)),
        new Shot(23.6, 27.2, end(5.7, 1.7, 0.7), end(5.3, 1.65, 1.1), end(4.4, 1.5, 3.2), end(4.4, 1.55, 3.2)),
    }, 27.2, 28.4, new double[][] {{0.2, 3.6}, {4.2, 7.8}, {8.4, 11.8}, {12.8, 18.4}, {19.4, 23.4}, {23.9, 27.1}}, new String[] {
        "Ten left! And LettuceK\u2019s running. He\u2019s going for the GATE!",
        "Wemmbu|Going somewhere?",
        "LettuceK|...What are you all standing there for? GET them!",
        "Law captain|There were eleven thousand of us this morning. No. Swords down.",
        "LettuceK|...Fine. Fine! You win.",
        "Wemmbu|He\u2019s all yours. Go on. You earned it.",
    }, "", false, false);

    private static final Script TAKEN = new Script(new Shot[] {
        new Shot(0.0, 7.6, end(3.3, 1.9, 2.1), end(2.8, 1.7, 1.7), end(0.3, 1.3, -0.4), end(0.2, 1.2, -0.3)),
        new Shot(7.6, 13.0, by(2.6, 1.1, -4.6), by(4.6, 2.4, -5.6), by(0, 1.2, 0), by(0, 1.2, 0.6), "LettuceK"),
        new Shot(13.0, 18.6, end(-3.4, 1.4, 5.6), end(-6.4, 4.6, 3.4), end(9, 1.8, 0), end(10, 2.6, 0)),
        new Shot(18.6, 27.8, end(7.4, 1.75, 2.2), end(6.7, 1.65, 2.4), end(4.4, 1.55, 3.2), end(4.4, 1.55, 3.2)),
    }, 27.8, 28.8, new double[][] {{0.5, 3.6}, {4.2, 7.4}, {8.0, 12.6}, {13.4, 18.2}, {18.9, 22.0}, {22.2, 24.2}, {24.4, 28.0}}, new String[] {
        "FlameFrags|Armor. All of it. On the floor.",
        "LettuceK|You\u2019re joking. ...You\u2019re not joking.",
        "FlameFrags|Walk. Nice and slow.",
        "ParrotX2|WE DID IT! WE ACTUALLY DID IT!",
        "Wemmbu|You came down into that hole for me. Nobody does that.",
        "Wemmbu|So. Thank you. Seriously.",
        "Wemmbu|But your journey\u2019s not over. Not even close.",
    }, "", false, false);

    private static final Script CORDON = new Script(new Shot[] {
        new Shot(0.0, 3.0, by(8.5, 4.4, 8.5), by(3.0, 5.6, 11.5), by(0, 1.2, 0), by(0, 1.2, 0)),
        new Shot(3.0, 6.0, by(0.2, 13, 7), by(0.2, 20, 5), by(0, 0, 0), by(0, 0, 0)),
    }, 6.0, 6.8, new double[][] {{0.2, 2.9}, {3.1, 5.9}}, new String[] {
        "Law captain|Form up! Shields out! Nobody gets through!",
        "Law captain|Close the ring. Nice and slow. They\u2019re not going anywhere.",
    }, "", false, true);

    private static Vec3 near(Vec3 spot, double x, double y, double z) {
        return spot.add(x, y, z);
    }

    /** A TNT minecart, fire, and a bolt through the one into the other. */
    private static final Script PAIR = new Script(new Shot[] {
        new Shot(0.0, 3.1, near(Arrivals.CART, 3.4, 1.0, 4.2), near(Arrivals.CART, 2.6, 1.2, 4.6), near(Arrivals.CART, 3.4, 0.9, 0.1), near(Arrivals.CART, 2.6, 0.9, 0.1)),
        new Shot(3.1, 5.6, near(Arrivals.CART, 7.4, 2.3, 1.5), near(Arrivals.CART, 7.1, 2.1, 1.3), near(Arrivals.CART, 1.6, 0.6, 0), near(Arrivals.CART, 1.0, 0.7, 0)),
        new Shot(5.6, 7.8, near(Arrivals.CART, 2.6, 1.1, 3.6), near(Arrivals.CART, 2.2, 1.1, 3.4), near(Arrivals.CART, 2.6, 0.9, 0), near(Arrivals.CART, 1.0, 1.0, 0)),
        new Shot(7.8, 11.0, near(Arrivals.CART, 11.5, 2.4, 6.5), near(Arrivals.CART, 13, 3.6, 6), near(Arrivals.CART, 0, 2.6, 0), near(Arrivals.CART, 0, 1.4, 0)),
    }, 11.0, 12.2, new double[][] {{0.3, 2.9}, {3.3, 5.4}, {8.2, 10.8}}, new String[] {
        "TheobaldTheBird|Rail. Cart.",
        "TheobaldTheBird|Fire. And one through it.",
        "ParrotX2|Do that AGAIN!",
    }, "", false, false);

    private static final Script SLIMED = new Script(new Shot[] {
        new Shot(0.0, 3.8, near(Arrivals.LAST, 3.4, 0.7, 2.4), near(Arrivals.LAST, 2.6, 1.1, 1.8), near(Arrivals.LAST, 0, 1.3, 0), near(Arrivals.LAST, 0, 1.45, 0)),
        new Shot(3.8, 6.4, by(4.6, 1.6, 3.4), by(3.0, 1.1, 2.6), by(0, 0.8, 0), by(0, 1.0, 0), "minutetech"),
        new Shot(6.4, 8.4, near(Arrivals.LAST, 1.5, 0.5, -1.5), near(Arrivals.LAST, 1.2, 0.6, -1.3), near(Arrivals.LAST, -0.7, 24, 0.9), near(Arrivals.LAST, -0.7, 13, 0.9)),
        new Shot(8.4, 12.6, near(Arrivals.LAST, 4.9, 1.7, 3.6), near(Arrivals.LAST, 4.0, 1.3, 4.0), near(Arrivals.LAST, -0.4, 3.4, 0.5), near(Arrivals.LAST, -0.4, 1.1, 0.5)),
        new Shot(12.6, 15.6, near(Arrivals.LAST, 1.7, 0.9, 2.6), near(Arrivals.LAST, 1.3, 1.35, 2.4), near(Arrivals.LAST, -0.8, 1.35, 1.1), near(Arrivals.LAST, -0.8, 1.5, 1.1)),
    }, 15.6, 16.8, new double[][] {{0.3, 3.6}, {4.6, 6.2}, {10.6, 12.4}, {12.9, 15.4}}, new String[] {
        "TheG0DofWar|Is that it? Is that REALLY all you\u2019ve got?!",
        "minutetech|No.",
        "ParrotX2|OHHHH!",
        "minutetech|Slimed.",
    }, "", false, false);

    private static Vec3 wall(double angle, double out, double y) {
        double a = angle * Mth.DEG_TO_RAD;
        return snow(412 + Math.cos(a) * out, y, 286 + Math.sin(a) * out);
    }

    /** "Turn around." */
    static final Script PARLEY = new Script(new Shot[] {
        new Shot(0.0, 5.4, snow(356, 9.4, 292.5), snow(350.5, 9.0, 290.0), snow(322, 21.0, 285), snow(320, 24.0, 285)),
        new Shot(5.4, 9.6, snow(324.6, 32.6, 285.2), snow(323.4, 33.0, 284.6), snow(319.4, 33.3, 282.6), snow(319.4, 33.4, 282.6)),
        new Shot(9.6, 13.4, snow(334.9, 8.1, 282.2), snow(335.4, 8.3, 282.7), snow(337.9, 8.5, 284.25), snow(337.9, 8.6, 284.25)),
        new Shot(13.4, 17.2, snow(323.8, 32.4, 291.0), snow(322.6, 33.2, 290.0), snow(319.4, 33.4, 288.4), snow(319.4, 33.5, 288.4)),
        new Shot(17.2, 21.6, snow(346.2, 8.0, 281.5), snow(347.0, 9.2, 285.0), snow(338.5, 8.6, 286), snow(338.0, 8.4, 286)),
        new Shot(21.6, 27.2, wall(27.0, 158.6, 24.4), wall(23.6, 158.8, 24.0), wall(18.0, 165.5, 20.4), wall(12, 165.5, 20.6)),
        new Shot(27.2, 32.0, wall(-34, 153, 27), wall(-50, 151, 25), wall(-46, 164, 20), wall(-62, 164, 20)),
        new Shot(32.0, 37.6, snow(500, 24, 262), snow(470, 40, 312), wall(8, 162, 19), wall(38, 162, 15)),
        new Shot(37.6, 42.6, wall(44, 142, 7), wall(42, 137, 9), wall(48, 164, 16), wall(46, 158, 9)),
        new Shot(42.6, 50.2, snow(548, 74, 384), snow(476, 56, 362), snow(500, 5, 325), snow(440, 5, 290)),
        new Shot(50.2, 55.0, snow(331.5, 10.4, 289.0), snow(329.5, 12.4, 287.5), snow(380, 7.5, 286), snow(470, 6, 286)),
    }, 55.0, 56.4, new double[][] {{0.4, 5.2}, {5.7, 9.4}, {9.9, 13.2}, {14.2, 17.0}, {18.8, 21.4}, {32.4, 37.2}, {38.4, 42.2}, {43.0, 49.6}, {50.5, 54.8}}, new String[] {
        "LettuceK|Three thousand. You went through THREE THOUSAND of them.",
        "LettuceK|...You know what? Good warm-up.",
        "Wemmbu|Warm-up? Lettuce, there\u2019s nobody LEFT.",
        "TheG0DofWar|Turn around.",
        "FlameFrags|...I don\u2019t see anyone.",
        "LettuceK|Eight thousand. All netherite. All for you.",
        "TheG0DofWar|TAKE THEM!",
        "They\u2019re coming off the WALL! Off ALL of it!",
        "Wemmbu|Okay. THAT\u2019S an army. ...I\u2019m going to need every rod I\u2019ve got.",
    }, "", false, false);

    /** Every scene by its number, as the server asks for it. */
    static final Script[] SCENES = {OUTPOST, CITY, JAIL, FREED, AWAY, SUMMIT, STRIKE, STRIKE, YIELD, TAKEN, CORDON, SLIMED, PAIR, SLIMED, SLIMED, SLIMED, SLIMED, PARLEY};

    private static Script script = OUTPOST;

    static Script script() {
        return script;
    }

    private static long started;
    private static boolean active;
    private static @Nullable Vec3 eye;
    private static float eyeYaw;
    private static float eyePitch;

    private static Vec3 lastBase = Vec3.ZERO;

    private Cinema() {}

    /** Where a near scene's positions are counted from. */
    private static Vec3 origin = Vec3.ZERO;

    static Vec3 origin() {
        return origin;
    }

    private static @Nullable Script early;
    private static int earlyShot;

    /** Under the black before a scene: the camera's already where it'll begin, so it's that ground that's built first. */
    static void peek(@Nullable Script next, int shot) {
        early = next;
        earlyShot = shot;
    }

    static void start(Script next, Vec3 player) {
        early = null;
        arrived = null;
        script = next;
        origin = next.near ? player : Vec3.ZERO;
        started = Util.getMillis();
        heldAt = 0;
        active = true;
    }

    static void stop() {
        early = null;
        active = false;
    }

    public static boolean active() {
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

    /** The orbital strike's scene (Orbital draws what falls in it). */
    static final Script ORBITAL = STRIKE;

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

    /** When the mace lands on the commander, near enough. */
    private static final double SMASH = 9.55;

    /** The ground going, by degrees of view: hard at first, gone in a second; as much as the player's own setting allows. */
    private static double quake(double since) {
        double left = 1 - since / 1.2;
        return left * left * 1.2 * net.minecraft.client.Minecraft.getInstance().options.screenEffectScale().get();
    }

    /** Camera.alignWithEntity's hook: during the briefing, the shot's pose instead of the player's. */
    public static void camera(Camera camera, float partialTicks) {
        Script soon = early;
        if (!active && soon != null) {
            Shot first = soon.shots[earlyShot];
            camera.incariPose(first.from.x, first.from.y, first.from.z, yaw(first.from, first.lookFrom), pitch(first.from, first.lookFrom), true);
            return;
        }
        if (!active) {
            Vec3 from = talkFrom;
            Vec3 at = talkAt;
            if (from != null && at != null) {
                // A slow push in, so a conversation never looks frozen.
                double push = Math.min(0.35, (Util.getMillis() - talkSince) / 1000.0 * 0.03);
                Vec3 eased = from.lerp(at, push * 0.5);
                camera.incariPose(eased.x, eased.y, eased.z, yaw(eased, at), pitch(eased, at), true);
                return;
            }
            int nuke = MissionClient.nuke();
            double since = nuke < 0 ? -1 : MissionClient.nukeTime() - 4;
            if (since >= 0 && since < 1.2) {
                Vec3 me = camera.position();
                double far = me.distanceTo(Council.MIDDLE.add(Scars.STRIKES[nuke]));
                float by = (float) (quake(since) * Mth.clamp(1.3 - far / 110, 0.25, 1.1));
                camera.incariPose(me.x, me.y, me.z, camera.yRot() + by * (float) Math.sin(since * 71), camera.xRot() + by * (float) Math.sin(since * 93 + 1), camera.isDetached());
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
        Vec3 base = shot.base(partialTicks);
        if (base == null) {
            base = lastBase == null || lastBase.lengthSqr() < 1 ? Council.MIDDLE.add(80, 1, 0) : lastBase;
        }
        lastBase = base;
        Vec3 at = shot.from.lerp(shot.to, k).add(base);
        if (shot.on != null) {
            at = clear(shot, at);
        }
        Vec3 look = shot.lookFrom.lerp(shot.lookTo, k).add(base);
        float yaw = yaw(at, look);
        float pitch = pitch(at, look);
        if (script == ORBITAL || script == SLIMED) {
            for (double drop : script == SLIMED ? new double[] {SMASH - 4} : Council.DROPS) {
                double since = t - drop - 4;
                if (since >= 0 && since < 1.2) {
                    yaw += (float) (quake(since) * 1.1 * Math.sin(since * 67));
                    pitch += (float) (quake(since) * 1.1 * Math.sin(since * 89 + 1));
                }
            }
        }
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
        // Back in their own head: not looking at the inside of it.
        boolean outside = t < script.settle || target == null || at.distanceToSqr(target) > 1.2;
        camera.incariPose(at.x, at.y, at.z, yaw, pitch, outside);
    }

    /** The shot that's on. */
    static Shot now() {
        double t = time();
        for (Shot one : script.shots) {
            if (t < one.end) {
                return one;
            }
        }
        return script.shots[script.shots.length - 1];
    }

    private static @Nullable Shot liftedFor;
    private static double lift;
    private static long liftedAt;

    /** Following someone down into a crater, the camera goes over its edge, never through the ground. */
    private static Vec3 clear(Shot shot, Vec3 at) {
        net.minecraft.client.multiplayer.ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) {
            return at;
        }
        double wanted = 0;
        net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int i = 0; i < 5; i++) {
            double x = at.x + (i == 1 ? 0.6 : i == 2 ? -0.6 : 0), z = at.z + (i == 3 ? 0.6 : i == 4 ? -0.6 : 0);
            for (int up = Mth.floor(at.y - 0.35); up < at.y + 7; up++) {
                if (!level.getBlockState(pos.set(x, up, z)).getCollisionShape(level, pos).isEmpty()) {
                    wanted = Math.max(wanted, up + 1.4 - at.y);
                }
            }
        }
        long now = Util.getMillis();
        if (shot != liftedFor) {
            liftedFor = shot;
            lift = wanted;
        }
        double by = Math.min(1, (now - liftedAt) / 180.0);
        lift = wanted > lift ? Math.max(lift + (wanted - lift) * by, wanted - 0.8) : lift + (wanted - lift) * by * 0.4;
        liftedAt = now;
        return at.add(0, lift, 0);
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
