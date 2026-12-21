package incari.client.mission;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.item.ItemEntity;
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
 * Mission 01, The Prison Book, on the server's thread: the state machine of the handoff's
 * {@code mission.mjs} (BRIEF, APPROACH, LOCK, BOOK, FIGHT, TREE, PASSED) with its effects in the
 * world. Every event is checked here against the player's place, item and the mission's state;
 * the client only asks (the briefing's end). The state is saved in the world's folder
 * ({@code unstable-mission.json}) on every change, and the client reads the stage and the defeat
 * count from the scoreboard ({@code unstable}), which the game sends it anyway.
 *
 * <p>Runs only in a world made by {@link MissionGenerator}; every other world is left alone.
 */
public final class Mission {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE = "unstable-mission.json";
    static final String OBJECTIVE = "unstable";

    public enum Stage {
        BRIEF, APPROACH, LOCK, BOOK, FIGHT, TREE, PASSED
    }

    // Local positions (MissionMap: world y = local y + 64).
    private static final Vec3 START = new Vec3(0.5, 65, 144.5);
    private static final Vec3 MAZ = new Vec3(-1.5, 65, 139.5);
    private static final Vec3 RETRY = new Vec3(0.5, 65, 1.5);
    private static final BlockPos LOCK = new BlockPos(0, 66, 23);
    private static final BlockPos LECTERN = new BlockPos(0, 66, -4);
    private static final BlockPos STASH = new BlockPos(116, 65, 14);
    /** The route each stage keeps the player near, for the "head back" guard. */
    private static final double[][] APPROACH_ROUTE = {{0, 144}, {0, 42}, {0, 24}};
    private static final double[][] BOOK_ROUTE = {{0, 24}, {0, -4}};
    private static final double[][] TREE_ROUTE = {{0, -2}, {21, 0}, {42, 0}, {116, 0}, {116, 13}};

    private static @Nullable Mission instance;

    private final MinecraftServer server;
    private Stage stage = Stage.BRIEF;
    private final Set<Integer> down = new TreeSet<>();
    private boolean book;
    private boolean paid;
    private boolean setUp;
    private boolean kitGiven;
    private int attempt;
    private final Doors doors = new Doors();
    private final Bandits bandits = new Bandits();
    /** The player entity last seen: a respawn makes a new one (with the same ID, so the ID can't tell). */
    private @Nullable ServerPlayer lastPlayer;
    private boolean diedInFight;
    /** Loaded as passed: the next arrival starts a fresh attempt. */
    private boolean replay;
    private Vec3 briefAnchor = START;
    /** Died outside the fight: the next player entity goes back to the stage's checkpoint. */
    private boolean diedElsewhere;
    private Vec3 safe = START;
    private int offRouteTicks;
    private int syncedStage = -1;
    private int syncedDown = -1;
    private int passedTicks;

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

    /** {@code /unstable}: the client's briefing end, and the developer controls (not in any menu). */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("unstable")
                .then(Commands.literal("briefing").executes(c -> run(c.getSource(), m -> m.event("briefEnd", -1)))
                        .then(Commands.literal("shot").then(Commands.argument("shot", IntegerArgumentType.integer(0, 3))
                                .executes(c -> run(c.getSource(), m -> m.briefingShot(IntegerArgumentType.getInteger(c, "shot")))))))
                .then(Commands.literal("dev").then(Commands.argument("key", IntegerArgumentType.integer())
                        .then(Commands.literal("restart").executes(c -> dev(c, Mission::restart)))
                        .then(Commands.literal("book").executes(c -> dev(c, Mission::jumpToBook)))
                        .then(Commands.literal("lock").executes(c -> dev(c, m -> m.jumpToLock())))
                        .then(Commands.literal("tree").executes(c -> dev(c, Mission::jumpToTree)))
                        .then(Commands.literal("die").executes(c -> dev(c, Mission::devDie)))
                        .then(Commands.literal("kill").then(Commands.argument("id", IntegerArgumentType.integer(0, 4))
                                .executes(c -> dev(c, m -> m.devKill(IntegerArgumentType.getInteger(c, "id")))))))));
    }

    private interface Action {
        void run(Mission mission);
    }

    /**
     * Where the unseen player stands during each briefing shot, so the server sends the client that
     * shot's terrain: the table, the street before the vault, beside the oak, the table again.
     */
    private static final Vec3[] BRIEF_ANCHORS = {
        START, new Vec3(0.5, 65, 56.5), new Vec3(113.5, 65, 5.5), START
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

    private static int dev(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context, Action action) {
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

    // The state machine (mission.mjs's transition, with its effects done here).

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
                    }
                    if (!this.kitGiven && player != null) {
                        MissionKit.give(player);
                        this.kitGiven = true;
                    }
                    this.save();
                }
            }
            case APPROACH -> {
                if (event.equals("enter")) {
                    this.stage = Stage.LOCK;
                    this.doors.move(Doors.SOUTH_GATE, true);
                    this.save();
                }
            }
            case LOCK -> {
                if (event.equals("axe")) {
                    this.stage = Stage.BOOK;
                    level.setBlock(LOCK, Blocks.AIR.defaultBlockState(), 3);
                    level.playSound(null, LOCK, SoundEvents.CHAIN_BREAK, SoundSource.BLOCKS, 1.2F, 0.8F);
                    level.playSound(null, LOCK, SoundEvents.ANVIL_BREAK, SoundSource.BLOCKS, 0.5F, 1.4F);
                    this.doors.move(Doors.VAULT_DOOR, false);
                    this.save();
                }
            }
            case BOOK -> {
                if (event.equals("pickup") && player != null) {
                    this.stage = Stage.FIGHT;
                    this.book = true;
                    this.down.clear();
                    this.attempt++;
                    this.giveBook(player);
                    this.setLecternBook(level, false);
                    // The same tick: the exit slams, the music hits (client, from the stage), the bandits come.
                    Doors.set(level, Doors.VAULT_DOOR, true);
                    level.playSound(null, new BlockPos(0, 66, 21), SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.4F, 0.5F);
                    this.bandits.spawn(level, this.down);
                    player.sendSystemMessage(Component.literal("Prison coordinates found"), true);
                    this.shout(level, "They've got the book! Shut the gate!");
                    this.save();
                }
            }
            case FIGHT -> {
                if (event.equals("death")) {
                    this.stage = Stage.BOOK;
                    this.book = false;
                    this.down.clear();
                    Bandits.clear(level);
                    if (player != null) {
                        this.restoreCheckpoint(level, player);
                    }
                    this.save();
                } else if (event.equals("kill") && id >= 0 && id < 5 && !this.down.contains(id)) {
                    this.down.add(id);
                    if (this.down.size() == 5) {
                        this.stage = Stage.TREE;
                        this.doors.move(Doors.EAST_DOOR, false);
                        this.doors.move(Doors.EAST_GAP, false);
                    }
                    this.save();
                }
            }
            case TREE -> {
                if (event.equals("deposit") && this.book && this.down.size() == 5 && !this.paid && player != null) {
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
        if (!this.setUp) {
            this.setUpWorld(level);
        }
        this.doors.tick(level);
        this.syncScore();
        if (player == null) {
            return;
        }
        // A new player entity: joined, or respawned after a death.
        @SuppressWarnings("ReferenceEquality") // a new entity object is exactly what a respawn is
        boolean fresh = player != this.lastPlayer;
        if (fresh || ((this.diedInFight || this.diedElsewhere) && !player.isDeadOrDying())) {
            ServerPlayer before = this.lastPlayer;
            if (fresh && before != null && before.isDeadOrDying()) {
                // Died and respawned between two of these ticks.
                if (this.stage == Stage.FIGHT) {
                    this.diedInFight = true;
                } else {
                    this.diedElsewhere = true;
                }
            }
            this.lastPlayer = player;
            this.joined(level, player);
        }
        if (player.isDeadOrDying()) {
            if (this.stage == Stage.FIGHT) {
                this.diedInFight = true;
            } else {
                this.diedElsewhere = true;
            }
            return;
        }
        if (player.gameMode() != GameType.ADVENTURE && player.gameMode() != GameType.SPECTATOR) {
            player.setGameMode(GameType.ADVENTURE);
        }
        Vec3 at = player.position();
        switch (this.stage) {
            case BRIEF -> {
                // The briefing: the player stands at the map, or by the shot; the client's camera runs.
                if (at.distanceToSqr(this.briefAnchor) > 4) {
                    this.teleport(player, this.briefAnchor, 180.0F, 0.0F);
                }
            }
            case APPROACH -> {
                if (Math.abs(at.x) <= 4.5 && at.z <= 39.9 && at.z >= 23) {
                    this.event("enter", -1);
                }
                this.guardRoute(player, APPROACH_ROUTE);
            }
            case LOCK -> this.guardRoute(player, APPROACH_ROUTE);
            case BOOK -> this.guardRoute(player, BOOK_ROUTE);
            case FIGHT -> {
                this.keepInVault(level, player);
                this.keepBook(level, player);
                for (int id : this.bandits.tick(level, player, this.down)) {
                    this.event("kill", id);
                }
            }
            case TREE -> {
                this.keepBook(level, player);
                this.guardRoute(player, TREE_ROUTE);
            }
            case PASSED -> this.passedTicks++;
        }
    }

    // World setup, once per world.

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
        // The lock, the lectern and the stash, as interactions the player hits or uses.
        this.interaction(level, "unstable_lock", LOCK.getX() + 0.5, LOCK.getY() - 0.1, LOCK.getZ() + 0.6, 1.3F, 1.3F);
        this.interaction(level, "unstable_lectern", LECTERN.getX() + 0.5, LECTERN.getY(), LECTERN.getZ() + 0.5, 1.2F, 1.2F);
        this.interaction(level, "unstable_stash", STASH.getX() + 0.5, STASH.getY(), STASH.getZ() + 0.5, 1.15F, 1.1F);
        this.dressVault(level);
        Doors.set(level, Doors.EAST_GAP, true);
        this.setLecternBook(level, true);
        this.setUp = true;
        this.save();
    }

    /** Law banners in the vault and at the gate: the same green and white crest as the shields. */
    private void dressVault(ServerLevel level) {
        String banner = "{patterns:[{pattern:\"minecraft:flower\",color:\"white\"},{pattern:\"minecraft:border\",color:\"green\"}]}";
        int[][] south = {{-6, 4, -20}, {6, 4, -20}, {-14, 4, -20}, {14, 4, -20}, {-3, 4, 39}, {3, 4, 39}};
        for (int[] at : south) {
            this.command("setblock " + at[0] + " " + (at[1] + 64) + " " + (at[2] + 1) + " minecraft:green_wall_banner[facing=south]" + banner);
        }
        int[][] north = {{-3, 5, 44}, {3, 5, 44}};
        for (int[] at : north) {
            this.command("setblock " + at[0] + " " + (at[1] + 64) + " " + at[2] + " minecraft:green_wall_banner[facing=south]" + banner);
        }
        for (int z = -12; z <= 12; z += 12) {
            this.command("setblock -19 68 " + z + " minecraft:green_wall_banner[facing=east]" + banner);
            this.command("setblock 19 68 " + z + " minecraft:green_wall_banner[facing=west]" + banner);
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
        if (this.diedInFight || this.stage == Stage.FIGHT && player.getHealth() <= 0) {
            this.diedInFight = false;
            this.event("death", -1);
            return;
        }
        if (this.diedElsewhere) {
            this.diedElsewhere = false;
            this.respawnAtCheckpoint(level, player);
            return;
        }
        switch (this.stage) {
            case BRIEF -> this.teleport(player, START, 180.0F, 0.0F);
            case FIGHT -> {
                // A reload mid-fight: the same bandits, the ones not yet down.
                this.bandits.spawn(level, this.down);
                Doors.set(level, Doors.VAULT_DOOR, true);
            }
            default -> {}
        }
    }

    private void teleport(ServerPlayer player, Vec3 to, float yRot, float xRot) {
        player.teleportTo(this.server.overworld(), to.x, to.y, to.z, Set.of(), yRot, xRot, true);
    }

    private void giveBook(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        ItemStack held = inventory.getItem(MissionKit.BOOK_SLOT);
        if (!held.isEmpty() && !MissionKit.isBook(held)) {
            // Slot 9 is the book's: whatever was there moves, or drops at the player's feet.
            if (!inventory.add(held.copy())) {
                player.level().addFreshEntity(new ItemEntity(player.level(), player.getX(), player.getY(), player.getZ(), held.copy()));
            }
        }
        inventory.setItem(MissionKit.BOOK_SLOT, MissionKit.book());
        player.inventoryMenu.broadcastChanges();
    }

    /** The book can't be dropped or lost during the escape: it comes back to slot 9. */
    private void keepBook(ServerLevel level, ServerPlayer player) {
        if (!this.book || player.getInventory().contains(MissionKit::isBook)) {
            return;
        }
        List<ItemEntity> dropped = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof ItemEntity item && MissionKit.isBook(item.getItem())) {
                dropped.add(item);
            }
        }
        dropped.forEach(Entity::discard);
        this.giveBook(player);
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

    // Interactions: the lock, the lectern, the stash.

    private void interact(Interaction target, ServerPlayer player, boolean attack) {
        Set<String> tags = target.entityTags();
        if (tags.contains("unstable_lock") && attack && this.stage == Stage.LOCK) {
            if (MissionKit.isAxe(player.getMainHandItem())) {
                this.event("axe", -1);
            } else {
                player.sendSystemMessage(Component.literal("Use your axe"), true);
                if (!player.getInventory().contains(MissionKit::isAxe)) {
                    // No axe left: a replacement, so the lock never blocks the route.
                    player.getInventory().add(new ItemStack(Items.DIAMOND_AXE));
                }
            }
        } else if (tags.contains("unstable_lectern") && !attack && this.stage == Stage.BOOK) {
            this.event("pickup", -1);
        } else if (tags.contains("unstable_stash") && !attack) {
            if (this.stage == Stage.TREE && player.getInventory().contains(MissionKit::isBook)) {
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
     * Every stage has a checkpoint: a death outside the fight puts the player back at the current
     * stage's start with a fresh kit (the book kept once it's taken), never back at the beginning.
     */
    private void respawnAtCheckpoint(ServerLevel level, ServerPlayer player) {
        switch (this.stage) {
            case BRIEF, APPROACH -> {
                MissionKit.give(player);
                this.teleport(player, START, 180.0F, 0.0F);
            }
            case LOCK -> {
                MissionKit.give(player);
                this.teleport(player, new Vec3(0.5, 65, 25.5), 180.0F, 15.0F);
            }
            case BOOK -> {
                MissionKit.give(player);
                Doors.set(level, Doors.VAULT_DOOR, false);
                this.teleport(player, RETRY, 180.0F, 10.0F);
            }
            case TREE -> {
                // Past the east gate, which stays open, with the book back in slot 9.
                Inventory inventory = player.getInventory();
                for (int i = 0; i < inventory.getContainerSize(); i++) {
                    if (MissionKit.isBook(inventory.getItem(i))) {
                        inventory.setItem(i, ItemStack.EMPTY);
                    }
                }
                MissionKit.give(player);
                inventory.setItem(MissionKit.BOOK_SLOT, MissionKit.book());
                this.book = true;
                this.teleport(player, new Vec3(46.5, 65, 0.5), -90.0F, 0.0F);
            }
            default -> {
                return;
            }
        }
        player.inventoryMenu.broadcastChanges();
        player.sendSystemMessage(Component.literal("Back to the checkpoint"), true);
    }

    /** The checkpoint before the pickup: at the retry spot facing the book, a fresh kit, the book back, the bandits gone. */
    private void restoreCheckpoint(ServerLevel level, ServerPlayer player) {
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (MissionKit.isBook(inventory.getItem(i))) {
                inventory.setItem(i, ItemStack.EMPTY);
            }
        }
        MissionKit.give(player);
        this.setLecternBook(level, true);
        Doors.set(level, Doors.VAULT_DOOR, false);
        this.teleport(player, RETRY, 180.0F, 10.0F);
        player.sendSystemMessage(Component.literal("Back to the vault"), true);
    }

    private void stashBook(ServerLevel level, ServerPlayer player) {
        Inventory inventory = player.getInventory();
        ItemStack stashed = ItemStack.EMPTY;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (MissionKit.isBook(inventory.getItem(i))) {
                stashed = inventory.getItem(i).copy();
                inventory.setItem(i, ItemStack.EMPTY);
            }
        }
        if (level.getBlockEntity(STASH) instanceof BarrelBlockEntity barrel) {
            barrel.setItem(13, stashed.isEmpty() ? MissionKit.book() : stashed);
            barrel.setChanged();
        }
        level.playSound(null, STASH, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 1.0F, 0.9F);
        level.playSound(null, STASH, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.MASTER, 0.6F, 1.2F);
        player.inventoryMenu.broadcastChanges();
    }

    private void shout(ServerLevel level, String line) {
        for (ServerPlayer player : this.server.getPlayerList().getPlayers()) {
            player.sendSystemMessage(Component.literal("Bandit: \u201C" + line + "\u201D"));
        }
    }

    private void command(String command) {
        CommandSourceStack source = this.server.createCommandSourceStack().withSuppressedOutput();
        this.server.getCommands().performPrefixedCommand(source, command);
    }

    /** The stage and the defeats, for the client (MissionClient), through the scoreboard. */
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
    }

    // Developer controls (/unstable dev ...), for quick iteration; nothing in the game's menus.

    private void restart() {
        ServerLevel level = this.server.overworld();
        Bandits.clear(level);
        this.stage = Stage.BRIEF;
        this.briefAnchor = START;
        this.down.clear();
        this.book = false;
        this.paid = false;
        this.kitGiven = false;
        Doors.set(level, Doors.SOUTH_GATE, false);
        Doors.set(level, Doors.VAULT_DOOR, true);
        Doors.set(level, Doors.EAST_DOOR, true);
        Doors.set(level, Doors.EAST_GAP, true);
        level.setBlock(LOCK, Blocks.CRACKED_STONE_BRICKS.defaultBlockState(), 3);
        this.setLecternBook(level, true);
        ServerPlayer player = this.player();
        if (player != null) {
            player.getInventory().clearContent();
            this.teleport(player, START, 180.0F, 0.0F);
        }
        this.save();
    }

    private void jumpToLock() {
        if (this.stage == Stage.BRIEF) {
            this.event("skip", -1);
        }
        if (this.stage == Stage.APPROACH) {
            this.event("enter", -1);
        }
        ServerPlayer player = this.player();
        if (player != null) {
            this.teleport(player, new Vec3(0.5, 65, 25.5), 180.0F, 15.0F);
        }
    }

    private void jumpToBook() {
        this.jumpToLock();
        if (this.stage == Stage.LOCK) {
            this.event("axe", -1);
            Doors.set(this.server.overworld(), Doors.VAULT_DOOR, false);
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

    private void devKill(int id) {
        Mannequin bandit = Bandits.find(this.server.overworld(), id);
        if (bandit != null) {
            bandit.kill(this.server.overworld());
        }
    }

    private void jumpToTree() {
        ServerPlayer player = this.player();
        if (this.stage == Stage.FIGHT) {
            for (int id = 0; id < 5; id++) {
                this.devKill(id);
                this.event("kill", id);
            }
        }
        if (player != null) {
            this.teleport(player, new Vec3(116.5, 65, 11.5), 0.0F, 20.0F);
        }
    }

    // Saving: the world's folder, on every change.

    private Path file() {
        return this.server.getWorldPath(LevelResource.ROOT).resolve(FILE);
    }

    private void save() {
        JsonObject json = new JsonObject();
        json.addProperty("stage", this.stage.name());
        JsonArray downs = new JsonArray();
        this.down.forEach(downs::add);
        json.add("down", downs);
        json.addProperty("book", this.book);
        json.addProperty("paid", this.paid);
        json.addProperty("setUp", this.setUp);
        json.addProperty("kitGiven", this.kitGiven);
        json.addProperty("attempt", this.attempt);
        try {
            Files.writeString(this.file(), json.toString(), StandardCharsets.UTF_8);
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
            this.stage = Stage.valueOf(json.get("stage").getAsString());
            for (JsonElement id : json.getAsJsonArray("down")) {
                this.down.add(id.getAsInt());
            }
            this.book = json.get("book").getAsBoolean();
            this.paid = json.get("paid").getAsBoolean();
            this.setUp = json.get("setUp").getAsBoolean();
            this.kitGiven = json.get("kitGiven").getAsBoolean();
            this.attempt = json.has("attempt") ? json.get("attempt").getAsInt() : 0;
            // Opened again after it was passed: a fresh attempt when the player arrives (the
            // journal keeps the completion, once).
            this.replay = this.stage == Stage.PASSED;
        } catch (Exception e) {
            LOGGER.warn("Couldn't read the mission's save; starting it over", e);
        }
    }

    /** The story journal: the prison coordinates, once, for the next mission. */
    private void saveJournal() {
        if (Files.isRegularFile(this.server.getWorldPath(LevelResource.ROOT).resolve("unstable-journal.json"))) {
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
            Files.writeString(this.server.getWorldPath(LevelResource.ROOT).resolve("unstable-journal.json"), journal.toString(),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            LOGGER.warn("Couldn't save the story journal", e);
        }
    }
}
