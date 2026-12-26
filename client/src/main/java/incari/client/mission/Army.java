package incari.client.mission;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The Law's soldiers, any number of them, fighting as a body. Whoever they're after is ringed: the
 * nearest few press the attack, the rest hold their places behind them in ranks, shields up, spread
 * evenly all the way round, so there's no gap to run through and never a pile. In a hallway, where a
 * ring doesn't fit, the same ranks stand across it. The front changes as men fall or tire.
 *
 * <p>They walk on {@link Ground} and share one {@link Ground.Flow} for each person hunted, so
 * hundreds cost little more than their number. Every rule of a blow (reach, sight, a shield, armour,
 * knockback, falling) is the game's own. Server thread.
 */
final class Army implements CityPerson.Watcher {

    /** How a mission wants them to fight. */
    static final class Orders {
        /** How many press the attack on each person hunted, and the least ticks between one man's blows. */
        int engaged = 4;
        int pace = 16;
        /** A blow's damage before armour. */
        float damage = 8.0F;
        double speed = 0.27;
        /** Open ground: they go straight, with no map of the ways. */
        boolean open;
        /** A great field and many hunted: each goes for whoever's nearest him, in rows as wide as the ground allows. */
        boolean scatter;
        /** Room between them, as a part of the usual: 1 in a crowd, more for a few who keep their distance. */
        double room = 1;
        /** They fight as players do indoors too: apples and all. */
        boolean brave;
        /** They come no nearer than this to the player (a scene, or the moment before a fight). */
        double hold;
        /** Rings turn slowly, so the crowd never looks frozen. */
        boolean turning = true;
        /** The share of soldiers after the player rather than an ally, when there are any. */
        double playerShare = 0.45;
    }

    /** A soldier and his place: a real one ({@link Fighter}) or one of the far ones ({@link Extras}). */
    abstract static class Man {
        final int id;
        @Nullable LivingEntity prey;
        /** The place in the ranks: 0 is the nearest; the spot to stand on, round the prey. */
        int rank = 99;
        double angle;
        double radius = 4;
        /** Told where to stand by a scene, whatever else is going on. */
        @Nullable Vec3 post;
        float postYaw;
        /** Caught by a strike: the ticks till it's his turn to go, and whose it was. */
        int doom;
        @Nullable LivingEntity by;
        /** Muster's note: how far from whom he's after, squared. */
        double far;

        Man(int id) {
            this.id = id;
        }

        abstract double x();

        abstract double y();

        abstract double z();

        final double off(Vec3 at) {
            double dx = this.x() - at.x, dy = this.y() - at.y, dz = this.z() - at.z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    static final class Fighter extends Man {
        final CityPerson body;
        final boolean axe;
        /** Building his way up: 1 on his way to the foot of it, 2 on top of what he's built. */
        int climb;
        int tap;
        int cooldown;
        int lost;
        /** Off the ground: thrown by a blow, a mace or a blast. */
        boolean air;
        double vy;
        int guardFor;
        /** How far off the floor a jump has him, and how long he's been in it (-1: not). */
        double lift;
        int jump = -1;
        /** Ticks left of stepping back from a blow, and of an apple. */
        int back;
        int eat;
        boolean ate;
        /** In the air of his own accord, and which way; on level ground so long; till his next wind charge. */
        boolean leap;
        double leapX, leapZ;
        int level, gust, stuck;
        ItemStack held = ItemStack.EMPTY;

        Fighter(CityPerson body, int id, boolean axe) {
            super(id);
            this.body = body;
            this.axe = axe;
        }

        @Override
        double x() {
            return this.body.getX();
        }

        @Override
        double y() {
            return this.body.getY();
        }

        @Override
        double z() {
            return this.body.getZ();
        }
    }

    private static final EquipmentSlot[] WORN = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND};

    final Orders orders = new Orders();
    final Ground ground = new Ground();
    final List<Fighter> men = new ArrayList<>();
    /** How many different faces a great army has: the far ones are drawn from one sheet of them. */
    static final int FACES = 120;
    /** The far ones, if this army has any. */
    final Extras extras = new Extras(this);
    /** The most real fighters at once; the rest are extras. */
    int real = Integer.MAX_VALUE;
    /** What its ground's been through, where explosions break it. */
    @Nullable Scars scars;
    /** What they may build and break to get at somebody out of reach, where they may. */
    @Nullable Works works;
    private int aloft;
    /** Somewhere a scene looks closely: they're real there too. */
    @Nullable Vec3 focus;
    /** Where a scene wants nobody but those it's placed, and how far round. */
    private @Nullable Vec3 stage;
    private double wide;
    private ItemStack[] kit = new ItemStack[0];
    private boolean changed;
    /** Whom a scene has them all go for, wherever the unseen player is. */
    @Nullable LivingEntity decoy;
    /** Fell so far, whoever did it. */
    int fallen;
    /** Told of each that falls, before its body goes. */
    @Nullable Consumer<Fighter> onFall;
    /** The names and skins they take, one after another: nobody looks like anybody else. */
    private int nextSkin;
    private int nextId;
    private int tick;
    private final List<LivingEntity> hunted = new ArrayList<>();
    private final List<Ground.Flow> flows = new ArrayList<>();
    /** A coarse grid of who stands where, for keeping apart. */
    private static final int GRID = 64;
    private final int[] head = new int[GRID * GRID];
    private int[] next = new int[256];

    {
        Arrays.fill(this.head, -1);
    }
    long spent;
    /** In netherite: the second round's. */
    boolean great;
    /** How high a side they get up, in the open: a jump, a block under them, another. */
    static final double CLIMB = 4.2;

    private int lastGust;

    /** Somebody's wind charge going off. */
    void gusts(ServerLevel level, double x, double y, double z) {
        if (this.tick - this.lastGust >= 5 || this.tick < this.lastGust) {
            this.lastGust = this.tick;
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.GUST_EMITTER_SMALL, x, y + 0.3, z, 1, 0, 0, 0, 0);
            level.playSound(null, x, y, z, SoundEvents.WIND_CHARGE_BURST.value(), SoundSource.HOSTILE, 0.7F, 1.0F);
        }
    }

    /** The speed that takes anyone so many blocks up. */
    static double up(double high) {
        for (double speed = 0.42;; speed += 0.05) {
            double y = 0;
            for (double v = speed; v > 0; v = (v - 0.08) * 0.98) {
                y += v;
            }
            if (y >= high || speed > 3) {
                return speed;
            }
        }
    }

    /** Side to side, in blocks: nobody stands still in a fight, and no two go together. */
    static double strafe(int id, double t) {
        return 1.5 * Math.sin(t * (0.075 + id % 7 * 0.008) + id * 2.399) + 0.9 * Math.sin(t * (0.031 + id % 5 * 0.004) + id * 1.37);
    }

    /** Anything from a half less to a half more, always the same for the same man. */
    private static double loose(int seed) {
        seed ^= seed >>> 15;
        seed *= 0x2C1B3C6D;
        return ((seed ^ seed >>> 13) & 1023) / 1023.0 - 0.5;
    }

    /** In and out of reach. */
    static double lunge(int id, double t) {
        return 0.9 * Math.sin(t * (0.055 + id % 6 * 0.007) + id * 0.77);
    }

    Army(int firstSkin) {
        this.nextSkin = firstSkin;
    }

    int standing() {
        return this.men.size() + this.extras.living();
    }

    int age() {
        return this.tick;
    }

    /** Everyone on his feet, near or far. */
    List<Man> everyone() {
        List<Man> all = new ArrayList<>(this.men);
        for (Extras.Extra one : this.extras.all) {
            if (one.dying == 0) {
                all.add(one);
            }
        }
        return all;
    }

    /** One more, as cheaply as can be: real once anybody's near him. */
    @Nullable Man enlist(ServerLevel level, Vec3 at, float yaw, ItemStack[] kit) {
        this.kit = kit;
        double floor = this.ground.column(level, Mth.floor(at.x), Mth.floor(at.z));
        if (Double.isNaN(floor)) {
            return null;
        }
        Extras.Extra one = this.extras.add(level, this.nextId, this.nextSkin, at.x, floor, at.z, yaw);
        if (one != null) {
            this.nextId++;
            this.nextSkin++;
            one.angle = level.getRandom().nextDouble() * Mth.TWO_PI;
        }
        return one;
    }

    private void rise(ServerLevel level, Extras.Extra one) {
        this.extras.take(one);
        Fighter man = this.add(level, new Vec3(one.x, one.y, one.z), one.yaw, this.kit, one.name, one.id);
        man.prey = one.prey;
        man.rank = one.rank;
        man.angle = one.angle;
        man.radius = one.radius;
        man.post = one.post;
        man.postYaw = one.postYaw;
        man.doom = one.doom;
        man.by = one.by;
        man.jump = one.hop ? (this.tick + one.id * 7) % 12 : -1;
        this.changed = true;
    }

    private boolean fade(ServerLevel level, Fighter man) {
        Extras.Extra one = this.extras.add(level, man.id, man.body.index, man.x(), man.y() - man.lift, man.z(), man.body.getYRot());
        if (one == null) {
            return false;
        }
        one.prey = man.prey;
        one.rank = man.rank;
        one.angle = man.angle;
        one.radius = man.radius;
        one.post = man.post;
        one.postYaw = man.postYaw;
        one.doom = man.doom;
        one.by = man.by;
        man.body.discard();
        this.men.remove(man);
        this.changed = true;
        return true;
    }

    /** Clears a scene's ground: whoever's on it without a place there is outside it from now, and stays out. */
    void stage(ServerLevel level, Vec3 at, double radius) {
        this.stage = at;
        this.wide = radius;
        for (Man man : this.everyone()) {
            double dx = man.x() - at.x, dz = man.z() - at.z, d = Math.hypot(dx, dz);
            if (man.post != null || d > radius) {
                continue;
            }
            double a = d < 0.1 ? this.dice.nextDouble() * Mth.TWO_PI : Math.atan2(dz, dx), out = radius + this.dice.nextDouble() * 9;
            double x = at.x + Math.cos(a) * out, z = at.z + Math.sin(a) * out, floor = this.ground.column(level, Mth.floor(x), Mth.floor(z));
            if (Double.isNaN(floor)) {
                continue;
            }
            if (man instanceof Extras.Extra one) {
                one.x = x;
                one.y = floor;
                one.z = z;
            } else if (man instanceof Fighter real) {
                real.body.teleportTo(x, floor, z);
            }
        }
        this.changed = true;
    }

    void unstage() {
        this.stage = null;
    }

    private boolean onStage(double x, double z) {
        Vec3 at = this.stage;
        return at != null && (x - at.x) * (x - at.x) + (z - at.z) * (z - at.z) < this.wide * this.wide;
    }

    /** Him, real if he wasn't. */
    Man real(ServerLevel level, Man man) {
        if (man instanceof Extras.Extra one && one.dying == 0 && !one.plunge) {
            this.rise(level, one);
            return this.men.get(this.men.size() - 1);
        }
        return man;
    }

    /**
     * Who's real: whoever stands nearest the player and the heroes. A few change a tick, and anyone the
     * player could reach at once.
     */
    private void cast(ServerLevel level, ServerPlayer player, boolean busy) {
        if (this.extras.all.isEmpty() && this.men.size() <= this.real) {
            return;
        }
        int rises = 0;
        Vec3 me = player.position();
        List<Extras.Extra> near = new ArrayList<>();
        for (Extras.Extra one : this.extras.all) {
            if (one.dying == 0 && !one.air) {
                double close = one.off(me) * 0.6;
                for (LivingEntity hero : this.hunted) {
                    if (hero != player) {
                        close = Math.min(close, one.off(hero.position()) * 1.7);
                    }
                }
                if (this.focus != null) {
                    close = Math.min(close, one.off(this.focus) * 0.5);
                }
                one.far = close;
                if (close < 15 * 15 && !one.plunge && !one.air) {
                    near.add(one);
                }
            }
        }
        near.sort(Comparator.comparingDouble(one -> one.far));
        for (Extras.Extra one : near) {
            boolean reach = one.far < 5.5 * 5.5;
            if (rises >= (reach ? 6 : 4) || this.men.size() >= this.real + (reach ? 24 : 0)) {
                break;
            }
            this.rise(level, one);
            rises++;
        }
        // Too many: the farthest goes back among the far ones, if he's nowhere near anyone.
        for (int fades = 0; fades < 5; fades++) {
            boolean over = this.men.size() > this.real - 8;
            Fighter off = null;
            double most = over ? 9 * 9 : 26 * 26;
            for (Fighter man : this.men) {
                if (man.air || man.body.hurtTime > 0 || man.body.isDeadOrDying()) {
                    continue;
                }
                double close = man.off(me) * 0.6;
                for (LivingEntity hero : this.hunted) {
                    if (hero != player) {
                        close = Math.min(close, man.off(hero.position()) * 1.7);
                    }
                }
                if (this.focus != null) {
                    close = Math.min(close, man.off(this.focus) * 0.5);
                }
                if (close > most) {
                    most = close;
                    off = man;
                }
            }
            if (off == null || !this.fade(level, off)) {
                break;
            }
        }
    }

    /** One more, on this spot. {@code kit}: helmet to boots, sword, axe, shield (any may be empty). */
    @Nullable Fighter add(ServerLevel level, Vec3 at, float yaw, ItemStack[] kit) {
        double floor = this.ground.under(level, Mth.floor(at.x), Mth.floor(at.y + 0.3), Mth.floor(at.z));
        if (Double.isNaN(floor)) {
            return null;
        }
        return this.add(level, new Vec3(at.x, floor, at.z), yaw, kit, this.nextSkin++, this.nextId++);
    }

    private Fighter add(ServerLevel level, Vec3 at, float yaw, ItemStack[] kit, int skin, int id) {
        CityPerson body = new CityPerson(level, CityPerson.Kind.SOLDIER, skin, this);
        Mission.introduce(body, Skins.people(this.real == Integer.MAX_VALUE ? skin : skin % FACES));
        body.setCustomName(Component.literal(Skins.name(skin)));
        boolean axe = !kit[5].isEmpty() && id % 6 == 5;
        if (this.great) {
            // Potions, all of them: there's only what they wear to see.
            body.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.INVISIBILITY, -1, 0, true, false, false));
            body.setInvisible(true);
        }
        for (int slot = 0; slot < 5; slot++) {
            body.setItemSlot(WORN[slot], kit[slot == 4 && axe ? 5 : slot].copy());
        }
        body.setItemSlot(EquipmentSlot.OFFHAND, kit[6].copy());
        body.setPos(at.x, at.y, at.z);
        body.setYRot(yaw);
        body.setYHeadRot(yaw);
        body.setYBodyRot(yaw);
        body.setOnGround(true);
        level.addFreshEntity(body);
        Fighter man = new Fighter(body, id, axe);
        man.cooldown = 8 + level.getRandom().nextInt(20);
        man.angle = level.getRandom().nextDouble() * Mth.TWO_PI;
        this.men.add(man);
        return man;
    }

    void clear() {
        this.men.forEach(man -> man.body.discard());
        this.men.clear();
        this.extras.clear();
        this.laid.clear();
        Arrays.fill(this.head, -1);
        this.flows.forEach(Ground.Flow::clear);
        this.fallen = 0;
        this.great = false;
    }

    // The watcher: the player's blows always count.

    @Override
    public boolean struck(CityPerson person, ServerPlayer by) {
        return true;
    }

    @Override
    public void used(CityPerson person, ServerPlayer by) {}

    // Each tick.

    /** Moves and fights. {@code busy}: nobody strikes (a scene is on). Returns how many fell this tick. */
    int tick(ServerLevel level, ServerPlayer player, List<Hero> allies, boolean busy) {
        long began = System.nanoTime();
        this.tick++;
        int fell = 0;
        for (int i = this.men.size() - 1; i >= 0; i--) {
            Fighter man = this.men.get(i);
            if (man.doom > 0 && --man.doom == 0 && !man.body.isDeadOrDying()) {
                this.burst(level, man);
                man.body.damageCooldownTime = 0;
                man.body.hurtServer(level, level.damageSources().explosion(null, man.by), 2000.0F);
            }
            if (man.body.isRemoved() || man.body.isDeadOrDying()) {
                this.men.remove(i);
                this.fallen++;
                fell++;
                this.tellOf(man);
                if (this.onFall != null) {
                    this.onFall.accept(man);
                }
            }
        }
        this.extras.tick(level, this.tick);
        this.extras.tell(player, this.tick, this.changed);
        this.changed = false;
        if (this.standing() == 0) {
            return fell;
        }
        this.hunted.clear();
        if (this.decoy != null) {
            this.hunted.add(this.decoy);
        } else if (!player.isDeadOrDying()) {
            this.hunted.add(player);
        }
        for (Hero ally : allies) {
            if (ally.isAlive() && ally.hunted()) {
                this.hunted.add(ally);
            }
        }
        if (this.hunted.isEmpty()) {
            return fell;
        }
        while (this.flows.size() < this.hunted.size()) {
            this.flows.add(new Ground.Flow(this.ground, 9000));
        }
        if (!this.orders.open) {
            Ground.Flow flow = this.flows.get(this.tick % this.hunted.size());
            flow.tick(level, this.hunted.get(this.tick % this.hunted.size()).blockPosition());
        }
        if (this.tick % 10 == 1) {
            this.muster(level, player);
        }
        if (this.standing() < 5000 || (this.tick & 1) == 0) {
            this.cast(level, player, busy);
        }
        if (this.works != null && !busy) {
            this.build(level, player, this.works);
        }
        this.lay();
        for (int i = 0; i < this.men.size(); i++) {
            Fighter man = this.men.get(i);
            this.act(level, player, man, i, busy);
        }
        this.spent += System.nanoTime() - began;
        return fell;
    }

    /** One of the far ones is down: the same words, the same cry. */
    void fell(Extras.Extra one, @Nullable LivingEntity by, boolean landed) {
        if (one.dying > 0) {
            return;
        }
        this.extras.kill(one);
        this.fallen++;
        this.changed = true;
        Fallen.announce(Skins.name(one.name), landed ? by == null ? "fell from a high place" : "was doomed to fall by" : by == null ? "blew up" : "was blown up by", by == null ? "" : by.getName().getString(), new Vec3(one.x, one.y, one.z));
    }

    private int burst;

    /** The last of a strike's TNT, going off under whoever it's for. */
    void burst(ServerLevel level, Man man) {
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION, true, true, man.x(), man.y() + 0.6, man.z(), 1, 0, 0, 0, 0);
        if (this.tick >= this.burst || this.tick < this.burst - 8) {
            this.burst = this.tick + 4;
            level.playSound(null, man.x(), man.y(), man.z(), net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(), net.minecraft.sounds.SoundSource.BLOCKS, 3.0F,
                    0.8F + level.getRandom().nextFloat() * 0.3F);
        }
    }

    /** Gone, without a word (nobody sees him go). */
    void remove(Man man) {
        if (man instanceof Extras.Extra one) {
            this.extras.take(one);
        } else if (man instanceof Fighter real) {
            real.body.discard();
            this.men.remove(real);
        }
        this.changed = true;
    }

    /** How many are only waiting their turn to go. */
    int doomed() {
        int many = 0;
        for (Man man : this.everyone()) {
            many += man.doom > 0 || man instanceof Extras.Extra one && one.plunge ? 1 : 0;
        }
        return many;
    }

    private void tellOf(Fighter man) {
        Fallen.tell(Skins.name(man.body.index), man.body);
    }

    /** Who goes after whom, and everyone's place in the ranks. */
    private void muster(ServerLevel level, ServerPlayer player) {
        if (this.orders.scatter && this.standing() > 1500 && this.tick % (this.standing() > 5000 ? 30 : 20) != 1) {
            return;
        }
        if (this.orders.scatter) {
            this.close(level, player);
            return;
        }
        int n = this.hunted.size();
        int[] load = new int[n];
        int[] most = new int[n];
        for (int k = 0; k < n; k++) {
            boolean own = this.hunted.get(k) == player;
            double share = n == 1 ? 1 : own ? this.orders.playerShare : (1 - this.orders.playerShare) / (n - 1);
            most[k] = (int) Math.ceil(this.standing() * share) + 1;
        }
        List<List<Man>> packs = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            packs.add(new ArrayList<>());
        }
        for (Man man : this.everyone()) {
            int best = 0;
            double bestCost = Double.MAX_VALUE;
            for (int k = 0; k < n; k++) {
                LivingEntity one = this.hunted.get(k);
                double cost = Math.sqrt(man.off(one.position())) + (load[k] >= most[k] ? 60 : 0) - (man.prey == one ? 6 : 0);
                if (cost < bestCost) {
                    bestCost = cost;
                    best = k;
                }
            }
            load[best]++;
            man.prey = this.hunted.get(best);
            man.far = man.off(man.prey.position()) + (man.rank < this.orders.engaged ? -2 : 0);
            packs.get(best).add(man);
        }
        for (int k = 0; k < n; k++) {
            LivingEntity one = this.hunted.get(k);
            List<Man> pack = packs.get(k);
            pack.sort(Comparator.comparingDouble(man -> man.far));
            int from = 0, ring = 0;
            double radius = 3.1;
            while (from < pack.size()) {
                int places;
                if (ring == 0) {
                    places = this.orders.engaged;
                } else {
                    // Looser the farther out they stand.
                    radius += (radius < 12 ? 1.75 : 2.3) * this.orders.room;
                    places = Math.max(3, (int) (Mth.TWO_PI * radius / ((radius < 12 ? 1.55 : 2.1) * this.orders.room)));
                }
                int to = Math.min(pack.size(), from + places);
                this.ring(one, pack.subList(from, to), from, Math.max(ring == 0 ? 2.3 : radius, this.orders.hold + ring * 1.6));
                from = to;
                ring++;
            }
        }
    }

    /**
     * Open ground: a few press each one hunted, and everybody else closes in behind them in ranks, row upon
     * row round whoever's nearest, each with room of his own and his eyes on him. A row's places are only
     * where there's floor to stand on, and never nearer someone else who's hunted (those are his ranks').
     */
    private void close(ServerLevel level, ServerPlayer player) {
        int n = this.hunted.size();
        List<List<Man>> packs = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            packs.add(new ArrayList<>());
        }
        for (Man man : this.everyone()) {
            int best = 0;
            double near = Double.MAX_VALUE;
            for (int k = 0; k < n; k++) {
                double d = man.off(this.hunted.get(k).position());
                if (d < near) {
                    near = d;
                    best = k;
                }
            }
            man.prey = this.hunted.get(best);
            man.far = near + (man.rank < this.orders.engaged ? -3 : 0);
            packs.get(best).add(man);
        }
        double[] turns = new double[1024];
        for (int k = 0; k < n; k++) {
            LivingEntity one = this.hunted.get(k);
            List<Man> pack = packs.get(k);
            pack.sort(Comparator.comparingDouble(man -> man.far));
            double x = one.getX(), z = one.getZ();
            int press = this.onStage(x, z) ? 0 : one == player ? this.orders.engaged : 3, i = 0;
            for (; i < Math.min(press, pack.size()) && pack.get(i).far < 20 * 20; i++) {
                Man man = pack.get(i);
                man.rank = i;
                man.radius = 2.2;
                man.angle = Math.atan2(man.z() - z, man.x() - x) + (i - press / 2) * 0.12;
            }
            // The rows are cut where the wall is, or behind him, so nobody has to run all the way round.
            double cut = Math.atan2(z - Council.MIDDLE.z, x - Council.MIDDLE.x);
            int row = 0;
            boolean tight = this.standing() > 5000;
            for (double r = 5.5; i < pack.size() && r < 250; r += tight ? 2.0 : 2.5, row++) {
                int round = Math.min(turns.length, (int) (Mth.TWO_PI * r / (tight ? 1.9 : 2.2))), places = 0;
                for (int j = 0; j < round; j++) {
                    double turn = (j + (row & 1) * 0.5) * Mth.TWO_PI / round, px = x + Math.cos(cut + turn) * r, pz = z + Math.sin(cut + turn) * r;
                    if (this.onStage(px, pz) || !Bounds.in(px, pz) || Double.isNaN(this.ground.column(level, Mth.floor(px), Mth.floor(pz)))) {
                        continue;
                    }
                    boolean his = true;
                    for (int o = 0; o < n && his; o++) {
                        LivingEntity other = this.hunted.get(o);
                        double ox = other.getX() - px, oz = other.getZ() - pz;
                        his = o == k || ox * ox + oz * oz >= r * r;
                    }
                    if (his) {
                        turns[places++] = turn;
                    }
                }
                int many = Math.min(places, pack.size() - i);
                if (many == 0) {
                    continue;
                }
                List<Man> line = pack.subList(i, i + many);
                line.sort(Comparator.comparingDouble(man -> Mth.positiveModulo(Math.atan2(man.z() - z, man.x() - x) - cut, Mth.TWO_PI)));
                for (int m = 0; m < many; m++) {
                    Man man = line.get(m);
                    man.rank = 20 + Math.min(row, 60);
                    // No ranks: each a step or so out of line, his own way.
                    man.radius = r + (tight ? 2.0 : 2.5) * loose(man.id * 0x9E3779B9);
                    man.angle = cut + turns[(int) ((long) m * places / many)] + 1.9 * loose(man.id * 0x85EBCA6B) / r;
                }
                i += many;
            }
            for (; i < pack.size(); i++) {
                // No room left anywhere: where he is.
                Man man = pack.get(i);
                man.rank = 99;
                man.radius = Math.hypot(man.x() - x, man.z() - z);
                man.angle = Math.atan2(man.z() - z, man.x() - x);
            }
        }
    }

    private final RandomSource dice = RandomSource.create();

    /** Spreads a ring evenly, each to the place nearest the way it already stands. */
    private void ring(LivingEntity round, List<Man> ring, int rank, double radius) {
        Man[] order = ring.toArray(new Man[0]);
        double[] at = new double[order.length];
        for (int i = 0; i < order.length; i++) {
            at[i] = Math.atan2(order[i].z() - round.getZ(), order[i].x() - round.getX());
        }
        Integer[] by = new Integer[order.length];
        Arrays.setAll(by, i -> i);
        Arrays.sort(by, Comparator.comparingDouble(i -> at[i]));
        // The turn that asks the least walking of everyone.
        double sx = 0, sz = 0;
        for (int i = 0; i < by.length; i++) {
            double off = at[by[i]] - i * Mth.TWO_PI / by.length;
            sx += Math.cos(off);
            sz += Math.sin(off);
        }
        double turn = Math.atan2(sz, sx) + (this.orders.turning ? 0.05 * ((rank / 7) % 2 == 0 ? 1 : -1) : 0);
        for (int i = 0; i < by.length; i++) {
            Man man = order[by[i]];
            man.rank = rank + i;
            man.angle = turn + i * Mth.TWO_PI / by.length;
            man.radius = radius;
        }
    }

    private static int cell(double x, double z) {
        return (Mth.floor(z / 1.5) & GRID - 1) * GRID + (Mth.floor(x / 1.5) & GRID - 1);
    }

    /** Who's where: the real ones first, then the far ones. */
    private final List<Man> laid = new ArrayList<>();

    private void lay() {
        Arrays.fill(this.head, -1);
        this.laid.clear();
        this.laid.addAll(this.men);
        for (Extras.Extra one : this.extras.all) {
            if (one.dying == 0) {
                this.laid.add(one);
            }
        }
        if (this.next.length < this.laid.size()) {
            this.next = new int[this.laid.size() * 2];
        }
        for (int i = 0; i < this.laid.size(); i++) {
            Man man = this.laid.get(i);
            int cell = cell(man.x(), man.z());
            this.next[i] = this.head[cell];
            this.head[cell] = i;
        }
    }

    private final double[] push = new double[2];

    /** Which way to give room to whoever's too close. */
    double[] room(double x, double z, Man own) {
        this.push[0] = 0;
        this.push[1] = 0;
        for (int cx = -1; cx <= 1; cx++) {
            for (int cz = -1; cz <= 1; cz++) {
                for (int j = this.head[cell(x + cx * 1.5, z + cz * 1.5)]; j >= 0; j = this.next[j]) {
                    Man other = this.laid.get(j);
                    if (other == own) {
                        continue;
                    }
                    double ox = x - other.x(), oz = z - other.z();
                    double d2 = ox * ox + oz * oz;
                    double keep = this.orders.room > 1 ? 2.9 : 1.3;
                    if (d2 < keep && d2 > 1.0E-4) {
                        double push = Math.min(0.35, (keep - d2) * 0.12) / Math.sqrt(d2);
                        this.push[0] += ox * push;
                        this.push[1] += oz * push;
                    }
                }
            }
        }
        return this.push;
    }

    private void act(ServerLevel level, ServerPlayer player, Fighter man, int index, boolean busy) {
        CityPerson body = man.body;
        Vec3 me = body.position().subtract(0, man.lift, 0);
        // Thrown: flies as anything does, and lands.
        Vec3 thrown = body.getDeltaMovement();
        if (thrown.y > 0.05) {
            man.air = true;
            man.leap = false;
            man.vy = Math.min(thrown.y, 1.4);
            body.setDeltaMovement(thrown.x, 0, thrown.z);
            thrown = body.getDeltaMovement();
        }
        if (man.air && man.lift > 0) {
            me = body.position();
            man.lift = 0;
            man.jump = -1;
        }
        if (man.air) {
            this.fly(level, man, me, thrown);
            return;
        }
        if (man.climb == 2) {
            // On his own pillar: nowhere to walk, only to strike.
            body.setDeltaMovement(Vec3.ZERO);
            float to = (float) (Mth.atan2(player.getZ() - me.z, player.getX() - me.x) * Mth.RAD_TO_DEG) - 90.0F;
            body.setYRot(to);
            body.setYHeadRot(to);
            if (--man.cooldown <= 0 && !busy && Math.abs(player.getY() - me.y) < 2) {
                this.strike(level, player, man, player);
            }
            return;
        }
        LivingEntity prey = man.prey;
        if (prey == null) {
            return;
        }
        double toPlayer = me.distanceToSqr(player.position());
        // Far off, half as often and twice as far: nobody can tell, and it halves the cost.
        double step = 1;
        if (toPlayer > 42 * 42) {
            if ((this.tick + index & 1) == 0) {
                return;
            }
            step = 2;
        }
        double dx = prey.getX() - me.x, dz = prey.getZ() - me.z;
        double flat = Math.hypot(dx, dz);
        boolean front = man.rank < (this.orders.scatter ? 12 : this.orders.engaged) && this.orders.hold == 0;
        Vec3 want;
        double speed = this.orders.speed;
        boolean walking = true;
        Vec3 post = man.post;
        if (post != null) {
            want = new Vec3(post.x - me.x, 0, post.z - me.z);
            speed = want.horizontalDistance() > 2.4 ? 0.29 : 0.2;
        } else {
            boolean level0 = Math.abs(prey.getY() - me.y) < 3.2;
            double t = this.tick, round = man.radius + lunge(man.id, t) * (front ? 0.7 : 1), angle = man.angle + strafe(man.id, t) / Math.max(3, man.radius);
            if (man.back > 0) {
                man.back--;
                round += 2.4;
            }
            if (man.eat > 0) {
                round += 9;
            }
            double goalX = prey.getX() + Math.cos(angle) * round - me.x, goalZ = prey.getZ() + Math.sin(angle) * round - me.z;
            boolean near = flat < man.radius + 7 && level0;
            Ground.Flow flow = this.orders.open ? null : this.flows.get(Math.max(0, this.hunted.indexOf(prey)));
            boolean placeOpen = near && !Double.isNaN(this.ground.under(level, Mth.floor(me.x + goalX), Mth.floor(prey.getY() + 0.5), Mth.floor(me.z + goalZ)));
            if (this.orders.open || (placeOpen && body.hasLineOfSight(prey))) {
                want = new Vec3(goalX, 0, goalZ);
            } else {
                // Through a hall or round a corner: along the shared map, each rank a little behind the last.
                Vec3 way = flow == null || !flow.ready() ? null : flow.way(me, false);
                double behind = 1.9 + (front ? 0 : 1.6 * this.orders.room + (man.rank - this.orders.engaged) / (this.orders.room > 1 ? 2 : 3) * 1.7 * this.orders.room);
                if (flat < behind && level0) {
                    want = flat < behind - 1.2 ? new Vec3(-dx, 0, -dz) : Vec3.ZERO;
                    speed = 0.12;
                } else if (way != null) {
                    want = way;
                    man.lost = 0;
                } else {
                    want = new Vec3(dx, 0, dz);
                    man.lost++;
                }
            }
        }
        double length = want.horizontalDistance();
        if (length < (post != null ? 0.15 : 0.45)) {
            walking = false;
        }
        double run = Math.min(speed * step, length);
        if (!front && post == null && man.rank != 99 && flat < man.radius + 3 && length < 3) {
            run = Math.min(run, (man.eat > 0 ? 0.1 : 0.19) * step); // in among them: side to side, not a sprint
        }
        double wx = walking ? want.x / length * run : 0, wz = walking ? want.z / length * run : 0;
        // Room between them.
        if (post == null || length > 0.6) {
            double[] room = this.room(me.x, me.z, man);
            wx += room[0];
            wz += room[1];
        }
        if (thrown.x * thrown.x + thrown.z * thrown.z > 1.0E-5) {
            wx += thrown.x;
            wz += thrown.z;
            body.setDeltaMovement(thrown.x * 0.6, 0, thrown.z * 0.6);
        }
        double x = me.x, z = me.z;
        int cy = Mth.floor(me.y + 0.55);
        double floor = me.y;
        if (this.orders.open) {
            double[] to = this.step(level, man, me, wx, wz, (int) step);
            if (to == null) {
                return;
            }
            x = to[0];
            floor = to[1];
            z = to[2];
        } else if (wx * wx + wz * wz > 1.0E-6) {
            floor = this.floor(level, Mth.floor(x + wx), cy, Mth.floor(z + wz));
            if (!Double.isNaN(floor)) {
                x += wx;
                z += wz;
            } else {
                floor = this.floor(level, Mth.floor(x + wx), cy, Mth.floor(z));
                if (!Double.isNaN(floor)) {
                    x += wx;
                } else {
                    floor = this.floor(level, Mth.floor(x), cy, Mth.floor(z + wz));
                    if (!Double.isNaN(floor)) {
                        z += wz;
                    } else {
                        floor = this.floor(level, Mth.floor(x), cy, Mth.floor(z));
                        man.lost++;
                    }
                }
            }
        }
        double y = Double.isNaN(floor) ? me.y : this.orders.open ? floor : Mth.clamp(floor, me.y - 0.6, me.y + 0.45);
        boolean sprint = walking && run > 0.2 * step;
        this.jump(level, man, prey, sprint && length > 4.5 && post == null && (!this.orders.open || man.level > 8), front && !busy, (int) step);
        y += man.lift;
        if (x != me.x || y != me.y + man.lift || z != me.z || man.jump >= 0) {
            body.setPos(x, y, z);
            body.setOnGround(man.lift == 0);
        }
        body.setSprinting(sprint);
        if (this.eats(level, man, front)) {
            float away = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
            body.setYRot(Mth.approachDegrees(body.getYRot(), away, 30));
            body.setYHeadRot(body.getYRot());
            return;
        }
        boolean ahead = walking && post == null && (this.orders.scatter && man.rank == 99 || sprint && length > 9);
        float yaw = post != null && !walking ? man.postYaw : (float) (Mth.atan2(ahead ? wz : dz, ahead ? wx : dx) * Mth.RAD_TO_DEG) - 90.0F;
        float turned = Mth.approachDegrees(body.getYRot(), yaw, 30);
        body.setYRot(turned);
        body.setYHeadRot(turned);
        // Shields up in the ranks, down to strike.
        boolean roaming = this.orders.scatter && man.rank == 99;
        boolean guard = post == null && !front && !roaming && (!this.orders.scatter || man.id % 3 != 0) && flat < man.radius + 3 && toPlayer < 30 * 30;
        if (guard != body.isUsingItem() && (guard ? --man.guardFor <= 0 : true)) {
            if (guard) {
                if (body.getOffhandItem().getUseAnimation() == ItemUseAnimation.BLOCK) {
                    body.startUsingItem(InteractionHand.OFF_HAND);
                }
                man.guardFor = 15;
            } else {
                body.stopUsingItem();
            }
        }
        if (--man.cooldown > 0 || busy || !front) {
            return;
        }
        this.strike(level, player, man, prey);
    }

    /** A player's jump, tick by tick: 1.25 up and down again in twelve. */
    private static final double[] JUMP = {0.42, 0.75, 1.0, 1.17, 1.25, 1.25, 1.17, 1.02, 0.79, 0.49, 0.12, 0};

    /** Sprinting, he jumps as he goes; in reach, he jumps so as to come down as he strikes. */
    private void jump(ServerLevel level, Fighter man, LivingEntity prey, boolean sprint, boolean front, int step) {
        if (man.jump < 0) {
            boolean go = sprint ? man.id % 9 != 0 || this.tick / 50 % 2 == 0
                    : front ? man.cooldown == 8 && man.id % 4 != 3 && man.off(prey.position()) < 25 : Math.floorMod(this.tick + man.id * 37, 100) < step;
            if (!go || man.eat > 0 || man.climb != 0) {
                man.lift = 0;
                return;
            }
        }
        man.jump += step;
        if (man.jump >= JUMP.length) {
            man.jump = -1;
            man.lift = 0;
        } else {
            net.minecraft.core.BlockPos head = net.minecraft.core.BlockPos.containing(man.x(), man.y() - man.lift + 2 + JUMP[man.jump], man.z());
            man.lift = GridPath.open(level, head) ? JUMP[man.jump] : 0;
        }
    }

    /** Badly hurt: back out of it, an apple, and in again. Once each, and not everybody. */
    private boolean eats(ServerLevel level, Fighter man, boolean front) {
        CityPerson body = man.body;
        if (man.eat == 0) {
            if (man.ate || man.id % 3 != 0 || !this.orders.scatter && !this.orders.brave || body.getHealth() > body.getMaxHealth() * 0.5F || man.doom > 0) {
                return false;
            }
            man.ate = true;
            man.eat = 44;
            man.held = body.getMainHandItem();
            body.stopUsingItem();
            body.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(net.minecraft.world.item.Items.GOLDEN_APPLE));
            return true;
        }
        man.eat--;
        if (man.eat == 33) {
            body.startUsingItem(InteractionHand.MAIN_HAND);
        }
        if (man.eat == 1) {
            body.stopUsingItem();
            body.setItemSlot(EquipmentSlot.MAINHAND, man.held);
            body.heal(8);
            level.playSound(null, body.blockPosition(), SoundEvents.PLAYER_BURP, SoundSource.HOSTILE, 0.6F, 1.0F);
        }
        return true;
    }

    /**
     * Somebody up a lamp post, on a roof or behind a wall: the nearest few pile blocks under themselves, a block
     * every few ticks, till they're level; whoever can't get through breaks what's in his way.
     */
    private void build(ServerLevel level, ServerPlayer player, Works with) {
        Vec3 up = player.position();
        boolean reached = false, under = false;
        for (Fighter man : this.men) {
            double flat = Math.hypot(man.x() - up.x, man.z() - up.z), dy = up.y - man.y();
            reached |= man.climb != 2 && flat < 4 && Math.abs(dy) < 1.6;
            under |= flat < 14 && dy > 2.2;
        }
        this.aloft = player.onGround() && under && !reached ? this.aloft + 1 : Math.max(0, this.aloft - 1);
        int climbing = 0;
        for (Fighter man : this.men) {
            if (man.climb == 0) {
                continue;
            }
            Vec3 spot = man.post;
            if (spot == null || Math.hypot(spot.x - up.x, spot.z - up.z) > 4.2 || up.y < man.y() - 2.4 || man.climb == 1 && ++man.tap > 160) {
                // Gone again: down he comes.
                man.climb = 0;
                man.post = null;
                man.air = true;
                man.vy = 0;
                continue;
            }
            climbing++;
            if (man.climb == 1) {
                if (Math.hypot(spot.x - man.x(), spot.z - man.z()) < 0.7) {
                    man.climb = 2;
                    man.tap = 0;
                    man.body.setPos(spot.x, man.y(), spot.z);
                    man.body.stopUsingItem();
                }
                continue;
            }
            if (man.y() < up.y - 0.4 && ++man.tap % 6 == 0) {
                net.minecraft.core.BlockPos feet = net.minecraft.core.BlockPos.containing(man.x(), man.y() + 0.01, man.z());
                if (!GridPath.open(level, feet.above(2))) {
                    if (man.tap % 12 == 0 && !with.smash(level, feet.above(2))) {
                        man.climb = 0;
                        man.post = null;
                    }
                } else {
                    man.body.setPos(man.x(), feet.getY() + 1, man.z());
                    with.place(level, feet);
                    this.ground.forget();
                }
                man.body.swing(InteractionHand.MAIN_HAND, man.body.getMainHandItem().getAttackAnimation(), false);
            }
        }
        if (this.aloft > 24 && climbing < 3 && this.tick % 12 == 0) {
            Fighter best = null;
            double near = 16 * 16;
            for (Fighter man : this.men) {
                double d = (man.x() - up.x) * (man.x() - up.x) + (man.z() - up.z) * (man.z() - up.z);
                if (man.climb == 0 && !man.air && d < near) {
                    near = d;
                    best = man;
                }
            }
            if (best != null) {
                // A foot of his own beside them, on the side he's coming from.
                double from = Math.atan2(best.z() - up.z, best.x() - up.x);
                for (int k = 0; k < 8; k++) {
                    double a = from + (k + 1) / 2 * (k % 2 == 0 ? 1 : -1) * Math.PI / 4;
                    int x = Mth.floor(up.x + Math.cos(a) * 1.9), z = Mth.floor(up.z + Math.sin(a) * 1.9);
                    double floor = this.ground.under(level, x, Mth.floor(best.y() + 0.5), z);
                    boolean taken = false;
                    for (Fighter man : this.men) {
                        Vec3 other = man.post;
                        taken |= man.climb > 0 && other != null && Mth.floor(other.x) == x && Mth.floor(other.z) == z;
                    }
                    if (!Double.isNaN(floor) && !taken) {
                        best.climb = 1;
                        best.tap = 0;
                        best.post = new Vec3(x + 0.5, floor, z + 0.5);
                        break;
                    }
                }
            }
        }
        // Shut in behind something: straight through it.
        if (this.tick % 9 == 0) {
            for (Fighter man : this.men) {
                double flat = Math.hypot(man.x() - up.x, man.z() - up.z);
                if (man.climb == 0 && !man.air && flat > 1.2 && flat < 9 && Math.abs(up.y - man.y()) < 2.2 && !man.body.hasLineOfSight(player) && man.rank < 6) {
                    double sx = (up.x - man.x()) / flat, sz = (up.z - man.z()) / flat;
                    for (double d = 0.8; d < flat; d += 0.5) {
                        net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.containing(man.x() + sx * d, man.y() + 1.2, man.z() + sz * d);
                        if (!GridPath.open(level, at)) {
                            if (d < 3 && with.smash(level, at) | with.smash(level, at.below())) {
                                man.body.swing(InteractionHand.MAIN_HAND, man.body.getMainHandItem().getAttackAnimation(), false);
                                this.ground.forget();
                            }
                            break;
                        }
                    }
                    break;
                }
            }
        }
    }

    private double flat(ServerLevel level, double x, double z) {
        return Bounds.in(x, z) ? this.ground.column(level, Mth.floor(x), Mth.floor(z)) : Double.NaN;
    }

    /** Off his feet by his own doing. */
    private void leap(Fighter man, Vec3 me, double wx, double wz, double up) {
        double fast = Math.max(1.0E-3, Math.hypot(wx, wz)), by = Mth.clamp(fast, 0.17, 0.28) / fast;
        man.air = true;
        man.leap = true;
        man.leapX = wx * by;
        man.leapZ = wz * by;
        man.vy = up;
        man.level = 0;
        man.jump = -1;
        man.body.setDeltaMovement(man.leapX, 0, man.leapZ);
        man.body.setPos(me.x, me.y + man.lift, me.z);
        man.lift = 0;
    }

    /** In the open, on his feet: up a step, a jump up a block, off an edge and down, and round what he can't get over. Null if he's left the ground. */
    private double @Nullable [] step(ServerLevel level, Fighter man, Vec3 me, double wx, double wz, int ticks) {
        double x = me.x, y = me.y, z = me.z, fast = Math.hypot(wx, wz);
        man.gust -= ticks;
        for (int t = 0; t < ticks; t++) {
            double dx = wx / ticks, dz = wz / ticks;
            if (fast < 1.0E-3) {
                double here = this.flat(level, x, z);
                if (!Double.isNaN(here) && here < y - 0.6) {
                    this.leap(man, me, 0, 0, 0);
                    return null;
                }
                man.level++;
                break;
            }
            double here = this.flat(level, x + dx, z + dz), ahead = this.flat(level, x + dx + wx / fast * 0.3, z + dz + wz / fast * 0.3);
            double rise = Double.isNaN(here) || Double.isNaN(ahead) ? 99 : Math.max(here, ahead) - y;
            if (rise <= 0.6) {
                x += dx;
                z += dz;
                man.stuck = Math.max(0, man.stuck - 1);
                if (here < y - 0.6) {
                    this.leap(man, new Vec3(x, y, z), wx / ticks, wz / ticks, here < y - 1.6 ? 0.36 : 0);
                    return null;
                }
                man.level = here == y ? man.level + 1 : 0;
                y = here;
                continue;
            }
            if (rise <= 1.25) {
                this.leap(man, new Vec3(x, y, z), wx / ticks, wz / ticks, 0.42);
                return null;
            }
            man.level = 0;
            if (++man.stuck > 14 + man.id % 13 && rise < 18 && man.gust <= 0) {
                man.stuck = 0;
                man.gust = 70;
                this.gusts(level, x, y, z);
                this.leap(man, new Vec3(x, y, z), wx / ticks, wz / ticks, up(rise + 0.6));
                return null;
            }
            for (int axis = 0; axis < 2; axis++) {
                boolean along = axis == 0 == Math.abs(wx) > Math.abs(wz);
                double tx = x + (along ? dx : 0), tz = z + (along ? 0 : dz), at = this.flat(level, tx, tz);
                double next = this.flat(level, tx + (along ? Math.signum(wx) * 0.3 : 0), tz + (along ? 0 : Math.signum(wz) * 0.3));
                if (Math.abs(at - y) <= 0.6 && Math.abs(next - y) <= 0.6) {
                    x = tx;
                    z = tz;
                    y = at;
                    break;
                }
            }
        }
        return new double[] {x, y, z};
    }

    /** The floor to step to: up to two and a half up a crater's side in the open, or as {@link Ground#under} has it. */
    private double floor(ServerLevel level, int x, int y, int z) {
        if (!this.orders.open) {
            return this.ground.under(level, x, y, z);
        }
        return this.ground.column(level, x, z);
    }

    private void fly(ServerLevel level, Fighter man, Vec3 me, Vec3 thrown) {
        if (man.leap) {
            thrown = new Vec3(man.leapX, 0, man.leapZ);
        }
        double x = me.x + thrown.x, z = me.z + thrown.z;
        int cy = Mth.floor(me.y + 0.55);
        if (this.orders.open) {
            // Into walls, never through them; his own jump goes on pushing till he's over the top.
            double wall = this.flat(level, x + Math.signum(thrown.x) * 0.3, me.z);
            if (Double.isNaN(wall) || wall > me.y + 0.02) {
                x = me.x;
            }
            wall = this.flat(level, x, z + Math.signum(thrown.z) * 0.3);
            if (Double.isNaN(wall) || wall > me.y + 0.02) {
                z = me.z;
            }
        } else if (!GridPath.open(level, net.minecraft.core.BlockPos.containing(x, me.y + 0.2, z))) {
            x = me.x;
            z = me.z;
        }
        double y = me.y + man.vy;
        man.vy = (man.vy - 0.08) * 0.98;
        man.body.setDeltaMovement(thrown.x * 0.93, 0, thrown.z * 0.93);
        if (man.vy < 0) {
            for (int down = 0; down < 3; down++) {
                double floor = this.orders.open ? this.ground.column(level, Mth.floor(x), Mth.floor(z)) : this.ground.floor(level, Mth.floor(x), Mth.floor(y) - down + 1, Mth.floor(z));
                if (!Double.isNaN(floor) && y <= floor) {
                    y = floor;
                    man.air = false;
                    man.level = 0;
                    if (!man.leap) {
                        man.cooldown = Math.max(man.cooldown, 12);
                    }
                    man.leap = false;
                    break;
                }
            }
        }
        if (cy < level.getMinY() + 2 || man.vy < -3) {
            man.air = false;
        }
        man.body.setPos(x, y, z);
        man.body.setOnGround(!man.air);
    }

    private void strike(ServerLevel level, ServerPlayer player, Fighter man, LivingEntity prey) {
        CityPerson body = man.body;
        double reach = Math.sqrt(prey.getBoundingBox().distanceToSqr(body.getEyePosition()));
        if (reach >= 3.0 || !body.hasLineOfSight(prey)) {
            return;
        }
        RandomSource random = level.getRandom();
        man.cooldown = this.orders.pace + random.nextInt(Math.max(4, this.orders.pace));
        ItemStack weapon = body.getMainHandItem();
        body.swing(InteractionHand.MAIN_HAND, weapon.getAttackAnimation(), false);
        if (prey == player) {
            if (Parry.strike(level, player, body, this.orders.damage)) {
                man.cooldown = 44;
                return;
            }
            if (man.axe && player.isBlocking()) {
                // An axe breaks a guard, as it does for anyone.
                ItemStack shield = player.getUseItem().copy();
                player.stopUsingItem();
                player.getCooldowns().addCooldown(shield, 100);
                level.playSound(null, player.blockPosition(), SoundEvents.SHIELD_BREAK.value(), SoundSource.PLAYERS, 0.8F, 1.0F);
                return;
            }
        }
        boolean hit = prey.hurtServer(level, level.damageSources().mobAttack(body), this.orders.damage);
        man.back = 6 + random.nextInt(9); // hit, and out again
        if (hit && man.jump > 6) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT, prey.getX(), prey.getY() + 1.1, prey.getZ(), 9, 0.25, 0.4, 0.25, 0.25);
            level.playSound(null, body.blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.HOSTILE, 0.6F, 1.0F);
        }
        level.playSound(null, body.blockPosition(), hit ? SoundEvents.PLAYER_ATTACK_STRONG : SoundEvents.PLAYER_ATTACK_NODAMAGE,
                SoundSource.HOSTILE, 0.6F, 1.0F);
    }

    // For the allies: what's worth hitting, and what a blast does.

    @Nullable Fighter nearest(Vec3 to, double within) {
        Fighter best = null;
        double bestDistance = within * within;
        for (Fighter man : this.men) {
            double d = man.body.position().distanceToSqr(to);
            if (d < bestDistance && man.body.isAlive()) {
                bestDistance = d;
                best = man;
            }
        }
        return best;
    }

    /** Where the nearest of them all is, however far. */
    @Nullable Vec3 closest(Vec3 to) {
        Man best = null;
        double near = Double.MAX_VALUE;
        for (Man man : this.everyone()) {
            if (man.off(to) < near) {
                near = man.off(to);
                best = man;
            }
        }
        return best == null ? null : new Vec3(best.x(), best.y(), best.z());
    }

    /** How far off the nearest of them all is, up to a distance. */
    double gap(Vec3 at, double within) {
        double best = within * within;
        for (Man man : this.everyone()) {
            best = Math.min(best, man.off(at));
        }
        return Math.sqrt(best);
    }

    /** Where they stand thickest, within reach of a place, or null. */
    @Nullable Vec3 thickest(Vec3 to, double least, double within) {
        List<Man> near = new ArrayList<>();
        for (Man man : this.everyone()) {
            if (man.off(to) < (within + 3.5) * (within + 3.5)) {
                near.add(man);
            }
        }
        Vec3 best = null;
        double bestScore = 0;
        int step = Math.max(1, near.size() / 30);
        for (int i = this.tick % step; i < near.size(); i += step) {
            Man man = near.get(i);
            Vec3 at = new Vec3(man.x(), man.y(), man.z());
            double d = at.distanceTo(to);
            if (d < least || d > within) {
                continue;
            }
            int about = 0;
            for (Man other : near) {
                if (other.off(at) < 12) {
                    about++;
                }
            }
            double score = about - d * 0.05;
            if (score > bestScore) {
                bestScore = score;
                best = at;
            }
        }
        return best;
    }

    /** A blast among them: the nearest are killed, up to so many, the rest thrown. Returns how many it killed. */
    /** How many stand about each of some places round the middle. */
    int[] about(Vec3[] places, double radius) {
        int[] many = new int[places.length];
        for (Man man : this.everyone()) {
            for (int i = 0; i < places.length; i++) {
                double x = man.x() - Council.MIDDLE.x - places[i].x, z = man.z() - Council.MIDDLE.z - places[i].z;
                if (x * x + z * z < radius * radius) {
                    many[i]++;
                }
            }
        }
        return many;
    }

    /** The floor's gone from under these: down they go. */
    void drops(ServerLevel level, Vec3 at, double radius) {
        for (Man man : this.everyone()) {
            double x = man.x() - at.x, z = man.z() - at.z;
            if (x * x + z * z > radius * radius) {
                continue;
            }
            double floor = this.ground.column(level, Mth.floor(man.x()), Mth.floor(man.z()));
            if (Double.isNaN(floor) || man.y() - floor < 0.7) {
                continue;
            }
            if (man instanceof Extras.Extra one && !one.air) {
                one.air = true;
                one.leap = false;
                one.vx = one.vz = 0;
                one.vy = 0;
            } else if (man instanceof Fighter real && !real.air) {
                real.air = true;
                real.leap = false;
                real.vy = 0;
            }
        }
    }

    /** Whoever's close is thrown off. */
    void gust(Vec3 at, double radius) {
        for (Fighter man : this.men) {
            double x = man.x() - at.x, z = man.z() - at.z, d = Math.max(0.3, Math.hypot(x, z));
            if (d < radius) {
                double by = (1.2 - d / radius) * 0.9;
                man.body.setDeltaMovement(x / d * by, 0.42, z / d * by);
            }
        }
    }

    int blast(ServerLevel level, Vec3 at, double radius, float power, @Nullable LivingEntity by, int most) {
        boolean strike = radius > 20;
        int killed = 0;
        List<Man> caught = new ArrayList<>();
        for (Man man : this.everyone()) {
            man.far = man.off(at);
            // A strike's stragglers are found wherever they've got to.
            if (strike || man.far <= radius * radius) {
                caught.add(man);
            }
        }
        caught.sort(Comparator.comparingDouble(man -> man.far));
        for (Man man : caught) {
            double near = Math.max(0, 1 - Math.sqrt(man.far) / radius);
            if (near == 0 && killed >= most) {
                break;
            }
            double ax = man.x() - at.x, az = man.z() - at.z;
            double length = Math.max(0.3, Math.hypot(ax, az));
            ax = ax / length * near * 0.9;
            az = az / length * near * 0.9;
            double up = 0.35 + near * 0.55;
            boolean goes = killed < most && man.doom == 0 && power * (0.35 + near) > 20;
            if (man instanceof Extras.Extra one) {
                if (one.dying > 0 || one.plunge) {
                    continue;
                }
                if (near > 0) {
                    one.vx = ax;
                    one.vz = az;
                    one.vy = up;
                    one.leap = false;
                    one.air = true;
                }
                if (goes) {
                    one.by = by;
                    if (strike && near > 0 && level.getRandom().nextInt(4) == 0) {
                        // Only thrown, a very long way up: it's coming down that does it.
                        one.plunge = true;
                        one.vy = 1.7 + level.getRandom().nextDouble() * 2.6;
                        one.vx *= 0.8;
                        one.vz *= 0.8;
                    } else {
                        one.doom = strike ? turn(level, killed, most) : 1 + level.getRandom().nextInt(7);
                    }
                    killed++;
                }
            } else if (man instanceof Fighter fighter) {
                if (near > 0) {
                    fighter.body.setDeltaMovement(ax, up, az);
                }
                if (strike) {
                    if (goes) {
                        fighter.by = by;
                        fighter.doom = turn(level, killed, most);
                        killed++;
                    }
                } else if (killed < most) {
                    fighter.body.damageCooldownTime = 0;
                    fighter.body.hurtServer(level, level.damageSources().explosion(null, by), (float) (power * (0.35 + near)));
                    if (fighter.body.isDeadOrDying()) {
                        killed++;
                    }
                }
            }
        }
        return killed;
    }

    /** How long a strike goes on taking them, from the middle out: ten seconds. */
    static final int LASTS = 200;

    private static int turn(ServerLevel level, int nth, int most) {
        return Mth.clamp((int) (LASTS * (double) nth / Math.max(1, most)) + level.getRandom().nextInt(13) - 6, 1, LASTS);
    }

    /** Sends any that have lost their way, or been left behind, round again to a place near the hunt. */
    void regroup(ServerLevel level, java.util.function.Supplier<@Nullable Vec3> places, double far) {
        for (Fighter man : this.men) {
            LivingEntity prey = man.prey;
            if (prey != null && man.post == null && (man.lost > 60 || man.body.distanceTo(prey) > far)) {
                Vec3 at = places.get();
                if (at != null) {
                    double floor = this.ground.under(level, Mth.floor(at.x), Mth.floor(at.y + 0.3), Mth.floor(at.z));
                    if (!Double.isNaN(floor)) {
                        man.body.teleportTo(at.x, floor, at.z);
                        man.lost = 0;
                    }
                }
            }
        }
    }
}
