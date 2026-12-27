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
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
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
    private static final int LAYOUT = 5;

    public enum Stage {
        BRIEF, APPROACH, GATE_FIGHT, LOOT, BOOK, GRACE, VAULT_FIGHT, STASH, PASSED,
        /** Mission 02, The Market Run ({@link City}): its opening, the trades, and free after them. */
        M2_BRIEF, M2_CITY, M2_DONE,
        /** Mission 03, Breaking Wemmbu Out ({@link Prison}), and Mission 04, The Northern Council ({@link Council}). */
        M3_BRIEF, M3_PLAY, M3_PASSED, M4_BRIEF, M4_PLAY, M4_DONE
    }

    /** The optional documents, by stable ID (bit order on the scoreboard's {@code docs}). */
    static final String[] DOCS = {"night_watch", "seizure_receipt", "folded_note"};

    // Local positions (MissionMap: world y = local y + 64; paths and floors at world 65).
    static final Vec3 START = new Vec3(2.5, 65, 172.5);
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
    private boolean ruled;
    private boolean kitGiven;
    /** The run's ID: the book in the chest carries it; a book from an earlier run is not accepted. */
    private int attempt;
    /** 0 Easy, 1 Medium, 2 Hard: the page's choice, sent by the client. */
    private int difficulty = 1;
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
    private Vec3 briefAnchor = HALFWAY;
    private Vec3 safe = START;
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
    /** The campaign's inventory as last read or written (CampaignInventory), and its revision. */
    private @Nullable JsonObject campaignInventory;
    private int invRevision;
    /** The file's inventory is on the player (after the join): from then on the player's is written back. */
    private boolean inventoryLive;
    private int invHash;
    /**
     * Playing a passed mission again, on a copy: the campaign's inventory, receipt and tray stay as
     * they are in the file, nothing is given or kept, and the player's own things come back after.
     */
    private boolean replay;
    /** The last run finished was a replay (the client's card says so). */
    private boolean replayDone;
    /** A replay was left halfway: its enemies and book are cleared on joining. */
    private boolean replayLeft;
    private int syncedReplay = -1;
    private int nextThrow;
    private int outsideTicks;
    /** Mission 02's side: the trades, the crowd and the Law. */
    private final City city;
    /** The guards' gear on the ground when they fell; how long it has lain there; ticks with none left. */
    private int lootTotal;
    private int lootLeft;
    private int lootAge;
    private int lootNone;
    /** This run of Mission 01: when it began (game time), how often the player fell, and how long the last took. */
    private long runStart;
    private int runFalls;
    private int runTicks;
    private boolean runRecord;
    /** The best times, a difficulty each, in ticks; 0 for none. */
    private final int[] best = new int[3];
    /** Where the campaign stood when a replay began (Mission 02's stages): it goes on from there after. */
    private @Nullable Stage replayFrom;
    /** Lines said lately, for the client's captions. */
    private final List<JsonObject> said = new ArrayList<>();
    private int sayings;
    private String wire = "";
    /** Missions 03 and 04, each on its own map, and the step's checkpoint. */
    private final Prison prison;
    private final Council council;
    private @Nullable Snapshot chapterKit;
    /** The scene playing (Cinema.SCENES), or -1; its number, so each is played once; the shot and ticks into it. */
    private int scene = -1;
    private int scenes;
    private int shot = -1;
    private int shotTime;
    /** Chapter one has been finished at least once: its missions can be played again in any order. */
    private boolean finished;

    private Mission(MinecraftServer server) {
        this.server = server;
        this.city = new City(this);
        this.prison = new Prison(this);
        this.council = new Council(this);
    }

    /** The mission being played on a map of its own, if it's one of those. */
    private @Nullable Chapter chapter() {
        return switch (this.stage) {
            case M3_BRIEF, M3_PLAY, M3_PASSED -> this.prison;
            case M4_BRIEF, M4_PLAY, M4_DONE -> this.council;
            default -> null;
        };
    }

    private boolean chapterPlaying() {
        return this.stage == Stage.M3_BRIEF || this.stage == Stage.M3_PLAY || this.stage == Stage.M4_BRIEF || this.stage == Stage.M4_PLAY;
    }

    ServerLevel level() {
        return this.server.overworld();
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
        // No commands in the campaign, whatever an older version's World Options left switched on.
        server.getWorldData().setAllowCommands(false);
        instance = mission;
        Parry.reset();
        Bag.forget();
        return mission;
    }

    // Hooks.

    /** Each server tick (MinecraftServer.tickServer). */
    public static void tick(MinecraftServer server) {
        Mission mission = of(server);
        if (mission != null) {
            try {
                Fallen.tick(server);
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
                        .then(Commands.literal("shot").then(Commands.argument("shot", IntegerArgumentType.integer(0, 31))
                                .executes(c -> run(c.getSource(), m -> m.briefingShot(IntegerArgumentType.getInteger(c, "shot")))))))
                .then(Commands.literal("continue").executes(c -> run(c.getSource(), Mission::continueCampaign)))
                .then(Commands.literal("replay").executes(c -> run(c.getSource(), Mission::startReplay)))
                .then(Commands.literal("play").then(Commands.argument("mission", IntegerArgumentType.integer(2, 4))
                        .executes(c -> run(c.getSource(), m -> m.play4(IntegerArgumentType.getInteger(c, "mission"))))))
                .then(Commands.literal("quitreplay").executes(c -> run(c.getSource(), Mission::quitReplay)))
                .then(Commands.literal("talkover").executes(c -> run(c.getSource(), m -> m.city.talkOver())))
                .then(Commands.literal("deal").then(Commands.argument("shop", IntegerArgumentType.integer(0, Deals.SHOPS.length - 1))
                        .executes(c -> run(c.getSource(), m -> m.deal(IntegerArgumentType.getInteger(c, "shop"))))))
                .then(Commands.literal("loadout").then(Commands.argument("slots", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                        .executes(c -> run(c.getSource(), m -> m.arrangeKit(com.mojang.brigadier.arguments.StringArgumentType.getString(c, "slots"))))))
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
                        .then(Commands.literal("edge").executes(c -> dev(c, Mission::devEdge)))
                        .then(Commands.literal("pickup").executes(c -> dev(c, Mission::devPickUp)))
                        .then(Commands.literal("shop").then(Commands.argument("shop", IntegerArgumentType.integer(0, Deals.SHOPS.length - 1))
                                .executes(c -> dev(c, m -> m.devShop(IntegerArgumentType.getInteger(c, "shop"), false)))))
                        .then(Commands.literal("talk").then(Commands.argument("shop", IntegerArgumentType.integer(0, Deals.SHOPS.length - 1))
                                .executes(c -> dev(c, m -> m.devShop(IntegerArgumentType.getInteger(c, "shop"), true)))))
                        .then(Commands.literal("chapter").then(Commands.argument("mission", IntegerArgumentType.integer(2, 4))
                                .then(Commands.argument("step", IntegerArgumentType.integer(-1, 20))
                                        .executes(c -> dev(c, m -> m.devChapter(IntegerArgumentType.getInteger(c, "mission"), IntegerArgumentType.getInteger(c, "step")))))))
                        .then(Commands.literal("at").then(Commands.argument("x", IntegerArgumentType.integer()).then(Commands.argument("y", IntegerArgumentType.integer())
                                .then(Commands.argument("z", IntegerArgumentType.integer()).executes(c -> dev(c, m -> m.devAt(
                                        IntegerArgumentType.getInteger(c, "x"), IntegerArgumentType.getInteger(c, "y"), IntegerArgumentType.getInteger(c, "z"))))))))
                        .then(Commands.literal("scene").then(Commands.argument("scene", IntegerArgumentType.integer(0, 12))
                                .executes(c -> dev(c, m -> m.play(IntegerArgumentType.getInteger(c, "scene"))))))
                        .then(Commands.literal("skin").then(Commands.argument("n", IntegerArgumentType.integer(0, 9))
                                .executes(c -> dev(c, m -> m.devGive(IntegerArgumentType.getInteger(c, "n"))))))
                        .then(Commands.literal("hit").executes(c -> dev(c, Mission::devHit)))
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
     * Where the unseen player stands during each briefing shot: on the road, halfway between all of
     * them, so the whole outpost is there before the first and nothing's waited for at a cut.
     */
    static final Vec3 HALFWAY = new Vec3(0.5, 65, 66.5);
    private static final Vec3[] BRIEF_ANCHORS = {
        HALFWAY, HALFWAY, HALFWAY, HALFWAY, HALFWAY
    };

    /** The unseen player, along with whoever a scene's on. */
    void follow(ServerPlayer player, Vec3 to) {
        this.teleport(player, to, player.getYRot(), 0.0F);
    }

    private void briefingShot(int shot) {
        Chapter chapter = this.chapter();
        if (this.scene >= 0) {
            this.shot = shot;
            this.shotTime = 0;
            Vec3 stand = chapter == null ? null : chapter.anchor(this.scene, shot);
            ServerPlayer watching = this.player();
            if (stand != null && watching != null) {
                this.teleport(watching, stand, watching.getYRot(), 0.0F);
            }
            return;
        }
        Vec3[] anchors = this.stage == Stage.BRIEF ? BRIEF_ANCHORS : this.stage == Stage.M2_BRIEF ? City.ANCHORS : new Vec3[0];
        if (shot >= anchors.length) {
            return;
        }
        this.briefAnchor = anchors[shot];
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
        if (event.equals("briefEnd") && this.scene >= 0) {
            int over = this.scene;
            this.scene = -1;
            this.shot = -1;
            if (player != null) {
                this.sceneOver(level, player, over);
            }
            return;
        }
        switch (this.stage) {
            case BRIEF -> {
                if (event.equals("briefEnd") || event.equals("skip")) {
                    this.stage = Stage.APPROACH;
                    this.briefAnchor = START;
                    this.runStart = level.getGameTime();
                    this.runFalls = 0;
                    // Shut until the guards are down and stripped: there's no way round them.
                    this.sealVault(true);
                    if (player != null) {
                        this.teleport(player, START, 180.0F, 0.0F);
                        if (this.startKit == null) {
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
                    this.say("Law sentry", "Patrol! To the gate!");
                    this.called = 30;
                    this.save();
                }
            }
            case GATE_FIGHT -> {
                if (event.equals("guard") && id >= 0 && id < 2 && !this.guardsDown.contains(id)) {
                    this.guardsDown.add(id);
                    if (this.guardsDown.size() == 2) {
                        this.stage = Stage.LOOT;
                        this.lootTotal = this.loot(level).size();
                        this.lootLeft = this.lootTotal;
                        this.lootAge = 0;
                        this.lootNone = 0;
                    }
                    this.save();
                }
            }
            case LOOT -> {
                if (event.equals("looted")) {
                    // The checkpoint from here on holds the guards' gear: it's been earned. The vault opens.
                    this.stage = Stage.BOOK;
                    this.sealVault(false);
                    if (player != null) {
                        this.gateCleared = Snapshot.of(player);
                    }
                    this.save();
                }
            }
            case M2_BRIEF -> {
                if (event.equals("briefEnd")) {
                    this.stage = Stage.M2_CITY;
                    this.briefAnchor = City.START;
                    if (player != null) {
                        this.teleport(player, City.START, 180.0F, 0.0F);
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
                    this.say("Bandit", "They've got the book! Shut it in!");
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
                if (event.equals("deposit") && player != null) {
                    if (this.replay) {
                        this.finishReplay(level, player);
                    } else if (!this.paid) {
                        this.deliver(level, player);
                    }
                }
            }
            default -> {}
        }
    }

    private void tick() {
        ServerLevel level = this.server.overworld();
        ServerPlayer player = this.player();
        if (!this.ruled) {
            this.rules(level);
        }
        if (this.layout >= LAYOUT && this.server.getScoreboard().getObjective(OBJECTIVE) == null) {
            // A tab closed before the world was ever saved: its board and its rules are gone, but the
            // campaign's own file isn't. Set the world up again; the progress stays.
            this.layout = 0;
            this.syncedKey = 0;
            this.syncedStage = this.syncedDown = this.syncedGuards = this.syncedDifficulty = this.syncedMissing = this.syncedParries = -1;
            this.syncedDocs = this.syncedReads = this.syncedLost = this.syncedReward = this.syncedReplay = -1;
            this.wire = "";
        }
        if (this.layout < LAYOUT) {
            this.setUpWorld(level);
        }
        this.doors.tick(level);
        if (player != null && this.server.getTickCount() % 40 == 0) {
            Deals.toughen(player);
        }
        if (player != null && this.server.getTickCount() % 10 == 0) {
            Bag.tick(this, level, player, this.scene >= 0);
        }
        if (this.server.getTickCount() % 20 == 0 && this.stage.ordinal() <= Stage.PASSED.ordinal()) {
            this.dressBanners(level);
        }
        if (this.inventoryLive && !this.replay && this.server.getTickCount() % 5 == 0 && this.inventoryHash() != this.invHash) {
            // Every committed change, written at once (a single writer: this world's server).
            this.save();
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
            if (!this.died) {
                String words = player.getCombatTracker().getDeathMessage().getString();
                String name = player.getName().getString();
                net.minecraft.world.damagesource.DamageSource last = player.getLastDamageSource();
                Entity by = last == null ? null : last.getEntity();
                Fallen.announce(name, by != null ? "was slain by" : words.startsWith(name) ? words.substring(name.length()).trim() : "died",
                        by == null ? "" : by.getName().getString(), player.position());
            }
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
        Chapter chapter = this.chapter();
        if (this.scene >= 0) {
            // A scene: nobody is hurt in it, and the mission waits.
            player.setDeltaMovement(Vec3.ZERO);
            if (player.getHealth() < 8) {
                player.setHealth(8);
            }
            if (this.shot >= 0) {
                this.shotTime++;
                if (chapter != null) {
                    chapter.scene(level, player, this.scene, this.shot, this.shotTime);
                } else {
                    this.city.scene(level, player, this.shot, this.shotTime);
                }
            }
            return;
        }
        if (chapter != null) {
            if (this.stage == Stage.M3_PLAY || this.stage == Stage.M4_PLAY) {
                if (!chapter.here) {
                    chapter.enter();
                }
                chapter.tick(level, player);
            }
            return;
        }
        if (this.server.getTickCount() % 20 == 0) {
            this.guards.tidy(level, this.stage.ordinal() <= Stage.GATE_FIGHT.ordinal() ? this.guardsDown : EVERYONE);
            this.bandits.tidy(level, this.stage == Stage.VAULT_FIGHT ? this.down : EVERYONE);
            this.emptyContainers(level, player);
            // Saves from before: the friend stays a voice, never a body to be hurt.
            Entity maz = findTagged(level, "unstable_maz");
            if (maz != null) {
                maz.discard();
            }
        }
        if (this.server.getTickCount() % 10 == 0) {
            this.leadOn(level, player);
        }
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
                this.holdGate(player);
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
                this.holdGate(player);
                for (int id : this.guards.tick(level, player, this.guardsDown)) {
                    LOGGER.info("[Unstable] Guard {} down: {} stacks of loot dropped", id, this.guards.dropLoot(level, id));
                    this.event("guard", id);
                }
            }
            case LOOT -> {
                this.holdGate(player);
                this.guardRoute(player, APPROACH_ROUTES);
                this.lootTick(level, player);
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
            case M2_BRIEF -> {
                if (at.distanceToSqr(this.briefAnchor) > 4) {
                    this.teleport(player, this.briefAnchor, 180.0F, 0.0F);
                }
                this.city.tick(level, player, true);
            }
            case M2_CITY -> {
                this.city.tick(level, player, false);
                if (this.city.done == Deals.ALL && !this.city.talking()) {
                    this.stage = Stage.M2_DONE;
                    LOGGER.info("[Unstable] Mission 02 complete: the city is open");
                    this.save();
                }
            }
            case M2_DONE -> this.city.tick(level, player, false);
            default -> {}
        }
    }

    // The guards' gear.

    private List<ItemEntity> loot(ServerLevel level) {
        List<ItemEntity> loot = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof ItemEntity item && item.isAlive() && item.entityTags().contains(Bandits.LOOT)) {
                loot.add(item);
            }
        }
        return loot;
    }

    /** All of it has to be picked up before the vault; what's been missed for half a minute comes to the player. */
    private void lootTick(ServerLevel level, ServerPlayer player) {
        List<ItemEntity> loot = this.loot(level);
        this.lootLeft = loot.size();
        this.lootAge++;
        if (this.lootAge > 600 && this.lootAge % 20 == 0) {
            for (ItemEntity item : loot) {
                if (item.distanceTo(player) < 48) {
                    item.setPos(player.getX(), player.getY() + 0.2, player.getZ());
                    item.setPickUpDelay(0);
                }
            }
        }
        // Not on a reload's first moments, when the ground's items may still be on their way.
        boolean there = level.areEntitiesLoaded(net.minecraft.world.level.ChunkPos.pack(new BlockPos(0, 65, 84)));
        this.lootNone = loot.isEmpty() && there ? this.lootNone + 1 : 0;
        if (this.lootNone > 25) {
            this.event("looted", -1);
        }
    }

    /** Nothing is ever kept in a chest or barrel: whatever else is put in one comes straight back. */
    private void emptyContainers(ServerLevel level, ServerPlayer player) {
        for (BlockPos pos : new BlockPos[] {CHEST, BARREL}) {
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof Container container) {
                for (int i = 0; i < container.getContainerSize(); i++) {
                    ItemStack stack = container.getItem(i);
                    if (!stack.isEmpty() && !MissionKit.isQuestBook(stack)) {
                        container.setItem(i, ItemStack.EMPTY);
                        container.setChanged();
                        this.hand(player, stack);
                    }
                }
            }
        }
    }

    /**
     * Whether a block in the campaign's world is only there to look at (ServerPlayerGameMode.useItemOn):
     * every chest, barrel, furnace, shelf and pot. Doors, gates, trapdoors and buttons work, and the
     * mission's own chest and barrel open.
     */
    public static boolean sealed(ServerPlayer player, BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        Mission mission = of(player.level().getServer());
        if (mission == null || Spots.mayPlace(pos) || Spots.mayLight(pos)) {
            return false;
        }
        if (pos.equals(CHEST) || pos.equals(BARREL)) {
            // The vault's chest only once the guards are dealt with and their gear picked up; the barrel once there's a book.
            return mission.stage.ordinal() < Stage.BOOK.ordinal() || pos.equals(BARREL) && mission.stage.ordinal() < Stage.GRACE.ordinal();
        }
        net.minecraft.world.level.block.Block block = state.getBlock();
        return !(block instanceof net.minecraft.world.level.block.DoorBlock || block instanceof net.minecraft.world.level.block.TrapDoorBlock
                || block instanceof net.minecraft.world.level.block.FenceGateBlock || block instanceof net.minecraft.world.level.block.ButtonBlock);
    }

    /** Nobody gets past the gate, or into the vault, with the guards still up or their gear on the ground. */
    private void holdGate(ServerPlayer player) {
        Vec3 at = player.position();
        if (at.z < 77.0 && at.z > -70 && Math.abs(at.x) < 62) {
            int now = this.server.getTickCount();
            if (at.z < 66.0 || Math.abs(at.x) > 30) {
                this.teleport(player, new Vec3(0.5, 65, 82.5), 180.0F, 0.0F);
            } else if (now >= this.nextThrow) {
                this.nextThrow = now + 6;
                this.throwBack(player, 0.5, 90, 1.1);
            }
            player.sendSystemMessage(Component.literal(this.stage == Stage.LOOT ? "Pick up everything they dropped first" : "Deal with the guards first"), true);
        }
    }

    /**
     * What the player throws away (ServerPlayer.drop): it lies there to be picked up again, and what the story
     * can't do without comes straight back; the prisoner's box goes to him. True when it's been seen to.
     */
    public static boolean keeps(ServerPlayer player, ItemStack stack) {
        Mission mission = of(player.level().getServer());
        if (mission == null || stack.isEmpty()) {
            return false;
        }
        Chapter chapter = mission.chapter();
        if (chapter != null && mission.scene < 0 && chapter.thrown(player, stack)) {
            return false;
        }
        if (!Bag.needed(stack, chapter == mission.prison)) {
            // Theirs to throw away: it lies there, and can be picked up again.
            Bag.toss(player, stack);
            return true;
        }
        // Back where it came from: the hand, if it's free, and the bag otherwise.
        Inventory inventory = player.getInventory();
        ItemStack held = inventory.getSelectedItem();
        if (held.isEmpty()) {
            inventory.setItem(inventory.getSelectedSlot(), stack.copy());
        } else {
            mission.hand(player, stack.copy());
        }
        player.inventoryMenu.sendAllDataToRemote();
        player.sendSystemMessage(Component.literal("You\u2019ll need that"), true);
        return true;
    }

    /** The player would die now: true when the mission won't have it (ServerPlayer.die). */
    public static boolean spares(ServerPlayer player) {
        Mission mission = of(player.level().getServer());
        if (mission == null) {
            return false;
        }
        if (mission.scene >= 0) {
            player.setHealth(8.0F);
            return true;
        }
        Chapter chapter = mission.chapter();
        return chapter != null && mission.chapterPlaying() && (chapter.spare(mission.level(), player) || saved(player));
    }

    /** A totem anywhere on the player saves them, held or not: nobody should lose a mission to their own bag. */
    private static boolean saved(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i).is(Items.TOTEM_OF_UNDYING)) {
                inventory.getItem(i).shrink(1);
                player.setHealth(1.0F);
                player.removeAllEffects();
                player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 900, 1));
                player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 100, 1));
                player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 800, 0));
                player.level().broadcastEntityEvent(player, (byte) 35);
                return true;
            }
        }
        return false;
    }

    /** Someone of the story was clicked. */
    static void clicked(ServerPlayer player, Entity target) {
        Mission mission = of(player.level().getServer());
        Chapter chapter = mission == null ? null : mission.chapter();
        if (chapter != null && mission != null && mission.scene < 0) {
            chapter.used(player, target);
        }
    }

    // For the chapters.

    int hard() {
        return this.difficulty;
    }

    void play(int which) {
        this.scene = which;
        this.scenes++;
        this.shot = -1;
        this.shotTime = 0;
        LOGGER.info("[Unstable] Scene {}", which);
    }

    void move(ServerPlayer player, Vec3 to, float yRot, float xRot) {
        this.teleport(player, to, yRot, xRot);
    }

    void shove(ServerPlayer player, double x, double z, double power) {
        this.throwBack(player, x, z, power);
    }

    void hint(ServerPlayer player, String words) {
        player.sendSystemMessage(Component.literal(words), true);
    }

    void checkpoint(ServerPlayer player) {
        this.chapterKit = Snapshot.of(player);
        this.save();
    }

    /** The step didn't go to plan, but nobody died: back to its start, with what was carried then. */
    void fail(ServerLevel level, ServerPlayer player, String words) {
        this.backToStep(level, player);
        this.hint(player, words);
    }

    private void backToStep(ServerLevel level, ServerPlayer player) {
        Chapter chapter = this.chapter();
        restore(player, this.chapterKit);
        Prison.sweep(level);
        player.removeAllEffects();
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.clearFire();
        if (chapter != null) {
            chapter.retry(level, player);
        }
        player.inventoryMenu.broadcastChanges();
        this.save();
    }

    private void sceneOver(ServerLevel level, ServerPlayer player, int over) {
        Chapter chapter = this.chapter();
        if (chapter == null) {
            this.city.sceneOver(level, player);
            return;
        }
        chapter.sceneOver(level, player, over);
        if (this.stage == Stage.M3_BRIEF || this.stage == Stage.M4_BRIEF) {
            this.stage = this.stage == Stage.M3_BRIEF ? Stage.M3_PLAY : Stage.M4_PLAY;
            this.teleport(player, chapter.start(), chapter == this.prison ? 0.0F : chapter == this.council ? 90.0F : 270.0F, 0.0F);
            chapter.begin(level, player);
            this.save();
        }
    }

    /** A chapter's mission is done. */
    void passed(ServerLevel level, ServerPlayer player) {
        Chapter chapter = this.chapter();
        if (chapter != null) {
            chapter.clear(level);
            chapter.outlines.clear();
            chapter.mark();
        }
        Prison.sweep(level);
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.removeAllEffects();
        boolean last = this.stage == Stage.M4_PLAY;
        this.stage = last ? Stage.M4_DONE : Stage.M3_PASSED;
        if (last) {
            this.finished = true;
        }
        LOGGER.info("[Unstable] {}", last ? "Mission 04 passed: chapter one is finished" : "Mission 03 passed");
        this.save();
    }

    /** On to Mission 02, 03 or 04: the next one, or any of them again once the chapter's been finished. */
    private void play4(int which) {
        ServerPlayer player = this.player();
        ServerLevel level = this.level();
        if (player == null || this.replay || this.scene >= 0 || this.city.lawOut()) {
            return;
        }
        boolean next = which == 3 && this.stage == Stage.M2_DONE || which == 4 && this.stage == Stage.M3_PASSED;
        if (!next && !this.finished) {
            return;
        }
        this.openChapter(level, player, which);
    }

    private void openChapter(ServerLevel level, ServerPlayer player, int which) {
        Chapter from = this.chapter();
        if (from != null) {
            from.leave(level);
        }
        if (this.city.here) {
            this.city.leave();
        }
        Prison.sweep(level);
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.removeAllEffects();
        if (which == 2) {
            this.stage = Stage.M2_DONE;
            this.city.enter();
            this.teleport(player, this.city.retry(), 180.0F, 0.0F);
        } else {
            this.stage = which == 3 ? Stage.M3_BRIEF : Stage.M4_BRIEF;
            this.openBrief(player);
        }
        LOGGER.info("[Unstable] Mission 0{}: {}", which, this.stage);
        this.save();
    }

    private void openBrief(ServerPlayer player) {
        Chapter chapter = this.chapter();
        if (chapter != null) {
            chapter.enter();
            this.play(chapter.opening());
            Vec3 at = chapter.anchor(chapter.opening(), 0);
            this.teleport(player, at == null ? chapter.start() : at, 0.0F, 0.0F);
        }
    }

    /** The developer's way to any step of a mission. */
    private void devChapter(int which, int to) {
        ServerPlayer player = this.player();
        ServerLevel level = this.level();
        if (player == null) {
            return;
        }
        this.scene = -1;
        this.paid = true;
        this.city.done = which == 2 && to > 0 ? 0 : Deals.ALL;
        Chapter from = this.chapter();
        if (from != null) {
            from.leave(level);
        }
        if (this.city.here) {
            this.city.leave();
        }
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        this.stage = which == 2 ? to > 0 ? Stage.M2_CITY : Stage.M2_DONE : which == 3 ? to < 0 ? Stage.M3_BRIEF : Stage.M3_PLAY : to < 0 ? Stage.M4_BRIEF : Stage.M4_PLAY;
        Chapter chapter = this.chapter();
        if (chapter == null) {
            this.city.enter();
            this.teleport(player, this.city.retry(), 180.0F, 0.0F);
        } else if (to < 0) {
            this.openBrief(player);
        } else {
            chapter.enter();
            this.teleport(player, chapter.start(), 0.0F, 0.0F);
            chapter.dev(level, player, to);
        }
        this.save();
    }

    /** To a place on the map being played, in the map's own numbers. */
    private void devAt(int x, int y, int z) {
        ServerPlayer player = this.player();
        if (player != null) {
            Vec3 to = this.chapter() == this.prison ? Prison.at(x + 0.5, y, z + 0.5) : this.chapter() == this.council ? Council.at(x + 0.5, y, z + 0.5)
                    : this.city.here ? new Vec3(CityMap.CITY + x + 0.5, y, CityMap.CITY + z + 0.5) : new Vec3(x + 0.5, y, z + 0.5);
            this.teleport(player, to, player.getYRot(), 0.0F);
        }
    }

    /** What the city's trades come to, for trying the later missions alone. */
    private void devGive(int kind) {
        ServerPlayer player = this.player();
        if (player == null) {
            return;
        }
        player.getInventory().clearContent();
        for (int shop = 0; shop < Deals.SHOPS.length; shop++) {
            this.city.give(player, shop);
        }
        this.hand(player, new ItemStack(Items.COOKED_BEEF, 32));
        MissionKit.shieldFor(player);
        if (kind == 1) {
            player.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.INVISIBILITY, 9600));
        }
    }

    /** Gives a stack: into the inventory, and what doesn't fit at the player's feet. */
    void hand(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        int left = addTo(player.getInventory(), stack);
        if (left > 0 && Bag.room(player, false)) {
            left = addTo(player.getInventory(), stack.copyWithCount(left));
        }
        if (left > 0) {
            ItemEntity rest = new ItemEntity(this.level(), player.getX(), player.getY() + 0.3, player.getZ(), stack.copyWithCount(left));
            rest.setUnlimitedLifetime();
            this.level().addFreshEntity(rest);
        }
        player.inventoryMenu.broadcastChanges();
    }

    /** Something the story can't go on without: it gets a place of its own, whatever has to make way. */
    void handSurely(ServerPlayer player, ItemStack stack) {
        if (addTo(player.getInventory(), stack.copy()) > 0) {
            Bag.room(player, true);
            this.hand(player, stack);
        } else {
            player.inventoryMenu.broadcastChanges();
        }
    }

    private void deal(int shop) {
        ServerPlayer player = this.player();
        if (player != null && this.stage.ordinal() >= Stage.M2_CITY.ordinal()) {
            this.city.deal(this.level(), player, shop);
        }
    }

    /** On to Mission 02 with the inventory as it is; or back to where it was, after a replay. */
    private void continueCampaign() {
        if (this.stage == Stage.M2_DONE || this.stage == Stage.M3_PASSED) {
            this.play4(this.stage == Stage.M2_DONE ? 3 : 4);
            return;
        }
        if (!Campaign.MISSION_02_OPEN || this.stage != Stage.PASSED || this.replay) {
            return;
        }
        ServerPlayer player = this.player();
        Stage from = this.replayFrom;
        this.replayFrom = null;
        this.replayDone = false;
        if (from == Stage.M3_PASSED || from == Stage.M4_DONE) {
            this.stage = from;
            Chapter back = this.chapter();
            if (back != null && player != null) {
                back.enter();
                this.teleport(player, back.start(), 0.0F, 0.0F);
            }
            this.save();
            return;
        }
        this.city.enter();
        if (from != null) {
            this.stage = from;
            if (player != null) {
                this.teleport(player, from == Stage.M2_BRIEF ? City.START : this.city.retry(), 180.0F, 0.0F);
            }
        } else {
            this.stage = Stage.M2_BRIEF;
        }
        this.briefAnchor = City.ANCHORS[0];
        if (this.stage == Stage.M2_BRIEF && player != null) {
            this.teleport(player, this.briefAnchor, 180.0F, 0.0F);
        }
        LOGGER.info("[Unstable] Mission 02: {}", this.stage);
        this.save();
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

    /** The world's rules: at every start, since a tab can close before the world's own file is written. */
    private void rules(ServerLevel level) {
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
        // Nothing grows, melts or spreads: the maps stay as they were built, and it costs nothing.
        rules.set(GameRules.RANDOM_TICK_SPEED, 0, this.server);
        this.ruled = true;
    }

    private void setUpWorld(ServerLevel level) {
        this.command("time set 23200");
        this.command("weather clear");
        this.command("worldborder center 0 0");
        this.command("worldborder set 500");
        this.command("setworldspawn 2 65 172 180");
        this.command("scoreboard objectives add " + OBJECTIVE + " dummy");
        this.command("scoreboard objectives setdisplay list " + OBJECTIVE);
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
        introduce(mannequin, name);
        mannequin.setPos(x, y, z);
        for (String tag : tags) {
            mannequin.addTag(tag);
        }
        level.addFreshEntity(mannequin);
        return mannequin;
    }

    /** Its profile names the skin the client gives it (MissionSkins); no description under it. */
    static void introduce(Mannequin mannequin, String name) {
        String snbt = "{profile:{name:\"" + name + "\"},hide_description:1b}";
        try {
            net.minecraft.nbt.CompoundTag tag = net.minecraft.nbt.TagParser.parseCompoundFully(snbt);
            mannequin.load(net.minecraft.world.level.storage.TagValueInput.create(
                    net.minecraft.util.ProblemReporter.DISCARDING, mannequin.registryAccess(), mergeInto(mannequin, tag)));
        } catch (Exception e) {
            LOGGER.warn("Couldn't set up a mission character", e);
        }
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

    /** A tenth of an explosion is all the player ever feels: this campaign's full of them. */
    public static float eased(net.minecraft.world.damagesource.DamageSource source, float damage) {
        return instance != null && source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION) ? damage * 0.1F : damage;
    }

    private void joined(ServerLevel level, ServerPlayer player) {
        net.minecraft.world.entity.ai.attributes.AttributeInstance falls = player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.FALL_DAMAGE_MULTIPLIER);
        if (falls != null) {
            falls.setBaseValue(0.2);
        }
        player.setGameMode(GameType.ADVENTURE);
        if (!this.inventoryLive) {
            // The campaign's one inventory: the file's, exactly (edited in the menu, maybe); the kit
            // once, when the campaign is made, never on Play, Retry, a skip or a transition.
            JsonObject stored = this.campaignInventory;
            if (!this.kitGiven) {
                MissionKit.give(player);
                this.kitGiven = true;
                LOGGER.info("[Unstable] Campaign made: the starting kit, once");
            } else if (stored != null) {
                List<ItemStack> tray = CampaignInventory.apply(this.server, player, stored);
                this.tray.clear();
                this.tray.addAll(tray);
                LOGGER.info("[Unstable] Campaign inventory {} put on the player", this.invRevision);
            }
            this.inventoryLive = true;
            this.invHash = Integer.MIN_VALUE;
            this.save();
        }
        if (this.died) {
            this.died = false;
            this.respawnAtCheckpoint(level, player);
            return;
        }
        // A reload: the progress and the enemies still standing, as they were.
        switch (this.stage) {
            case BRIEF -> this.teleport(player, HALFWAY, 180.0F, 0.0F);
            case APPROACH, GATE_FIGHT -> this.guards.spawn(level, this.guardsDown);
            case GRACE, VAULT_FIGHT -> {
                // Mid-fight reload: the fight again from the pre-book checkpoint (one consistent snapshot).
                this.failToCheckpoint(level, player);
            }
            case STASH -> this.sealVault(false);
            case PASSED -> {
                if (this.replayLeft) {
                    this.replayLeft = false;
                    this.clearArena(level, player);
                    this.save();
                }
                this.placeRecord(level);
                Entity trader = findTagged(level, "unstable_trader");
                if (trader != null) {
                    trader.discard();
                }
            }
            case M2_BRIEF -> {
                this.city.enter();
                this.briefAnchor = City.ANCHORS[0];
                this.teleport(player, this.briefAnchor, 180.0F, 0.0F);
            }
            case M2_CITY, M2_DONE -> {
                this.city.enter();
                if (!City.contains(player.position())) {
                    this.teleport(player, this.city.retry(), 180.0F, 0.0F);
                }
            }
            case M3_BRIEF, M4_BRIEF -> this.openBrief(player);
            case M3_PLAY, M4_PLAY -> {
                Chapter chapter = this.chapter();
                if (chapter != null) {
                    chapter.enter();
                    this.backToStep(level, player);
                }
            }
            case M3_PASSED, M4_DONE -> {
                Chapter chapter = this.chapter();
                if (chapter != null) {
                    chapter.enter();
                }
            }
            default -> {}
        }
        if (this.stage.ordinal() < Stage.BOOK.ordinal()) {
            this.sealVault(true);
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

    private static final Set<Integer> EVERYONE = Set.of(0, 1, 2, 3, 4);

    /**
     * Sparks along the ground toward the next goal, once the guards are down: to the gate, the vault's
     * arch and the chest; then out the west way and round to the barrel.
     */
    private void leadOn(ServerLevel level, ServerPlayer player) {
        Vec3 at = player.position();
        Vec3 goal;
        if (this.stage == Stage.BOOK) {
            goal = at.z > 80 ? new Vec3(0.5, 65, 76.5) : at.z > 13 ? new Vec3(0.5, 65, 10.5) : new Vec3(0.5, 65, -7.5);
        } else if (this.stage == Stage.STASH) {
            boolean inside = Math.abs(at.x) < 24.5 && at.z > -23.5 && at.z < 11.5;
            goal = inside ? new Vec3(-27.5, 65, -5.5) : at.x < -36 && at.z < -34 ? new Vec3(-51.5, 65, -45.0) : new Vec3(-51.5, 65, -32.5);
        } else {
            return;
        }
        Vec3 way = new Vec3(goal.x - at.x, 0, goal.z - at.z);
        double length = way.length();
        if (length < 1.5) {
            return;
        }
        way = way.scale(1.0 / length);
        for (double d = 1.5; d <= Math.min(12.0, length); d += 1.2) {
            level.sendParticles(this.stage == Stage.BOOK ? net.minecraft.core.particles.ParticleTypes.WAX_ON : net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER,
                    at.x + way.x * d, at.y + 0.35, at.z + way.z * d, 1, 0.05, 0.02, 0.05, 0.0);
        }
    }

    /** Throws the player back toward a point: a shove with a hop, never a teleport. */
    private void throwBack(ServerPlayer player, double x, double z, double power) {
        Vec3 at = player.position();
        double dx = x - at.x, dz = z - at.z;
        double length = Math.max(0.01, Math.hypot(dx, dz));
        player.setDeltaMovement(dx / length * power, 0.42, dz / length * power);
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket(player));
        player.resetFallDistance();
        this.server.overworld().playSound(null, player.blockPosition(), SoundEvents.WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.7F, 1.1F);
    }

    private static boolean inVault(double x, double y, double z) {
        return Math.abs(x) < 23.5 && z > -23.5 && z < 11.5 && y >= 64 && y < 76;
    }

    /** During the grace and the fight the vault holds the player; pearls that would land outside come back. */
    private void keepInVault(ServerLevel level, ServerPlayer player) {
        Vec3 at = player.position();
        if (inVault(at.x, at.y, at.z)) {
            this.safe = at;
            this.outsideTicks = 0;
        } else if (++this.outsideTicks < 40) {
            if (this.outsideTicks % 6 == 1) {
                this.throwBack(player, 0.5, -5.5, 0.9);
            }
        } else {
            // Two seconds on the wrong side of the bars: no shove gets through them.
            this.teleport(player, this.safe, player.getYRot(), player.getXRot());
            this.outsideTicks = 0;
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

    /** The route's edge: past it the player is thrown back toward the route, harder the further out. */
    private static final double EDGE = 46.0;

    /** Near the edge a warning; past it, thrown back toward the nearest point of the route. */
    private void guardRoute(ServerPlayer player, double[][][] routes) {
        Vec3 at = player.position();
        Vec3 near = at;
        double distance = Double.MAX_VALUE;
        for (double[][] route : routes) {
            Vec3 point = nearestOnRoute(at, route);
            double d = Math.hypot(at.x - point.x, at.z - point.z);
            if (d < distance) {
                distance = d;
                near = point;
            }
        }
        if (distance < 20) {
            this.safe = at;
        }
        int now = this.server.getTickCount();
        if (distance > EDGE && now >= this.nextThrow) {
            this.nextThrow = now + 8;
            this.throwBack(player, near.x, near.z, Math.min(2.2, 1.0 + (distance - EDGE) * 0.08));
            player.sendSystemMessage(Component.literal("You can't go that way"), true);
            LOGGER.info("[Unstable] Thrown back from the edge at {} blocks", Math.round(distance));
        } else if (distance > 38 && distance <= EDGE && now % 40 == 0) {
            player.sendSystemMessage(Component.literal("Head back to the marker"), true);
        }
    }

    private static Vec3 nearestOnRoute(Vec3 at, double[][] route) {
        Vec3 nearest = at;
        double best = Double.MAX_VALUE;
        for (int i = 0; i + 1 < route.length; i++) {
            double ax = route[i][0], az = route[i][1], bx = route[i + 1][0], bz = route[i + 1][1];
            double vx = bx - ax, vz = bz - az;
            double t = ((at.x - ax) * vx + (at.z - az) * vz) / Math.max(1e-6, vx * vx + vz * vz);
            t = Math.max(0, Math.min(1, t));
            double d = Math.hypot(at.x - (ax + vx * t), at.z - (az + vz * t));
            if (d < best) {
                best = d;
                nearest = new Vec3(ax + vx * t, at.y, az + vz * t);
            }
        }
        return nearest;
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
        this.runFalls++;
        // Whatever lay about is gone with the attempt.
        Prison.sweep(level);
        if (this.chapterPlaying()) {
            this.backToStep(level, player);
            this.hint(player, "Back to the checkpoint");
            return;
        }
        switch (this.stage) {
            case BRIEF -> this.teleport(player, HALFWAY, 180.0F, 0.0F);
            case APPROACH, GATE_FIGHT, LOOT -> {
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
            case M2_CITY, M2_DONE -> {
                // In the city a death costs nothing but the walk.
                this.city.died();
                this.teleport(player, this.city.retry(), 180.0F, 0.0F);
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

    /** Puts a checkpoint's inventory back. What was dropped goes too, or a retry would double it. */
    private static void restore(ServerPlayer player, @Nullable Snapshot snapshot) {
        List<Entity> dropped = new ArrayList<>();
        for (Entity entity : player.level().getAllEntities()) {
            if (entity instanceof ItemEntity) {
                dropped.add(entity);
            }
        }
        dropped.forEach(Entity::discard);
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
        this.runEnded(level);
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
            // The friend's copy keeps the story whole.
            this.docs.add("seizure_receipt");
        }
        player.inventoryMenu.broadcastChanges();
        this.save();
        this.saveJournal();
        LOGGER.info("[Unstable] Delivered: reward {} apples, {} wind charges, {} pearls given; tray {} {} {}",
                given[0], given[1], given[2], trayed[0], trayed[1], trayed[2]);
        // After the save: the cleared world and the cues.
        this.placeRecord(level);
        this.replayDone = false;
        level.playSound(null, BARREL, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 1.0F, 0.9F);
    }

    private void placeRecord(ServerLevel level) {
        if (findTagged(level, "unstable_record") != null) {
            return;
        }
        this.command(String.format(java.util.Locale.ROOT,
                "summon minecraft:item_display %.2f %.2f %.2f {item:{id:\"minecraft:written_book\",count:1},billboard:\"vertical\","
                        + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0.35f,0f],scale:[0.6f,0.6f,0.6f]},"
                        + "Tags:[\"unstable_record\",\"unstable_cast\"]}",
                RECORD.x, RECORD.y, RECORD.z));
        this.command("setblock -51 67 -48 minecraft:red_candle[candles=2]");
        LOGGER.info("[Unstable] The stash now holds the sealed record: {}", findTagged(level, "unstable_record") != null);
    }

    // Playing it again.

    /** Enemies, books, doors and the record as before a run. */
    private void clearArena(ServerLevel level, @Nullable ServerPlayer player) {
        this.bandits.clear(level);
        this.guards.clear(level);
        this.removeBooks(level, player);
        this.down.clear();
        this.guardsDown.clear();
        this.age = 0;
        this.missing = 0;
        this.startKit = null;
        this.gateCleared = null;
        this.preBook = null;
        Doors.set(level, Doors.VAULT_ARCH, false);
        Doors.set(level, Doors.VAULT_WEST, false);
        Doors.set(level, Doors.VAULT_EAST, false);
    }

    private void startReplay() {
        ServerPlayer player = this.player();
        boolean fromCity = this.stage == Stage.M2_CITY || this.stage == Stage.M2_DONE || this.stage == Stage.M3_PASSED || this.stage == Stage.M4_DONE;
        if ((this.stage != Stage.PASSED && !fromCity) || !this.paid || this.replay || player == null || this.city.lawOut()) {
            return;
        }
        ServerLevel level = this.server.overworld();
        this.save(); // the campaign's inventory as it is now: it comes back after
        if (fromCity) {
            this.replayFrom = this.stage;
            Chapter away = this.chapter();
            if (away != null) {
                away.leave(level);
            }
            this.city.leave();
        }
        this.wearKit(player);
        this.replay = true;
        this.clearArena(level, player);
        this.attempt++;
        Entity record = findTagged(level, "unstable_record");
        if (record != null) {
            record.discard();
        }
        this.command("setblock -51 67 -48 minecraft:air");
        this.putBook(level);
        this.stage = Stage.BRIEF;
        this.briefAnchor = HALFWAY;
        this.guards.spawn(level, this.guardsDown);
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        this.teleport(player, HALFWAY, 180.0F, 0.0F);
        LOGGER.info("[Unstable] Replay started");
        this.save();
    }

    /** A replay starts as the mission did: the starting kit, whatever the campaign owns by now. */
    private void wearKit(ServerPlayer player) {
        MissionKit.give(player);
    }

    /** The run's time, and whether it's the best on this difficulty. */
    private void runEnded(ServerLevel level) {
        this.runTicks = (int) Math.max(1, level.getGameTime() - this.runStart);
        int before = this.best[this.difficulty];
        this.runRecord = before == 0 || this.runTicks < before;
        if (this.runRecord) {
            this.best[this.difficulty] = this.runTicks;
        }
        LOGGER.info("[Unstable] Run over: {} ticks on {}, {} falls{}", this.runTicks, Bandits.profile(this.difficulty).name(), this.runFalls,
                this.runRecord ? ", a record" : "");
    }

    /** The replay's delivery: no reward and nothing kept but the time; the player's own inventory comes back. */
    private void finishReplay(ServerLevel level, ServerPlayer player) {
        this.runEnded(level);
        this.endReplay(level, player);
        this.replayDone = true;
        LOGGER.info("[Unstable] Replay finished: campaign inventory {} is back", this.invRevision);
        this.save();
    }

    private void endReplay(ServerLevel level, ServerPlayer player) {
        this.clearArena(level, player);
        this.replay = false;
        this.stage = Stage.PASSED;
        restore(player, null);
        JsonObject stored = this.campaignInventory;
        if (stored != null) {
            CampaignInventory.apply(this.server, player, stored);
            this.invHash = this.inventoryHash();
        }
        this.placeRecord(level);
    }

    /** Leaves a replay before its end: straight back to where the campaign was. */
    private void quitReplay() {
        ServerPlayer player = this.player();
        if (!this.replay || player == null) {
            return;
        }
        this.endReplay(this.level(), player);
        this.replayDone = false;
        LOGGER.info("[Unstable] Replay left");
        this.save();
        if (this.replayFrom != null) {
            this.continueCampaign();
        }
    }

    /** The starting kit in the slots chosen on the main menu: taken only during the first briefing, and only if it's exactly the kit. */
    private void arrangeKit(String layout) {
        ServerPlayer player = this.player();
        if (player == null || this.stage != Stage.BRIEF || this.replay || this.paid) {
            return;
        }
        Inventory inventory = player.getInventory();
        java.util.Map<String, ItemStack> kit = new java.util.HashMap<>();
        java.util.Map<String, Integer> left = new java.util.HashMap<>();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty()) {
                String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
                kit.put(id, stack.copy());
                left.merge(id, stack.getCount(), Integer::sum);
            }
        }
        java.util.Map<Integer, ItemStack> next = new java.util.HashMap<>();
        try {
            for (String part : layout.split(";", -1)) {
                String[] field = part.split(",", -1);
                int slot = Integer.parseInt(field[0]);
                int count = Integer.parseInt(field[2]);
                ItemStack stack = kit.get(field[1]);
                if (stack == null || slot < 0 || slot >= CampaignInventory.SLOTS || next.containsKey(slot) || count < 1 || count > stack.getMaxStackSize()
                        || !CampaignInventory.wearable(stack, slot)) {
                    return;
                }
                left.merge(field[1], -count, Integer::sum);
                next.put(slot, stack.copyWithCount(count));
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[Unstable] The kit's arrangement couldn't be read: {}", layout);
            return;
        }
        for (int count : left.values()) {
            if (count != 0) {
                return;
            }
        }
        inventory.clearContent();
        next.forEach(inventory::setItem);
        player.inventoryMenu.broadcastChanges();
        LOGGER.info("[Unstable] Kit arranged as on the menu");
        this.save();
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

    /** A line said by someone: a caption over the picture, never the chat. */
    void say(String who, String line) {
        JsonObject saying = new JsonObject();
        saying.addProperty("n", ++this.sayings);
        saying.addProperty("who", who);
        saying.addProperty("text", line);
        this.said.add(saying);
        while (this.said.size() > 3) {
            this.said.remove(0);
        }
    }

    void command(String command) {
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
        this.syncWire();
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
        int replays = this.replay || this.replayDone ? 1 : 0;
        if (this.syncedReplay != replays) {
            this.syncedReplay = replays;
            this.score("rReplay", replays);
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

    /** What numbers can't say goes as text: the objective's own name, which nothing else shows. */
    private void syncWire() {
        JsonObject now = new JsonObject();
        JsonArray lines = new JsonArray();
        this.said.forEach(lines::add);
        now.add("say", lines);
        if (this.stage == Stage.LOOT) {
            now.addProperty("loot", this.lootLeft);
            now.addProperty("lootOf", this.lootTotal);
        }
        JsonObject run = new JsonObject();
        if (this.stage.ordinal() > Stage.BRIEF.ordinal() && this.stage.ordinal() < Stage.PASSED.ordinal()) {
            run.addProperty("start", this.runStart);
        }
        run.addProperty("time", this.runTicks);
        run.addProperty("best", this.best[this.difficulty]);
        run.addProperty("record", this.runRecord);
        run.addProperty("falls", this.runFalls);
        run.addProperty("replay", this.replay);
        run.addProperty("back", this.replayFrom != null);
        now.add("run", run);
        Chapter chapter = this.chapter();
        if (chapter != null) {
            chapter.write(now);
        } else if (this.stage.ordinal() >= Stage.M2_BRIEF.ordinal()) {
            this.city.write(now);
        }
        if (this.scene >= 0) {
            now.addProperty("scene", this.scene);
        }
        now.addProperty("scenes", this.scenes);
        now.addProperty("hole", this.council.holed());
        now.addProperty("nuke", this.council.nuke());
        if (this.council.rod()) {
            now.addProperty("rod", true);
        }
        if (this.council.last()) {
            now.addProperty("last", true);
        }
        now.addProperty("finished", this.finished);
        String text = now.toString();
        if (text.equals(this.wire)) {
            return;
        }
        net.minecraft.world.scores.Objective objective = this.server.getScoreboard().getObjective(OBJECTIVE);
        if (objective != null) {
            this.wire = text;
            objective.setDisplayName(Component.literal(text));
        }
    }

    // Starting over, and the developer controls (/unstable dev ...), nothing in the game's menus.

    /** A fresh mission: every enemy back, the book in the chest; the kit only if never given. */
    private void restart() {
        ServerLevel level = this.server.overworld();
        ServerPlayer player = this.player();
        Chapter away = this.chapter();
        if (away != null) {
            away.leave(level);
        }
        this.scene = -1;
        this.prison.step = 0;
        this.council.step = 0;
        this.council.remain = 0;
        this.finished = false;
        if (this.city.here || away != null) {
            this.city.leave();
        }
        this.city.done = 0;
        this.city.last = -1;
        this.replayFrom = null;
        this.replay = false;
        this.replayDone = false;
        this.bandits.clear(level);
        this.guards.clear(level);
        this.removeBooks(level, player);
        this.stage = Stage.BRIEF;
        this.briefAnchor = HALFWAY;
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
            MissionKit.give(player);
            this.kitGiven = true;
            this.teleport(player, HALFWAY, 180.0F, 0.0F);
        }
        this.save();
    }

    /** To the road before the gate, briefing skipped, seen by the sentry. */
    private void jumpToGate() {
        if (this.stage == Stage.BRIEF) {
            this.event("skip", -1);
        }
        ServerPlayer player = this.player();
        if (player != null) {
            this.teleport(player, new Vec3(0.5, 65, 100.5), 180.0F, 0.0F);
        }
        if (this.stage == Stage.APPROACH) {
            // In the sentry's sight, wherever the patroller is on its lane.
            this.event("alarm", -1);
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
            this.teleport(player, new Vec3(0.5, 65, -5.5), 180.0F, 4.0F);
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
            this.teleport(player, new Vec3(-51.5, 65, -43.5), 180.0F, 8.0F);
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

    /** To a shop's counter; {@code talk} starts the conversation too, as a right click would. */
    private void devShop(int shop, boolean talk) {
        ServerPlayer player = this.player();
        if (this.stage == Stage.M2_BRIEF) {
            this.event("briefEnd", -1);
        }
        if (player == null || this.stage.ordinal() < Stage.M2_CITY.ordinal()) {
            return;
        }
        if (talk) {
            this.city.talk(player, shop);
            return;
        }
        Vec3 at = Deals.SHOPS[shop].at();
        boolean alley = shop == Deals.ALLEY;
        this.teleport(player, alley ? at.add(-2.2, 0, -1.5) : at.add(0, 0, -2.9), alley ? -55.7F : 0.0F, 4.0F);
    }

    private void devHit() {
        ServerPlayer player = this.player();
        if (player != null) {
            this.city.devHit(player);
        }
    }

    /** Past the route's edge, west of the road. */
    private void devEdge() {
        ServerPlayer player = this.player();
        if (player != null) {
            this.teleport(player, new Vec3(-48.5, 72, 110.5), 90.0F, 0.0F);
        }
    }

    /** Everything on the ground nearby into the inventory, as walking over it would. */
    private void devPickUp() {
        ServerPlayer player = this.player();
        if (player == null) {
            return;
        }
        List<ItemEntity> near = new ArrayList<>();
        for (Entity entity : this.server.overworld().getAllEntities()) {
            if (entity instanceof ItemEntity item && item.distanceTo(player) < 40) {
                near.add(item);
            }
        }
        for (ItemEntity item : near) {
            item.setPickUpDelay(0);
            item.playerTouch(player);
        }
    }

    private void devDocs() {
        for (int i = 0; i < 3; i++) {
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

    /** Fills every main slot, the reward's stacks to the top (the overflow test). */
    private void devFill() {
        ServerPlayer player = this.player();
        if (player == null) {
            return;
        }
        Inventory inventory = player.getInventory();
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.isEmpty()) {
                inventory.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
            } else if (stack.is(Items.GOLDEN_APPLE) || stack.is(Items.WIND_CHARGE) || stack.is(Items.ENDER_PEARL)) {
                stack.setCount(stack.getMaxStackSize()); // no room left to merge the reward into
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
                // A fresh kit every run: worn-out armour would make later runs look harder.
                MissionKit.give(player);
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
    record Snapshot(List<ItemStack> items, int selected) {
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
                // The Law's gear isn't kept through a failed run.
                ItemStack item = this.items.get(i);
                inventory.setItem(i, item.copy());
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

    private int inventoryHash() {
        ServerPlayer player = this.player();
        if (player == null) {
            return this.invHash;
        }
        Inventory inventory = player.getInventory();
        int hash = inventory.getSelectedSlot();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            hash = hash * 31 + ItemStack.hashItemAndComponents(stack) * 7 + stack.getCount();
        }
        for (ItemStack stack : this.tray) {
            hash = hash * 31 + ItemStack.hashItemAndComponents(stack) * 7 + stack.getCount();
        }
        return hash;
    }

    void save() {
        ServerPlayer holder = this.player();
        if (this.inventoryLive && !this.replay && holder != null && !holder.isDeadOrDying()) {
            int hash = this.inventoryHash();
            if (hash != this.invHash || this.campaignInventory == null) {
                this.invHash = hash;
                this.invRevision++;
                this.campaignInventory = CampaignInventory.encode(this.server, holder, this.tray, this.invRevision);
            }
        }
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
        json.addProperty("replay", this.replay);
        json.addProperty("layout", this.layout);
        json.addProperty("kitGiven", this.kitGiven);
        json.addProperty("attempt", this.attempt);
        json.addProperty("difficulty", this.difficulty);
        json.addProperty("tipShown", this.tipShown);
        json.addProperty("lootTotal", this.lootTotal);
        json.addProperty("runStart", this.runStart);
        json.addProperty("runFalls", this.runFalls);
        json.addProperty("runTicks", this.runTicks);
        JsonArray times = new JsonArray();
        for (int time : this.best) {
            times.add(time);
        }
        json.add("best", times);
        json.addProperty("trades", this.city.done);
        json.addProperty("lastTrader", this.city.last);
        json.addProperty("finished", this.finished);
        json.addProperty("prisonStep", this.prison.step);
        json.addProperty("prisonGate", this.prison.gate());
        json.addProperty("councilStep", this.council.step);
        json.addProperty("councilLeft", this.council.remain);
        Snapshot held = this.chapterKit;
        if (held != null) {
            json.add("chapterKit", held.toJson(this.server));
        }
        Stage from = this.replayFrom;
        if (from != null) {
            json.addProperty("replayFrom", from.name());
        }
        json.addProperty("mission01", this.paid ? "complete" : "open");
        json.addProperty("mission02",  this.city.done == Deals.ALL ? "complete" : this.paid ? "unlocked" : "locked");
        JsonObject result = this.receipt;
        if (result != null) {
            json.add("receipt", result);
        }
        JsonArray trayJson = new JsonArray();
        for (ItemStack stack : this.tray) {
            trayJson.add(ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack).result().orElse(new JsonObject()));
        }
        json.add("tray", trayJson);
        JsonObject inventoryJson = this.campaignInventory;
        if (inventoryJson != null) {
            json.add("inventory", inventoryJson);
        }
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
                // The first Mission 02, a stall at the bridge, is gone: its saves start the new one.
                case "M2_MEET", "M2_TRADE" -> Stage.PASSED;
                case "M2_DONE" -> json.has("trades") ? Stage.M2_DONE : Stage.PASSED;
                case "M2_BRIEF" -> json.has("trades") ? Stage.M2_BRIEF : Stage.PASSED;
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
            if (json.has("replay") && json.get("replay").getAsBoolean()) {
                // Left during a replay: it's over, and nothing from it counts.
                this.replayLeft = true;
                this.stage = Stage.PASSED;
                this.down.clear();
                this.guardsDown.clear();
            }
            this.docs.remove("trader_ledger");
            this.layout = json.has("layout") ? json.get("layout").getAsInt() : 0;
            this.kitGiven = json.get("kitGiven").getAsBoolean();
            this.attempt = json.has("attempt") ? json.get("attempt").getAsInt() : 0;
            this.difficulty = json.has("difficulty") ? json.get("difficulty").getAsInt() : 1;
            this.tipShown = json.has("tipShown") && json.get("tipShown").getAsBoolean();
            if (json.has("trades")) {
                this.lootTotal = json.get("lootTotal").getAsInt();
                this.runStart = json.get("runStart").getAsLong();
                this.runFalls = json.get("runFalls").getAsInt();
                this.runTicks = json.get("runTicks").getAsInt();
                JsonArray times = json.getAsJsonArray("best");
                for (int i = 0; i < this.best.length; i++) {
                    this.best[i] = times.get(i).getAsInt();
                }
                this.city.done = json.get("trades").getAsInt() & Deals.ALL;
                if (this.stage == Stage.M2_DONE && this.city.done != Deals.ALL) {
                    this.stage = Stage.M2_CITY; // saved when there were fewer shops: the new ones first
                }
                this.city.last = json.get("lastTrader").getAsInt();
                if (json.has("replayFrom")) {
                    this.replayFrom = Stage.valueOf(json.get("replayFrom").getAsString());
                }
            }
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
            if (json.has("inventory") && json.get("inventory").isJsonObject()) {
                JsonObject stored = json.getAsJsonObject("inventory");
                this.campaignInventory = stored;
                this.invRevision = stored.get("revision").getAsInt();
            }
            if (json.has("prisonStep")) {
                this.finished = json.get("finished").getAsBoolean();
                this.prison.step = json.get("prisonStep").getAsInt();
                this.prison.gate(json.get("prisonGate").getAsInt());
                this.council.step = json.get("councilStep").getAsInt();
                this.council.remain = json.has("councilLeft") ? json.get("councilLeft").getAsInt() : 0;
            } else if (this.stage == Stage.M2_DONE) {
                // The market has grown since: three more to see before the prison.
                this.stage = Stage.M2_CITY;
            }
            this.chapterKit = Snapshot.fromJson(this.server, json.get("chapterKit"));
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
