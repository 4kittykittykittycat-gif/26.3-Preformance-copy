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
 * Mission 04, The Northern Council, as it went: in by the gate, all twelve of them together, against three
 * thousand in diamond and three orbital strikes to begin with; when those are gone the Law's two up on
 * the palace tell them to turn around, and eight thousand in netherite stand up all along the wall and come
 * down off it. Wemmbu's strikes take all but a few hundred, hole upon hole ({@link Scars}), and the rest go one by
 * one, until LettuceK runs for the gate. The floor's whole again whenever the mission's begun anew. The
 * player can't die here: close to it they get their breath back where they stand. Server thread.
 */
final class Council extends Chapter {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int HOLD = 0, BATTLE = 1, CAPTURE = 2;
    /** Scenes (Cinema.SCENES). */
    static final int INTRO = 5, STRIKE = 6, FLAME = 7, SURRENDER = 8, TAKEN = 9, MORE = 11, BIRDS = 12, FIVE = 13, JADEN = 14, MINUTE = 15, SLAIN = 16, TALK = 17;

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

    /** Whether a column may be the great wall's round the east of it. */
    static boolean wall(int x, int z) {
        double dx = x + 0.5 - ROUND_X, dz = z + 0.5 - ROUND_Z, out = dx * dx + dz * dz;
        return dx > 40 && out > 157 * 157 && out < 175 * 175;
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
    /** Where they stand to hear the Law out, under the palace, and where the Law's two stand to say it. */
    static final Vec3 PARLEY = at(338, 7, 286), LEDGE = at(319.45, 32, 282.6), LEDGE_TOO = at(319.45, 32, 288.4);
    /** Where Wemmbu calls it from: the front corner of the roof of the watchtower north of the gate, the one nearest the gate. */
    static final Vec3 PERCH = MIDDLE.add(149.5, 36, -9.5);
    /** How far the strike's explosions run outward each tick (Orbital draws them at the same pace). */
    static final double WAVE = 3.6;
    /** The strike's scene: when each shot starts, and when each rod breaks and lets its rings go (four seconds' fall): one after another, left, middle and right. */
    static final double[] STRIKE_AT = {0, 4.2, 7.9, 9.7, 13.0, 16.2}, DROPS = {5.7, 6.5, 7.3};
    /** What those three take, together. */
    private static final int OPENED = 1300;
    /** Where it ends: unbroken floor, east of the circle. */
    static final Vec3 FINALE = at(518, 7, 286);
    /** The first round's, and the second's. */
    private static final int FIRST = 3000, SECOND = 8000;
    /** What each strike takes. */
    private static final int STRUCK = 200;
    /** How few are left when LettuceK's had enough. */
    private static final int FEW = 10;
    /** Ticks between Wemmbu's strikes, and how many he leaves for everybody's own two hands, in each round. */
    private static final int[] NUKE_EVERY = {240, 221}, LEAVES = {70, 400};
    /** How long the last few hundred of the second round take, one at a time. */
    private static final int LAST_TICKS = 20 * 160;
    /** Ticks from the rod coming out to its breaking, and from that to the TNT going off. */
    private static final int CAST = 26, FALL = 80;
    private static final int REAL = 66;

    private final Army law = new Army(0);
    private final Scars scars = new Scars();
    final Arrivals others = new Arrivals(this, this.law);
    /** How many strikes have landed, and how long ago each did. */
    private int struck;
    private final int[] since = new int[DROPS.length];
    /** The first round's one look at a cart done right; when only the last few hundred were left; the commander's end. */
    private boolean carted, slain;
    private int lastAt;
    private @Nullable Vec3 stood;
    /** The battle's strike now in hand: which, when its rod came out, and which have been. */
    private int nuke = -1;
    private int nukeAt;
    private int nuked, nukeNext;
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
        // And the wall round it, where the second army comes from. (Two lots: the game takes 256 chunks at a time.)
        for (int half = 0; half < 2; half++) {
            this.mission.command("forceload add " + Mth.floor(WEST - 8) + " " + Mth.floor(ROUND_Z - 174 + half * 175) + " " + Mth.floor(ROUND_X + 174) + " " + Mth.floor(ROUND_Z + half * 174));
        }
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
        Deals.toughen(player);
        // Whoever came here before Pete had them to sell gets them now.
        for (ItemStack one : Deals.arms(player.registryAccess())) {
            if (inventory.countItem(one.getItem()) == 0) {
                Mission.addTo(inventory, one);
            }
        }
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
    String holed() {
        return this.here ? this.scars.struck() : "";
    }

    /** Which of the battle's strikes is falling or going off, or -1 (the client draws it). */
    int nuke() {
        return this.here && this.nuke >= 0 && this.age - this.nukeAt >= CAST ? this.nuke : -1;
    }

    /** Whether it's down to the second round's last few hundred. */
    boolean last() {
        return this.here && this.lastAt > 0;
    }

    /** Whether a strike's rod is out, and nothing let go yet. */
    boolean rod() {
        return this.here && this.nuke >= 0 && this.age - this.nukeAt < CAST;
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

    /** So many, all round the yard and facing the gate, no two in step and nobody in a row. */
    private void crowd(ServerLevel level, int many) {
        ItemStack[] kit = this.kit(level);
        RandomSource random = level.getRandom();
        int put = 0;
        if (this.packed) {
            // Shoulder to shoulder in front of the palace, rank behind rank, as they're found.
            for (int n = 0; n < 78 * 44 && this.placed < many && put < 260; n++) {
                double x = MIDDLE.x - 27 - n / 78 * 1.12 + random.nextDouble() * 0.2 - 0.1, z = ROUND_Z + (n % 78 - 38.5 + (n / 78 & 1) * 0.5) * 1.1 + random.nextDouble() * 0.2 - 0.1;
                if (this.spots.get(n) || !inside(x, z, 2.5)) {
                    continue;
                }
                Vec3 at = new Vec3(x, MIDDLE.y, z);
                float yaw = -90 + random.nextInt(14) - 7;
                Army.Man man = this.law.enlist(level, at, yaw, kit);
                if (man != null) {
                    man.post = at;
                    man.postYaw = yaw;
                    this.spots.set(n);
                    this.placed++;
                    put++;
                }
            }
            this.owed = many - this.placed;
            return;
        }
        double each = many > 3500 ? 2.3 : 2.75;
        for (int n = 0; n < 240 * 100 && this.placed < many && put < 260; n++) {
            int row = n / 91;
            double x = WEST + 6 + row * each + random.nextDouble() * 1.9 - 0.95 + (n % 91 & 1) * 1.2, z = ROUND_Z + (n % 91 - 45) * each + random.nextDouble() * 1.9 - 0.95;
            if (x > GATEWAY.x - 24) {
                break;
            }
            if (!inside(x, z, 2.5) || Math.hypot(x - PARLEY.x, z - PARLEY.z) < 9 || this.spots.get(n)) {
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

    private ItemStack[] kit(ServerLevel level) {
        return this.law.great ? MissionKit.greatKit(level) : MissionKit.lawKit(level, 1, 1, true);
    }

    // The second round: on top of the wall and behind it, all the way round, on their knees till they're told.

    /** Every place on the wall's walk, and every one in the ditch under it; found a strip at a time. */
    private final List<Vec3> wall = new ArrayList<>(), ditch = new ArrayList<>();
    private int mapped;
    private int lined;

    private void map(ServerLevel level, int strips) {
        if (this.mapped == 0) {
            this.wall.clear();
            this.ditch.clear();
        }
        RandomSource random = level.getRandom();
        int west = Mth.floor(WEST) + 6, north = Mth.floor(ROUND_Z) - 173;
        for (; strips > 0 && west + this.mapped < ROUND_X + 174; strips--, this.mapped++) {
            int x = west + this.mapped;
            for (int z = north; z < north + 347; z++) {
                double dx = x + 0.5 - ROUND_X, dz = z + 0.5 - ROUND_Z, out = Math.hypot(dx, dz);
                boolean round = dx >= 0;
                if (round ? out < 126 || out > 173 : Math.abs(dz) < 114 || Math.abs(dz) > 127) {
                    continue;
                }
                double up = this.law.ground.column(level, x, z) - MIDDLE.y;
                Vec3 at = new Vec3(x + 0.3 + random.nextDouble() * 0.4, MIDDLE.y + up, z + 0.3 + random.nextDouble() * 0.4);
                if (round && out > 157 && up > 11.9 && up < 16.1 && Bounds.in(at.x, at.z)) {
                    // Two to a block: there's no seeing the wall for them.
                    this.wall.add(new Vec3(x + 0.18 + random.nextDouble() * 0.16, at.y, z + 0.18 + random.nextDouble() * 0.16));
                    this.wall.add(new Vec3(x + 0.66 + random.nextDouble() * 0.16, at.y, z + 0.66 + random.nextDouble() * 0.16));
                } else if ((!round || out < 158) && up < -3.4 && up > -5 && Bounds.in(at.x, at.z)) {
                    this.ditch.add(at);
                }
            }
        }
    }

    private boolean mappedAll() {
        return Mth.floor(WEST) + 6 + this.mapped >= ROUND_X + 174;
    }

    /** All of them to their places: the wall full from end to end, and everyone else under it. */
    private void line(ServerLevel level, int many) {
        if (!this.mappedAll()) {
            this.map(level, 10);
            if (this.mappedAll()) {
                java.util.Collections.shuffle(this.wall, new java.util.Random(7));
                java.util.Collections.shuffle(this.ditch, new java.util.Random(8));
                LOGGER.info("[Unstable] The wall: {} places, {} under it", this.wall.size(), this.ditch.size());
            }
            return;
        }
        ItemStack[] kit = this.kit(level);
        for (int put = 0; put < many && this.lined < SECOND && this.lined < this.wall.size() + this.ditch.size(); put++, this.lined++) {
            Vec3 at = this.lined < this.wall.size() ? this.wall.get(this.lined) : this.ditch.get(this.lined - this.wall.size());
            float yaw = (float) (Mth.atan2(ROUND_Z - at.z, ROUND_X - 20 - at.x) * Mth.RAD_TO_DEG) - 90.0F;
            if (this.law.enlist(level, at, yaw, kit) instanceof Extras.Extra man) {
                man.post = at;
                man.postYaw = yaw;
                man.crouch = true;
            }
            if (this.lined == SECOND - 1) {
                LOGGER.info("[Unstable] The second round: {} in their places", this.law.standing());
            }
        }
    }

    /** When, after the word's given, he stands up ({@code false}) or goes ({@code true}): it runs along the wall like a wave. */
    private static int turn(Extras.Extra man, boolean goes) {
        double dx = man.x - ROUND_X, dz = man.z - ROUND_Z, out = Math.hypot(dx, dz);
        boolean up = man.y > MIDDLE.y + 5;
        if (goes) {
            return man.slot % 26 + (int) (up ? (out - 157) * 5 : Math.max(0, out - 118) * 1.4);
        }
        return (int) (Math.abs(Math.atan2(dz, dx) * Mth.RAD_TO_DEG - 20) * 1.15) + man.slot % 14 + (up ? 0 : 20);
    }

    /** Whether they're lined up for the start of it, and not all over the yard. */
    private boolean packed = true;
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
            l = this.hero(level, Hero.Who.LETTUCE, LEDGE, 270);
            l.totems = 20;
            this.lettuce = l;
        }
    }

    /** All of them: Wemmbu and FlameFrags, and the nine who come with them. */
    private void everyone(ServerLevel level) {
        if (this.wemmbu == null) {
            this.wemmbu = this.hero(level, Hero.Who.WEMMBU, this.on(level, GATEWAY), 90);
        }
        if (this.flame == null) {
            this.flame = this.hero(level, Hero.Who.FLAME, this.on(level, GATEWAY), 90);
        }
        this.others.come(level, GATEWAY);
    }

    /** Side by side in the order they came in, the player in the middle: the nth's place in it. */
    private static final Hero.Who[] ABREAST = {Hero.Who.MINUTE, Hero.Who.JADEN, Hero.Who.PARROT, Hero.Who.THEO, Hero.Who.WEMMBU, null,
        Hero.Who.FLAME, Hero.Who.ZAM, Hero.Who.SPOKE, Hero.Who.EGG, Hero.Who.LOMEDY, Hero.Who.MAPICC};

    private void abreast(java.util.function.BiConsumer<Hero, Vec3> each) {
        for (int i = 0; i < ABREAST.length; i++) {
            Hero hero = ABREAST[i] == null ? null : this.of(ABREAST[i]);
            if (hero != null) {
                int k = i - 5;
                each.accept(hero, new Vec3(Math.abs(k) * 0.55 - (k & 1) * 0.7, 0, k * 1.75));
            }
        }
    }

    private @Nullable Hero of(Hero.Who who) {
        return who == Hero.Who.WEMMBU ? this.wemmbu : who == Hero.Who.FLAME ? this.flame : this.others.here.get(who);
    }

    /** No ground of his own any more: after whoever's left, wherever they are. */
    private static void hunts(Hero hero) {
        hero.home = null;
        hero.might = hero.who.style == Hero.Style.SWORD ? 1.9F : 1.3F;
    }

    /** Everybody into it, each on his own ground. */
    private void loose(ServerLevel level, double share) {
        this.others.share = share;
        for (Hero hero : this.side()) {
            hero.might = 1;
            this.others.loose(level, hero, this.age);
        }
    }

    @Override
    void begin(ServerLevel level, ServerPlayer player) {
        Bag.tidy(player, java.util.Map.of());
        this.to(player, HOLD);
        if (this.law.standing() == 0) {
            this.crowd(level, FIRST);
        }
        this.lord(level);
        this.everyone(level);
        this.mend(player);
        this.mission.play(STRIKE);
    }

    private void to(ServerPlayer player, int next) {
        this.step = next;
        this.remain = 0;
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
                int men = this.law.standing();
                this.clock = -1;
                this.mark(men);
                this.count = this.law.fallen + " down";
                this.goal = Goal.of("Break the Law\u2019s army \u00B7 " + men + " left", "swords", "red");
                if (this.cue >= 0 && this.age >= this.cueAt) {
                    int now = this.cue;
                    this.cue = -1;
                    this.scene(player, now);
                    return;
                }
                if (!this.carted && this.age >= 520) {
                    this.carted = true;
                    this.scene(player, BIRDS);
                    return;
                }
                this.shout();
                this.nukes(level, player);
                if (men <= 3 && this.owed == 0 && this.age > 100) {
                    this.mission.play(TALK);
                    return;
                }
            }
            case BATTLE -> {
                this.clock = -1;
                int men = this.law.standing();
                this.mark(men);
                this.count = this.law.fallen + " down";
                this.goal = Goal.of("Break the second army \u00B7 " + men + " left", "swords", "red");
                this.shout();
                this.nukes(level, player);
                if (this.lastAt == 0 && men <= LEAVES[1] && this.law.doomed() == 0 && this.nuke < 0) {
                    this.lastAt = this.age;
                    for (Hero hero : this.side()) {
                        this.others.loose(level, hero, this.age);
                        hunts(hero);
                    }
                    this.mission.say("Wemmbu", "That\u2019s it, I\u2019m OUT. No more rods! Finish them by hand!");
                }
                if (this.lastAt > 0 && !this.slain && (men <= 220 || this.age > this.lastAt + 900)) {
                    this.slain = true;
                    this.scene(player, SLAIN);
                    return;
                }
                if (men <= FEW && this.slain && this.owed == 0) {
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
            int men = this.law.standing();
            if (this.step == HOLD && men < STRUCK || this.lastAt > 0 && this.age > this.lastAt + LAST_TICKS) {
                hero.most = Integer.MAX_VALUE; // the last of them: nobody holds back
                hunts(hero);
            } else if (this.lastAt > 0) {
                this.others.share(hero, 34, this.age - this.lastAt, LAST_TICKS);
            } else {
                this.others.keep(hero, this.age, this.step == HOLD ? 2600 : 8400);
            }
        }
        this.stragglers(level, player, allies);
        // Off the wall and across the yard they come at a dead run.
        orders.speed = this.step == BATTLE && this.age < 900 ? 0.29 : 0.26;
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

    private int fewSince;

    /** The last of a round never drags on: whoever's a long way off and nobody's got to goes to whichever of them is nearest. */
    private void stragglers(ServerLevel level, ServerPlayer player, List<Hero> allies) {
        int men = this.law.standing();
        if (this.step == HOLD && men < STRUCK && this.fewSince == 0) {
            this.fewSince = this.age;
        }
        double gone = this.step == HOLD ? this.fewSince == 0 ? 0 : (this.age - this.fewSince) / 700.0 : this.lastAt == 0 ? 0 : (double) (this.age - this.lastAt) / LAST_TICKS;
        int due = (int) ((this.step == HOLD ? STRUCK : LEAVES[1]) * (1 - gone)) + 15;
        if (gone <= 0 || men <= Math.max(due, FEW + 2) && gone < 1.4 || this.age % 8 != 0 || allies.isEmpty()) {
            return;
        }
        Army.Man far = null;
        double most = gone > 1.4 ? 9 * 9 : 26 * 26;
        for (Army.Man man : this.law.everyone()) {
            double d = man.off(player.position());
            if (d > most && man.doom == 0) {
                most = d;
                far = man;
            }
        }
        if (far == null) {
            return;
        }
        Vec3 at = new Vec3(far.x(), far.y(), far.z());
        Hero by = allies.get(0);
        for (Hero hero : allies) {
            by = hero.distanceToSqr(at) < by.distanceToSqr(at) ? hero : by;
        }
        if (this.law.real(level, far) instanceof Army.Fighter man) {
            man.body.damageCooldownTime = 0;
            man.body.hurtServer(level, level.damageSources().mobAttack(by), 2000.0F);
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
        int round = this.step == HOLD ? 0 : 1;
        if (this.nuke < 0) {
            int left = this.age >= this.nukeNext && this.lastAt == 0 ? this.law.standing() - this.law.doomed() - LEAVES[round] : 0;
            if (left > 20) {
                int best = -1;
                double most = -1;
                int[] near = this.law.about(Scars.STRIKES, 30);
                for (int n = Scars.SCENE; n < Scars.STRIKES.length; n++) {
                    Vec3 at = MIDDLE.add(Scars.STRIKES[n]);
                    // Somewhere new if there's anything like as many there; and again on top of it if there isn't.
                    double worth = near[n] * (at.distanceTo(player.position()) < 26 ? 0.3 : 1) * Math.pow(0.86, this.scars.times(n));
                    if (worth > most) {
                        most = worth;
                        best = n;
                    }
                }
                this.nuke = best;
                this.nuked++;
                this.nukeNext = this.age + NUKE_EVERY[round];
                boolean last = left <= STRUCK;
                this.nukeAt = this.age;
                w.cast(MIDDLE.add(Scars.STRIKES[best]).add(0, 30, 0), CAST + 6);
                if (this.nuked == 1 || last || this.nuked % 6 == 0) {
                    this.mission.say("Wemmbu", last ? "LAST ONE! Make it count!" : this.nuked == 1 ? round == 0 ? "Oh, I\u2019ve got plenty more of those." : "Okay! EVERYTHING I\u2019ve got. Heads down!"
                            : NUKED[this.nuked / 6 % NUKED.length]);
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
            int killed = this.law.blast(level, middle, 44, 900, w, Math.clamp(this.law.standing() - this.law.doomed() - LEAVES[round], 0, STRUCK));
            LOGGER.info("[Unstable] Strike {}: {} caught", this.nuked, killed);
        }
        if (since >= 0 && since < 14) {
            this.crater(level, this.nuke, since);
        } else if (since > 60) {
            this.nuke = -1;
        }
    }

    private static final String[] NUKED = {"ANOTHER ONE! Heads up!", "Same hole! Deeper!", "Don\u2019t stand there. Or there!", "They just keep COMING!"};

    /** The floor goes as the TNT does, from the middle out. */
    private void crater(ServerLevel level, int n, int since) {
        double from = since * WAVE;
        Vec3 middle = MIDDLE.add(Scars.STRIKES[n]);
        this.scars.strike(level, n, from, since == 13 ? 999 : from + WAVE);
        double wide = since == 13 ? 60 : Math.min(60, from + WAVE + 13);
        this.law.ground.changed(middle, wide);
        this.law.drops(level, middle, wide);
        if (since % 3 == 0) {
            double a = since * 2.4;
            level.playSound(null, middle.x + Math.cos(a) * from, middle.y, middle.z + Math.sin(a) * from, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 14.0F,
                    0.6F + level.getRandom().nextFloat() * 0.25F);
        }
    }

    /** What's said in the thick of it, by round and tick. */
    private static final String[][][] SHOUTS = {{
        {"60", "FlameFrags", "There\u2019s SO many of them. This is the best day of my life."},
        {"900", "SpokeIsHere", "Watch the holes! They go DOWN down."},
        {"1500", "Wemmbu", "Flame, stop stealing my kills!"},
        {"2100", "PrinceZam", "Is it me or is this going kind of well?"},
    }, {
        {"120", "ParrotX2", "They\u2019re still coming off the wall! ALL of it!"},
        {"900", "Eggchan", "Is anybody IN that armor?!"},
        {"1080", "TheobaldTheBird", "They\u2019re all invisible! Just hit the armor!"},
        {"2500", "TheG0DofWar", "Close in! There are EIGHT THOUSAND of you!"},
        {"3900", "Lomedy", "I\u2019ve stopped counting."},
        {"5200", "LettuceK", "Hold the line! HOLD IT!"},
        {"6600", "FlameFrags", "They\u2019re breaking! Keep on them!"},
    }};

    private void shout() {
        String[][] lines = SHOUTS[this.step == HOLD ? 0 : 1];
        if (this.said < lines.length && this.age > Integer.parseInt(lines[this.said][0])) {
            this.mission.say(lines[this.said][1], lines[this.said][2]);
            this.said++;
        }
    }

    /** A scene that's to come on by itself (the developer's way to it). */
    private int cue = -1, cueAt;

    // The player can't be lost.

    private void stock(ServerPlayer player) {
        if (this.age % 20 != 0) {
            return;
        }
        Inventory inventory = player.getInventory();
        if (this.age % 100 == 0) {
            // Mending, and a battle's worth of what it feeds on.
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                ItemStack stack = inventory.getItem(i);
                if (stack.isDamaged() && stack.isEnchanted() && !stack.is(Items.SHIELD)) {
                    stack.setDamageValue(Math.max(0, stack.getDamageValue() - 8));
                } else if (stack.isDamaged() && stack.is(Items.SHIELD)) {
                    stack.setDamageValue(Math.max(0, stack.getDamageValue() - 20));
                }
            }
        }
        if (inventory.countItem(Items.FIREWORK_ROCKET) < 16) {
            Mission.addTo(inventory, Deals.rockets(48));
        }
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
        // Up there out of it, giving orders.
        l.totems = Math.max(l.totems, 1);
        l.mode = Hero.Mode.STILL;
        if (l.distanceToSqr(LEDGE) > 1) {
            l.setPos(LEDGE);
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
            case INTRO -> shot == 3 ? PARLEY : GATEWAY;
            // The middle's near enough to everyone for all of them to be sent to the client: no moving about, nobody missing.
            case STRIKE -> shot == 2 || shot == 5 ? MIDDLE : GATEWAY;
            case TALK -> PARLEY;
            case SURRENDER -> FINALE.add(5.5, 0, 0);
            case BIRDS, SLAIN -> this.beside(scene, shot);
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
                this.arrive(level, shot, time);
                this.law.tick(level, player, List.of(), true);
            }
            case TALK -> this.parley(level, player, shot, time);
            case STRIKE -> this.strike(level, player, shot, time);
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

    /** In at the gate, all of them side by side and at the same run. */
    private void arrive(ServerLevel level, int shot, int time) {
        boolean first = this.wemmbu == null;
        this.everyone(level);
        this.lord(level);
        Hero l = this.lettuce;
        if (l != null) {
            // Up on the palace, whether or not its floor had loaded when he came.
            l.setPos(LEDGE);
            l.setDeltaMovement(Vec3.ZERO);
            l.setYRot(-90);
            l.setYHeadRot(-90);
            l.setXRot(10);
        }
        if (first || shot <= 1 && time == 1) {
            // Under the arch when their shot begins; the one before it sees them from the sky, on their way.
            double back = shot <= 0 ? 58 : 31;
            this.abreast((hero, off) -> {
                Vec3 at = this.on(level, GATEWAY.add(back + off.x * 1.5, 0, off.z * 0.62));
                hero.setPos(at);
                hero.setYRot(90);
                hero.setYHeadRot(90);
                hero.setYBodyRot(90);
            });
        }
        this.abreast((hero, off) -> {
            Vec3 to = GATEWAY.add(off.x, 0, off.z);
            if (shot >= 2 && (time == 1 && hero.distanceToSqr(to) > 9)) {
                hero.setPos(this.on(level, to.add(2.5, 0, 0)));
            }
            if (Math.hypot(hero.getX() - to.x, hero.getZ() - to.z) > 0.6) {
                hero.mode = Hero.Mode.WALK;
                hero.pace = shot <= 1 ? 0.62 : 0.5;
                hero.going = to;
            } else {
                hero.mode = Hero.Mode.STILL;
                hero.setYRot(Mth.approachDegrees(hero.getYRot(), 90, 20));
                hero.setYHeadRot(hero.getYRot());
            }
        });
    }

    /**
     * The first army's gone, and the Law's two say so from the palace; then they say to turn around. The
     * second one's all round the wall by then, on its knees: it stands up in a wave from one end to the other,
     * and comes down off it into the yard.
     */
    private void parley(ServerLevel level, ServerPlayer player, int shot, int time) {
        if (!this.law.great) {
            this.law.clear();
            this.law.great = true;
            this.placed = 0;
            this.owed = 0;
            this.nuke = -1;
            this.lined = 0;
            this.mapped = 0;
            this.lord(level);
            this.everyone(level);
            this.others.commander(level, LEDGE_TOO);
            for (Hero hero : this.side()) {
                hero.sweep();
            }
            this.abreast((hero, off) -> this.place(hero, this.on(level, PARLEY.add(off.x, 0, off.z)), 90));
        }
        Hero l = this.lettuce, g = this.others.god;
        if (l != null && g != null) {
            for (Hero one : new Hero[] {l, g}) {
                one.mode = Hero.Mode.STILL;
                one.setPos(one == l ? LEDGE : LEDGE_TOO);
                float yaw = (float) (Mth.atan2(PARLEY.z - one.getZ(), PARLEY.x - one.getX()) * Mth.RAD_TO_DEG) - 90.0F;
                one.setYRot(yaw);
                one.setYHeadRot(yaw);
                one.setYBodyRot(yaw);
                one.setXRot(shot == 5 ? 0 : 38);
            }
        }
        this.line(level, 420);
        // Heads up at the two of them; and round, one after another, when they're told to.
        this.abreast((hero, off) -> {
            boolean round = shot > 4 || shot == 4 && time > 6 + Math.abs(off.z) * 2.2;
            float want = round ? -90 : 90 - (float) (off.z * 1.4);
            hero.setYRot(Mth.approachDegrees(hero.getYRot(), want, 14));
            hero.setYHeadRot(hero.getYRot());
            hero.setXRot(Mth.approachDegrees(hero.getXRot(), round ? -4 : -42, 8));
        });
        if (time == 1 && (shot == 0 || shot == 4)) {
            this.mission.move(player, PARLEY, shot == 0 ? 90 : -90, shot == 0 ? -40 : -4);
        }
        // Up they stand; and over they go.
        int stand = shot < 5 ? -1 : shot == 5 ? time - 46 : 9999, go = shot < 8 ? -1 : shot == 8 ? time - 14 : 9999;
        if (shot == 6) {
            stand = 54 + time;
        }
        if (stand >= 0) {
            for (Extras.Extra man : this.law.extras.all) {
                if (man.crouch && stand >= turn(man, false)) {
                    man.crouch = false;
                    man.guard = man.slot % 3 != 0;
                }
                if (man.post != null && go >= turn(man, true)) {
                    man.crouch = false;
                    man.post = null;
                }
            }
        }
        if ((shot == 5 && time > 46 || shot == 6) && time % 7 == 0) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ARMOR_EQUIP_NETHERITE.value(), SoundSource.HOSTILE, 1.4F, 0.6F + level.getRandom().nextFloat() * 0.3F);
        }
        if (shot == 8 && time == 4) {
            level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 60.0F, 0.8F);
        }
        this.law.orders.speed = 0.29;
        this.law.tick(level, player, List.of(), true);
    }

    /** Wemmbu up onto the watchtower's roof, three rods, and what comes down. */
    private void strike(ServerLevel level, ServerPlayer player, int shot, int time) {
        this.everyone(level);
        Hero w = this.wemmbu;
        if (w == null) {
            return;
        }
        if (this.struck == 0 && (this.owed > 0 && time % 2 == 1 || this.law.standing() == 0)) {
            this.packed = true;
            this.crowd(level, FIRST);
        }
        this.law.orders.hold = 0;
        int now = (int) (STRIKE_AT[Math.min(shot, STRIKE_AT.length - 1)] * 20) + time;
        w.mode = Hero.Mode.STILL;
        w.setNoGravity(true);
        w.setDeltaMovement(Vec3.ZERO);
        if (now < UP) {
            // Out of the yard on rockets, over the eave and down onto the corner of it.
            if (now <= 1) {
                w.setPos(MIDDLE.add(96, 6, 12));
                w.takeOff(level, PERCH);
            }
            double t = (double) now / UP;
            Vec3 at = MIDDLE.add(96, 6, 12).lerp(PERCH, t).add(0, Math.sin(t * Math.PI) * 15, 0);
            Vec3 way = at.subtract(w.position());
            w.setPos(at);
            w.setYRot((float) (Mth.atan2(way.z, way.x) * Mth.RAD_TO_DEG) - 90);
            w.setYHeadRot(w.getYRot());
            w.setXRot((float) -(Mth.atan2(way.y, way.horizontalDistance()) * Mth.RAD_TO_DEG));
        } else {
            if (now == UP || shot > 0 && time == 1) {
                w.land();
                w.setXRot(14);
            }
            w.setPos(PERCH);
            // Left, the middle, right: one rod each.
            int aim = 0;
            while (aim < DROPS.length - 1 && now > DROPS[aim] * 20 + 3) {
                aim++;
            }
            Vec3 there = MIDDLE.add(now > DROPS[2] * 20 + 8 ? new Vec3(-20, 0, 0) : Scars.STRIKES[aim]).subtract(PERCH);
            float yaw = (float) (Mth.atan2(there.z, there.x) * Mth.RAD_TO_DEG) - 90;
            yaw = Mth.approachDegrees(w.getYRot(), yaw, 7);
            w.setYRot(yaw);
            w.setYHeadRot(yaw);
            w.setYBodyRot(yaw);
            for (int n = 0; n < DROPS.length; n++) {
                int breaks = (int) (DROPS[n] * 20);
                if (now == (n == 0 ? breaks - 24 : breaks - 11)) {
                    w.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.FISHING_ROD));
                }
                if (now == breaks - 7) {
                    w.swing(InteractionHand.MAIN_HAND, new ItemStack(Items.FISHING_ROD).getAttackAnimation(), false);
                    level.playSound(null, w.getX(), w.getY(), w.getZ(), SoundEvents.FISHING_BOBBER_THROW, SoundSource.PLAYERS, 6.0F, 0.8F);
                }
                if (now == breaks) {
                    // As the cannon does it: the rod breaks with a shield's crack, and it's gone.
                    w.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                    level.playSound(null, w.getX(), w.getY(), w.getZ(), SoundEvents.SHIELD_BREAK.value(), SoundSource.PLAYERS, 8.0F, 1.0F);
                    level.playSound(null, MIDDLE.x, MIDDLE.y + 40, MIDDLE.z, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 12.0F, 0.7F);
                    Vec3 hand = w.getEyePosition().add(-0.7, -0.5, 0);
                    level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(new ItemStack(Items.FISHING_ROD))),
                            hand.x, hand.y, hand.z, 24, 0.2, 0.3, 0.2, 0.08);
                }
            }
        }
        if (this.struck > 0) {
            // Down comes the first, and that's when they run.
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
        // Everybody at the gate, that is: they don't stop running for what's in the sky.
        this.law.decoy = this.flame;
        this.law.tick(level, player, List.of(), true);
        this.law.decoy = null;
    }

    /** Ticks he takes getting up there. */
    private static final int UP = 44;

    private void lands(ServerLevel level, int n, @Nullable Hero by) {
        this.struck = n + 1;
        this.since[n] = 0;
        int killed = this.law.blast(level, MIDDLE.add(Scars.STRIKES[n]), 44, 900, by, OPENED / 3 + (n < OPENED % 3 ? 1 : 0));
        LOGGER.info("[Unstable] Orbital strike {}: {} down", n + 1, killed);
    }

    /** Ten left, and LettuceK runs for it: straight into everybody who's already standing in the gate. */
    private void surrender(ServerLevel level, ServerPlayer player, int shot, int time) {
        Hero l = this.lettuce;
        if (l == null) {
            return;
        }
        if (this.squad.isEmpty()) {
            this.law.orders.hold = 0;
            if (this.others.god != null) {
                this.others.god.discard();
                this.others.god = null;
            }
            l.setNoGravity(false);
            l.setPos(FINALE.add(-20, 0, 0));
            l.setYRot(-90);
            l.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY); // nobody runs with it up
            List<Army.Man> all = this.law.everyone();
            for (int i = 0; i < all.size(); i++) {
                Army.Man man = all.get(i);
                if (i >= FEW) {
                    this.law.remove(man);
                    continue;
                }
                if (this.law.real(level, man) instanceof Army.Fighter real) {
                    // All of them seen from here on, and none in the middle of anything else.
                    real.leap = false;
                    real.air = false;
                    real.lift = 0;
                    real.jump = -1;
                    real.doom = 0;
                    ItemStack[] kit = this.kit(level);
                    EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND};
                    for (int k = 0; k < slots.length; k++) {
                        real.body.setItemSlot(slots[k], kit[k].copy());
                    }
                    real.body.setItemSlot(EquipmentSlot.OFFHAND, kit[6].copy());
                    real.body.setPos(l.position().add(lag(i)));
                    real.body.setDeltaMovement(Vec3.ZERO);
                    real.body.stopUsingItem();
                    this.squad.add(real);
                }
            }
            this.settle(player);
        }
        boolean stops = shot > 0;
        l.mode = Hero.Mode.WALK;
        l.pace = 1;
        l.going = FINALE;
        if (stops && l.position().distanceTo(FINALE) < 0.7) {
            l.mode = Hero.Mode.STILL;
            // One way, the other way: there isn't one.
            float want = shot == 1 ? time < 30 ? -90 : time < 52 ? -150 : -30 : shot == 2 ? time < 26 ? 60 : time < 54 ? 120 : 90 : -90;
            l.setYRot(Mth.approachDegrees(l.getYRot(), want, 16));
            l.setYHeadRot(l.getYRot());
            l.setYBodyRot(l.getYRot());
        }
        for (int i = 0; i < this.squad.size(); i++) {
            Army.Fighter man = (Army.Fighter) this.squad.get(i);
            // Half a ring behind him; and when they've had enough, off to either side, away from him.
            double a = Math.PI * (0.62 + 0.76 * i / Math.max(1, this.squad.size() - 1)), far = 4.4 + i % 3 * 0.9;
            int turn = 12 + i * 8;
            boolean gave = shot > 3 || shot == 3 && time >= turn;
            if (shot == 3 && time == turn || shot > 3 && !man.body.getMainHandItem().isEmpty()) {
                this.drop(level, man.body);
            }
            boolean aside = shot > 3 || shot == 3 && time >= turn + 14;
            man.post = !stops ? l.position().add(lag(i)) : FINALE.add(Math.cos(a) * (aside ? far + 4 : far), 0, Math.sin(a) * (aside ? far + 5 : far));
            Vec3 on = stops ? FINALE : l.position().add(12, 0, 0);
            man.postYaw = (float) (Mth.atan2(on.z - man.z(), on.x - man.x()) * Mth.RAD_TO_DEG) - 90.0F + (gave ? (i & 1) * 50 - 25 : 0);
        }
        if (shot == 4 && time == 46) {
            this.drop(level, l);
        }
        Hero w = this.wemmbu;
        if (w != null && shot == 5 && time > 10) {
            w.setYRot(Mth.approachDegrees(w.getYRot(), 160, 9));
            w.setYHeadRot(w.getYRot());
        }
        // They've been standing there waiting for him: a step or two in as he gets there.
        if (shot <= 1) {
            this.closing(level, shot == 0 ? 3.5 : Math.max(0, 3.5 - time * 0.1));
        }
        this.law.tick(level, player, List.of(), true);
    }

    private static Vec3 lag(int i) {
        return new Vec3(-3 - i / 3 * 1.7 - i % 2 * 0.6, 0, (i % 3 - 1) * 2.1 + (i / 3 & 1) * 0.7);
    }

    private final java.util.Map<Hero, Vec3> stands = new java.util.HashMap<>();

    private void closing(ServerLevel level, double back) {
        this.stands.forEach((hero, at) -> {
            hero.mode = Hero.Mode.STILL;
            hero.setPos(at.add(back, 0, 0));
        });
    }

    /** What he's holding, on the ground in front of him. */
    private void drop(ServerLevel level, net.minecraft.world.entity.LivingEntity from) {
        ItemStack held = from.getMainHandItem().copy();
        from.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        from.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        if (!held.isEmpty()) {
            Vec3 look = from.getLookAngle();
            ItemEntity item = new ItemEntity(level, from.getX() + look.x * 0.4, from.getY() + 1.2, from.getZ() + look.z * 0.4, held);
            item.setDeltaMovement(look.x * 0.09, 0.14, look.z * 0.09);
            item.setPickUpDelay(32767);
            level.addFreshEntity(item);
            this.litter.add(item);
        }
        level.playSound(null, from.blockPosition(), SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.HOSTILE, 1.0F, 0.6F);
    }

    private final List<Army.Man> squad = new ArrayList<>();
    private final List<ItemEntity> litter = new ArrayList<>();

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
            double a = (i - 4) * 0.2, far = 10.6 + i % 2 * 1.5;
            this.place(hero, FINALE.add(Math.cos(a) * far, 0, Math.sin(a) * far), 90);
            i++;
        }
        this.stands.clear();
        for (Hero hero : this.side()) {
            this.stands.put(hero, hero.position());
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
            if (time == 1) {
                // The way he's walked off is kept clear.
                for (Army.Man man : this.squad) {
                    man.post = FINALE.add(-9 - man.id % 3, 0, 2 + (man.id * 7 % 10));
                }
            }
            l.mode = Hero.Mode.WALK;
            l.pace = 0.42;
            l.going = FINALE.add(0, 0, -30);
            f.mode = Hero.Mode.WALK;
            f.pace = 0.42;
            f.going = FINALE.add(0.6, 0, -27.5);
        } else if (shot == 2) {
            // It's over: they jump about like anybody would.
            for (Hero hero : this.side()) {
                if (hero != f && hero.onGround() && (time + hero.who.ordinal() * 5) % (13 + hero.who.ordinal() % 4) == 0) {
                    hero.setDeltaMovement(0, 0.42, 0);
                    hero.swing(InteractionHand.MAIN_HAND, hero.getMainHandItem().getAttackAnimation(), false);
                }
            }
            if (time % 16 == 4) {
                cheers(level);
            }
        } else if (w != null) {
            w.setYRot(-70);
            w.setYHeadRot(-70);
        }
        this.law.tick(level, player, List.of(), true);
    }

    private static void cheers(ServerLevel level) {
        RandomSource random = level.getRandom();
        Vec3 at = FINALE.add(6 + random.nextDouble() * 14, 9 + random.nextDouble() * 6, random.nextDouble() * 26 - 13);
        level.sendParticles(ParticleTypes.FIREWORK, true, true, at.x, at.y, at.z, 60, 0.2, 0.2, 0.2, 0.22);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.PLAYERS, 4.0F, 0.8F + random.nextFloat() * 0.4F);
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
                this.everyone(level);
                Hero w = this.wemmbu;
                if (w != null) {
                    w.dress(level);
                    w.totems = 4;
                    this.place(w, this.on(level, Arrivals.home(Hero.Who.WEMMBU)), 90);
                }
                pace(level, 20);
                this.nukeNext = 160;
                this.age = 0;
                // Where they'd got to by then: all of them well in, and everybody at somebody.
                this.mission.move(player, this.on(level, GATEWAY.add(-24, 0, 0)), 90, 0);
                for (Hero hero : this.side()) {
                    if (hero != w) {
                        hero.setPos(this.on(level, Arrivals.home(hero.who).lerp(GATEWAY.add(-26, 0, 0), 0.45)));
                    }
                }
                this.loose(level, 0.5);
                for (Army.Man man : this.law.everyone()) {
                    man.post = null;
                }
                this.mission.say("Law captain", "Get up! GET UP! There are only twelve of them!");
                level.playSound(null, player.blockPosition(), SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 30.0F, 1.0F);
            }
            case TALK -> {
                // However it ended: all of them are here, on their feet and on their way.
                this.parley(level, player, 9, 2);
                while (!this.mappedAll()) {
                    this.line(level, 0);
                }
                this.line(level, SECOND);
                for (Extras.Extra man : this.law.extras.all) {
                    man.crouch = false;
                    man.post = null;
                }
                this.to(player, BATTLE);
                this.nuked = 0;
                this.nukeNext = 200;
                this.lastAt = 0;
                this.slain = false;
                this.mission.move(player, PARLEY, -90, 0);
                this.loose(level, 0.35);
                Hero g = this.others.god;
                if (g != null) {
                    g.setPos(this.on(level, PARLEY.add(22, 0, 26)));
                    g.mode = Hero.Mode.FIGHT;
                }
            }
            case SURRENDER -> {
                this.surrender(level, player, 5, 2);
                Hero l = this.lettuce;
                if (l != null) {
                    this.drop(level, l);
                    l.setPos(FINALE);
                    l.setYRot(-90);
                    l.setYHeadRot(-90);
                    l.mode = Hero.Mode.STILL;
                }
                this.settle(player);
                this.to(player, CAPTURE);
            }
            case TAKEN -> this.mission.passed(level, player);
            case BIRDS, SLAIN -> {
                this.others.over(level, scene, this.age);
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
        this.stands.clear();
        this.litter.forEach(Entity::discard);
        this.litter.clear();
        this.struck = 0;
        this.carted = false;
        this.slain = false;
        this.lastAt = 0;
        this.fewSince = 0;
        this.cue = -1;
        this.lined = 0;
        this.mapped = 0;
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
        this.clock = -1;
        this.count = "";
    }

    /** How many were left when it was last written down, for a page that closes in the middle of it; 0 before that. */
    int remain;

    /** Every few hundred, how far the battle's got is written down: nobody fights eight thousand of them twice. */
    private void mark(int men) {
        if (this.age > 100 && this.owed == 0 && (this.remain == 0 || men < this.remain - 300)) {
            this.remain = Math.max(1, men);
            this.mission.save();
        }
    }

    /** Only after a reload: the step again, with everyone it needs. */
    @Override
    void retry(ServerLevel level, ServerPlayer player) {
        this.clear(level);
        this.age = 0;
        this.said = 0;
        this.law.great = this.step != HOLD;
        this.lord(level);
        this.fence(level);
        this.mend(player);
        this.everyone(level);
        if (this.step == CAPTURE) {
            Hero l = this.lettuce;
            if (l != null) {
                l.setPos(FINALE);
                l.setYRot(-90);
                l.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                l.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            }
            this.settle(player);
            return;
        }
        // Taken up again after the page was closed: everyone's here, and there's some of it still to go.
        if (this.step == HOLD) {
            this.whole(level);
        }
        this.struck = DROPS.length;
        this.scars.strikes(level);
        if (this.step == BATTLE) {
            this.scars.wrecked(level);
        }
        this.law.ground.forget();
        this.mission.move(player, this.on(level, MIDDLE.add(74, 0, 0)), 90, 0);
        this.packed = false;
        int most = this.step == HOLD ? FIRST - OPENED : SECOND;
        this.crowd(level, this.remain > 0 ? Math.clamp(this.remain, 40, most) : this.step == HOLD ? most : SECOND / 2);
        for (Army.Man man : this.law.everyone()) {
            man.post = null;
        }
        this.carted = true;
        this.nukeNext = 100;
        for (Hero hero : this.side()) {
            hero.setPos(this.on(level, Arrivals.home(hero.who)));
        }
        this.loose(level, 0.4);
        if (this.step == BATTLE) {
            this.others.commander(level, MIDDLE.add(40, 0, 20));
            if (this.others.god != null) {
                this.others.god.mode = Hero.Mode.FIGHT;
            }
        }
    }

    @Override
    void dev(ServerLevel level, ServerPlayer player, int to) {
        this.clear(level);
        this.remain = 0;
        this.step = to < 10 ? Math.min(to, CAPTURE) : to <= 13 && to != 11 ? HOLD : BATTLE;
        this.retry(level, player);
        switch (to) {
            case 10, 12, 13 -> {
                // The first strikes; a cart done right; the talk and the second army.
                this.cue = to == 10 ? STRIKE : to == 12 ? BIRDS : TALK;
                this.cueAt = 40;
                if (to == 10) {
                    this.law.clear();
                    this.spots.clear();
                    this.placed = 0;
                    this.owed = 0;
                    this.packed = true;
                    this.whole(level);
                    this.struck = 0;
                }
            }
            case 11, 14, 15 -> {
                // The commander's end, nearly the end, and the last few hundred.
                this.law.clear();
                this.law.great = true;
                this.placed = 0;
                this.owed = 0;
                this.spots.clear();
                this.crowd(level, to == 11 ? FEW : to == 14 ? 200 : LEAVES[1]);
                this.slain = to == 11;
                this.lastAt = 1;
                for (int more = 0; to == 15 && more < 4; more++) {
                    this.scars.wrecked(level);
                }
                this.law.ground.forget();
                for (Hero hero : this.side()) {
                    hero.home = null;
                    hero.might = 1.9F;
                }
                if (to == 11 && this.others.god != null) {
                    this.others.god.discard();
                    this.others.god = null;
                }
            }
            default -> {}
        }
    }
}
