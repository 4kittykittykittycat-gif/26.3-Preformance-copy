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
 * Mission 04, The Northern Council: alone in the circle against four hundred for three minutes, then
 * Wemmbu's orbital strike, six hundred more, FlameFrags, the battle, and LettuceK taken. Every explosion
 * breaks the floor as it would, and it's whole again whenever the mission's begun anew ({@link Scars}). The
 * player can't die here: close to it they pearl clear. Server thread.
 */
final class Council extends Chapter {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int HOLD = 0, BATTLE = 1, CAPTURE = 2;
    /** Scenes (Cinema.SCENES). */
    static final int INTRO = 5, STRIKE = 6, FLAME = 7, SURRENDER = 8, TAKEN = 9;

    static Vec3 at(double x, double y, double z) {
        return new Vec3(Region.COUNCIL.x + 192 + x, 64 + y, Region.COUNCIL.z + 208 + z);
    }

    /** The middle of the circle under the snow, and how far out its edge is. */
    static final Vec3 MIDDLE = at(420, 7, 286);
    static final double EDGE = 78;
    private static final int HOLD_TICKS = 20 * 180, BATTLE_TICKS = 20 * 300;
    /** Where Wemmbu calls it from, over the middle. */
    static final Vec3 PERCH = MIDDLE.add(0, 74, 0);
    /** How far the strike's explosions run outward each tick (Orbital draws them at the same pace). */
    static final double WAVE = 4.4;
    private static final Vec3 ASIDE = at(484, 7, 300);
    /** Where FlameFrags comes in, where he stops, and whom he meets there. */
    private static final Vec3 GATE = at(515, 7, 283.5), STOP = at(505.5, 7, 283.5), SQUAD = at(495.5, 7, 283.5);
    /** Where it ends: unbroken floor, east of the circle. */
    static final Vec3 FINALE = at(518, 7, 286);
    /** Them: at the start, taken by the strike, and sent for after it. */
    private static final int FIRST = 400, STRUCK = 150, MORE = 600;
    private static final int REAL = 60;
    private static final Vec3 THRONE = at(352, 7, 286);

    private final Army law = new Army(0);
    private final Scars scars = new Scars();
    private boolean struck;
    private @Nullable Hero wemmbu;
    private @Nullable Hero flame;
    private @Nullable Hero lettuce;
    private int toCome;
    private int began;
    private int pearl;
    private Vec3 pearlTo = Vec3.ZERO;
    private int said;
    private int left;
    private int swung;

    Council(Mission mission) {
        super(mission);
        Army.Orders orders = this.law.orders;
        orders.open = true;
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
        return MIDDLE;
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
    }

    /** The floor as it was, and the clock at its own pace. */
    private void whole(ServerLevel level) {
        this.scars.heal(level);
        this.law.ground.forget();
        pace(level, 20);
    }

    /** Whether the strike's hole is in the floor (the client draws the far side of it itself). */
    boolean holed() {
        return this.here && this.scars.struck();
    }

    /** Slow motion, by the game's own tick rate: everyone and everything slows together. */
    private static void pace(ServerLevel level, float ticks) {
        net.minecraft.server.ServerTickRateManager rate = level.getServer().tickRateManager();
        if (rate.tickrate() != ticks) {
            rate.setTickRate(ticks);
        }
    }

    /** A place on the floor as it is by now. */
    private Vec3 on(ServerLevel level, Vec3 at) {
        double floor = this.law.ground.column(level, Mth.floor(at.x), Mth.floor(at.z));
        return Double.isNaN(floor) ? at : new Vec3(at.x, floor, at.z);
    }

    // Setting up.

    /** So many in ranks round the circle, facing in. */
    private void ranks(ServerLevel level, int many, double from) {
        ItemStack[] kit = MissionKit.lawKit(level, 1, 1, true);
        int placed = 0;
        for (int ring = 0; placed < many; ring++) {
            double radius = from + ring * 3.2;
            int places = (int) (Mth.TWO_PI * radius / 7.5);
            for (int i = 0; i < places && placed < many; i++) {
                double a = (i + ring * 0.5) * Mth.TWO_PI / places;
                Vec3 at = MIDDLE.add(Math.cos(a) * radius, 0, Math.sin(a) * radius);
                float yaw = (float) (Mth.atan2(-Math.sin(a), -Math.cos(a)) * Mth.RAD_TO_DEG) - 90.0F;
                Army.Man man = this.law.enlist(level, at, yaw, kit);
                if (man != null) {
                    man.post = at;
                    man.postYaw = yaw;
                    placed++;
                } else if (ring > 40) {
                    return;
                }
            }
        }
    }

    private Hero hero(ServerLevel level, Hero.Who who, Vec3 at, float yaw) {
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
            this.ranks(level, FIRST, 22);
        }
        this.lord(level);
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
        if (this.step != CAPTURE) {
            this.keepIn(player);
        }
        this.escape(level, player);
        int hard = this.mission.hard();
        Army.Orders orders = this.law.orders;
        orders.engaged = 3 + hard * 2;
        orders.pace = 22 - hard * 4;
        this.lordTick(level, player);
        switch (this.step) {
            case HOLD -> {
                int over = HOLD_TICKS - this.age;
                this.clock = Math.max(0, (over + 19) / 20);
                this.count = this.law.fallen + " down";
                this.goal = Goal.of("Hold the circle until help comes", "swords", "red");
                if (this.law.standing() < FIRST - 10 && this.age % 8 == 0) {
                    this.reinforce(level, 1);
                }
                this.talk();
                if (over <= 0) {
                    this.mission.play(STRIKE);
                    return;
                }
            }
            case BATTLE -> {
                this.clock = -1;
                if (this.toCome > 0) {
                    this.toCome -= this.reinforce(level, Math.min(6, this.toCome));
                }
                int men = this.law.standing() + this.toCome;
                this.count = this.law.fallen + " down";
                this.goal = Goal.of("Break the Law\u2019s army \u00B7 " + men + " left", "swords", "red");
                Hero w = this.wemmbu, f = this.flame;
                // The allies keep to five minutes: harder when the army's ahead of the clock, easier when it's behind.
                double plan = Math.max(0, this.began * (1.0 - (double) this.age / BATTLE_TICKS));
                double drive = Mth.clamp(1.15 + (men - plan) / 90.0, 0.4, 3.4);
                orders.playerShare = 0.3;
                if (w != null) {
                    w.drive = drive;
                }
                if (f != null) {
                    f.drive = drive * 1.1;
                }
                this.shout(men);
                if ((men <= 36 && this.age > 200) || this.age > BATTLE_TICKS && men <= 110 || this.age > BATTLE_TICKS + 1200) {
                    this.left = men;
                    this.toCome = 0;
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
        List<Hero> allies = new ArrayList<>();
        for (Hero hero : new Hero[] {this.wemmbu, this.flame}) {
            if (hero != null) {
                hero.leader = player;
                allies.add(hero);
            }
        }
        this.law.tick(level, player, allies, this.step == CAPTURE);
        allies.forEach(hero -> hero.think(level));
        for (Hero hero : allies) {
            this.keepIn(hero);
        }
        if (this.age % 100 == 0) {
            LOGGER.info("[Unstable] Mission 04: step {} age {} men {} to come {} fell {} wemmbu {} flame {} ms {} player hp {} at {}", this.step, this.age, this.law.standing(), this.toCome,
                    this.law.fallen, this.wemmbu == null ? 0 : this.wemmbu.kills, this.flame == null ? 0 : this.flame.kills, Math.round(this.law.spent / 1.0E6) / 100.0,
                    Math.round(player.getHealth()), Math.round(player.position().distanceTo(MIDDLE)));
            this.law.spent = 0;
        }
    }

    /** More of them, from the edge of the plaza in behind the rest. */
    private int reinforce(ServerLevel level, int many) {
        ItemStack[] kit = MissionKit.lawKit(level, 1, 1, true);
        RandomSource random = level.getRandom();
        int added = 0;
        for (int i = 0; i < many; i++) {
            double a = random.nextDouble() * Mth.TWO_PI, radius = 64 + random.nextDouble() * 14;
            if (this.law.enlist(level, MIDDLE.add(Math.cos(a) * radius, 0, Math.sin(a) * radius), 0, kit) != null) {
                added++;
            }
        }
        return added;
    }

    private void talk() {
        String[][] lines = {
            {"300", "maz_35", "Okay, good news: they\u2019re definitely on their way. Probably. Keep swinging!"},
            {"1100", "Law soldier", "How is this guy still standing?!"},
            {"1900", "maz_35", "Quick update. They stopped for snacks."},
            {"2700", "LettuceK", "Four hundred of you. ONE of them. What am I looking at?"},
            {"3300", "maz_35", "Thirty seconds! Uh. Maybe look up."},
        };
        if (this.said < lines.length && this.age > Integer.parseInt(lines[this.said][0])) {
            this.mission.say(lines[this.said][1], lines[this.said][2]);
            this.said++;
        }
    }

    private void shout(int men) {
        String[][] lines = {
            {"700", "FlameFrags", "Cart going down! Mind your feet!"},
            {"450", "Wemmbu", "Flame, stop stealing my kills!"},
            {"200", "LettuceK", "Hold the line! HOLD IT!"},
            {"80", "FlameFrags", "They\u2019re breaking! Keep on them!"},
        };
        if (this.said < lines.length && this.toCome == 0 && men < Integer.parseInt(lines[this.said][0])) {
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

    private void keepIn(ServerPlayer player) {
        double dx = player.getX() - MIDDLE.x, dz = player.getZ() - MIDDLE.z;
        double out = Math.hypot(dx, dz);
        if (out > EDGE && this.age % 5 == 0) {
            this.mission.shove(player, MIDDLE.x, MIDDLE.z, Math.min(2.0, 0.8 + (out - EDGE) * 0.1));
            this.mission.hint(player, "You can\u2019t leave the circle");
        }
        if (out > EDGE + 14 || player.getY() < MIDDLE.y - 10) {
            this.mission.move(player, this.on(this.mission.level(), MIDDLE.add(dx / out * (EDGE - 6), 0, dz / out * (EDGE - 6))), player.getYRot(), player.getXRot());
        }
    }

    private void keepIn(Hero hero) {
        double dx = hero.getX() - MIDDLE.x, dz = hero.getZ() - MIDDLE.z;
        double out = Math.hypot(dx, dz);
        if (out > EDGE + 2 && hero.mode == Hero.Mode.FIGHT) {
            hero.setPos(MIDDLE.x + dx / out * (EDGE - 1), hero.getY(), MIDDLE.z + dz / out * (EDGE - 1));
        }
    }

    /** Under three hearts: a pearl, thrown for them, clear of the crowd. */
    private void escape(ServerLevel level, ServerPlayer player) {
        if (this.pearl > 0) {
            if (--this.pearl == 0) {
                level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.0F);
                this.mission.move(player, this.pearlTo, player.getYRot(), player.getXRot());
                level.sendParticles(ParticleTypes.PORTAL, player.getX(), player.getY() + 1, player.getZ(), 40, 0.4, 0.9, 0.4, 0.4);
                level.playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.0F);
                player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 2));
                player.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 60, 2));
            }
            return;
        }
        if (player.getHealth() > 6.0F || this.step == CAPTURE) {
            return;
        }
        Vec3 best = MIDDLE;
        double most = -1;
        for (int i = 0; i < 12; i++) {
            double a = i * Mth.TWO_PI / 12;
            Vec3 at = player.position().add(Math.cos(a) * 24, 0, Math.sin(a) * 24);
            if (at.subtract(MIDDLE).horizontalDistance() > EDGE - 6) {
                continue;
            }
            double room = this.law.gap(at, 40);
            if (room > most) {
                most = room;
                best = at;
            }
        }
        this.pearlTo = this.on(level, best);
        this.pearl = 9;
        player.setHealth(Math.max(player.getHealth(), 6.0F));
        level.playSound(null, player.blockPosition(), SoundEvents.ENDER_PEARL_THROW, SoundSource.PLAYERS, 1.0F, 1.0F);
        this.mission.hint(player, "Pearled clear");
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

    @Override
    @Nullable Vec3 anchor(int scene, int shot) {
        return switch (scene) {
            case INTRO -> MIDDLE;
            case STRIKE -> ASIDE;
            default -> null;
        };
    }

    @Override
    void scene(ServerLevel level, ServerPlayer player, int scene, int shot, int time) {
        switch (scene) {
            case INTRO -> {
                if (this.law.standing() == 0) {
                    this.ranks(level, FIRST, 22);
                    this.lord(level);
                }
                this.law.tick(level, player, List.of(), true);
            }
            case STRIKE -> this.strike(level, player, shot, time);
            case FLAME -> this.flames(level, player, shot, time);
            case SURRENDER -> this.surrender(level, player, shot, time);
            default -> this.taken(level, player, shot, time);
        }
        for (Hero hero : new Hero[] {this.wemmbu, this.flame, this.lettuce}) {
            if (hero != null) {
                hero.think(level);
            }
        }
    }

    /** Wemmbu over the wall, up over the middle, the rod, and what comes down. */
    private void strike(ServerLevel level, ServerPlayer player, int shot, int time) {
        Hero w = this.wemmbu;
        if (w == null) {
            w = this.hero(level, Hero.Who.WEMMBU, at(600, 60, 330), 90);
            w.takeOff(level, PERCH);
            this.wemmbu = w;
        }
        // The army crowds into the middle, where the player was.
        this.law.orders.hold = 0;
        if (shot <= 1) {
            int i = 0;
            for (Army.Man man : this.law.everyone()) {
                double a = i * 2.399963, r = 1.6 * Math.sqrt(i);
                man.post = MIDDLE.add(Math.cos(a) * r, 0, Math.sin(a) * r);
                man.postYaw = (float) (Mth.atan2(MIDDLE.z - man.z(), MIDDLE.x - man.x()) * Mth.RAD_TO_DEG) - 90.0F;
                i++;
            }
        }
        if (shot == 0) {
            w.going = PERCH.add(-20, 4, 0);
        } else if (shot == 1) {
            if (time == 1) {
                w.setPos(PERCH);
                w.setDeltaMovement(Vec3.ZERO);
                w.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.FISHING_ROD));
                w.land();
            }
            w.mode = Hero.Mode.STILL;
            w.setNoGravity(true);
            w.setDeltaMovement(0, Math.sin(time * 0.2) * 0.02, 0);
            w.setYRot(90);
            w.setYHeadRot(90);
            w.setXRot(time < 14 ? 4 : 24);
            if (time == 16) {
                w.swing(InteractionHand.MAIN_HAND, new ItemStack(Items.FISHING_ROD).getAttackAnimation(), false);
                level.playSound(null, w.getX(), w.getY(), w.getZ(), SoundEvents.FISHING_BOBBER_THROW, SoundSource.PLAYERS, 6.0F, 0.8F);
            }
            if (time == 40) {
                w.swing(InteractionHand.MAIN_HAND, new ItemStack(Items.FISHING_ROD).getAttackAnimation(), false);
                w.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                // As the cannon does it: the rod breaks with a shield's crack.
                level.playSound(null, w.getX(), w.getY(), w.getZ(), SoundEvents.SHIELD_BREAK.value(), SoundSource.PLAYERS, 8.0F, 1.0F);
                Vec3 hand = w.getEyePosition().add(-0.7, -0.5, 0);
                level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(new ItemStack(Items.FISHING_ROD))),
                        hand.x, hand.y, hand.z, 24, 0.2, 0.3, 0.2, 0.08);
            }
        } else if (shot == 2) {
            if (time == 1 || time % 22 == 0) {
                level.playSound(null, MIDDLE.x, MIDDLE.y + 40, MIDDLE.z, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 12.0F, 0.7F);
            }
        } else if (shot == 3) {
            if (time == 1) {
                this.struck = true;
                int killed = this.law.blast(level, MIDDLE, 74, 400, w, STRUCK);
                LOGGER.info("[Unstable] Orbital strike: {} down", killed);
            }
            // The floor goes as the TNT does, from the middle out.
            double from = (time - 1) * WAVE, to = time * WAVE;
            if (from < 92) {
                this.scars.strike(level, from, to);
                this.law.ground.changed(MIDDLE, Math.min(92, to + 1));
            }
            if (time % 3 == 1 && time < 26) {
                double a = time * 2.4;
                level.playSound(null, MIDDLE.x + Math.cos(a) * from, MIDDLE.y, MIDDLE.z + Math.sin(a) * from, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 14.0F,
                        0.6F + level.getRandom().nextFloat() * 0.25F);
            }
            for (Army.Man man : this.law.everyone()) {
                man.post = null;
            }
        }
        this.law.tick(level, player, List.of(), true);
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
        if (this.toCome > 0 && shot != 2) {
            this.toCome -= this.reinforce(level, Math.min(shot == 4 ? 14 : 5, this.toCome));
        }
        if (time % 10 == 1) {
            for (Army.Man man : this.law.everyone()) {
                if (man.post == null) {
                    double a = Math.atan2(man.z() - MIDDLE.z, man.x() - MIDDLE.x), r = 6 + man.id % 60 * 1.05;
                    man.post = MIDDLE.add(Math.cos(a) * r, 0, Math.sin(a) * r);
                    man.postYaw = -90;
                }
            }
        }
        this.law.tick(level, player, List.of(), true);
    }

    private List<Army.Man> squad = new ArrayList<>();
    private int carted;

    private void surrender(ServerLevel level, ServerPlayer player, int shot, int time) {
        if (shot == 0 && time == 1) {
            this.law.orders.hold = 0;
            // The last of them, and no more than fit round him: the rest have run.
            this.law.thin(level, 26);
            this.law.real = Integer.MAX_VALUE / 2;
            this.law.allReal(level);
            int i = 0;
            for (Army.Fighter man : this.law.men) {
                double a = i++ * Mth.TWO_PI / Math.max(1, this.law.standing());
                man.post = FINALE.add(Math.cos(a) * 10, 0, Math.sin(a) * 10);
                man.postYaw = (float) (Mth.atan2(-Math.sin(a), -Math.cos(a)) * Mth.RAD_TO_DEG) - 90.0F;
                man.body.setPos(man.post);
                man.body.stopUsingItem();
            }
            this.settle(player);
        }
        if (shot == 0 && time == 50) {
            // Weapons down, as he says so (and long after the client's heard what each was holding).
            for (Army.Fighter man : this.law.men) {
                man.body.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                man.body.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            }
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
                // However it ended (skipped or not): a hundred and fifty are down, the floor's broken, and Wemmbu's on it.
                if (!this.struck) {
                    this.law.blast(level, MIDDLE, 90, 400, this.wemmbu, STRUCK);
                }
                this.scars.strike(level, 0, 92);
                this.law.ground.forget();
                Hero w = this.wemmbu;
                if (w == null) {
                    w = this.hero(level, Hero.Who.WEMMBU, ASIDE, 90);
                    this.wemmbu = w;
                }
                w.dress(level);
                w.totems = 4;
                this.place(w, this.on(level, ASIDE.add(-3, 0, 2)), 90);
                this.toCome = MORE;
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
                pace(level, 20);
                this.mission.move(player, this.on(level, ASIDE), 90, 0);
                f.pace = 1;
                f.mode = Hero.Mode.FIGHT;
                Hero w = this.wemmbu;
                if (w != null) {
                    w.mode = Hero.Mode.FIGHT;
                }
                for (Army.Man man : this.law.everyone()) {
                    man.post = null;
                }
                this.began = this.law.standing() + this.toCome;
                this.to(player, BATTLE);
            }
            case SURRENDER -> {
                for (Army.Fighter man : this.law.men) {
                    man.body.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                    man.body.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
                }
                Hero l = this.lettuce;
                if (l != null) {
                    l.setPos(FINALE);
                    l.mode = Hero.Mode.STILL;
                }
                this.settle(player);
                this.to(player, CAPTURE);
            }
            case TAKEN -> this.mission.passed(level, player);
            default -> {}
        }
    }

    @Override
    void clear(ServerLevel level) {
        this.law.clear();
        this.law.real = REAL;
        this.law.focus = null;
        this.squad.clear();
        this.struck = false;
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
        this.toCome = 0;
        this.pearl = 0;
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
        this.mission.move(player, this.on(level, MIDDLE.add(6, 0, 0)), 90, 0);
        if (this.step == HOLD) {
            this.whole(level);
            this.ranks(level, FIRST, 24);
            for (Army.Man man : this.law.everyone()) {
                man.post = null;
            }
        } else {
            Hero w = this.hero(level, Hero.Who.WEMMBU, this.on(level, MIDDLE.add(8, 0, 3)), 90);
            Hero f = this.hero(level, Hero.Who.FLAME, this.on(level, MIDDLE.add(8, 0, -3)), 90);
            this.wemmbu = w;
            this.flame = f;
            if (this.step == BATTLE) {
                w.mode = Hero.Mode.FIGHT;
                f.mode = Hero.Mode.FIGHT;
                this.scars.strike(level, 0, 92); // (already there, if the world was only closed and opened)
                this.law.ground.forget();
                this.ranks(level, 420, 24);
                for (Army.Man man : this.law.everyone()) {
                    man.post = null;
                }
                this.toCome = 180;
                this.began = this.law.standing() + this.toCome;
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
            this.ranks(level, FIRST, 22);
            this.lord(level);
            this.age = HOLD_TICKS - 40;
        } else if (to == 11) {
            this.step = BATTLE;
            this.retry(level, player);
            this.toCome = 0;
            this.law.blast(level, MIDDLE, 200, 4000, this.flame, 390);
            this.age = 400;
        }
    }
}
