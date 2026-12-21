package incari.client.mission;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Mission 01, The Prison Book, on the Prison-Record outpost (Trading-Road.md, START-HERE.txt), on
 * the server's thread at 20 Hz: BRIEF, APPROACH, GATE_FIGHT, BOOK, GRACE, VAULT_FIGHT, STASH,
 * PASSED. Two Law guards hold the south gate; the red book is a real item in the vault chest (slot
 * 13), stamped with this run's ID. A completed pickup seals the vault and starts a three-second
 * grace, then five bandits come. Without the book for more than five seconds after the grace, the
 * run fails; dropping it in the marked back-left barrel after the fifth kill wins, and a correct
 * deposit is checked first. The book phase follows tools/mission/mission.mjs (node test.mjs).
 *
 * <p>The state, with each checkpoint's inventory, the found documents and the reward's receipt, is
 * saved in the world's folder ({@code unstable-mission.json}) on every change; the client reads
 * the stage and counts from the scoreboard ({@code unstable}). The delivery, the book's removal,
 * the reward and the receipt are one save: a repeat returns the stored receipt.
 *
 * <p>Runs only in a world made by {@link MissionGenerator}; every other world is left alone.
 */
public final class Mission {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE = "unstable-mission.json";
    private static final String JOURNAL = "unstable-journal.json";
    static final String OBJECTIVE = "unstable";
    /** The world's dressing; a world set up under an older layout is set up again. */
    private static final int LAYOUT = 3;

    public enum Stage {
        BRIEF, APPROACH, GATE_FIGHT, BOOK, GRACE, VAULT_FIGHT, STASH, PASSED
    }

    /** The optional documents, by stable ID (bit order on the scoreboard's {@code docs}). */
    static final String[] DOCS = {"night_watch", "seizure_receipt", "folded_note"};

    // Local positions (MissionMap: world y = local y + 64; paths and floors at world 65).
    static final Vec3 START = new Vec3(2.5, 65, 172.5);
    private static final Vec3 MAZ = new Vec3(-1.5, 65, 168.5);
    /** The gate's checkpoint: on the road, out of the guards' sight. */
    private static final Vec3 GATE_RETRY = new Vec3(0.5, 65, 110.5);
    /** Inside the walls, past the gate: the gate-cleared checkpoint. */
    private static final Vec3 COURT = new Vec3(0.5, 65, 40.5);
    /** Inside the vault, facing the chest: the pre-book checkpoint. */
    private static final Vec3 RETRY = new Vec3(0.5, 65, -3.5);
    /** The vault chest and the book's slot in it (START-HERE.txt). */
    static final BlockPos CHEST = new BlockPos(0, 66, -9);
    static final int CHEST_SLOT = 13;
    /** The marked barrel, back left, under the red awning. */
    static final BlockPos BARREL = new BlockPos(-52, 66, -47);
    /** Where the sealed record rests once the book is delivered. */
    private static final Vec3 RECORD = new Vec3(-51.5, 67.0, -46.5);
    /** The gate's opening: crossing north of this line between the towers is entering. */
    private static final double ENTRY_Z = 79.0;
    /** The routes each stage keeps the player near, for the "head back" guard. */
    private static final double[][][] APPROACH_ROUTES = {{{2, 172}, {0, 120}, {0, 79}, {0, 12}}};
    private static final double[][][] BOOK_ROUTES = {{{0, 79}, {0, 12}, {0, -9}}};
    private static final double[][][] STASH_ROUTES = {
        {{0, -9}, {0, -5}, {-26, -5}, {-52, -7}, {-52, -47}},
        {{0, -5}, {0, 16}, {-30, 16}, {-52, -7}},
    };
    /** Book phase (mission.mjs): grace ticks, and the ticks without the book that fail the run. */
    static final int GRACE_TICKS = 60;
    static final int MISSING_LIMIT = 100;
    /** The first-clear reward (Trading-Road.md): exact, additive, once. */
    static final int REWARD_APPLES = 16;
    static final int REWARD_CHARGES = 32;
    static final int REWARD_PEARLS = 6;

    /** The map's 20 white wall banners with the yellow flower (tools/mission/banners.json), world positions. */
    private static final int[][] BANNERS = {
        {-19, 75, 79},
        {-16, 75, 79},
        {-13, 75, 79},
        {-5, 77, 75},
        {13, 75, 79},
        {16, 75, 79},
        {19, 75, 79},
        {5, 77, 75},
        {-6, 76, 14},
        {-11, 76, 14},
        {6, 76, 14},
        {11, 76, 14},
        {-65, 69, 22},
        {-45, 69, 22},
        {45, 69, 22},
        {63, 69, 22},
        {29, 69, -33},
        {55, 69, -33},
        {-9, 69, -43},
        {13, 69, -43},
    };

    private static @Nullable Mission instance;

    private final MinecraftServer server;
    private Stage stage = Stage.BRIEF;
    /** Bandits defeated (IDs 0-4), this attempt. */
    private final Set<Integer> down = new TreeSet<>();
    /** Gate guards defeated (IDs 0-1), this attempt. */
    private final Set<Integer> guardsDown = new TreeSet<>();
    /** Documents found, by ID; never lost to a retry. */
    private final Set<String> docs = new LinkedHashSet<>();
    private boolean paid;
    private int layout;
    private boolean kitGiven;
    /** The run's ID: the book in the chest carries it; a book from an earlier run is not accepted. */
    private int attempt;
    /** 0 Easy, 1 Medium, 2 Hard: the page's choice, sent by the client. */
    private int difficulty;
    private boolean tipShown;
    /** Book phase: ticks since the pickup, and consecutive ticks without the book. */
    private int age;
    private int missing;
    /** The run failed for losing the book (the client's card). */
    private int lost;
    /** The reward's receipt: the quantities given and any in the tray; null until delivered. */
    private @Nullable JsonObject receipt;
    /** Supplies that didn't fit, kept with the receipt until claimed. */
    private final List<ItemStack> tray = new ArrayList<>();
    /** The inventory as the mission began (the gate's checkpoint). */
    private @Nullable Snapshot startKit;
    /** The inventory when both guards fell (the court's checkpoint). */
    private @Nullable Snapshot gateCleared;
    /** The inventory as the book was taken, without the book (the vault's checkpoint). */
    private @Nullable Snapshot preBook;
    private final Doors doors = new Doors();
    private final Bandits bandits = new Bandits(Bandits.BANDITS);
    private final Bandits guards = new Bandits(Bandits.GUARDS);
    /** The player entity last seen: a respawn makes a new one (with the same ID, so the ID can't tell). */
    private @Nullable ServerPlayer lastPlayer;
    /** Died: the next live player entity goes back to the stage's checkpoint. */
    private boolean died;
    private Vec3 briefAnchor = START;
    private Vec3 safe = START;
    private int offRouteTicks;
    private int patrolTick;
    /** The sentry's call: ticks until the patroller joins (the sentry fights at once). */
    private int called;
    private int reads;
    private int readDoc = -1;
    private int syncedStage = -1;
    private int syncedDown = -1;
    private int syncedGuards = -1;
    private int syncedDifficulty = -1;
    private int syncedMissing = -1;
    private int syncedParries = -1;
    private int syncedDocs = -1;
    private int syncedReads = -1;
    private int syncedLost = -1;
    private int syncedReward = -1;
    private @Nullable Bench bench;

    private Mission(MinecraftServer server) {
        this.server = server;
    }

    private static boolean isMissionWorld(MinecraftServer server) {
        return server.overworld().getChunkSource().getGenerator() instanceof MissionGenerator;
    }

    private static @Nullable Mission of(MinecraftServer server) {
        Mission mission = instance;
        if (mission != null && mission.server == server) {
            return mission;
        }
        if (!isMissionWorld(server)) {
            return null;
        }
        mission = new Mission(server);
        mission.load();
        instance = mission;
        Parry.reset();
        return mission;
    }

    // Hooks.

    /** Each server tick (MinecraftServer.tickServer). */
    public static void tick(MinecraftServer server) {
        Mission mission = of(server);
        if (mission != null) {
            try {
                mission.tick();
            } catch (RuntimeException e) {
                LOGGER.error("The mission's tick failed", e);
            }
        }
    }

    /** An Interaction entity was hit ({@code attack}) or used. */
    public static void interacted(Interaction target, ServerPlayer player, boolean attack) {
        Mission mission = of(player.level().getServer());
        if (mission != null) {
            mission.interact(target, player, attack);
        }
    }

    /**
     * The developer controls' key: a number made fresh each time the server starts, given to the game
     * client through the scoreboard's hidden {@code #key} holder. The page's developer hook
     * ({@code __unstable.dev}) sends it; typed into chat without it, {@code /unstable dev} does nothing.
     * (The server runs in its own worker in the browser, so a flag shared in memory can't do this.)
     */
    private final int devKey = 100_000 + new java.util.Random().nextInt(900_000);
    private int syncedKey;

    /** {@code /unstable}: the client's briefing end and difficulty, and the developer controls (not in any menu). */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("unstable")
                .then(Commands.literal("briefing").executes(c -> run(c.getSource(), m -> m.event("briefEnd", -1)))
                        .then(Commands.literal("shot").then(Commands.argument("shot", IntegerArgumentType.integer(0, Cinema.SHOT_COUNT - 1))
                                .executes(c -> run(c.getSource(), m -> m.briefingShot(IntegerArgumentType.getInteger(c, "shot")))))))
                .then(Commands.literal("difficulty").then(Commands.argument("level", IntegerArgumentType.integer(0, 2))
                        .executes(c -> run(c.getSource(), m -> m.setDifficulty(IntegerArgumentType.getInteger(c, "level"))))))
                .then(Commands.literal("dev").then(Commands.argument("key", IntegerArgumentType.integer())
                        .then(Commands.literal("restart").executes(c -> dev(c, Mission::restart)))
                        .then(Commands.literal("gate").executes(c -> dev(c, Mission::jumpToGate)))
                        .then(Commands.literal("book").executes(c -> dev(c, Mission::jumpToBook)))
                        .then(Commands.literal("take").executes(c -> dev(c, Mission::devTake)))
                        .then(Commands.literal("lose").executes(c -> dev(c, Mission::devLose)))
                        .then(Commands.literal("stash").executes(c -> dev(c, Mission::jumpToStash)))
                        .then(Commands.literal("deliver").executes(c -> dev(c, Mission::devDeliver)))
                        .then(Commands.literal("docs").executes(c -> dev(c, Mission::devDocs)))
                        .then(Commands.literal("die").executes(c -> dev(c, Mission::devDie)))
                        .then(Commands.literal("bench").executes(c -> dev(c, Mission::startBench)))
                        .then(Commands.literal("pearls").then(Commands.argument("count", IntegerArgumentType.integer(0, 64))
                                .executes(c -> dev(c, m -> m.devPearls(IntegerArgumentType.getInteger(c, "count"))))))
                        .then(Commands.literal("fill").executes(c -> dev(c, Mission::devFill)))
                        .then(Commands.literal("kill").then(Commands.argument("id", IntegerArgumentType.integer(0, 4))
                                .executes(c -> dev(c, m -> m.devKill(m.bandits, IntegerArgumentType.getInteger(c, "id"))))))
                        .then(Commands.literal("killguard").then(Commands.argument("id", IntegerArgumentType.integer(0, 1))
                                .executes(c -> dev(c, m -> m.devKill(m.guards, IntegerArgumentType.getInteger(c, "id")))))))));
    }

    private interface Action {
        void run(Mission mission);
    }

    /**
     * Where the unseen player stands during each briefing shot, so the server sends the client that
     * shot's terrain: the bridge, the road before the gate, the courtyard before the vault, the
     * back-left awning, and back at maz_35.
     */
    private static final Vec3[] BRIEF_ANCHORS = {
        START, new Vec3(0.5, 65, 98.5), new Vec3(0.5, 65, 25.5), new Vec3(-45.5, 65, -19.5), START
    };

    private void briefingShot(int shot) {
        if (this.stage != Stage.BRIEF) {
            return;
        }
        this.briefAnchor = BRIEF_ANCHORS[shot];
        ServerPlayer player = this.player();
        if (player != null) {
            this.teleport(player, this.briefAnchor, 180.0F, 0.0F);
        }
    }

    /** The page's difficulty, applied to both encounters at once; nobody defeated comes back, nothing is given. */
    private void setDifficulty(int level) {
        if (level != this.difficulty) {
            this.difficulty = level;
            LOGGER.info("[Unstable] Difficulty: {}", Bandits.profile(level).name());
            this.save();
        }
    }

    private static int dev(CommandContext<CommandSourceStack> context, Action action) {
        Mission mission = of(context.getSource().getServer());
        if (mission == null || IntegerArgumentType.getInteger(context, "key") != mission.devKey) {
            return 0;
        }
        action.run(mission);
        return 1;
    }

    private static int run(CommandSourceStack source, Action action) {
        Mission mission = of(source.getServer());
        if (mission == null) {
            return 0;
        }
        action.run(mission);
        return 1;
    }

    // The state machine.

    private void event(String event, int id) {
        ServerLevel level = this.server.overworld();
        ServerPlayer player = this.player();
        switch (this.stage) {
            case BRIEF -> {
                if (event.equals("briefEnd") || event.equals("skip")) {
                    this.stage = Stage.APPROACH;
                    this.briefAnchor = START;
                    if (player != null) {
                        this.teleport(player, START, 180.0F, 0.0F);
                        if (!this.kitGiven) {
                            // The kit, once per campaign; never on a retry or a skip.
                            MissionKit.give(player);
                            this.kitGiven = true;
                            this.startKit = Snapshot.of(player);
                        }
                    }
                    this.save();
                }
            }
            case APPROACH -> {
                if (event.equals("alarm")) {
                    this.stage = Stage.GATE_FIGHT;
                    // The sentry sees it first and calls the patroller over.
                    this.shoutAs("Law sentry", "Patrol! To the gate!");
                    this.called = 30;
                    this.save();
                }
            }
            case GATE_FIGHT -> {
                if (event.equals("guard") && id >= 0 && id < 2 && !this.guardsDown.contains(id)) {
                    this.guardsDown.add(id);
                    if (this.guardsDown.size() == 2) {
                        this.stage = Stage.BOOK;
                        if (player != null) {
                            this.gateCleared = Snapshot.of(player);
                        }
                    }
                    this.save();
                }
            }
            case BOOK -> {
                if (event.equals("pickup") && player != null) {
                    // mission.mjs "seal, warn, closeChest, startMusic": checkpoint first, saved at once.
                    this.preBook = Snapshot.of(player).withoutBook();
                    this.stage = Stage.GRACE;
                    this.age = 0;
                    this.missing = 0;
                    this.down.clear();
                    this.sealVault(true);
                    level.playSound(null, CHEST, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.4F, 0.5F);
                    if (player.containerMenu != player.inventoryMenu) {
                        player.closeContainer();
                    }
                    this.shoutAs("Bandit", "They've got the book! Shut it in!");
                    this.save();
                }
            }
            case GRACE -> {
                if (event.equals("spawn")) {
                    this.stage = Stage.VAULT_FIGHT;
                    this.bandits.spawn(level, this.down);
                    this.save();
                }
            }
            case VAULT_FIGHT -> {
                if (event.equals("kill") && id >= 0 && id < 5 && !this.down.contains(id)) {
                    this.down.add(id);
                    if (this.down.size() == 5) {
                        // mission.mjs "open, markDrop".
                        this.stage = Stage.STASH;
                        this.sealVault(false);
                    }
                    this.save();
                }
            }
            case STASH -> {
                if (event.equals("deposit") && !this.paid && player != null) {
                    this.deliver(level, player);
                }
            }
            default -> {}
        }
    }

    private void tick() {
        ServerLevel level = this.server.overworld();
        ServerPlayer player = this.player();
        if (this.layout < LAYOUT) {
            this.setUpWorld(level);
        }
        this.doors.tick(level);
        if (this.server.getTickCount() % 20 == 0) {
            this.dressBanners(level);
        }
        this.syncScore();
        if (player == null) {
            return;
        }
        Bench running = this.bench;
        if (running != null) {
            if (running.tick(this, level, player)) {
                this.bench = null;
            }
            return;
        }
        // A new player entity: joined, or respawned after a death.
        @SuppressWarnings("ReferenceEquality") // a new entity object is exactly what a respawn is
        boolean fresh = player != this.lastPlayer;
        if (fresh || (this.died && !player.isDeadOrDying())) {
            ServerPlayer before = this.lastPlayer;
            if (fresh && before != null && before.isDeadOrDying()) {
                this.died = true; // died and respawned between two of these ticks
            }
            this.lastPlayer = player;
            this.joined(level, player);
        }
        if (player.isDeadOrDying()) {
            this.died = true;
            return;
        }
        if (player.gameMode() != GameType.ADVENTURE && player.gameMode() != GameType.SPECTATOR) {
            player.setGameMode(GameType.ADVENTURE);
        }
        Bandits.Profile profile = Bandits.profile(this.difficulty);
        this.guards.setProfile(profile);
        this.bandits.setProfile(profile);
        Parry.tick(player);
        Vec3 at = player.position();
        switch (this.stage) {
            case BRIEF -> {
                // The briefing: the player stands at the bridge, or by the shot; the client's camera runs.
                if (at.distanceToSqr(this.briefAnchor) > 4) {
                    this.teleport(player, this.briefAnchor, 180.0F, 0.0F);
                }
                this.patrol(level, player);
            }
            case APPROACH -> {
                this.patrol(level, player);
                if (this.alarmed(level, player)) {
                    this.event("alarm", -1);
                }
                this.guardRoute(player, APPROACH_ROUTES);
            }
            case GATE_FIGHT -> {
                if (!this.tipShown) {
                    this.tipShown = true;
                    this.save();
                }
                if (this.called > 0) {
                    // The patroller hurries to the sentry's call before it joins in.
                    this.called--;
                }
                for (int id : this.guards.tick(level, player, this.guardsDown)) {
                    this.event("guard", id);
                }
            }
            case BOOK -> {
                this.guardRoute(player, BOOK_ROUTES);
                if (this.holds(player, false)) {
                    this.event("pickup", -1);
                }
            }
            case GRACE -> {
                this.keepInVault(level, player);
                this.age++;
                if (this.age >= GRACE_TICKS) {
                    this.event("spawn", -1);
                }
            }
            case VAULT_FIGHT, STASH -> {
                if (this.stage == Stage.VAULT_FIGHT) {
                    this.keepInVault(level, player);
                    this.age++;
                    for (int id : this.bandits.tick(level, player, this.down)) {
                        this.event("kill", id);
                    }
                } else {
                    this.guardRoute(player, STASH_ROUTES);
                }
                // The correct deposit first; then the book's whereabouts.
                if (this.stage == Stage.STASH && this.delivered(level)) {
                    this.event("deposit", -1);
                    return;
                }
                this.countMissing(level, player);
            }
            case PASSED -> {}
        }
    }

    /** mission.mjs: consecutive ticks without the book after the grace; past the limit, the run fails. */
    private void countMissing(ServerLevel level, ServerPlayer player) {
        boolean has = this.holds(player, true);
        int before = this.missing;
        this.missing = has ? 0 : this.missing + 1;
        if (this.missing == 1) {
            player.sendSystemMessage(Component.literal("You dropped the book! Get it back"), true);
            level.playSound(null, player.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.MASTER, 1.0F, 0.6F);
        }
        if (before > 0 && this.missing == 0) {
            player.sendSystemMessage(Component.literal("Book recovered"), true);
        }
        if (this.missing > MISSING_LIMIT) {
            LOGGER.info("[Unstable] Book lost for more than five seconds: the run fails");
            this.lost++;
            this.failToCheckpoint(level, player);
        }
    }

    /** Before the alarm: guard 0 walks its lane, guard 1 (the sentry) watches the road; both face the player once near. */
    private void patrol(ServerLevel level, ServerPlayer player) {
        this.patrolTick++;
        for (int id = 0; id < 2; id++) {
            Mannequin guard = this.guards.find(level, id);
            if (guard == null) {
                continue;
            }
            Vec3 me = guard.position();
            Vec3 face;
            if (id == 0) {
                // Up and down the grass west of the road, 15 blocks each way, at a walk.
                double target = (this.patrolTick / 300) % 2 == 0 ? 99.5 : 84.5;
                double dz = target - me.z;
                guard.zza = 0;
                guard.xxa = 0;
                float yaw = dz > 0 ? 0.0F : 180.0F;
                if (Math.abs(dz) > 0.4) {
                    guard.setYRot(yaw);
                    guard.setYBodyRot(yaw);
                    guard.zza = 0.5F;
                    guard.setSpeed(0.1F);
                }
                face = me.add(0, 0, Math.signum(dz));
            } else {
                face = new Vec3(me.x, me.y, me.z + 10); // down the road, toward anyone coming
            }
            if (player.distanceTo(guard) < 20 && this.stage != Stage.BRIEF) {
                face = player.position();
            }
            float look = (float) (net.minecraft.util.Mth.atan2(face.z - me.z, face.x - me.x) * net.minecraft.util.Mth.RAD_TO_DEG) - 90.0F;
            guard.setYHeadRot(look);
            if (id == 1 || guard.zza == 0) {
                guard.setYRot(look);
                guard.setYBodyRot(look);
            }
        }
    }

    /** Within about 16 blocks in sight of a guard, through the gate, or a guard hit. */
    private boolean alarmed(ServerLevel level, ServerPlayer player) {
        Vec3 at = player.position();
        if (at.z < ENTRY_Z && at.z > -60 && Math.abs(at.x) < 60) {
            return true;
        }
        for (int id = 0; id < 2; id++) {
            Mannequin guard = this.guards.find(level, id);
            if (guard == null) {
                continue;
            }
            if (guard.getHealth() < guard.getMaxHealth() || guard.hurtTime > 0) {
                return true;
            }
            if (guard.distanceTo(player) < 16 && guard.hasLineOfSight(player)) {
                return true;
            }
        }
        return false;
    }

    // World setup: once per world, again when the layout changes. Saved worlds keep their edits.

    private void setUpWorld(ServerLevel level) {
        GameRules rules = level.getGameRules();
        rules.set(GameRules.SPAWN_MOBS, false, this.server);
        rules.set(GameRules.SPAWN_MONSTERS, false, this.server);
        rules.set(GameRules.ADVANCE_TIME, false, this.server);
        rules.set(GameRules.ADVANCE_WEATHER, false, this.server);
        rules.set(GameRules.IMMEDIATE_RESPAWN, true, this.server);
        rules.set(GameRules.SHOW_DEATH_MESSAGES, false, this.server);
        rules.set(GameRules.MOB_GRIEFING, false, this.server);
        rules.set(GameRules.KEEP_INVENTORY, true, this.server);
        rules.set(GameRules.SHOW_ADVANCEMENT_MESSAGES, false, this.server);
        // Mission bots drop nothing.
        rules.set(GameRules.MOB_DROPS, false, this.server);
        this.command("time set 23200");
        this.command("weather clear");
        this.command("worldborder center 0 0");
        this.command("worldborder set 500");
        this.command("setworldspawn 2 65 172 180");
        this.command("scoreboard objectives add " + OBJECTIVE + " dummy");
        this.command("scoreboard objectives setdisplay list " + OBJECTIVE);
        // maz_35 by the bridge, facing the player.
        if (findTagged(level, "unstable_maz") == null) {
            Mannequin maz = summonMannequin(level, MAZ.x, MAZ.y, MAZ.z, "maz_35", "unstable_maz", "unstable_cast");
            if (maz != null) {
                maz.setYRot(-120.0F);
                maz.setYHeadRot(-120.0F);
                maz.setYBodyRot(-120.0F);
            }
        }
        Doors.set(level, Doors.VAULT_ARCH, false);
        Doors.set(level, Doors.VAULT_WEST, false);
        Doors.set(level, Doors.VAULT_EAST, false);
        this.dressProps(level);
        if (this.stage.ordinal() <= Stage.BOOK.ordinal()) {
            this.putBook(level);
        }
        if (this.stage.ordinal() <= Stage.GATE_FIGHT.ordinal()) {
            this.guards.spawn(level, this.guardsDown);
        }
        this.layout = LAYOUT;
        this.save();
    }

    /**
     * The banners' flower, once each is loaded: the map's blocks carry no block data, so each plain
     * banner gets its pattern the first time its chunk is there (kept by the world from then on).
     */
    private void dressBanners(ServerLevel level) {
        for (int[] at : BANNERS) {
            BlockPos pos = new BlockPos(at[0], at[1], at[2]);
            if (level.isLoaded(pos)
                    && level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.BannerBlockEntity banner
                    && banner.getPatterns().layers().isEmpty()) {
                this.command("data merge block " + at[0] + " " + at[1] + " " + at[2]
                        + " {patterns:[{pattern:\"minecraft:flower\",color:\"yellow\"}]}");
            }
        }
    }

    /** The three documents' props, with Interaction entities to read them (Trading-Road.md). */
    private void dressProps(ServerLevel level) {
        // Gatehouse duty desk inside the west tower, a cold lantern and a second chair.
        this.command("setblock -14 65 58 minecraft:stripped_spruce_wood");
        this.command("setblock -14 65 57 minecraft:stripped_spruce_wood");
        this.command("setblock -14 66 57 minecraft:lantern");
        this.command("setblock -15 65 58 minecraft:spruce_stairs[facing=west]");
        this.command("setblock -15 65 56 minecraft:spruce_stairs[facing=north]");
        this.paper(level, "night_watch", -13.5, 66.0, 58.5);
        // The vault's side shelf: a broken crate and its matching seal.
        this.command("setblock -22 65 -18 minecraft:barrel[facing=up,open=true]");
        this.command("setblock -22 66 -18 minecraft:red_candle");
        this.command("setblock -22 65 -17 minecraft:spruce_slab[type=top]");
        this.paper(level, "seizure_receipt", -21.5, 66.0, -16.5);
        // The back-left stash, on the delivery desk under the red awning.
        this.paper(level, "folded_note", -53.5, 67.0, -47.5);
    }

    private void paper(ServerLevel level, String id, double x, double y, double z) {
        if (findTagged(level, "unstable_paper_" + id) == null) {
            this.command(String.format(java.util.Locale.ROOT,
                    "summon minecraft:item_display %.2f %.3f %.2f {item:{id:\"minecraft:paper\",count:1},"
                            + "transformation:{left_rotation:[0.7071f,0f,0f,0.7071f],right_rotation:[0f,0f,0f,1f],translation:[0f,0.02f,0f],scale:[0.55f,0.55f,0.55f]},"
                            + "Tags:[\"unstable_paper_%s\",\"unstable_cast\"]}",
                    x, y, z, id));
        }
        this.interaction(level, "unstable_doc_" + id, x, y - 0.1, z, 0.9F, 0.5F);
    }

    private void interaction(ServerLevel level, String tag, double x, double y, double z, float width, float height) {
        if (findTagged(level, tag) != null) {
            return;
        }
        this.command(String.format(java.util.Locale.ROOT,
                "summon minecraft:interaction %.2f %.2f %.2f {width:%.2ff,height:%.2ff,response:1b,Tags:[\"%s\",\"unstable_cast\"]}",
                x, y, z, width, height, tag));
    }

    static @Nullable Mannequin summonMannequin(ServerLevel level, double x, double y, double z, String name, String... tags) {
        Mannequin mannequin = net.minecraft.world.entity.EntityTypes.MANNEQUIN.create(level, net.minecraft.world.entity.EntitySpawnReason.EVENT);
        if (mannequin == null) {
            return null;
        }
        // Its profile names the skin the client gives it (MissionSkins); no description under it.
        String snbt = "{profile:{name:\"" + name + "\"},hide_description:1b}";
        try {
            net.minecraft.nbt.CompoundTag tag = net.minecraft.nbt.TagParser.parseCompoundFully(snbt);
            mannequin.load(net.minecraft.world.level.storage.TagValueInput.create(
                    net.minecraft.util.ProblemReporter.DISCARDING, level.registryAccess(), mergeInto(mannequin, tag)));
        } catch (Exception e) {
            LOGGER.warn("Couldn't set up a mission character", e);
        }
        mannequin.setPos(x, y, z);
        for (String tag : tags) {
            mannequin.addTag(tag);
        }
        level.addFreshEntity(mannequin);
        return mannequin;
    }

    private static net.minecraft.nbt.CompoundTag mergeInto(Entity entity, net.minecraft.nbt.CompoundTag extra) {
        try (net.minecraft.util.ProblemReporter.ScopedCollector reporter =
                new net.minecraft.util.ProblemReporter.ScopedCollector(LOGGER)) {
            net.minecraft.world.level.storage.TagValueOutput output =
                    net.minecraft.world.level.storage.TagValueOutput.createWithContext(reporter, entity.registryAccess());
            entity.saveWithoutId(output);
            net.minecraft.nbt.CompoundTag tag = output.buildResult();
            tag.merge(extra);
            return tag;
        }
    }

    private static @Nullable Entity findTagged(ServerLevel level, String tag) {
        for (Entity entity : level.getAllEntities()) {
            if (entity.entityTags().contains(tag)) {
                return entity;
            }
        }
        return null;
    }

    // The book: a real item, stamped with the run.

    /** Puts this run's book in the chest's slot 13 (the chest's other slots are left as they are). */
    private void putBook(ServerLevel level) {
        if (level.getBlockEntity(CHEST) instanceof Container chest) {
            chest.setItem(CHEST_SLOT, MissionKit.book(this.attempt));
            chest.setChanged();
        } else {
            LOGGER.warn("[Unstable] The vault chest is missing at {}", CHEST);
        }
    }

    /** Whether the player has this run's book: in the inventory, or also on the cursor mid-move. */
    private boolean holds(ServerPlayer player, boolean cursorToo) {
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (MissionKit.isBook(inventory.getItem(i), this.attempt)) {
                return true;
            }
        }
        return cursorToo && MissionKit.isBook(player.containerMenu.getCarried(), this.attempt);
    }

    /** This run's book is in the marked barrel. */
    private boolean delivered(ServerLevel level) {
        if (level.getBlockEntity(BARREL) instanceof Container barrel) {
            for (int i = 0; i < barrel.getContainerSize(); i++) {
                if (MissionKit.isBook(barrel.getItem(i), this.attempt)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Every copy of the quest book anywhere it can be: the player, the chest, the barrel, the ground. */
    private void removeBooks(ServerLevel level, @Nullable ServerPlayer player) {
        if (player != null) {
            Inventory inventory = player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                if (MissionKit.isQuestBook(inventory.getItem(i))) {
                    inventory.setItem(i, ItemStack.EMPTY);
                }
            }
            if (MissionKit.isQuestBook(player.containerMenu.getCarried())) {
                player.containerMenu.setCarried(ItemStack.EMPTY);
            }
        }
        for (BlockPos pos : new BlockPos[] {CHEST, BARREL}) {
            if (level.getBlockEntity(pos) instanceof Container container) {
                for (int i = 0; i < container.getContainerSize(); i++) {
                    if (MissionKit.isQuestBook(container.getItem(i))) {
                        container.setItem(i, ItemStack.EMPTY);
                    }
                }
                container.setChanged();
            }
        }
        List<Entity> dropped = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof ItemEntity item && MissionKit.isQuestBook(item.getItem())) {
                dropped.add(entity);
            }
        }
        dropped.forEach(Entity::discard);
    }

    // The player.

    private @Nullable ServerPlayer player() {
        List<ServerPlayer> players = this.server.getPlayerList().getPlayers();
        return players.isEmpty() ? null : players.get(0);
    }

    private void joined(ServerLevel level, ServerPlayer player) {
        player.setGameMode(GameType.ADVENTURE);
        if (this.died) {
            this.died = false;
            this.respawnAtCheckpoint(level, player);
            return;
        }
        // A reload: the progress and the enemies still standing, as they were.
        switch (this.stage) {
            case BRIEF -> this.teleport(player, START, 180.0F, 0.0F);
            case APPROACH, GATE_FIGHT -> this.guards.spawn(level, this.guardsDown);
            case GRACE, VAULT_FIGHT -> {
                // Mid-fight reload: the fight again from the pre-book checkpoint (one consistent snapshot).
                this.failToCheckpoint(level, player);
            }
            case STASH -> this.sealVault(false);
            default -> {}
        }
    }

    private void teleport(ServerPlayer player, Vec3 to, float yRot, float xRot) {
        player.teleportTo(this.server.overworld(), to.x, to.y, to.z, Set.of(), yRot, xRot, true);
    }

    private void sealVault(boolean shut) {
        this.doors.move(Doors.VAULT_ARCH, shut);
        this.doors.move(Doors.VAULT_WEST, shut);
        this.doors.move(Doors.VAULT_EAST, shut);
    }

    private static boolean inVault(double x, double y, double z) {
        return Math.abs(x) < 23.5 && z > -23.5 && z < 11.5 && y >= 64 && y < 76;
    }

    /** During the grace and the fight the vault holds the player; pearls that would land outside come back. */
    private void keepInVault(ServerLevel level, ServerPlayer player) {
        Vec3 at = player.position();
        if (inVault(at.x, at.y, at.z)) {
            this.safe = at;
        } else {
            this.teleport(player, this.safe, player.getYRot(), player.getXRot());
        }
        List<ThrownEnderpearl> outside = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof ThrownEnderpearl pearl && !inVault(pearl.getX(), Math.min(pearl.getY(), 70), pearl.getZ())) {
                outside.add(pearl);
            }
        }
        for (ThrownEnderpearl pearl : outside) {
            // A pearl that would land outside the sealed vault is caught: the player keeps it.
            pearl.discard();
            player.getInventory().add(new ItemStack(Items.ENDER_PEARL));
        }
    }

    /**
     * Off the route: after four seconds beyond 38 blocks a gentle warning; beyond 55, back to the
     * last safe point on the route, progress kept.
     */
    private void guardRoute(ServerPlayer player, double[][][] routes) {
        Vec3 at = player.position();
        double distance = Double.MAX_VALUE;
        for (double[][] route : routes) {
            distance = Math.min(distance, distanceToRoute(at, route));
        }
        if (distance < 20) {
            this.safe = at;
        }
        if (distance > 55) {
            this.teleport(player, this.safe, player.getYRot(), player.getXRot());
            this.offRouteTicks = 0;
            return;
        }
        if (distance > 38) {
            this.offRouteTicks++;
            if (this.offRouteTicks == 80 || this.offRouteTicks > 80 && this.offRouteTicks % 60 == 0) {
                player.sendSystemMessage(Component.literal("Head back to the marker"), true);
            }
        } else {
            this.offRouteTicks = 0;
        }
    }

    private static double distanceToRoute(Vec3 at, double[][] route) {
        double best = Double.MAX_VALUE;
        for (int i = 0; i + 1 < route.length; i++) {
            double ax = route[i][0], az = route[i][1], bx = route[i + 1][0], bz = route[i + 1][1];
            double vx = bx - ax, vz = bz - az;
            double t = ((at.x - ax) * vx + (at.z - az) * vz) / Math.max(1e-6, vx * vx + vz * vz);
            t = Math.max(0, Math.min(1, t));
            best = Math.min(best, Math.hypot(at.x - (ax + vx * t), at.z - (az + vz * t)));
        }
        return best;
    }

    // Interactions: the documents.

    private void interact(Interaction target, ServerPlayer player, boolean attack) {
        if (attack) {
            return;
        }
        for (int i = 0; i < DOCS.length; i++) {
            if (target.entityTags().contains("unstable_doc_" + DOCS[i])) {
                this.read(i);
            }
        }
    }

    /** A document read: kept by ID at once (never an item, never given twice); the world keeps running. */
    private void read(int doc) {
        boolean found = this.docs.add(DOCS[doc]);
        this.reads++;
        this.readDoc = doc;
        ServerPlayer player = this.player();
        if (player != null) {
            this.server.overworld().playSound(null, player.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1.0F, 1.0F);
        }
        if (found) {
            LOGGER.info("[Unstable] Document found: {}", DOCS[doc]);
            this.save();
        }
    }

    /**
     * After a death (or a lost book): at the gate, the gate encounter again from its checkpoint;
     * before the book, the court with the gate cleared; from the pickup on, the pre-book checkpoint.
     * Each checkpoint puts back exactly the inventory saved with it; none hands out new supplies.
     */
    private void respawnAtCheckpoint(ServerLevel level, ServerPlayer player) {
        switch (this.stage) {
            case BRIEF -> this.teleport(player, START, 180.0F, 0.0F);
            case APPROACH, GATE_FIGHT -> {
                this.stage = Stage.APPROACH;
                this.guardsDown.clear();
                this.guards.clear(level);
                this.guards.spawn(level, this.guardsDown);
                restore(player, this.startKit);
                this.teleport(player, GATE_RETRY, 180.0F, 0.0F);
            }
            case BOOK -> {
                restore(player, this.gateCleared);
                this.teleport(player, COURT, 180.0F, 0.0F);
            }
            case GRACE, VAULT_FIGHT, STASH -> {
                this.failToCheckpoint(level, player);
                return;
            }
            default -> {
                return;
            }
        }
        player.inventoryMenu.broadcastChanges();
        player.sendSystemMessage(Component.literal("Back to the checkpoint"), true);
        this.save();
    }

    /** mission.mjs FAILED: the pre-book checkpoint, a new run ID, the book back in the chest, the vault open. */
    private void failToCheckpoint(ServerLevel level, ServerPlayer player) {
        this.removeBooks(level, player);
        this.attempt++;
        this.stage = Stage.BOOK;
        this.age = 0;
        this.missing = 0;
        this.down.clear();
        this.bandits.clear(level);
        Doors.set(level, Doors.VAULT_ARCH, false);
        Doors.set(level, Doors.VAULT_WEST, false);
        Doors.set(level, Doors.VAULT_EAST, false);
        this.putBook(level);
        restore(player, this.preBook);
        if (player.containerMenu != player.inventoryMenu) {
            player.closeContainer();
        }
        player.setHealth(player.getMaxHealth());
        player.clearFire();
        this.teleport(player, RETRY, 180.0F, 10.0F);
        player.inventoryMenu.broadcastChanges();
        player.sendSystemMessage(Component.literal("Back to the checkpoint"), true);
        this.save();
    }

    private static void restore(ServerPlayer player, @Nullable Snapshot snapshot) {
        if (snapshot != null) {
            snapshot.apply(player);
        }
    }

    // The ending: one transaction.

    /**
     * The delivery (Trading-Road.md): consume the book, mark the delivery, Mission 01 complete, the
     * first-clear reward merged into the inventory (partial stacks first, then empty slots, the rest
     * in the tray), the Mission 02 unlock and the receipt, all in one save. A repeat changes nothing.
     */
    private void deliver(ServerLevel level, ServerPlayer player) {
        if (this.paid) {
            return;
        }
        this.removeBooks(level, player);
        int[] given = new int[3];
        int[] trayed = new int[3];
        Item[] items = {Items.GOLDEN_APPLE, Items.WIND_CHARGE, Items.ENDER_PEARL};
        int[] amounts = {REWARD_APPLES, REWARD_CHARGES, REWARD_PEARLS};
        for (int i = 0; i < items.length; i++) {
            int left = addTo(player.getInventory(), new ItemStack(items[i], amounts[i]));
            given[i] = amounts[i] - left;
            trayed[i] = left;
            while (left > 0) {
                int part = Math.min(left, items[i].getDefaultMaxStackSize());
                this.tray.add(new ItemStack(items[i], part));
                left -= part;
            }
        }
        JsonObject result = new JsonObject();
        result.addProperty("id", "m01-" + Long.toHexString(this.server.overworld().getSeed() ^ System.nanoTime()));
        result.addProperty("mission", "01");
        result.addProperty("apples", given[0]);
        result.addProperty("charges", given[1]);
        result.addProperty("pearls", given[2]);
        result.addProperty("trayApples", trayed[0]);
        result.addProperty("trayCharges", trayed[1]);
        result.addProperty("trayPearls", trayed[2]);
        result.addProperty("receiptFound", this.docs.contains("seizure_receipt"));
        this.receipt = result;
        this.paid = true;
        this.stage = Stage.PASSED;
        if (!this.docs.contains("seizure_receipt")) {
            // maz_35's copy keeps the story whole.
            this.docs.add("seizure_receipt");
        }
        player.inventoryMenu.broadcastChanges();
        this.save();
        this.saveJournal();
        LOGGER.info("[Unstable] Delivered: reward {} apples, {} wind charges, {} pearls given; tray {} {} {}",
                given[0], given[1], given[2], trayed[0], trayed[1], trayed[2]);
        // After the save: the cleared world and the cues.
        this.command(String.format(java.util.Locale.ROOT,
                "summon minecraft:item_display %.2f %.2f %.2f {item:{id:\"minecraft:written_book\",count:1},"
                        + "transformation:{left_rotation:[0.7071f,0f,0f,0.7071f],right_rotation:[0f,0f,0f,1f],translation:[0f,0.03f,0f],scale:[0.5f,0.5f,0.5f]},"
                        + "Tags:[\"unstable_record\",\"unstable_cast\"]}",
                RECORD.x, RECORD.y, RECORD.z));
        this.command("setblock -51 67 -48 minecraft:red_candle[candles=2]");
        level.playSound(null, BARREL, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 1.0F, 0.9F);
        this.shoutAs("maz_35", "See that stamp on the crate? I know the trader. He can get us through the prison checkpoint.");
        this.shoutAs("maz_35", result.get("receiptFound").getAsBoolean()
                ? "And you found the seizure receipt yourself. That's his shipment, all right."
                : "I copied the seizure receipt off their board. It's in your documents.");
    }

    /** Adds a stack the way the reward must: partial stacks first, then empty slots. Returns what didn't fit. */
    static int addTo(Inventory inventory, ItemStack stack) {
        int left = stack.getCount();
        for (int i = 0; i < Inventory.INVENTORY_SIZE && left > 0; i++) {
            ItemStack slot = inventory.getItem(i);
            if (!slot.isEmpty() && ItemStack.isSameItemSameComponents(slot, stack) && slot.getCount() < slot.getMaxStackSize()) {
                int moved = Math.min(left, slot.getMaxStackSize() - slot.getCount());
                slot.grow(moved);
                left -= moved;
            }
        }
        for (int i = 0; i < Inventory.INVENTORY_SIZE && left > 0; i++) {
            if (inventory.getItem(i).isEmpty()) {
                int moved = Math.min(left, stack.getMaxStackSize());
                inventory.setItem(i, stack.copyWithCount(moved));
                left -= moved;
            }
        }
        return left;
    }

    private void shoutAs(String who, String line) {
        for (ServerPlayer player : this.server.getPlayerList().getPlayers()) {
            player.sendSystemMessage(Component.literal(who + ": \u201C" + line + "\u201D"));
        }
    }

    private void command(String command) {
        CommandSourceStack source = this.server.createCommandSourceStack().withSuppressedOutput();
        this.server.getCommands().performPrefixedCommand(source, command);
    }

    private void score(String holder, int value) {
        this.command("scoreboard players set " + holder + " " + OBJECTIVE + " " + value);
    }

    /** The stage, the counts, the book phase, documents, parries and reward, for the client, through the scoreboard. */
    private void syncScore() {
        if (this.syncedKey != this.devKey) {
            this.syncedKey = this.devKey;
            this.score("#key", this.devKey);
        }
        if (this.syncedStage != this.stage.ordinal()) {
            this.syncedStage = this.stage.ordinal();
            this.score("stage", this.syncedStage);
            this.score("attempt", this.attempt);
        }
        if (this.syncedDown != this.down.size()) {
            this.syncedDown = this.down.size();
            this.score("down", this.syncedDown);
        }
        if (this.syncedGuards != this.guardsDown.size()) {
            this.syncedGuards = this.guardsDown.size();
            this.score("guards", this.syncedGuards);
        }
        if (this.syncedDifficulty != this.difficulty) {
            this.syncedDifficulty = this.difficulty;
            this.score("#difficulty", this.difficulty);
        }
        if (this.syncedMissing != this.missing) {
            this.syncedMissing = this.missing;
            this.score("missing", this.missing);
        }
        if (this.syncedParries != Parry.count()) {
            this.syncedParries = Parry.count();
            this.score("parry", this.syncedParries);
        }
        int bits = 0;
        for (int i = 0; i < DOCS.length; i++) {
            if (this.docs.contains(DOCS[i])) {
                bits |= 1 << i;
            }
        }
        if (this.syncedDocs != bits) {
            this.syncedDocs = bits;
            this.score("docs", bits);
        }
        if (this.syncedReads != this.reads) {
            this.syncedReads = this.reads;
            this.score("#readDoc", this.readDoc);
            this.score("#reads", this.reads);
        }
        if (this.syncedLost != this.lost) {
            this.syncedLost = this.lost;
            this.score("#lost", this.lost);
        }
        JsonObject result = this.receipt;
        int reward = result == null ? 0 : 1 + this.tray.size();
        if (this.syncedReward != reward && result != null) {
            this.syncedReward = reward;
            this.score("rApples", result.get("apples").getAsInt());
            this.score("rCharges", result.get("charges").getAsInt());
            this.score("rPearls", result.get("pearls").getAsInt());
            int trayed = 0;
            for (ItemStack stack : this.tray) {
                trayed += stack.getCount();
            }
            this.score("rTray", trayed);
            this.score("rFound", result.get("receiptFound").getAsBoolean() ? 1 : 0);
        }
    }

    // Starting over, and the developer controls (/unstable dev ...), nothing in the game's menus.

    /** A fresh mission: every enemy back, the book in the chest; the kit only if never given. */
    private void restart() {
        ServerLevel level = this.server.overworld();
        ServerPlayer player = this.player();
        this.bandits.clear(level);
        this.guards.clear(level);
        this.removeBooks(level, player);
        this.stage = Stage.BRIEF;
        this.briefAnchor = START;
        this.down.clear();
        this.guardsDown.clear();
        this.attempt++;
        this.age = 0;
        this.missing = 0;
        this.paid = false;
        this.receipt = null;
        this.tray.clear();
        this.kitGiven = false;
        this.startKit = null;
        this.gateCleared = null;
        this.preBook = null;
        Doors.set(level, Doors.VAULT_ARCH, false);
        Doors.set(level, Doors.VAULT_WEST, false);
        Doors.set(level, Doors.VAULT_EAST, false);
        Entity record = findTagged(level, "unstable_record");
        if (record != null) {
            record.discard();
        }
        this.command("setblock -51 67 -48 minecraft:air");
        this.putBook(level);
        this.guards.spawn(level, this.guardsDown);
        if (player != null) {
            player.getInventory().clearContent();
            this.teleport(player, START, 180.0F, 0.0F);
        }
        this.save();
    }

    /** To the road before the gate, briefing skipped. */
    private void jumpToGate() {
        if (this.stage == Stage.BRIEF) {
            this.event("skip", -1);
        }
        ServerPlayer player = this.player();
        if (player != null) {
            this.teleport(player, new Vec3(0.5, 65, 100.5), 180.0F, 0.0F);
        }
    }

    /** Both guards down, then to the vault chest. */
    private void jumpToBook() {
        this.jumpToGate();
        if (this.stage == Stage.APPROACH) {
            this.event("alarm", -1);
        }
        if (this.stage == Stage.GATE_FIGHT) {
            for (int id = 0; id < 2; id++) {
                this.devKill(this.guards, id);
                this.event("guard", id);
            }
        }
        ServerPlayer player = this.player();
        if (player != null) {
            this.teleport(player, new Vec3(0.5, 65, -5.5), 180.0F, 25.0F);
        }
    }

    /** The book from the chest into the inventory, as a completed pickup by hand would (the chest's slot empties). */
    private void devTake() {
        ServerPlayer player = this.player();
        ServerLevel level = this.server.overworld();
        if (player != null && this.stage == Stage.BOOK && level.getBlockEntity(CHEST) instanceof Container chest) {
            ItemStack book = chest.removeItemNoUpdate(CHEST_SLOT);
            chest.setChanged();
            if (!book.isEmpty()) {
                player.getInventory().add(book);
            }
        }
    }

    /** Throws the book far out of reach: the missing-book rule's test. */
    private void devLose() {
        ServerPlayer player = this.player();
        if (player == null) {
            return;
        }
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (MissionKit.isBook(inventory.getItem(i), this.attempt)) {
                ItemStack book = inventory.removeItemNoUpdate(i);
                ItemEntity item = new ItemEntity(this.server.overworld(), player.getX(), player.getY() + 12, player.getZ(), book);
                item.setPickUpDelay(32767);
                this.server.overworld().addFreshEntity(item);
            }
        }
    }

    /** The five down, then to the marked barrel. */
    private void jumpToStash() {
        ServerPlayer player = this.player();
        if (this.stage == Stage.GRACE) {
            this.event("spawn", -1);
        }
        if (this.stage == Stage.VAULT_FIGHT) {
            for (int id = 0; id < 5; id++) {
                this.devKill(this.bandits, id);
                this.event("kill", id);
            }
        }
        if (player != null) {
            this.teleport(player, new Vec3(-51.5, 65, -44.5), 180.0F, 30.0F);
        }
    }

    /** The book from the inventory into the marked barrel, as a player's click would. */
    private void devDeliver() {
        ServerPlayer player = this.player();
        ServerLevel level = this.server.overworld();
        if (player == null || !(level.getBlockEntity(BARREL) instanceof Container barrel)) {
            return;
        }
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (MissionKit.isBook(inventory.getItem(i), this.attempt)) {
                for (int slot = 0; slot < barrel.getContainerSize(); slot++) {
                    if (barrel.getItem(slot).isEmpty()) {
                        barrel.setItem(slot, inventory.removeItemNoUpdate(i));
                        barrel.setChanged();
                        return;
                    }
                }
            }
        }
    }

    private void devDocs() {
        for (int i = 0; i < DOCS.length; i++) {
            this.read(i);
        }
    }

    /** Sets the pearls the player carries to exactly {@code count} (the reward math test). */
    private void devPearls(int count) {
        ServerPlayer player = this.player();
        if (player == null) {
            return;
        }
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i).is(Items.ENDER_PEARL)) {
                inventory.setItem(i, ItemStack.EMPTY);
            }
        }
        if (count > 0) {
            inventory.add(new ItemStack(Items.ENDER_PEARL, count));
        }
        player.inventoryMenu.broadcastChanges();
    }

    /** Fills every empty main slot (the overflow test). */
    private void devFill() {
        ServerPlayer player = this.player();
        if (player == null) {
            return;
        }
        Inventory inventory = player.getInventory();
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            if (inventory.getItem(i).isEmpty()) {
                inventory.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
            }
        }
        player.inventoryMenu.broadcastChanges();
    }

    /** The player dies where they stand: the checkpoint test. */
    private void devDie() {
        ServerPlayer player = this.player();
        if (player != null) {
            player.kill(this.server.overworld());
        }
    }

    private void devKill(Bandits group, int id) {
        Mannequin enemy = group.find(this.server.overworld(), id);
        if (enemy != null) {
            enemy.kill(this.server.overworld());
        }
    }

    // The difficulty benchmark, a developer control.

    private void startBench() {
        this.bench = new Bench();
        LOGGER.info("[Unstable] Bench: 5 runs of 12 s per difficulty, each group, against a still, armoured player");
    }

    /**
     * Delivered damage over equal time against the same still, armoured player (the mission's kit),
     * healed after every hit so a run never ends early: five runs per difficulty for each group, the
     * median reported and compared with Hard's. The mission's own state is set aside meanwhile and
     * started over afterwards.
     */
    private static final class Bench {
        private static final int RUN_TICKS = 240;
        private static final int SETTLE_TICKS = 30;
        private static final int RUNS = 5;
        private int group;
        private int mode = 2;
        private int run;
        private int ticks = -SETTLE_TICKS;
        private final float[][][] results = new float[2][3][RUNS];

        /** True when done. */
        boolean tick(Mission mission, ServerLevel level, ServerPlayer player) {
            Bandits squad = this.group == 0 ? mission.guards : mission.bandits;
            Vec3 spot = this.group == 0 ? new Vec3(0.5, 65, 100.5) : new Vec3(0.5, 65, -4.5);
            if (this.ticks == -SETTLE_TICKS) {
                mission.guards.clear(level);
                mission.bandits.clear(level);
                squad.setProfile(Bandits.profile(this.mode));
                squad.bench = true;
                squad.dealt = 0;
                Doors.set(level, Doors.VAULT_ARCH, false);
                if (!mission.kitGiven || mission.startKit == null) {
                    MissionKit.give(player);
                }
                player.setHealth(player.getMaxHealth());
                squad.spawn(level, Set.of());
            }
            player.setHealth(Math.max(player.getHealth(), 1.0F));
            player.getFoodData().setFoodLevel(20);
            if (player.position().distanceToSqr(spot) > 0.04) {
                mission.teleport(player, spot, 180.0F, 0.0F);
                player.setDeltaMovement(Vec3.ZERO);
            }
            if (this.ticks == 0) {
                squad.dealt = 0;
            }
            squad.tick(level, player, Set.of());
            this.ticks++;
            if (this.ticks < RUN_TICKS) {
                return false;
            }
            this.results[this.group][this.mode][this.run] = squad.dealt;
            LOGGER.info("[Unstable] Bench {} {} run {}: {} damage in {} s", squad.kind().label(), Bandits.profile(this.mode).name(),
                    this.run + 1, String.format(java.util.Locale.ROOT, "%.1f", squad.dealt), RUN_TICKS / 20);
            squad.bench = false;
            squad.clear(level);
            this.ticks = -SETTLE_TICKS;
            if (++this.run < RUNS) {
                return false;
            }
            this.run = 0;
            if (--this.mode >= 0) {
                return false;
            }
            this.mode = 2;
            if (++this.group < 2) {
                return false;
            }
            for (int g = 0; g < 2; g++) {
                float hard = median(this.results[g][2]);
                StringBuilder line = new StringBuilder("[Unstable] Bench summary " + (g == 0 ? "Guards" : "Bandits") + ":");
                for (int m = 2; m >= 0; m--) {
                    float value = median(this.results[g][m]);
                    line.append(String.format(java.util.Locale.ROOT, " %s median %.1f (%.0f%% of Hard)",
                            Bandits.profile(m).name(), value, hard > 0 ? 100.0 * value / hard : 0.0));
                }
                LOGGER.info(line.toString());
            }
            LOGGER.info("[Unstable] Bench done");
            mission.restart();
            return true;
        }

        private static float median(float[] values) {
            float[] sorted = values.clone();
            java.util.Arrays.sort(sorted);
            return sorted[sorted.length / 2];
        }
    }

    /** An inventory, every slot and the selected one, saved with a checkpoint (section 4). */
    private record Snapshot(List<ItemStack> items, int selected) {
        static Snapshot of(ServerPlayer player) {
            Inventory inventory = player.getInventory();
            List<ItemStack> items = new ArrayList<>();
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                items.add(inventory.getItem(i).copy());
            }
            return new Snapshot(items, inventory.getSelectedSlot());
        }

        /** The same, without any quest book (a checkpoint never holds one). */
        Snapshot withoutBook() {
            List<ItemStack> kept = new ArrayList<>();
            for (ItemStack item : this.items) {
                kept.add(MissionKit.isQuestBook(item) ? ItemStack.EMPTY : item);
            }
            return new Snapshot(kept, this.selected);
        }

        void apply(ServerPlayer player) {
            Inventory inventory = player.getInventory();
            for (int i = 0; i < inventory.getContainerSize() && i < this.items.size(); i++) {
                inventory.setItem(i, this.items.get(i).copy());
            }
            inventory.setSelectedSlot(this.selected);
        }

        JsonObject toJson(MinecraftServer server) {
            RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
            JsonArray slots = new JsonArray();
            for (ItemStack item : this.items) {
                slots.add(ItemStack.OPTIONAL_CODEC.encodeStart(ops, item).result().orElse(new JsonObject()));
            }
            JsonObject json = new JsonObject();
            json.add("slots", slots);
            json.addProperty("selected", this.selected);
            return json;
        }

        static @Nullable Snapshot fromJson(MinecraftServer server, @Nullable JsonElement element) {
            if (element == null || !element.isJsonObject()) {
                return null;
            }
            RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
            JsonObject json = element.getAsJsonObject();
            List<ItemStack> items = new ArrayList<>();
            for (JsonElement slot : json.getAsJsonArray("slots")) {
                items.add(ItemStack.OPTIONAL_CODEC.parse(ops, slot).result().orElse(ItemStack.EMPTY));
            }
            return new Snapshot(items, json.get("selected").getAsInt());
        }
    }

    // Saving: the world's folder, on every change, written whole then moved into place.

    private Path file() {
        return this.server.getWorldPath(LevelResource.ROOT).resolve(FILE);
    }

    private void save() {
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, this.server.registryAccess());
        JsonObject json = new JsonObject();
        json.addProperty("version", 3);
        json.addProperty("stage", this.stage.name());
        JsonArray downs = new JsonArray();
        this.down.forEach(downs::add);
        json.add("down", downs);
        JsonArray guardDowns = new JsonArray();
        this.guardsDown.forEach(guardDowns::add);
        json.add("guardsDown", guardDowns);
        JsonArray found = new JsonArray();
        this.docs.forEach(found::add);
        json.add("docs", found);
        json.addProperty("paid", this.paid);
        json.addProperty("layout", this.layout);
        json.addProperty("kitGiven", this.kitGiven);
        json.addProperty("attempt", this.attempt);
        json.addProperty("difficulty", this.difficulty);
        json.addProperty("tipShown", this.tipShown);
        JsonObject result = this.receipt;
        if (result != null) {
            json.add("receipt", result);
        }
        JsonArray trayJson = new JsonArray();
        for (ItemStack stack : this.tray) {
            trayJson.add(ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack).result().orElse(new JsonObject()));
        }
        json.add("tray", trayJson);
        Snapshot start = this.startKit;
        Snapshot gate = this.gateCleared;
        Snapshot pre = this.preBook;
        if (start != null) {
            json.add("startKit", start.toJson(this.server));
        }
        if (gate != null) {
            json.add("gateCleared", gate.toJson(this.server));
        }
        if (pre != null) {
            json.add("preBook", pre.toJson(this.server));
        }
        try {
            Path file = this.file();
            Path partial = file.resolveSibling(FILE + ".partial");
            Files.writeString(partial, json.toString(), StandardCharsets.UTF_8);
            Files.move(partial, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOGGER.warn("Couldn't save the mission", e);
        }
    }

    private void load() {
        try {
            Path file = this.file();
            if (!Files.isRegularFile(file)) {
                return;
            }
            RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, this.server.registryAccess());
            JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            String stage = json.get("stage").getAsString();
            // Older saves: the lectern's stages become the chest's (the vault interaction only).
            this.stage = switch (stage) {
                case "LOCK" -> Stage.APPROACH;
                case "FIGHT" -> Stage.BOOK;
                case "TREE" -> Stage.STASH;
                default -> Stage.valueOf(stage);
            };
            for (JsonElement id : json.getAsJsonArray("down")) {
                this.down.add(id.getAsInt());
            }
            if (json.has("guardsDown")) {
                for (JsonElement id : json.getAsJsonArray("guardsDown")) {
                    this.guardsDown.add(id.getAsInt());
                }
            }
            if (json.has("docs")) {
                for (JsonElement id : json.getAsJsonArray("docs")) {
                    this.docs.add(id.getAsString());
                }
            }
            this.paid = json.get("paid").getAsBoolean();
            this.layout = json.has("layout") ? json.get("layout").getAsInt() : 0;
            this.kitGiven = json.get("kitGiven").getAsBoolean();
            this.attempt = json.has("attempt") ? json.get("attempt").getAsInt() : 0;
            this.difficulty = json.has("difficulty") ? json.get("difficulty").getAsInt() : 0;
            this.tipShown = json.has("tipShown") && json.get("tipShown").getAsBoolean();
            if (json.has("receipt") && json.get("receipt").isJsonObject()) {
                this.receipt = json.getAsJsonObject("receipt");
            }
            if (json.has("tray")) {
                for (JsonElement slot : json.getAsJsonArray("tray")) {
                    ItemStack stack = ItemStack.OPTIONAL_CODEC.parse(ops, slot).result().orElse(ItemStack.EMPTY);
                    if (!stack.isEmpty()) {
                        this.tray.add(stack);
                    }
                }
            }
            this.startKit = Snapshot.fromJson(this.server, json.get("startKit"));
            this.gateCleared = Snapshot.fromJson(this.server, json.get("gateCleared"));
            this.preBook = Snapshot.fromJson(this.server, json.get("preBook"));
        } catch (Exception e) {
            LOGGER.warn("Couldn't read the mission's save; starting it over", e);
        }
    }

    /** The story journal: the prison coordinates, once, for later. */
    private void saveJournal() {
        Path journalFile = this.server.getWorldPath(LevelResource.ROOT).resolve(JOURNAL);
        if (Files.isRegularFile(journalFile)) {
            return; // completion is recorded once
        }
        JsonObject journal = new JsonObject();
        journal.addProperty("mission", "The Prison Book");
        journal.addProperty("completed", true);
        JsonObject prison = new JsonObject();
        prison.addProperty("x", Campaign.PRISON.x());
        prison.addProperty("y", Campaign.PRISON.y());
        prison.addProperty("z", Campaign.PRISON.z());
        journal.add("prison", prison);
        try {
            Files.writeString(journalFile, journal.toString(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("Couldn't save the story journal", e);
        }
    }
}
