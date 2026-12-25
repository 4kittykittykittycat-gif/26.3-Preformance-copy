package incari.client.mission;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Mission 04, The Northern Council: in by the gate, alone against four thousand for a minute, then
 * Wemmbu's three orbital strikes, FlameFrags, TheG0DofWar, everyone who comes to help ({@link Arrivals}),
 * the battle, with twenty more strikes all over the field, and LettuceK taken. Every explosion
 * breaks the floor as it would, and it's whole again whenever the mission's begun anew ({@link Scars}). The
 * player can't die here: close to it they get their breath back where they stand. Server thread.
 */
final class Council extends Chapter {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int HOLD = 0, BATTLE = 1, CAPTURE = 2;
    /** Scenes (Cinema.SCENES). */
    static final int INTRO = 5, STRIKE = 6, FLAME = 7, SURRENDER = 8, TAKEN = 9, MORE = 11, BIRDS = 12, FIVE = 13, JADEN = 14, MINUTE = 15, SLAIN = 16;

    static Vec3 at(double x, double y, double z) {
        return new Vec3(Region.COUNCIL.x + 192 + x, 64 + y, Region.COUNCIL.z + 208 + z);
    }

    /** The middle of the circle under the snow, and how far out its edge is. */
    static final Vec3 MIDDLE = at(420, 7, 286);
    /** The whole yard, wall to wall: straight along three sides, and round where the steps go up. */
    private static final double WEST = at(324, 0, 0).x, ROUND_X = at(412, 0, 0).x, ROUND_Z = at(0, 0, 286).z;

    /** Whether a place is in the yard, and at least so far from its edge. */
    static boolean inside(double x, double z, double margin) {
        double dz = z - ROUND_Z;
        return x > WEST + margin && (x < ROUND_X ? Math.abs(dz) < 111 - margin : (x - ROUND_X) * (x - ROUND_X) + dz * dz < (114 - margin) * (114 - margin));
    }

    /** The nearest place to it that is. */
    static Vec3 within(Vec3 at, double margin) {
        if (inside(at.x, at.z, margin)) {
            return at;
        }
        double x = Math.max(at.x, WEST + margin + 0.1), dz = at.z - ROUND_Z, most = 114 - margin - 0.1;
        if (x < ROUND_X) {
            return new Vec3(x, at.y, ROUND_Z + Mth.clamp(dz, -110.9 + margin, 110.9 - margin));
        }
        double dx = x - ROUND_X, out = Math.hypot(dx, dz);
        return out > most ? new Vec3(ROUND_X + dx / out * most, at.y, ROUND_Z + dz / out * most) : new Vec3(x, at.y, at.z);
    }

    /** Just in from the gate. */
    static final Vec3 GATEWAY = at(521.5, 7, 286);
    private static final int HOLD_TICKS = 20 * 60, REST_TICKS = 20 * 20, BATTLE_TICKS = REST_TICKS + 20 * 300;
    /** When each lot comes, in the battle's own ticks: the seven hundred (and the birds straight after), then the rest. */
    private static final int[][] COMING = {{REST_TICKS, MORE}, {REST_TICKS + 700, FIVE}, {REST_TICKS + 1500, JADEN}, {REST_TICKS + 2300, MINUTE}, {REST_TICKS + 4300, SLAIN}};
    /** Where Wemmbu calls it from, over the middle. */
    static final Vec3 PERCH = MIDDLE.add(0, 74, 0);
    /** How far the strike's explosions run outward each tick (Orbital draws them at the same pace). */
    static final double WAVE = 3.6;
    /** The strike's scene: when each shot starts, and when each rod breaks and lets its rings go (four seconds' fall). */
    static final double[] STRIKE_AT = {0, 4.0, 6.9, 8.1, 9.3, 10.95, 12.1, 14.7, 17.6}, DROPS = {6.1, 8.9, 11.7};
    private static final Vec3 ASIDE = at(484, 7, 300);
    /** Where FlameFrags comes in, where he stops, and whom he meets there. */
    private static final Vec3 GATE = at(515, 7, 283.5), STOP = at(505.5, 7, 283.5), SQUAD = at(495.5, 7, 283.5);
    /** Where it ends: unbroken floor, east of the circle. */
    static final Vec3 FINALE = at(518, 7, 286);
    /** Them: at the start, taken by the strike, and sent for after it. */
    private static final int FIRST = 4000;
    /** What each strike takes. */
    private static final int STRUCK = 200;
    /** How few are left when LettuceK's had enough. */
    private static final int FEW = 10;
    /** Wemmbu's strikes in the battle, and the ticks between them. */
    private static final int NUKES = Scars.STRIKES.length - Scars.SCENE, NUKE_EVERY = (BATTLE_TICKS - 300) / NUKES;
    /** Ticks from the rod coming out to its breaking, and from that to the TNT going off. */
    private static final int CAST = 26, FALL = 80;
    private static final int REAL = 66;
    private static final Vec3 THRONE = at(352, 7, 286);

    private final Army law = new Army(0);
    private final Scars scars = new Scars();
    final Arrivals others = new Arrivals(this, this.law);
    /** How many strikes have landed, and how long ago each did. */
    private int struck;
    private final int[] since = new int[DROPS.length];
    /** How many of {@link #COMING} have come. */
    private int come;
    private @Nullable Vec3 stood;
    /** The battle's strike now in hand: which, when its rod came out, and which have been. */
    private int nuke = -1;
    private int nukeAt;
    private int nuked, nukeNext;
    private int used;
    private final int[] worn = new int[4], last = new int[4];
    private boolean fenced;
    private int fenceAt = Mth.floor(WEST) - 3;
    private int breath;
    private @Nullable Hero wemmbu;
    private @Nullable Hero flame;
    private @Nullable Hero lettuce;
    /** Soldiers there was no ground for yet. */
    private int owed;
    private int began;
    private int said;
    private int left;
    private int swung;

    Council(Mission mission) {
        super(mission);
        Army.Orders orders = this.law.orders;
        orders.open = true;
        orders.scatter = true;
        orders.damage = 8.0F;
        orders.speed = 0.25;
        this.law.real = REAL;
        this.law.scars = this.scars;
    }

    @Override
    Region region() {
        return Region.COUNCIL;
    }

    @Override
    Vec3 start() {
        return GATEWAY;
    }

    @Override
    int opening() {
        return INTRO;
    }

    @Override
    void enter() {
        super.enter();
        this.whole(this.mission.level());
        this.mission.command("time set 4500");
        this.mission.command("weather clear 1000000");
        // The whole yard is kept loaded: the army stands wall to wall, whatever the render distance.
        this.mission.command("forceload add " + Mth.floor(WEST - 8) + " " + Mth.floor(ROUND_Z - 116) + " " + Mth.floor(ROUND_X + 120) + " " + Mth.floor(ROUND_Z + 116));
    }

    @Override
    void leave(ServerLevel level) {
        super.leave(level);
        this.mission.command("forceload remove all");
    }

    /** Takes out what an earlier version closed the yard with (saved in its world); {@link Bounds} is the wall now. */
    private void fence(ServerLevel level) {
        net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        int from = Mth.floor(MIDDLE.y) - 6, until = this.fenceAt + 12;
        // A strip a tick: it's thirty thousand blocks.
        for (int x = this.fenceAt; x < until; x++) {
            for (int z = Mth.floor(ROUND_Z) - 115; z < ROUND_Z + 116; z++) {
                if (inside(x + 0.5, z + 0.5, 0) || !(inside(x + 1.5, z + 0.5, 0) || inside(x - 0.5, z + 0.5, 0) || inside(x + 0.5, z + 1.5, 0) || inside(x + 0.5, z - 0.5, 0)
                        || inside(x + 1.5, z + 1.5, 0) || inside(x - 0.5, z - 0.5, 0) || inside(x + 1.5, z - 0.5, 0) || inside(x - 0.5, z + 1.5, 0))) {
                    continue;
                }
                for (int y = from; y < from + 40; y++) {
                    if (level.getBlockState(pos.set(x, y, z)).is(net.minecraft.world.level.block.Blocks.BARRIER)) {
                        level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2 | 16);
                    }
                }
            }
        }
        this.fenceAt = until;
        this.fenced = until > ROUND_X + 118;
    }

    /** Everything they carry, whole again; and it's a long fight, so what they wear lasts eight times as long. */
    private void mend(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.isDamaged()) {
                stack.setDamageValue(0);
            }
        }
        java.util.Arrays.fill(this.last, 0);
        java.util.Arrays.fill(this.worn, 0);
    }

    private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private void wear(ServerPlayer player) {
        for (int i = 0; i < 4; i++) {
            ItemStack piece = player.getItemBySlot(WORN[i]);
            int now = piece.getDamageValue();
            if (now > this.last[i] && now - this.last[i] < 60) {
                this.worn[i] += now - this.last[i];
                now = this.last[i] + this.worn[i] / 8;
                this.worn[i] %= 8;
                piece.setDamageValue(now);
            }
            this.last[i] = now;
        }
    }

    /** The floor as it was, and the clock at its own pace. */
    private void whole(ServerLevel level) {
        this.scars.heal(level);
        this.law.ground.forget();
        pace(level, 20);
    }

    /** How many of the strikes' holes are in the floor (the client draws the far side of them itself). */
    int holed() {
        return this.here ? this.scars.struck() : 0;
    }

    /** Which of the battle's strikes is falling or going off, or -1 (the client draws it). */
    int nuke() {
        return this.here && this.nuke >= 0 && this.age - this.nukeAt >= CAST ? this.nuke : -1;
    }

    /** Slow motion, by the game's own tick rate: everyone and everything slows together. */
    static void pace(ServerLevel level, float ticks) {
        net.minecraft.server.ServerTickRateManager rate = level.getServer().tickRateManager();
        if (rate.tickrate() != ticks) {
            rate.setTickRate(ticks);
        }
    }

    /** A place on the floor as it is by now. */
    Vec3 on(ServerLevel level, Vec3 at) {
        double floor = this.law.ground.column(level, Mth.floor(at.x), Mth.floor(at.z));
        return Double.isNaN(floor) ? at : new Vec3(at.x, floor, at.z);
    }

    // Setting up.

    /** So many all over the field, none too near another, and room round the middle. */
    /** So many, wall to wall from the back of the yard forward, no two in step and nobody in a row. */
    private void crowd(ServerLevel level, int many) {
        ItemStack[] kit = MissionKit.lawKit(level, 1, 1, true);
        RandomSource random = level.getRandom();
        int put = 0;
        double each = 2.45;
        for (int n = 0; n < 240 * 100 && this.placed < many && put < 260; n++) {
            int row = n / 91;
            double x = WEST + 6 + row * each + random.nextDouble() * 1.5 - 0.75 + (n % 91 & 1) * 1.2, z = ROUND_Z + (n % 91 - 45) * each + random.nextDouble() * 1.5 - 0.75;
            if (x > GATEWAY.x - 34) {
                break;
            }
            if (!inside(x, z, 2.5) || Math.hypot(x - THRONE.x - 5, z - THRONE.z) < 7 || this.spots.get(n)) {
                continue;
            }
            Vec3 at = new Vec3(x, MIDDLE.y, z);
            float yaw = -90 + random.nextInt(50) - 25;
            Army.Man man = this.law.enlist(level, at, yaw, kit);
            if (man != null) {
                man.post = at;
                man.postYaw = yaw;
                this.spots.set(n);
                this.placed++;
                put++;
            }
        }
        // Come here from the other end of the world, or past a skipped scene: the ground isn't loaded yet, and the rest follow with it.
        this.owed = many - this.placed;
        if (put > 0) {
            LOGGER.info("[Unstable] The army: {} of {}", this.placed, many);
        }
    }

    private final java.util.BitSet spots = new java.util.BitSet();
    private int placed;

    private void owed(ServerLevel level) {
        if (this.owed > 0 && this.age % 3 == 1) {
            this.crowd(level, this.placed + this.owed);
            for (Army.Man man : this.law.everyone()) {
                man.post = null;
            }
        }
    }

    Hero hero(ServerLevel level, Hero.Who who, Vec3 at, float yaw) {
        Hero hero = new Hero(level, who, this.law);
        if (who == Hero.Who.WEMMBU) {
            Mission.introduce(hero, "vip_3"); // his own skin: the prisoner's is the prison's
        }
        hero.dress(level);
        hero.setPos(at);
        hero.setYRot(yaw);
        hero.setYHeadRot(yaw);
        hero.setYBodyRot(yaw);
        level.addFreshEntity(hero);
        return hero;
    }

    private void lord(ServerLevel level) {
        Hero l = this.lettuce;
        if (l == null || l.isRemoved()) {
            l = this.hero(level, Hero.Who.LETTUCE, THRONE, 270);
            l.totems = 20;
            this.lettuce = l;
        }
    }

    @Override
    void begin(ServerLevel level, ServerPlayer player) {
        this.to(player, HOLD);
        if (this.law.standing() == 0) {
            this.crowd(level, FIRST);
        }
        this.lord(level);
        this.mend(player);
        for (Army.Man man : this.law.everyone()) {
            man.post = null;
        }
        this.mission.say("Law captain", "One person? They sent ONE person? ...Take them.");
        level.playSound(null, player.blockPosition(), SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 30.0F, 1.0F);
    }

    private void to(ServerPlayer player, int next) {
        this.step = next;
        this.age = 0;
        this.said = 0;
        this.mission.checkpoint(player);
        LOGGER.info("[Unstable] Mission 04: step {}", next);
    }

    // Each tick.

    @Override
    void tick(ServerLevel level, ServerPlayer player) {
        this.age++;
        if (this.age % 100 == 1) {
            // Carts, craters and burning arrows everywhere, and none of them the player's own doing.
            player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 260, 0, true, false, false));
        }
        this.stock(player);
        this.wear(player);
        if (!this.fenced) {
            this.fence(level);
        }
        if (this.step != CAPTURE) {
            this.keepIn(player);
        }
        this.rescue(level, player);
        int hard = this.mission.hard();
        Army.Orders orders = this.law.orders;
        orders.engaged = 3 + hard * 2;
        orders.pace = 22 - hard * 4;
        this.lordTick(level, player);
        if (this.step != CAPTURE) {
            this.owed(level);
        }
        switch (this.step) {
            case HOLD -> {
                int over = HOLD_TICKS - this.age;
                this.clock = Math.max(0, (over + 19) / 20);
                this.count = this.law.fallen + " down";
                this.goal = Goal.of("Hold out until help comes", "swords", "red");
                this.talk();
                if (over <= 0) {
                    this.mission.play(STRIKE);
                    return;
                }
            }
            case BATTLE -> {
                this.clock = -1;
                int men = this.law.standing();
                this.count = this.law.fallen + " down";
                this.goal = this.come == 0 ? Goal.of("Fight beside Wemmbu and FlameFrags", "swords", "red") : Goal.of("Break the Law\u2019s army \u00B7 " + men + " left", "swords", "red");
                // Whoever hasn't come yet comes sooner if it's as good as over.
                if (this.come < COMING.length && (this.age >= COMING[this.come][0] || men <= 60 && this.age > COMING[0][0])) {
                    this.scene(player, COMING[this.come++][1]);
                    return;
                }
                this.shout();
                this.nukes(level, player);
                if (men <= FEW && this.come >= COMING.length) {
                    this.mission.play(SURRENDER);
                    return;
                }
            }
            default -> {
                this.count = "";
                Hero l = this.lettuce;
                Vec3 at = l == null ? MIDDLE : l.position();
                this.goal = Goal.to("Capture LettuceK", "stash", "green", at.add(0, 2.4, 0), "LettuceK")
                        .prompt(player.position().distanceTo(at) < 5 ? "Right Click \u2022 Capture LettuceK" : "");
            }
        }
        List<Hero> allies = this.side();
        for (Hero hero : allies) {
            hero.leader = player;
            this.others.keep(hero, this.age, BATTLE_TICKS);
            if (this.law.standing() < STRUCK) {
                hero.most = Integer.MAX_VALUE; // the last of them: nobody holds back
            }
        }
        this.law.tick(level, player, allies, this.step == CAPTURE);
        allies.forEach(hero -> hero.think(level));
        Hero g = this.others.god;
        if (g != null) {
            if (this.age % 160 == 1 || g.rival == null || !g.rival.isAlive()) {
                g.rival = this.nearest(g, player, allies);
            }
            g.think(level);
            this.keepIn(g);
        }
        for (Hero hero : allies) {
            this.keepIn(hero);
        }
        if (this.age % 100 == 0) {
            StringBuilder kills = new StringBuilder();
            allies.forEach(hero -> kills.append(hero.who).append(' ').append(hero.kills).append('/').append(hero.most == Integer.MAX_VALUE ? 0 : hero.most).append(' '));
            LOGGER.info("[Unstable] Mission 04: step {} age {} men {} ({} real) fell {} ms {} player hp {} at {} kills {}", this.step, this.age, this.law.standing(), this.law.men.size(),
                    this.law.fallen, Math.round(this.law.spent / 1.0E6) / 100.0, Math.round(player.getHealth()), Math.round(player.position().distanceTo(MIDDLE)), kills);
            this.law.spent = 0;
        }
    }

    /** Everyone on the player's side who's here. */
    private List<Hero> side() {
        List<Hero> all = new ArrayList<>();
        for (Hero hero : new Hero[] {this.wemmbu, this.flame}) {
            if (hero != null) {
                all.add(hero);
            }
        }
        all.addAll(this.others.here.values());
        return all;
    }

    /** Whom the commander goes for: the nearest, the player as likely as any. */
    private net.minecraft.world.entity.@Nullable LivingEntity nearest(Hero from, ServerPlayer player, List<Hero> allies) {
        net.minecraft.world.entity.LivingEntity best = player;
        double near = from.distanceTo(player) * 0.7;
        for (Hero hero : allies) {
            if (hero.hunted() && from.distanceTo(hero) < near) {
                near = from.distanceTo(hero);
                best = hero;
            }
        }
        return best;
    }

    /** A scene in the middle of the battle: the player's put back where they stood after it. */
    private void scene(ServerPlayer player, int which) {
        if (this.stood == null) {
            this.stood = player.position();
        }
        this.mission.play(which);
    }

    /**
     * Wemmbu's strikes in the battle itself, no scene: the rod comes out, the hook goes, it breaks, and four
     * seconds after that the TNT's down, on whichever part of the field has the most of them left.
     */
    private void nukes(ServerLevel level, ServerPlayer player) {
        Hero w = this.wemmbu;
        if (w == null) {
            return;
        }
        if (this.nuke < 0) {
            int left = this.age >= this.nukeNext ? this.law.standing() - this.law.doomed() - FEW : 0;
            if (left > 0) {
                int best = -1;
                double most = -1;
                int[] near = this.law.about(Scars.STRIKES, 30);
                for (int n = Scars.SCENE; n < Scars.STRIKES.length; n++) {
                    Vec3 at = MIDDLE.add(Scars.STRIKES[n]);
                    // Somewhere new if there's anything like as many there: by the end they're all in a few places.
                    double worth = near[n] * (at.distanceTo(player.position()) < 26 ? 0.3 : 1) * ((this.used >> n & 1) == 0 ? 1 : 0.6);
                    if (worth > most) {
                        most = worth;
                        best = n;
                    }
                }
                this.nuke = best;
                this.used |= 1 << best;
                this.nuked++;
                this.nukeNext = this.age + NUKE_EVERY;
                boolean last = left <= STRUCK;
                this.nukeAt = this.age;
                w.cast(MIDDLE.add(Scars.STRIKES[best]).add(0, 30, 0), CAST + 6);
                if (this.nuked == 1 || last || this.nuked % 5 == 0) {
                    this.mission.say("Wemmbu", this.nuked == 1 ? "Oh, I\u2019ve got like TWENTY more of those." : last ? "LAST ONE! Make it count!" : "ANOTHER ONE! Heads up!");
                }
            }
            return;
        }
        int now = this.age - this.nukeAt;
        Vec3 middle = MIDDLE.add(Scars.STRIKES[this.nuke]);
        if (now == CAST) {
            level.playSound(null, w.getX(), w.getY(), w.getZ(), SoundEvents.SHIELD_BREAK.value(), SoundSource.PLAYERS, 8.0F, 1.0F);
            level.playSound(null, middle.x, middle.y + 30, middle.z, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 12.0F, 0.7F);
        }
        int since = now - CAST - FALL;
        if (since == 0) {
            int killed = this.law.blast(level, middle, 44, 900, w, Math.clamp(this.law.standing() - this.law.doomed() - FEW, 0, STRUCK));
            LOGGER.info("[Unstable] Strike {} of {}: {} caught", this.nuked, NUKES, killed);
        }
        if (since >= 0 && since < 14) {
            this.crater(level, this.nuke, since);
        } else if (since > 60) {
            this.nuke = -1;
        }
    }

    /** The floor goes as the TNT does, from the middle out. */
    private void crater(ServerLevel level, int n, int since) {
        double from = since * WAVE;
        Vec3 middle = MIDDLE.add(Scars.STRIKES[n]);
        this.scars.strike(level, n, from, from + WAVE);
        this.law.ground.changed(middle, Math.min(42, from + WAVE + 1));
        this.law.drops(level, middle, Math.min(42, from + WAVE + 1));
        if (since % 3 == 0) {
            double a = since * 2.4;
            level.playSound(null, middle.x + Math.cos(a) * from, middle.y, middle.z + Math.sin(a) * from, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 14.0F,
                    0.6F + level.getRandom().nextFloat() * 0.25F);
        }
    }

    private void talk() {
        String[][] lines = {
            {"160", "maz_35", "Okay, good news: they\u2019re definitely on their way. Probably. Keep swinging!"},
            {"480", "LettuceK", "Four THOUSAND of you. ONE of them. What am I looking at?"},
            {"800", "maz_35", "Twenty seconds! Uh. Maybe look up."},
        };
        if (this.said < lines.length && this.age > Integer.parseInt(lines[this.said][0])) {
            this.mission.say(lines[this.said][1], lines[this.said][2]);
            this.said++;
        }
    }

    private void shout() {
        String[][] lines = {
            {"250", "FlameFrags", "There\u2019s SO many of them. This is the best day of my life."},
            {"900", "TheobaldTheBird", "Reloading. Somebody keep them off me!"},
            {"1700", "Wemmbu", "Flame, stop stealing my kills!"},
            {"2500", "TheG0DofWar", "Why are there MORE of them?!"},
            {"3300", "LettuceK", "Hold the line! HOLD IT!"},
            {"4200", "SpokeIsHere", "Is that guy with the mace supposed to be scary?"},
            {"5600", "FlameFrags", "They\u2019re breaking! Keep on them!"},
        };
        if (this.said < lines.length && this.age > Integer.parseInt(lines[this.said][0])) {
            this.mission.say(lines[this.said][1], lines[this.said][2]);
            this.said++;
        }
    }

    // The player can't be lost.

    private void stock(ServerPlayer player) {
        if (this.age % 20 != 0) {
            return;
        }
        Inventory inventory = player.getInventory();
        int pearls = 0, apples = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            pearls += stack.is(Items.ENDER_PEARL) ? stack.getCount() : 0;
            apples += stack.is(Items.GOLDEN_APPLE) ? stack.getCount() : 0;
        }
        if (pearls < 16) {
            Mission.addTo(inventory, new ItemStack(Items.ENDER_PEARL, 16 - pearls));
        }
        if (apples < 8) {
            Mission.addTo(inventory, new ItemStack(Items.GOLDEN_APPLE, 8));
        }
    }

    /** The edge is a wall; this is only for whoever got round it somehow. */
    private @Nullable Vec3 last1;

    private void keepIn(ServerPlayer player) {
        if (Bounds.in(player.getX(), player.getZ()) && player.getY() > MIDDLE.y - 40) {
            this.last1 = player.position();
        } else {
            Vec3 back = this.last1;
            this.mission.move(player, back != null && back.distanceTo(player.position()) < 200 ? back : this.on(this.mission.level(), within(player.position(), 3)), player.getYRot(), player.getXRot());
        }
    }

    private void keepIn(Hero hero) {
        if (hero.mode == Hero.Mode.FIGHT && !Bounds.in(hero.getX(), hero.getZ())) {
            Vec3 at = within(hero.position(), 2);
            hero.setPos(at.x, hero.getY(), at.z);
        }
    }

    /** Under three hearts: their breath back, where they stand, and a gust that throws whoever's on them off. */
    private void rescue(ServerLevel level, ServerPlayer player) {
        if (--this.breath > 0 || player.getHealth() > 6.0F || this.step == CAPTURE) {
            return;
        }
        this.breath = 100;
        player.setHealth(Math.max(player.getHealth(), 6.0F));
        player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 3, true, false, false));
        player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 80, 3, true, false, false));
        this.law.gust(player.position(), 7);
        level.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, player.getX(), player.getY() + 0.5, player.getZ(), 1, 0, 0, 0, 0);
        level.playSound(null, player.blockPosition(), SoundEvents.WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.0F, 1.0F);
    }

    @Override
    boolean spare(ServerLevel level, ServerPlayer player) {
        player.setHealth(6.0F);
        player.removeAllEffects();
        return true;
    }

    // LettuceK, on the Law's side.

    private void lordTick(ServerLevel level, ServerPlayer player) {
        Hero l = this.lettuce;
        if (l == null) {
            return;
        }
        l.think(level);
        if (this.step == CAPTURE) {
            return;
        }
        l.totems = Math.max(l.totems, 1);
        if (l.mode == Hero.Mode.STILL) {
            l.mode = Hero.Mode.WALK;
            double a = this.age * 0.0011;
            l.going = THRONE.add(6 + 10 * Math.sin(a * 9), 0, 26 * Math.sin(a * 5));
            l.pace = 0.6;
        }
        this.swung++;
        if (l.distanceTo(player) < 3.2 && this.swung > 15 && l.hasLineOfSight(player)) {
            this.swung = 0;
            l.swing(InteractionHand.MAIN_HAND, l.getMainHandItem().getAttackAnimation(), false);
            player.hurtServer(level, level.damageSources().mobAttack(l), 9.0F);
        }
    }

    @Override
    void used(ServerPlayer player, Entity target) {
        if (this.step == CAPTURE && target == this.lettuce) {
            this.mission.play(TAKEN);
        }
    }

    // Scenes.

    /** Whoever a shot's on, if it's on anyone. */
    private @Nullable Hero filmed(int scene, int shot) {
        Cinema.Shot[] shots = Cinema.SCENES[scene].shots();
        String on = shots[Mth.clamp(shot, 0, shots.length - 1)].on();
        Hero filmed = null;
        for (Hero hero : new Hero[] {this.lettuce, this.wemmbu, this.flame, this.others.god}) {
            filmed = hero != null && hero.who.title.equals(on) ? hero : filmed;
        }
        for (Hero hero : this.others.here.values()) {
            filmed = hero.who.title.equals(on) ? hero : filmed;
        }
        return filmed;
    }

    /** Where the unseen player stands for a shot: by whoever it's on, or by what it looks at. */
    private Vec3 beside(int scene, int shot) {
        Cinema.Shot[] shots = Cinema.SCENES[scene].shots();
        Cinema.Shot one = shots[Mth.clamp(shot, 0, shots.length - 1)];
        Hero hero = this.filmed(scene, shot);
        Vec3 at = one.on() == null ? one.lookFrom() : hero == null ? MIDDLE : hero.position();
        return within(new Vec3(at.x, MIDDLE.y, at.z), 4);
    }

    @Override
    @Nullable Vec3 anchor(int scene, int shot) {
        return switch (scene) {
            case INTRO -> shot == 3 ? THRONE.add(18, 0, 6) : GATEWAY;
            case FLAME -> ASIDE;
            // The middle's near enough to everyone for all of them to be sent to the client: no moving about, nobody missing.
            case STRIKE -> shot == 0 ? MIDDLE.add(50, 0, 10) : MIDDLE;
            case MORE, BIRDS, FIVE, JADEN, MINUTE, SLAIN -> this.beside(scene, shot);
            default -> null;
        };
    }

    @Override
    void scene(ServerLevel level, ServerPlayer player, int scene, int shot, int time) {
        switch (scene) {
            case INTRO -> {
                if (!this.fenced) {
                    this.fence(level);
                }
                if (this.law.standing() == 0) {
                    this.crowd(level, FIRST);
                    this.lord(level);
                } else if (this.owed > 0 && time % 3 == 1) {
                    this.crowd(level, this.placed + this.owed);
                }
                this.law.tick(level, player, List.of(), true);
            }
            case STRIKE -> this.strike(level, player, shot, time);
            case FLAME -> this.flames(level, player, shot, time);
            case SURRENDER -> this.surrender(level, player, shot, time);
            case TAKEN -> this.taken(level, player, shot, time);
            default -> {
                this.others.scene(level, scene, shot, time);
                this.law.tick(level, player, this.side(), true);
            }
        }
        // Whoever's being filmed is only sent to those near him: the unseen player goes along, however short the render distance.
        Hero filmed = this.filmed(scene, shot);
        if (filmed != null && time % 4 == 1 && Math.hypot(filmed.getX() - player.getX(), filmed.getZ() - player.getZ()) > 40) {
            this.mission.follow(player, new Vec3(filmed.getX(), MIDDLE.y, filmed.getZ()));
        }
        for (Hero hero : this.side()) {
            hero.think(level);
        }
        for (Hero hero : new Hero[] {this.lettuce, this.others.god}) {
            if (hero != null) {
                hero.think(level);
            }
        }
    }

    /** Wemmbu over the wall, up over the middle, the rod, and what comes down. */
    private void strike(ServerLevel level, ServerPlayer player, int shot, int time) {
        Hero w = this.wemmbu;
        if (w == null) {
            w = this.hero(level, Hero.Who.WEMMBU, MIDDLE.add(88, 54, 34), 90);
            w.takeOff(level, PERCH);
            this.wemmbu = w;
        }
        this.law.orders.hold = 0;
        int now = (int) (STRIKE_AT[Math.min(shot, STRIKE_AT.length - 1)] * 20) + time;
        if (shot == 0) {
            w.going = PERCH.add(-20, 4, 0);
        } else {
            if (shot == 1 && time == 1) {
                w.setPos(PERCH);
                w.setDeltaMovement(Vec3.ZERO);
                w.land();
            }
            w.mode = Hero.Mode.STILL;
            w.setNoGravity(true);
            w.setDeltaMovement(0, Math.sin(now * 0.2) * 0.02, 0);
            w.setYRot(90);
            w.setYHeadRot(90);
            for (int n = 0; n < DROPS.length; n++) {
                int breaks = (int) (DROPS[n] * 20);
                if (now == breaks - 40 || n == 0 && shot == 1 && time == 1) {
                    w.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.FISHING_ROD));
                    w.setXRot(4);
                }
                if (now == breaks - 18) {
                    w.setXRot(26);
                    w.swing(InteractionHand.MAIN_HAND, new ItemStack(Items.FISHING_ROD).getAttackAnimation(), false);
                    level.playSound(null, w.getX(), w.getY(), w.getZ(), SoundEvents.FISHING_BOBBER_THROW, SoundSource.PLAYERS, 6.0F, 0.8F);
                }
                if (now == breaks) {
                    // As the cannon does it: the rod breaks with a shield's crack, and it's gone.
                    w.swing(InteractionHand.MAIN_HAND, new ItemStack(Items.FISHING_ROD).getAttackAnimation(), false);
                    w.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                    level.playSound(null, w.getX(), w.getY(), w.getZ(), SoundEvents.SHIELD_BREAK.value(), SoundSource.PLAYERS, 8.0F, 1.0F);
                    level.playSound(null, MIDDLE.x, MIDDLE.y + 40, MIDDLE.z, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 12.0F, 0.7F);
                    Vec3 hand = w.getEyePosition().add(-0.7, -0.5, 0);
                    level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(new ItemStack(Items.FISHING_ROD))),
                            hand.x, hand.y, hand.z, 24, 0.2, 0.3, 0.2, 0.08);
                }
            }
        }
        if (shot > 0) {
            for (Army.Man man : this.law.everyone()) {
                man.post = null;
            }
        }
        for (int n = 0; n < DROPS.length; n++) {
            if (shot > 0 && this.struck == n && now >= (int) (DROPS[n] * 20) + 80) {
                this.lands(level, n, w);
            }
            if (n < this.struck && this.since[n] < 14) {
                this.crater(level, n, this.since[n]++);
            }
        }
        this.law.tick(level, player, List.of(), true);
    }

    private void lands(ServerLevel level, int n, @Nullable Hero by) {
        this.struck = n + 1;
        this.since[n] = 0;
        int killed = this.law.blast(level, MIDDLE.add(Scars.STRIKES[n]), 44, 900, by, STRUCK);
        LOGGER.info("[Unstable] Orbital strike {}: {} down", n + 1, killed);
    }

    /** He walks in, a squad runs at him, and one insta cart, slowed down, takes ten of them. */
    private void flames(ServerLevel level, ServerPlayer player, int shot, int time) {
        Hero f = this.flame;
        if (f == null) {
            f = this.hero(level, Hero.Who.FLAME, this.on(level, GATE), 90);
            this.flame = f;
            this.law.focus = SQUAD;
            this.carted = 0;
        }
        if (shot == 0) {
            f.mode = Hero.Mode.WALK;
            f.pace = 0.42;
            f.going = this.on(level, STOP);
            if (time == 1) {
                this.squad = new ArrayList<>(this.law.everyone());
                this.squad.sort(java.util.Comparator.comparingDouble(man -> man.off(SQUAD)));
                this.squad = new ArrayList<>(this.squad.subList(0, Math.min(18, this.squad.size())));
                for (Army.Man man : this.squad) {
                    man.post = SQUAD.add(-9, 0, 0);
                }
                this.law.stage(level, SQUAD.add(5, 0, 2), 13);
            }
        } else if (shot == 1 && time == 1) {
            f.mode = Hero.Mode.STILL;
            f.setPos(this.on(level, STOP));
            f.setDeltaMovement(Vec3.ZERO);
            f.setYRot(90);
            f.setYHeadRot(90);
            f.setYBodyRot(90);
        }
        // Off the middle's edge and at him: a knot of them, closing on where the cart's going to be.
        for (int i = 0; i < this.squad.size(); i++) {
            Army.Man man = this.squad.get(i);
            double r = 1.35 + i / 6 * 1.15, a = Math.PI * (0.62 + i % 6 / 5.0 * 1.0), back = shot == 0 ? 11 - Math.min(8, time * 0.11) : this.carted > 0 ? 0 : Math.max(0, 3 - time * 0.1);
            man.post = SQUAD.add(Math.cos(a) * r - back, 0, Math.sin(a) * r);
            man.postYaw = -90;
        }
        if (shot == 1 && time == 26) {
            f.shoot(level, SQUAD, 26, 10);
            this.carted = 1;
        } else if (this.carted > 0) {
            this.carted++;
            if (this.carted == 10) {
                pace(level, 7);
            } else if (this.carted == 34) {
                this.squad.clear();
                this.law.focus = null;
            } else if (this.carted == 54 || shot == 4) {
                pace(level, 20);
            }
        }
        this.law.tick(level, player, List.of(), true);
    }

    private List<Army.Man> squad = new ArrayList<>();
    private int carted;

    private void surrender(ServerLevel level, ServerPlayer player, int shot, int time) {
        if (shot == 0 && time == 1) {
            this.law.orders.hold = 0;
            // The nearest stand round him; everyone else stops where he is.
            List<Army.Man> all = this.law.everyone();
            all.sort(java.util.Comparator.comparingDouble(man -> man.off(FINALE)));
            for (int i = 0; i < all.size(); i++) {
                Army.Man man = all.get(i);
                if (i < 24) {
                    // Behind him and to one side: the way out, and where it's filmed from, stay clear.
                    double a = Math.PI * (0.55 + 0.7 * i / Math.max(1, Math.min(24, all.size()) - 1));
                    man.post = FINALE.add(Math.cos(a) * 10, 0, Math.sin(a) * 10);
                    man.postYaw = (float) (Mth.atan2(-Math.sin(a), -Math.cos(a)) * Mth.RAD_TO_DEG) - 90.0F;
                    if (this.law.real(level, man) instanceof Army.Fighter real) {
                        real.body.setPos(man.post);
                        real.body.stopUsingItem();
                    }
                } else {
                    Vec3 stand = new Vec3(man.x(), man.y(), man.z());
                    double near = stand.distanceTo(FINALE);
                    if (near < 15) {
                        stand = this.on(level, FINALE.add(stand.subtract(FINALE).multiply(1, 0, 1).normalize().scale(15 + i % 5)));
                    }
                    man.post = stand;
                    man.postYaw = (float) (Mth.atan2(FINALE.z - stand.z, FINALE.x - stand.x) * Mth.RAD_TO_DEG) - 90.0F;
                }
            }
            this.others.over(level, SLAIN, this.age);
            this.settle(player);
        }
        if (shot == 0 && time == 50) {
            // Weapons down, as he says so (and long after the client's heard what each was holding).
            for (Army.Fighter man : this.law.men) {
                man.body.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                man.body.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            }
            this.law.extras.all.forEach(one -> one.bare = true);
            level.playSound(null, player.blockPosition(), SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.HOSTILE, 1.5F, 0.6F);
        }
        Hero l = this.lettuce;
        if (l != null) {
            if (shot == 0 && time == 1) {
                l.setPos(FINALE.add(-10.5, 0, 0));
            }
            l.mode = Hero.Mode.WALK;
            l.pace = 0.4;
            l.going = FINALE;
        }
        this.law.tick(level, player, List.of(), true);
    }

    /** The three of them round the middle, watching it. */
    private void settle(ServerPlayer player) {
        this.mission.move(player, FINALE.add(5.5, 0, 0), 90, 4);
        Hero w = this.wemmbu, f = this.flame;
        if (w != null) {
            this.place(w, FINALE.add(4.4, 0, 3.2), 120);
        }
        if (f != null) {
            this.place(f, FINALE.add(4.4, 0, -3.2), 60);
        }
        // Everyone who came, in a loose half ring behind.
        int i = 0;
        for (Hero hero : this.others.here.values()) {
            double a = (i - 2.5) * 0.24, far = 10.6 + i % 2 * 1.5;
            this.place(hero, FINALE.add(Math.cos(a) * far, 0, Math.sin(a) * far), 90);
            i++;
        }
    }

    private void place(Hero hero, Vec3 at, float yaw) {
        if (hero.level() instanceof ServerLevel level) {
            hero.tidy(level);
        }
        hero.mode = Hero.Mode.STILL;
        hero.setNoGravity(false);
        hero.land();
        hero.setPos(at);
        hero.setDeltaMovement(Vec3.ZERO);
        hero.setYRot(yaw);
        hero.setYHeadRot(yaw);
        hero.setYBodyRot(yaw);
        hero.setXRot(0);
        hero.setItemSlot(EquipmentSlot.MAINHAND, hero.own().copy());
    }

    private void taken(ServerLevel level, ServerPlayer player, int shot, int time) {
        Hero l = this.lettuce, f = this.flame, w = this.wemmbu;
        if (l == null || f == null) {
            return;
        }
        if (shot == 0) {
            if (time == 1) {
                l.mode = Hero.Mode.STILL;
                l.setPos(FINALE);
                l.setYRot(-60);
                l.setYHeadRot(-60);
                this.settle(player);
                f.setPos(FINALE.add(1.9, 0, -1.6));
                f.setYRot(50);
                f.setYHeadRot(50);
            }
            EquipmentSlot[] order = {EquipmentSlot.OFFHAND, EquipmentSlot.MAINHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
            int piece = (time - 50) / 11;
            if (time >= 50 && (time - 50) % 11 == 0 && piece < order.length) {
                ItemStack off = l.getItemBySlot(order[piece]).copy();
                l.setItemSlot(order[piece], ItemStack.EMPTY);
                if (!off.isEmpty()) {
                    ItemEntity item = new ItemEntity(level, l.getX() + 0.4, l.getY() + 1.1, l.getZ() - 0.2, off);
                    item.setDeltaMovement(0.08 + piece * 0.012, 0.16, 0.05 - piece * 0.02);
                    item.setPickUpDelay(32767);
                    level.addFreshEntity(item);
                    level.playSound(null, l.blockPosition(), SoundEvents.ARMOR_EQUIP_NETHERITE.value(), SoundSource.PLAYERS, 1.0F, 0.7F);
                }
            }
        } else if (shot == 1) {
            l.mode = Hero.Mode.WALK;
            l.pace = 0.42;
            l.going = FINALE.add(0, 0, -30);
            f.mode = Hero.Mode.WALK;
            f.pace = 0.42;
            f.going = FINALE.add(0.6, 0, -27.5);
        } else if (w != null) {
            w.setYRot(-70);
            w.setYHeadRot(-70);
        }
        this.law.tick(level, player, List.of(), true);
    }

    @Override
    void sceneOver(ServerLevel level, ServerPlayer player, int scene) {
        switch (scene) {
            case STRIKE -> {
                // However it ended (skipped or not): all three have landed, and Wemmbu's on the ground.
                while (this.struck < DROPS.length) {
                    this.lands(level, this.struck, this.wemmbu);
                }
                this.scars.strikes(level);
                this.law.ground.forget();
                Hero w = this.wemmbu;
                if (w == null) {
                    w = this.hero(level, Hero.Who.WEMMBU, ASIDE, 90);
                    this.wemmbu = w;
                }
                w.dress(level);
                w.totems = 4;
                this.place(w, this.on(level, ASIDE.add(-3, 0, 2)), 90);
                this.clock = -1;
                this.mission.say("Wemmbu", "Miss me? Sorry, traffic.");
                this.mission.play(FLAME);
            }
            case FLAME -> {
                Hero f = this.flame;
                if (f == null) {
                    f = this.hero(level, Hero.Who.FLAME, this.on(level, STOP), 90);
                    this.flame = f;
                }
                f.tidy(level);
                this.squad.clear();
                this.law.focus = null;
                this.law.unstage();
                pace(level, 20);
                this.mission.move(player, this.on(level, ASIDE), 90, 0);
                this.others.loose(level, f, 0);
                Hero w = this.wemmbu;
                if (w != null) {
                    this.others.loose(level, w, 0);
                }
                this.come = 0;
                for (Army.Man man : this.law.everyone()) {
                    man.post = null;
                }
                this.to(player, BATTLE);
            }
            case SURRENDER -> {
                for (Army.Fighter man : this.law.men) {
                    man.body.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                    man.body.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
                }
                this.law.extras.all.forEach(one -> one.bare = true);
                Hero l = this.lettuce;
                if (l != null) {
                    l.setPos(FINALE);
                    l.mode = Hero.Mode.STILL;
                }
                this.settle(player);
                this.to(player, CAPTURE);
            }
            case TAKEN -> this.mission.passed(level, player);
            case MORE, BIRDS, FIVE, JADEN, MINUTE, SLAIN -> {
                if (scene == MORE) {
                }
                this.others.over(level, scene, this.age);
                if (scene == MORE) {
                    this.mission.play(BIRDS);
                    return;
                }
                Vec3 back = this.stood;
                this.stood = null;
                if (back != null) {
                    this.mission.move(player, this.on(level, back), player.getYRot(), player.getXRot());
                }
            }
            default -> {}
        }
    }

    @Override
    void clear(ServerLevel level) {
        this.law.clear();
        this.others.clear(level);
        this.law.real = REAL;
        this.law.focus = null;
        this.squad.clear();
        this.struck = 0;
        this.come = 0;
        this.stood = null;
        pace(level, 20);
        for (Hero hero : new Hero[] {this.wemmbu, this.flame, this.lettuce}) {
            if (hero != null) {
                hero.tidy(level);
                hero.discard();
            }
        }
        this.wemmbu = null;
        this.flame = null;
        this.lettuce = null;
        this.owed = 0;
        this.placed = 0;
        this.spots.clear();
        this.nuke = -1;
        this.nuked = 0;
        this.nukeNext = 40;
        this.used = 0;
        this.clock = -1;
        this.count = "";
    }

    /** Only after a reload: the step again, with everyone it needs. */
    @Override
    void retry(ServerLevel level, ServerPlayer player) {
        this.clear(level);
        this.age = 0;
        this.said = 0;
        this.lord(level);
        this.mission.move(player, this.on(level, this.step == HOLD ? GATEWAY : at(500, 7, 286)), 90, 0);
        this.fence(level);
        this.mend(player);
        if (this.step == HOLD) {
            this.whole(level);
            this.crowd(level, FIRST);
            for (Army.Man man : this.law.everyone()) {
                man.post = null;
            }
        } else {
            Hero w = this.hero(level, Hero.Who.WEMMBU, this.on(level, MIDDLE.add(8, 0, 3)), 90);
            Hero f = this.hero(level, Hero.Who.FLAME, this.on(level, MIDDLE.add(8, 0, -3)), 90);
            this.wemmbu = w;
            this.flame = f;
            if (this.step == BATTLE) {
                this.scars.strikes(level);
                this.law.ground.forget();
                this.crowd(level, 1900);
                for (Army.Man man : this.law.everyone()) {
                    man.post = null;
                }
                // Taken up again after the page was closed: everyone's here, and there's some of it still to go.
                this.age = REST_TICKS + 2300;
                this.come = COMING.length - 1;
                this.said = 5;
                this.others.loose(level, w, this.age);
                this.others.loose(level, f, this.age);
                this.others.all(level, this.age);
            } else {
                Hero l = this.lettuce;
                if (l != null) {
                    l.setPos(FINALE);
                }
                this.settle(player);
            }
        }
    }

    @Override
    void dev(ServerLevel level, ServerPlayer player, int to) {
        this.clear(level);
        this.step = Math.min(to, CAPTURE);
        this.retry(level, player);
        if (to == 10) {
            this.step = HOLD;
            this.clear(level);
            this.crowd(level, FIRST);
            this.lord(level);
            this.age = HOLD_TICKS - 40;
        } else if (to == 11) {
            this.step = BATTLE;
            this.retry(level, player);
            this.age = BATTLE_TICKS - 100;
            this.law.clear();
            this.placed = 0;
            this.owed = 0;
            this.spots.clear();
            this.crowd(level, FEW);
            this.come = COMING.length;
        } else if (to >= 12) {
            // 12: the thirty seconds before the seven hundred; 13 and on: just before each that comes after.
            this.step = BATTLE;
            this.retry(level, player);
            this.others.clear(level);
            this.come = Math.min(to - 12, COMING.length - 1);
            this.age = COMING[this.come][0] - 60;
            for (int i = 0; i < this.come; i++) {
                if (COMING[i][1] == MORE) {
                    this.others.over(level, MORE, this.age);
                    this.others.over(level, BIRDS, this.age);
                } else {
                    this.others.over(level, COMING[i][1], this.age);
                }
            }
        }
    }
}
