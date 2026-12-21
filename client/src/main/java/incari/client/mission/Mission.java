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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Mission 01, The Prison Book, on the server's thread (Playtest-Update section 3):
 * BRIEF, APPROACH, GATE_FIGHT, BOOK, VAULT_FIGHT, TREE, STASH, PASSED. Two Law soldiers hold the
 * open front arch; the book, once touched, seals the vault and wakes five bandits; the stash under
 * the oak ends it. Every event is checked here against the player's place and the mission's state;
 * the client only asks (the briefing's end, the difficulty). The state, with each checkpoint's
 * inventory, is saved in the world's folder ({@code unstable-mission.json}) on every change, and the
 * client reads the stage and the counts from the scoreboard ({@code unstable}).
 *
 * <p>The player's items are theirs (section 4): the kit is given once per fresh mission, the book is
 * a quest item kept outside the inventory, bots drop nothing, and a checkpoint puts back exactly the
 * inventory saved with it.
 *
 * <p>Runs only in a world made by {@link MissionGenerator}; every other world is left alone.
 */
public final class Mission {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE = "unstable-mission.json";
    private static final String JOURNAL = "unstable-journal.json";
    static final String OBJECTIVE = "unstable";
    /** The world's dressing; a world set up under an older layout is set up again. */
    private static final int LAYOUT = 2;

    public enum Stage {
        BRIEF, APPROACH, GATE_FIGHT, BOOK, VAULT_FIGHT, TREE, STASH, PASSED
    }

    // Local positions (MissionMap: world y = local y + 64).
    static final Vec3 START = new Vec3(0.5, 65, 144.5);
    private static final Vec3 MAZ = new Vec3(-1.5, 65, 139.5);
    /** The gate's checkpoint: down the street, out of the soldiers' sight. */
    private static final Vec3 GATE_RETRY = new Vec3(0.5, 65, 72.5);
    /** The front court, inside the arch: where the gate-cleared checkpoint puts the player. */
    private static final Vec3 COURT = new Vec3(0.5, 65, 36.5);
    /** Inside the vault, facing the book: the pre-book checkpoint. */
    private static final Vec3 RETRY = new Vec3(0.5, 65, 1.5);
    /** Past the east gate: the escape's checkpoint. */
    private static final Vec3 EAST = new Vec3(46.5, 65, 0.5);
    private static final BlockPos LOCK = new BlockPos(0, 66, 23);
    private static final BlockPos LECTERN = new BlockPos(0, 66, -4);
    static final BlockPos STASH = new BlockPos(116, 65, 14);
    /** The front arch: crossing south of this line, inside the walls, is crossing the entry. */
    private static final double ENTRY_Z = 44.5;
    /** The route each stage keeps the player near, for the "head back" guard. */
    private static final double[][] APPROACH_ROUTE = {{0, 144}, {0, 42}, {0, 24}};
    private static final double[][] BOOK_ROUTE = {{0, 44}, {0, 24}, {0, -4}};
    private static final double[][] TREE_ROUTE = {{0, -2}, {21, 0}, {42, 0}, {116, 0}, {116, 13}};

    private static @Nullable Mission instance;

    private final MinecraftServer server;
    private Stage stage = Stage.BRIEF;
    /** Bandits defeated (IDs 0-4), this attempt. */
    private final Set<Integer> down = new TreeSet<>();
    /** Gate soldiers defeated (IDs 0-1), this attempt. */
    private final Set<Integer> guardsDown = new TreeSet<>();
    /** The quest book: held (a quest slot outside the inventory), not an item. */
    private boolean book;
    private boolean paid;
    private int layout;
    private boolean kitGiven;
    private int attempt;
    /** 0 Easy, 1 Medium, 2 Hard: the page's choice, sent by the client. */
    private int difficulty;
    /** The inventory as the mission began (the gate's checkpoint). */
    private @Nullable Snapshot startKit;
    /** The inventory when both soldiers fell (the court's checkpoint). */
    private @Nullable Snapshot gateCleared;
    /** The inventory as the book was touched (the vault's checkpoint). */
    private @Nullable Snapshot preBook;
    private final Doors doors = new Doors();
    private final Bandits bandits = new Bandits(Bandits.BANDITS);
    private final Bandits guards = new Bandits(Bandits.GUARDS);
    /** The player entity last seen: a respawn makes a new one (with the same ID, so the ID can't tell). */
    private @Nullable ServerPlayer lastPlayer;
    /** Died: the next live player entity goes back to the stage's checkpoint. */
    private boolean died;
    /** Loaded as passed: the next arrival starts a fresh attempt. */
    private boolean replay;
    private Vec3 briefAnchor = START;
    private Vec3 safe = START;
    private int offRouteTicks;
    private int patrolTick;
    private int syncedStage = -1;
    private int syncedDown = -1;
    private int syncedGuards = -1;
    private int syncedBook = -1;
    private int syncedDifficulty = -1;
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
                        .then(Commands.literal("shot").then(Commands.argument("shot", IntegerArgumentType.integer(0, 3))
                                .executes(c -> run(c.getSource(), m -> m.briefingShot(IntegerArgumentType.getInteger(c, "shot")))))))
                .then(Commands.literal("difficulty").then(Commands.argument("level", IntegerArgumentType.integer(0, 2))
                        .executes(c -> run(c.getSource(), m -> m.setDifficulty(IntegerArgumentType.getInteger(c, "level"))))))
                .then(Commands.literal("dev").then(Commands.argument("key", IntegerArgumentType.integer())
                        .then(Commands.literal("restart").executes(c -> dev(c, Mission::restart)))
                        .then(Commands.literal("gate").executes(c -> dev(c, Mission::jumpToGate)))
                        .then(Commands.literal("book").executes(c -> dev(c, Mission::jumpToBook)))
                        .then(Commands.literal("tree").executes(c -> dev(c, Mission::jumpToTree)))
                        .then(Commands.literal("die").executes(c -> dev(c, Mission::devDie)))
                        .then(Commands.literal("bench").executes(c -> dev(c, Mission::startBench)))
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
     * shot's terrain: the table, the street before the vault, beside the oak, the table again.
     */
    private static final Vec3[] BRIEF_ANCHORS = {
        START, new Vec3(0.5, 65, 66.5), new Vec3(113.5, 65, 5.5), START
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
                            // The kit, once per fresh mission; the gate's checkpoint keeps it.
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
                    this.shoutAs("Law soldier", "Hey! Stop right there!");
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
                    // Checkpoint, book flag and encounter together, saved at once.
                    this.preBook = Snapshot.of(player);
                    this.stage = Stage.VAULT_FIGHT;
                    this.book = true;
                    this.down.clear();
                    this.attempt++;
                    this.setLecternBook(level, false);
                    // The same tick: the vault seals, the music hits (client, from the stage), the bandits come.
                    Doors.set(level, Doors.VAULT_DOOR, true);
                    level.playSound(null, new BlockPos(0, 66, 21), SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.4F, 0.5F);
                    this.bandits.spawn(level, this.down);
                    this.shoutAs("Bandit", "They've got the book! Shut the gate!");
                    this.save();
                }
            }
            case VAULT_FIGHT -> {
                if (event.equals("kill") && id >= 0 && id < 5 && !this.down.contains(id)) {
                    this.down.add(id);
                    if (this.down.size() == 5) {
                        this.stage = Stage.TREE;
                        // Both exits open again: the vault's own door, and the east way out.
                        this.doors.move(Doors.VAULT_DOOR, false);
                        this.doors.move(Doors.EAST_DOOR, false);
                        this.doors.move(Doors.EAST_GAP, false);
                    }
                    this.save();
                }
            }
            case TREE, STASH -> {
                if (event.equals("near") && this.stage == Stage.TREE) {
                    this.stage = Stage.STASH;
                    this.save();
                } else if (event.equals("deposit") && this.book && this.down.size() == 5 && !this.paid && player != null) {
                    this.stage = Stage.PASSED;
                    this.paid = true;
                    this.book = false;
                    this.stashBook(level, player);
                    this.save();
                    this.saveJournal();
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
        Vec3 at = player.position();
        switch (this.stage) {
            case BRIEF -> {
                // The briefing: the player stands at the map, or by the shot; the client's camera runs.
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
                this.guardRoute(player, APPROACH_ROUTE);
            }
            case GATE_FIGHT -> {
                // The soldiers chase wherever the player goes; the route guard waits for the fight's end.
                for (int id : this.guards.tick(level, player, this.guardsDown)) {
                    this.event("guard", id);
                }
            }
            case BOOK -> this.guardRoute(player, BOOK_ROUTE);
            case VAULT_FIGHT -> {
                this.keepInVault(level, player);
                for (int id : this.bandits.tick(level, player, this.down)) {
                    this.event("kill", id);
                }
            }
            case TREE, STASH -> {
                if (this.stage == Stage.TREE && at.distanceToSqr(Vec3.atCenterOf(STASH)) < 12 * 12) {
                    this.event("near", -1);
                }
                this.guardRoute(player, TREE_ROUTE);
            }
            case PASSED -> {}
        }
    }

    /** Before the alarm: soldier 0 walks its lane, soldier 1 watches the gate; both face the player once near. */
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
                // Up and down the paved lane west of the arch, 12 blocks each way, at a walk.
                double target = (this.patrolTick / 240) % 2 == 0 ? 58.5 : 47.5;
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
                face = new Vec3(me.x, me.y, me.z + 10); // down the street, toward anyone coming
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

    /** Within about 16 blocks in sight of a soldier, through the arch, or a soldier hit. */
    private boolean alarmed(ServerLevel level, ServerPlayer player) {
        Vec3 at = player.position();
        if (at.z < ENTRY_Z && Math.abs(at.x) < 20 && at.z > -20) {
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

    // World setup: once per world, again when the layout changes.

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
        // Section 4: mission bots drop nothing.
        rules.set(GameRules.MOB_DROPS, false, this.server);
        this.command("time set 23200");
        this.command("weather clear");
        this.command("worldborder center 0 0");
        this.command("worldborder set 500");
        this.command("setworldspawn 0 65 144 180");
        this.command("scoreboard objectives add " + OBJECTIVE + " dummy");
        this.command("scoreboard objectives setdisplay list " + OBJECTIVE);
        // maz_35 at the map table, facing the player.
        if (findTagged(level, "unstable_maz") == null) {
            Mannequin maz = summonMannequin(level, MAZ.x, MAZ.y, MAZ.z, "maz_35", "unstable_maz", "unstable_cast");
            if (maz != null) {
                maz.setYRot(10.0F);
                maz.setYHeadRot(10.0F);
                maz.setYBodyRot(10.0F);
            }
        }
        // No lock any more: the front arch and the vault stand open until the book is touched.
        Entity lock = findTagged(level, "unstable_lock");
        if (lock != null) {
            lock.discard();
        }
        level.setBlock(LOCK, Blocks.AIR.defaultBlockState(), 3);
        Doors.set(level, Doors.SOUTH_GATE, false);
        Doors.set(level, Doors.VAULT_DOOR, false);
        Doors.set(level, Doors.EAST_DOOR, true);
        Doors.set(level, Doors.EAST_GAP, true);
        this.interaction(level, "unstable_lectern", LECTERN.getX() + 0.5, LECTERN.getY(), LECTERN.getZ() + 0.5, 1.2F, 1.2F);
        this.interaction(level, "unstable_stash", STASH.getX() + 0.5, STASH.getY(), STASH.getZ() + 0.5, 1.15F, 1.1F);
        this.dressVault(level);
        this.setLecternBook(level, true);
        if (this.stage.ordinal() <= Stage.GATE_FIGHT.ordinal()) {
            this.guards.spawn(level, this.guardsDown);
        }
        this.layout = LAYOUT;
        this.save();
    }

    /** Law banners in the vault and at the gate: white with the yellow flower charge, as the shields. */
    private void dressVault(ServerLevel level) {
        String banner = "{patterns:[{pattern:\"minecraft:flower\",color:\"yellow\"}]}";
        int[][] south = {{-6, 4, -20}, {6, 4, -20}, {-14, 4, -20}, {14, 4, -20}, {-3, 4, 39}, {3, 4, 39}};
        for (int[] at : south) {
            this.command("setblock " + at[0] + " " + (at[1] + 64) + " " + (at[2] + 1) + " minecraft:white_wall_banner[facing=south]" + banner);
        }
        int[][] north = {{-3, 5, 44}, {3, 5, 44}};
        for (int[] at : north) {
            this.command("setblock " + at[0] + " " + (at[1] + 64) + " " + at[2] + " minecraft:white_wall_banner[facing=south]" + banner);
        }
        for (int z = -12; z <= 12; z += 12) {
            this.command("setblock -19 68 " + z + " minecraft:white_wall_banner[facing=east]" + banner);
            this.command("setblock 19 68 " + z + " minecraft:white_wall_banner[facing=west]" + banner);
        }
        // Gold storage by the shelves.
        for (int[] at : new int[][] {{-17, 65, -17}, {17, 65, -17}, {-17, 65, 16}, {17, 65, 16}}) {
            level.setBlock(new BlockPos(at[0], at[1], at[2]), Blocks.GOLD_BLOCK.defaultBlockState(), 3);
            level.setBlock(new BlockPos(at[0], at[1] + 1, at[2]), Blocks.CHEST.defaultBlockState(), 3);
        }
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

    // The player.

    private @Nullable ServerPlayer player() {
        List<ServerPlayer> players = this.server.getPlayerList().getPlayers();
        return players.isEmpty() ? null : players.get(0);
    }

    private void joined(ServerLevel level, ServerPlayer player) {
        player.setGameMode(GameType.ADVENTURE);
        if (this.replay) {
            this.replay = false;
            this.attempt++;
            this.restart();
            return;
        }
        if (this.died) {
            this.died = false;
            this.respawnAtCheckpoint(level, player);
            return;
        }
        // A reload: the progress and the enemies still standing, as they were.
        switch (this.stage) {
            case BRIEF -> this.teleport(player, START, 180.0F, 0.0F);
            case APPROACH, GATE_FIGHT -> this.guards.spawn(level, this.guardsDown);
            case VAULT_FIGHT -> {
                this.bandits.spawn(level, this.down);
                Doors.set(level, Doors.VAULT_DOOR, true);
            }
            default -> {}
        }
    }

    private void teleport(ServerPlayer player, Vec3 to, float yRot, float xRot) {
        player.teleportTo(this.server.overworld(), to.x, to.y, to.z, Set.of(), yRot, xRot, true);
    }

    /** During the fight the vault holds the player: walls, roof, both doors; pearls that would land outside come back. */
    private void keepInVault(ServerLevel level, ServerPlayer player) {
        Vec3 at = player.position();
        boolean inside = Math.abs(at.x) < 20 && Math.abs(at.z) < 20 && at.y >= 64 && at.y < 79;
        if (inside) {
            this.safe = at;
        } else {
            this.teleport(player, this.safe, player.getYRot(), player.getXRot());
        }
        List<ThrownEnderpearl> outside = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof ThrownEnderpearl pearl && (Math.abs(pearl.getX()) > 19.5 || Math.abs(pearl.getZ()) > 19.5 || pearl.getY() > 78)) {
                outside.add(pearl);
            }
        }
        for (ThrownEnderpearl pearl : outside) {
            // A pearl that would land out of the sealed vault is caught: the player keeps it.
            pearl.discard();
            player.getInventory().add(new ItemStack(Items.ENDER_PEARL));
        }
    }

    /**
     * Off the route: after four seconds beyond 38 blocks a gentle warning; beyond 55, back to the
     * last safe point on the route, progress kept.
     */
    private void guardRoute(ServerPlayer player, double[][] route) {
        Vec3 at = player.position();
        double distance = distanceToRoute(at, route);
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

    // Interactions: the lectern and the stash.

    private void interact(Interaction target, ServerPlayer player, boolean attack) {
        Set<String> tags = target.entityTags();
        if (tags.contains("unstable_lectern") && !attack) {
            if (this.stage == Stage.BOOK) {
                this.event("pickup", -1);
            } else if (this.stage.ordinal() < Stage.BOOK.ordinal()) {
                player.sendSystemMessage(Component.literal("Defeat the guards first"), true);
            }
        } else if (tags.contains("unstable_stash") && !attack) {
            if ((this.stage == Stage.TREE || this.stage == Stage.STASH) && this.book) {
                this.event("deposit", -1);
            } else if (this.stage.ordinal() < Stage.TREE.ordinal()) {
                player.sendSystemMessage(Component.literal("Not yet: the book first"), true);
            }
        }
    }

    // Effects.

    private void setLecternBook(ServerLevel level, boolean present) {
        BlockState state = level.getBlockState(LECTERN);
        if (!state.is(Blocks.LECTERN)) {
            return;
        }
        level.setBlock(LECTERN, state.setValue(LecternBlock.HAS_BOOK, present), 3);
        BlockEntity entity = level.getBlockEntity(LECTERN);
        if (entity instanceof LecternBlockEntity lectern) {
            lectern.setBook(present ? MissionKit.book() : ItemStack.EMPTY);
        }
    }

    /**
     * After a death (section 3): at the gate, the gate encounter again from its checkpoint (both
     * soldiers back at their posts); before the book, the court with the gate cleared; in the vault,
     * the pre-book checkpoint with the soldiers still down; on the escape, past the east gate. Each
     * checkpoint puts back exactly the inventory saved with it; none hands out new supplies.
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
            case VAULT_FIGHT -> {
                this.stage = Stage.BOOK;
                this.book = false;
                this.down.clear();
                this.bandits.clear(level);
                this.setLecternBook(level, true);
                Doors.set(level, Doors.VAULT_DOOR, false);
                restore(player, this.preBook);
                this.teleport(player, RETRY, 180.0F, 10.0F);
            }
            case TREE, STASH -> this.teleport(player, EAST, -90.0F, 0.0F);
            default -> {
                return;
            }
        }
        player.inventoryMenu.broadcastChanges();
        player.sendSystemMessage(Component.literal("Back to the checkpoint"), true);
        this.save();
    }

    private static void restore(ServerPlayer player, @Nullable Snapshot snapshot) {
        if (snapshot != null) {
            snapshot.apply(player);
        }
    }

    private void stashBook(ServerLevel level, ServerPlayer player) {
        // Only the quest book goes: the player's own items stay exactly as they are.
        if (level.getBlockEntity(STASH) instanceof BarrelBlockEntity barrel) {
            barrel.setItem(13, MissionKit.book());
            barrel.setChanged();
        }
        level.playSound(null, STASH, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 1.0F, 0.9F);
        level.playSound(null, STASH, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.MASTER, 0.6F, 1.2F);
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

    /** The stage, the counts, the quest book and the difficulty, for the client, through the scoreboard. */
    private void syncScore() {
        if (this.syncedKey != this.devKey) {
            this.syncedKey = this.devKey;
            this.command("scoreboard players set #key " + OBJECTIVE + " " + this.devKey);
        }
        if (this.syncedStage != this.stage.ordinal()) {
            this.syncedStage = this.stage.ordinal();
            this.command("scoreboard players set stage " + OBJECTIVE + " " + this.syncedStage);
            this.command("scoreboard players set attempt " + OBJECTIVE + " " + this.attempt);
        }
        if (this.syncedDown != this.down.size()) {
            this.syncedDown = this.down.size();
            this.command("scoreboard players set down " + OBJECTIVE + " " + this.syncedDown);
        }
        if (this.syncedGuards != this.guardsDown.size()) {
            this.syncedGuards = this.guardsDown.size();
            this.command("scoreboard players set guards " + OBJECTIVE + " " + this.syncedGuards);
        }
        int bookNow = this.book ? 1 : 0;
        if (this.syncedBook != bookNow) {
            this.syncedBook = bookNow;
            this.command("scoreboard players set book " + OBJECTIVE + " " + bookNow);
        }
        if (this.syncedDifficulty != this.difficulty) {
            this.syncedDifficulty = this.difficulty;
            this.command("scoreboard players set #difficulty " + OBJECTIVE + " " + this.difficulty);
        }
    }

    // Starting over, and the developer controls (/unstable dev ...), nothing in the game's menus.

    /** A fresh mission: new kit at the briefing's end, every enemy back, nothing carried over. */
    private void restart() {
        ServerLevel level = this.server.overworld();
        this.bandits.clear(level);
        this.guards.clear(level);
        this.stage = Stage.BRIEF;
        this.briefAnchor = START;
        this.down.clear();
        this.guardsDown.clear();
        this.book = false;
        this.paid = false;
        this.kitGiven = false;
        this.startKit = null;
        this.gateCleared = null;
        this.preBook = null;
        Doors.set(level, Doors.SOUTH_GATE, false);
        Doors.set(level, Doors.VAULT_DOOR, false);
        Doors.set(level, Doors.EAST_DOOR, true);
        Doors.set(level, Doors.EAST_GAP, true);
        this.setLecternBook(level, true);
        this.guards.spawn(level, this.guardsDown);
        ServerPlayer player = this.player();
        if (player != null) {
            player.getInventory().clearContent();
            this.teleport(player, START, 180.0F, 0.0F);
        }
        this.save();
    }

    /** To the street before the arch, briefing skipped. */
    private void jumpToGate() {
        if (this.stage == Stage.BRIEF) {
            this.event("skip", -1);
        }
        ServerPlayer player = this.player();
        if (player != null) {
            this.teleport(player, new Vec3(0.5, 65, 60.5), 180.0F, 0.0F);
        }
    }

    /** Both soldiers down, then to the lectern. */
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
            this.teleport(player, new Vec3(0.5, 65, -1.5), 180.0F, 20.0F);
        }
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

    private void jumpToTree() {
        ServerPlayer player = this.player();
        if (this.stage == Stage.VAULT_FIGHT) {
            for (int id = 0; id < 5; id++) {
                this.devKill(this.bandits, id);
                this.event("kill", id);
            }
        }
        if (player != null) {
            this.teleport(player, new Vec3(116.5, 65, 11.5), 0.0F, 20.0F);
        }
    }

    // The difficulty benchmark (section 2), a developer control.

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
            Vec3 spot = this.group == 0 ? new Vec3(0.5, 65, 50.5) : new Vec3(0.5, 65, -1.5);
            if (this.ticks == -SETTLE_TICKS) {
                mission.guards.clear(level);
                mission.bandits.clear(level);
                squad.setProfile(Bandits.profile(this.mode));
                squad.bench = true;
                squad.dealt = 0;
                Doors.set(level, Doors.VAULT_DOOR, false);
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
        JsonObject json = new JsonObject();
        json.addProperty("version", 2);
        json.addProperty("stage", this.stage.name());
        JsonArray downs = new JsonArray();
        this.down.forEach(downs::add);
        json.add("down", downs);
        JsonArray guardDowns = new JsonArray();
        this.guardsDown.forEach(guardDowns::add);
        json.add("guardsDown", guardDowns);
        json.addProperty("book", this.book);
        json.addProperty("paid", this.paid);
        json.addProperty("layout", this.layout);
        json.addProperty("kitGiven", this.kitGiven);
        json.addProperty("attempt", this.attempt);
        json.addProperty("difficulty", this.difficulty);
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
            JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            String stage = json.get("stage").getAsString();
            // Saves from before the gate fight: the lock stage becomes the approach, the old fight the book.
            this.stage = switch (stage) {
                case "LOCK" -> Stage.APPROACH;
                case "FIGHT" -> Stage.BOOK;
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
            this.book = json.get("book").getAsBoolean() && this.stage.ordinal() >= Stage.VAULT_FIGHT.ordinal();
            this.paid = json.get("paid").getAsBoolean();
            this.layout = json.has("layout") ? json.get("layout").getAsInt() : 0;
            this.kitGiven = json.get("kitGiven").getAsBoolean();
            this.attempt = json.has("attempt") ? json.get("attempt").getAsInt() : 0;
            this.difficulty = json.has("difficulty") ? json.get("difficulty").getAsInt() : 0;
            this.startKit = Snapshot.fromJson(this.server, json.get("startKit"));
            this.gateCleared = Snapshot.fromJson(this.server, json.get("gateCleared"));
            this.preBook = Snapshot.fromJson(this.server, json.get("preBook"));
            // Opened again after it was passed: a fresh attempt when the player arrives (the
            // journal keeps the completion, once).
            this.replay = this.stage == Stage.PASSED;
        } catch (Exception e) {
            LOGGER.warn("Couldn't read the mission's save; starting it over", e);
        }
    }

    /** The story journal: the prison coordinates, once, for the next mission. */
    private void saveJournal() {
        Path journalFile = this.server.getWorldPath(LevelResource.ROOT).resolve(JOURNAL);
        if (Files.isRegularFile(journalFile)) {
            return; // completion is recorded once
        }
        JsonObject journal = new JsonObject();
        journal.addProperty("mission", "The Prison Book");
        journal.addProperty("completed", true);
        JsonObject prison = new JsonObject();
        prison.addProperty("map", Campaign.PRISON.map());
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
