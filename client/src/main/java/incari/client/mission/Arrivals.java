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
 * Everyone who comes to the council with Wemmbu and FlameFrags, a cart done as TheobaldTheBird does it, and the end of the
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
    /** Where Theobald's cart goes, and where the commander stands last: on the whole ground before the gate. */
    static final Vec3 CART = mid(86.5, 8.5), LAST = mid(88.5, -7.5);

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

    /** All nine, in at the gate with the others. */
    void come(ServerLevel level, Vec3 at) {
        for (Hero.Who who : PARTS.keySet()) {
            if (who != Hero.Who.WEMMBU && who != Hero.Who.FLAME && !this.here.containsKey(who)) {
                this.come(level, who, at, 90);
            }
        }
    }

    /** How much of his own count each is to have, this round. */
    double share = 1;

    /** An even share of what's left, a little more of it as time goes on. */
    void share(Hero hero, int kills, int gone, int all) {
        Integer before = this.had.get(hero.who);
        hero.most = (before == null ? hero.kills : before) + 1 + (int) ((double) kills * gone / all);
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
        hero.most = before + Mth.ceil(part.kills * this.share * gone);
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

    /** A dozen behind the cart and to its far side: nobody between it and Theobald, or it and the camera. */
    private void gang(ServerLevel level) {
        ItemStack[] kit = MissionKit.lawKit(level, 1, 1, true);
        this.law.focus = CART;
        for (int i = 0; i < 12; i++) {
            double a = Math.PI * (1.0 + (i % 6 - 0.6) * 0.105), r = 1.5 + i / 6 * 1.5 + i % 2 * 0.4;
            Vec3 spot = CART.add(Math.cos(a) * r, 0, Math.sin(a) * r);
            Army.Man man = this.law.add(level, this.council.on(level, spot), -90, kit);
            if (man != null) {
                man.post = spot;
                man.postYaw = -90 + i * 17 % 30 - 15;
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
            case Council.BIRDS -> this.cart(level, shot, time);
            default -> this.slain(level, shot, time);
        }
    }

    /**
     * Theobald's cart, start to finish and slowly enough to follow: the rail, the TNT minecart on it, flint and
     * steel to the ground between, and one bolt through the fire into it.
     */
    private void cart(ServerLevel level, int shot, int time) {
        Vec3 stand = CART.add(5.6, 0, 0.2);
        Hero theo = this.come(level, Hero.Who.THEO, stand, 90), parrot = this.come(level, Hero.Who.PARROT, stand.add(2.2, 0, 2.6), 90);
        if (this.knot.isEmpty()) {
            this.law.stage(level, CART.add(1, 0, 0), 15);
            this.gang(level);
            for (Hero one : new Hero[] {theo, parrot}) {
                one.tidy(level);
                one.mode = Hero.Mode.STILL;
                one.setDeltaMovement(Vec3.ZERO);
                one.setPos(this.council.on(level, one == theo ? stand : stand.add(2.2, 0, 2.6)));
                this.look(one, 90);
            }
            theo.xbox(level, CART, 12, true);
        }
        if (theo.mode != Hero.Mode.STILL) {
            theo.mode = Hero.Mode.STILL;
        }
        if (shot == 2 && time == 12) {
            theo.let();
            this.slowly(level, 9);
        }
        if (shot == 3 && time == 1) {
            Council.pace(level, 20);
            for (Army.Man man : this.knot) {
                man.post = null;
            }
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
            case Council.BIRDS -> {
                this.come(level, Hero.Who.THEO, CART.add(5.6, 0, 0), 90).unheld(level);
                this.loose(level, this.come(level, Hero.Who.THEO, CART.add(5.6, 0, 0), 90), age);
                this.loose(level, this.come(level, Hero.Who.PARROT, CART.add(8, 0, 2), 90), age);
            }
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
