package incari.client.mission;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Everyone who turns up at the council after FlameFrags, what each does when he does, and the end of the
 * Law's commander: the scenes' own side of it ({@link Cinema} has their cameras). Each has a part of
 * the field to himself and so many he may finish, spread over the battle. Server thread.
 */
final class Arrivals {

    /** Where each fights, from the middle, and how many he's to finish once he's been let loose. */
    private record Part(double x, double z, int kills) {}

    private static final Map<Hero.Who, Part> PARTS = new EnumMap<>(Map.ofEntries(
            Map.entry(Hero.Who.WEMMBU, new Part(26, 4, 110)), Map.entry(Hero.Who.FLAME, new Part(56, -14, 130)),
            Map.entry(Hero.Who.PARROT, new Part(58, 24, 20)), Map.entry(Hero.Who.THEO, new Part(46, 44, 24)),
            Map.entry(Hero.Who.ZAM, new Part(-10, -58, 15)), Map.entry(Hero.Who.SPOKE, new Part(-36, -44, 15)),
            Map.entry(Hero.Who.EGG, new Part(-58, -22, 15)), Map.entry(Hero.Who.LOMEDY, new Part(-60, 20, 15)),
            Map.entry(Hero.Who.MAPICC, new Part(-34, 48, 15)), Map.entry(Hero.Who.JADEN, new Part(-6, 58, 30)),
            Map.entry(Hero.Who.MINUTE, new Part(0, 0, 30))));
    static final Hero.Who[] FIVE = {Hero.Who.ZAM, Hero.Who.SPOKE, Hero.Who.EGG, Hero.Who.LOMEDY, Hero.Who.MAPICC};
    /** Where Theobald's cart goes, Jaden_Man comes down, minutetech dives, and the commander stands last. */
    static final Vec3 CART = mid(57.5, -1.5), HOP = mid(-6, 58), DIVE = mid(0, 3), LAST = mid(52.5, 0.5);

    private final Council council;
    private final Army law;
    /** Who's here, and when he was let loose. */
    final Map<Hero.Who, Hero> here = new EnumMap<>(Hero.Who.class);
    private final Map<Hero.Who, Integer> since = new EnumMap<>(Hero.Who.class);
    private final Map<Hero.Who, Integer> had = new EnumMap<>(Hero.Who.class);
    @Nullable Hero god;
    private List<Army.Man> knot = new ArrayList<>();
    private int slow;

    Arrivals(Council council, Army law) {
        this.council = council;
        this.law = law;
    }

    private static Vec3 mid(double x, double z) {
        return Council.MIDDLE.add(x, 0, z);
    }

    static Vec3 home(Hero.Who who) {
        Part part = PARTS.get(who);
        return part == null ? Council.MIDDLE : mid(part.x, part.z);
    }

    private Hero come(ServerLevel level, Hero.Who who, Vec3 at, float yaw) {
        Hero hero = this.here.get(who);
        if (hero == null) {
            hero = this.council.hero(level, who, this.council.on(level, at), yaw);
            this.here.put(who, hero);
        }
        return hero;
    }

    /** Into the battle, on his own ground. */
    void loose(ServerLevel level, Hero hero, int age) {
        hero.tidy(level);
        hero.setNoGravity(false);
        hero.mode = Hero.Mode.FIGHT;
        hero.pace = 1;
        hero.splash = 2;
        hero.home = this.council.on(level, home(hero.who));
        this.since.put(hero.who, age);
        this.had.put(hero.who, hero.kills);
    }

    /** All of them at once, already at it (the battle taken up again after the page was closed). */
    void all(ServerLevel level, int age) {
        for (Hero.Who who : PARTS.keySet()) {
            if (who != Hero.Who.WEMMBU && who != Hero.Who.FLAME) {
                this.loose(level, this.come(level, who, home(who), 90), age);
            }
        }
        this.commander(level, mid(70, 8));
    }

    void commander(ServerLevel level, Vec3 at) {
        if (this.god == null) {
            this.god = this.council.hero(level, Hero.Who.GOD, this.council.on(level, at), 90);
            this.god.totems = 50;
        }
    }

    /** Each keeps to his own count, a little more of it as the battle goes on. */
    void keep(Hero hero, int age, int end) {
        Part part = PARTS.get(hero.who);
        Integer from = this.since.get(hero.who), before = this.had.get(hero.who);
        if (part == null || from == null || before == null) {
            return;
        }
        double gone = Mth.clamp((double) (age - from + 60) / Math.max(200, end - from - 200), 0.04, 1);
        hero.most = before + Mth.ceil(part.kills * gone);
    }

    void clear(ServerLevel level) {
        for (Hero hero : this.here.values()) {
            hero.tidy(level);
            hero.sweep();
            hero.discard();
        }
        this.here.clear();
        this.since.clear();
        this.had.clear();
        if (this.god != null) {
            this.god.discard();
            this.god = null;
        }
        this.settle();
    }

    /** Whatever a scene had going is over. */
    void settle() {
        this.law.focus = null;
        this.law.unstage();
        for (Army.Man man : this.knot) {
            man.post = null;
        }
        this.knot = new ArrayList<>();
        this.slow = 0;
    }

    // What a scene needs.

    /** So many soldiers in a loose knot, all where the camera's looking. */
    private void knot(ServerLevel level, Vec3 at, int many, double wide) {
        ItemStack[] kit = MissionKit.lawKit(level, 1, 1, true);
        this.law.focus = at;
        for (int i = 0; i < many; i++) {
            double a = i * 2.399963, r = wide * (0.75 + Math.sqrt(i + 0.6) * 0.85);
            Vec3 spot = at.add(Math.cos(a) * r, 0, Math.sin(a) * r);
            Army.Man man = this.law.add(level, this.council.on(level, spot), (float) (a * Mth.RAD_TO_DEG), kit);
            if (man != null) {
                man.post = spot;
                man.postYaw = (float) (Mth.atan2(-Math.sin(a), -Math.cos(a)) * Mth.RAD_TO_DEG) - 90.0F + i * 40 % 90 - 45;
                this.knot.add(man);
            }
        }
    }

    private void look(Hero hero, float yaw) {
        hero.setYRot(yaw);
        hero.setYHeadRot(yaw);
        hero.setYBodyRot(yaw);
    }

    /** Slow for so many of the scene's own ticks, then not. */
    private void slowly(ServerLevel level, int ticks) {
        Council.pace(level, 7);
        this.slow = ticks;
    }

    /** One scene tick. */
    void scene(ServerLevel level, int scene, int shot, int time) {
        if (this.slow > 0 && --this.slow == 0) {
            Council.pace(level, 20);
        }
        switch (scene) {
            case Council.MORE -> this.more(level, shot, time);
            case Council.BIRDS -> this.birds(level, shot, time);
            case Council.FIVE -> this.five(level, shot, time);
            case Council.JADEN -> this.jaden(level, shot, time);
            case Council.MINUTE -> this.minute(level, shot, time);
            default -> this.slain(level, shot, time);
        }
    }

    /** Seven hundred more, from every side, and the one who's brought them. */
    private void more(ServerLevel level, int shot, int time) {
        if (shot == 0 && time == 1) {
            level.playSound(null, Council.MIDDLE.x, Council.MIDDLE.y, Council.MIDDLE.z, SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 60.0F, 0.9F);
        }
        this.commander(level, mid(88, 4));
        Hero g = this.god;
        if (g != null && shot == 1) {
            if (time == 1) {
                this.law.stage(level, mid(80, 3), 13);
                g.setPos(this.council.on(level, mid(86, 4)));
            }
            g.mode = Hero.Mode.WALK;
            g.pace = 0.42;
            g.going = this.council.on(level, mid(76, 4));
        } else if (g != null && shot == 2 && time == 1) {
            g.mode = Hero.Mode.STILL;
            this.look(g, 90);
        }
    }

    /** Parrot and Theobald: in at a run, a pearl, a crossbow, one cart, sixteen. */
    private void birds(ServerLevel level, int shot, int time) {
        Hero theo = this.come(level, Hero.Who.THEO, mid(92, -2), 90), parrot = this.come(level, Hero.Who.PARROT, mid(93.5, 1.4), 90);
        if (shot == 0) {
            if (time == 1) {
                this.knot(level, CART, 22, 1.0);
                this.law.stage(level, mid(68, 1), 17);
                if (this.god != null) {
                    this.god.setPos(this.council.on(level, mid(30, -8)));
                    this.god.mode = Hero.Mode.STILL;
                }
            }
            theo.mode = Hero.Mode.WALK;
            theo.pace = 1;
            theo.going = this.council.on(level, mid(74, -2));
            parrot.mode = Hero.Mode.WALK;
            parrot.pace = 1;
            parrot.going = this.council.on(level, mid(75, 1.4));
        } else if (shot == 1) {
            if (time == 1) {
                theo.setPos(this.council.on(level, mid(76, -2)));
                parrot.setPos(this.council.on(level, mid(77, 1.4)));
                theo.mode = Hero.Mode.STILL;
                this.look(theo, 90);
            }
            if (time == 7) {
                theo.pearl(level, mid(70.5, -1.6));
            }
        } else if (shot == 2) {
            if (time == 1) {
                theo.setPos(this.council.on(level, mid(70.5, -1.6)));
                theo.mode = Hero.Mode.STILL;
                parrot.mode = Hero.Mode.STILL;
                this.look(theo, 90);
            }
            if (time == 7) {
                theo.spills = 54;
                theo.shoot(level, this.council.on(level, CART), 22, 16);
            }
            if (time == 17) {
                this.slowly(level, 42);
            }
        } else if (shot == 4 && time == 1) {
            for (Army.Man man : this.knot) {
                man.post = null;
            }
            parrot.setPos(this.council.on(level, mid(66, 2.4)));
            parrot.mode = Hero.Mode.WALK;
            parrot.going = this.council.on(level, mid(48, 4));
        }
    }

    /** Five of them, from five sides, each into somebody. */
    private void five(ServerLevel level, int shot, int time) {
        if (shot == 0) {
            for (Hero.Who who : FIVE) {
                Vec3 home = home(who), out = home.subtract(Council.MIDDLE).normalize().scale(17);
                Hero hero = this.come(level, who, home.add(out), 0);
                hero.mode = Hero.Mode.WALK;
                hero.pace = 1;
                hero.going = this.council.on(level, home);
            }
            return;
        }
        Hero hero = this.here.get(FIVE[Math.min(shot - 1, 4)]);
        if (hero == null) {
            return;
        }
        Vec3 home = this.council.on(level, home(hero.who));
        if (time == 1) {
            for (Army.Man man : this.knot) {
                man.post = null;
            }
            this.knot.clear();
            hero.setPos(home);
            hero.setDeltaMovement(Vec3.ZERO);
            hero.mode = Hero.Mode.STILL;
            float yaw = (float) (Mth.atan2(Council.MIDDLE.z - home.z, Council.MIDDLE.x - home.x) * Mth.RAD_TO_DEG) - 90.0F;
            this.look(hero, yaw);
            Vec3 ahead = home.add(hero.getLookAngle().multiply(2.3, 0, 2.3));
            Army.Fighter man = this.law.add(level, this.council.on(level, ahead), yaw + 180, MissionKit.lawKit(level, 1, 1, true));
            this.law.focus = home;
            if (man != null) {
                man.post = ahead;
                man.postYaw = yaw + 180;
                this.knot.add(man);
            }
            this.law.stage(level, home, 6.5);
        }
        if (time == 9 || time == 17) {
            if (!this.knot.isEmpty() && this.knot.get(0) instanceof Army.Fighter man) {
                hero.slay(level, man, time == 17);
            }
        }
        if (time == 26) {
            hero.mode = Hero.Mode.FIGHT;
            hero.home = home;
        }
    }

    /** No wings: a wind charge, up, and down on six of them. */
    private void jaden(ServerLevel level, int shot, int time) {
        Vec3 from = HOP.add(1.5, 0, 9);
        Hero j = this.come(level, Hero.Who.JADEN, from, 170);
        if (shot == 0) {
            if (time == 1) {
                this.knot(level, HOP, 8, 1.0);
                this.law.stage(level, HOP.add(3, 0, 3.5), 12);
                j.splash = 5;
            }
            j.mode = Hero.Mode.STILL;
            this.look(j, 170);
        } else if (shot == 1) {
            if (time == 1) {
                j.leap(level, HOP);
            }
            if (time == 14) {
                this.slowly(level, 20);
            }
        } else if (time == 1) {
            j.mode = Hero.Mode.STILL;
            j.land();
        }
    }

    /** Rockets, a long way up, and straight down. */
    private void minute(ServerLevel level, int shot, int time) {
        Hero m = this.come(level, Hero.Who.MINUTE, mid(-70, -30), 0);
        if (shot == 0) {
            if (time == 1) {
                m.setPos(mid(-66, -34).add(0, 34, 0));
                m.mode = Hero.Mode.FIGHT;
                m.home = DIVE;
                m.soar(level, DIVE.add(0, 30, 0));
                this.knot(level, DIVE, 13, 1.0);
                this.law.stage(level, DIVE.add(3, 0, 2.5), 12);
            }
            m.going = DIVE.add(6, 30, 3);
            m.soared = 40;
        } else if (shot == 1) {
            if (time == 1) {
                m.setPos(DIVE.add(-1.5, 25, 0.5));
                m.setDeltaMovement(0, -0.3, 0);
                m.splash = 9;
                m.fold();
            }
            if (time == 14) {
                this.slowly(level, 18);
            }
        } else if (shot == 2 && time == 1) {
            m.splash = 2;
            m.soar(level, DIVE.add(20, 26, -14));
        } else if (shot == 2) {
            m.soared = 10;
        }
    }

    /** The commander, his last words, and minutetech. */
    private void slain(ServerLevel level, int shot, int time) {
        Hero g = this.god, m = this.come(level, Hero.Who.MINUTE, mid(0, 0), 0);
        if (g == null) {
            return;
        }
        Vec3 spot = this.council.on(level, LAST);
        if (shot == 0) {
            if (time == 1) {
                this.law.stage(level, LAST.add(2, 0, 1), 10);
                g.setPos(spot);
                g.setDeltaMovement(Vec3.ZERO);
                g.setItemSlot(EquipmentSlot.MAINHAND, g.own().copy());
            }
            g.mode = Hero.Mode.STILL;
            this.look(g, -60);
        } else if (shot == 1) {
            if (time == 1) {
                m.tidy(level);
                m.mode = Hero.Mode.FIGHT;
                m.home = spot;
                m.setPos(spot.add(-26, 38, -9));
                m.soar(level, spot.add(0, 24, 0));
            }
            m.going = spot.add(0, 22, 0);
            m.soared = 40;
        } else if (shot == 2) {
            if (time == 1) {
                m.setPos(spot.add(-0.7, 15, 0));
                m.setDeltaMovement(0, -0.7, 0);
                m.fold();
                m.mode = Hero.Mode.STILL;
                Council.pace(level, 20);
            }
            if (time == 4) {
                this.slowly(level, 24);
            }
            if (!g.doomed && (m.getY() - spot.y < 2.4 || time > 22)) {
                m.swing(net.minecraft.world.InteractionHand.MAIN_HAND, m.getMainHandItem().getAttackAnimation(), false);
                m.setDeltaMovement(0, 0.35, -0.12);
                m.resetFallDistance();
                g.fall(level, m);
                g.spill(level, spot, 46);
            }
        } else if (time == 1) {
            m.mode = Hero.Mode.STILL;
            m.setPos(this.council.on(level, LAST.add(0.4, 0, -1.2)));
            m.setDeltaMovement(Vec3.ZERO);
            this.look(m, -60);
            level.sendParticles(ParticleTypes.POOF, spot.x, spot.y + 0.4, spot.z, 14, 0.4, 0.3, 0.4, 0.03);
        }
    }

    /** After a scene, however it ended: whoever came is loose, and what was to happen has. */
    void over(ServerLevel level, int scene, int age) {
        Council.pace(level, 20);
        switch (scene) {
            case Council.MORE -> {
                this.commander(level, mid(76, 4));
                if (this.god != null) {
                    this.god.mode = Hero.Mode.FIGHT;
                }
            }
            case Council.BIRDS -> {
                this.loose(level, this.come(level, Hero.Who.THEO, mid(70, -2), 90), age);
                this.loose(level, this.come(level, Hero.Who.PARROT, mid(64, 3), 90), age);
            }
            case Council.FIVE -> {
                for (Hero.Who who : FIVE) {
                    this.loose(level, this.come(level, who, home(who), 90), age);
                }
            }
            case Council.JADEN -> this.loose(level, this.come(level, Hero.Who.JADEN, HOP, 90), age);
            case Council.MINUTE -> this.loose(level, this.come(level, Hero.Who.MINUTE, DIVE, 90), age);
            default -> {
                if (this.god != null) {
                    if (!this.god.doomed) {
                        this.god.fall(level, this.here.get(Hero.Who.MINUTE));
                    }
                    this.god.sweep();
                    this.god.discard();
                    this.god = null;
                }
                Hero m = this.here.get(Hero.Who.MINUTE);
                if (m != null) {
                    m.tidy(level);
                    m.setNoGravity(false);
                    m.mode = Hero.Mode.FIGHT;
                    m.home = home(Hero.Who.MINUTE);
                }
            }
        }
        this.settle();
    }
}
