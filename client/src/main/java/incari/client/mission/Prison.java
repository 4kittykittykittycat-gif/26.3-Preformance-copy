package incari.client.mission;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Mission 03, Breaking Wemmbu Out: past the walls unseen, down the vent over solitary, the cell's door
 * blown, the shulker handed over, then up through the Law's prison with Wemmbu and out of its north
 * gate. Positions are the map's own (tools/maps/pack.py prints them). Server thread.
 */
final class Prison extends Chapter {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int SNEAK = 0, DIG = 1, CELL = 2, GIVE = 3, HALLS = 4, BLOCK = 5, CLIMB = 6, RUN = 7;
    /** Scenes (Cinema.SCENES). */
    static final int INTRO = 2, FREED = 3, AWAY = 4;

    static Vec3 at(double x, double y, double z) {
        return new Vec3(Region.PRISON.x + 512 + x, y, Region.PRISON.z + 512 + z);
    }

    /** Something that TNT opens: its blocks, where the TNT goes, and the step it belongs to. */
    private record Gate(int x0, int x1, int y0, int y1, int z0, int z1, int tx, int ty, int tz, int step, String name) {}

    private static final Gate[] GATES = {
        new Gate(420, 420, 18, 19, 295, 295, 420, 18, 294, CELL, "Wemmbu\u2019s cell"),
        new Gate(265, 265, 18, 20, 291, 293, 267, 18, 292, HALLS, "Solitary gate"),
        new Gate(259, 259, 37, 39, 254, 256, 257, 37, 255, HALLS, "Basement gate"),
        new Gate(295, 296, 37, 39, 254, 256, 293, 37, 255, HALLS, "Cell block gate"),
        new Gate(349, 349, 47, 49, 244, 246, 347, 47, 245, CLIMB, "Service stairs"),
        new Gate(353, 353, 72, 75, 240, 242, 351, 72, 241, CLIMB, "Second wall"),
        new Gate(358, 360, 97, 100, 243, 243, 359, 97, 241, CLIMB, "Third wall"),
        new Gate(361, 362, 117, 119, 240, 242, 359, 117, 241, CLIMB, "The way out"),
    };
    /** Behind these the stairs begin right in the gateway: which way up they go. */
    private static net.minecraft.core.@Nullable Direction stairs(Gate g) {
        return g.y0 == 72 ? net.minecraft.core.Direction.EAST : g.y0 == 97 ? net.minecraft.core.Direction.SOUTH : null;
    }

    private static final Vec3 VENT = at(396.5, 127, 292.5);
    private static final int VENT_X = 396, VENT_Z = 292, VENT_TOP = 126;
    /** Wemmbu waits here, in his cell. */
    private static final Vec3 BUNK = at(416.5, 18, 299.5);
    /** The way on foot to each gate from the one before it (the last: outside), a point every three steps ({@code tools/maps/walk.py}). */
    private static final String[] WALKS = {
        "267,18,292 264,18,292 261,18,292 258,18,292 255,18,292 252,18,292 251,18,290 251,18,287 251,18,284 251,18,281 251,18,278 251,20,275 251,23,272 251,26,269 251,29,266 251,32,263 251,35,260 251,37,257 252,37,255 255,37,255 257,37,255",
        "257,37,255 260,37,255 263,37,255 266,37,255 269,37,255 272,37,255 275,37,255 278,37,255 281,37,255 284,37,255 287,37,255 290,37,255 293,37,255 293,37,255",
        "293,37,255 295,37,256 298,37,256 300,37,257 303,37,257 304,37,259 305,37,261 308,37,261 311,37,261 314,37,261 317,37,261 320,37,261 323,37,261 326,37,261 329,37,261 332,37,261 335,37,261 338,37,261 341,37,261 344,37,261 347,37,261 347,37,264 347,40,267 346,42,269 345,43,267 344,45,265 341,46,265 338,46,265 335,46,265 332,46,265 329,46,265 326,46,265 324,46,264 324,46,261 324,46,258 324,46,255 324,46,252 324,46,249 324,46,246 326,46,245 329,46,245 332,46,245 335,46,245 338,47,245 341,47,245 344,47,245 347,47,245 347,47,245",
        "347,47,245 349,47,244 350,47,242 353,47,242 356,47,242 358,47,243 358,47,246 357,47,248 354,47,248 352,47,247 352,50,244 353,52,242 356,55,242 358,57,243 358,60,246 357,62,248 354,65,248 351,67,248 351,69,245 351,72,242 351,72,241",
        "351,72,241 353,72,242 356,75,242 358,77,243 358,80,246 357,82,248 354,85,248 352,87,247 352,90,244 352,92,241 355,94,241 358,97,241 359,97,241",
        "359,97,241 358,97,243 358,100,246 357,102,248 354,105,248 352,107,247 352,110,244 352,112,241 355,114,241 358,117,241 359,117,241",
        "359,117,241 362,117,241 364,117,241"
    };
    private int walkFor = -1;
    private double[][] walk = {};

    /** The next bit of the way, round the corners and up the right stairs; null once it's in plain reach. */
    private @Nullable Vec3 along(int to, Vec3 me) {
        if (to < 0 || to >= WALKS.length) {
            return null;
        }
        if (this.walkFor != to) {
            this.walkFor = to;
            this.walk = java.util.Arrays.stream(WALKS[to].split(" ")).map(one -> java.util.Arrays.stream(one.split(",")).mapToDouble(Double::parseDouble).toArray()).toArray(double[][]::new);
        }
        int near = 0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < this.walk.length; i++) {
            Vec3 at = at(this.walk[i][0] + 0.5, this.walk[i][1], this.walk[i][2] + 0.5);
            double d = at.subtract(me).multiply(1, 3, 1).lengthSqr();
            if (d < best) {
                best = d;
                near = i;
            }
        }
        if (near >= this.walk.length - 4) {
            return null;
        }
        double[] next = this.walk[near + 3];
        return at(next[0] + 0.5, next[1] + 1.4, next[2] + 0.5);
    }

    /** The way through, for the guards to come along: straight pieces between these. */
    private static final double[][] WAY = {
        {500, 18, 292.5}, {254.5, 18, 292.5}, {249.5, 18, 288.5}, {249.5, 37, 258.5}, {249.5, 37, 255.5}, {300.5, 37, 255.5}, {340.5, 37, 255.5}
    };
    /** Where each step begins again. */
    private static final Vec3[] BACK = {
        at(296.5, 118, 44.5), at(393.5, 127, 288.5), at(396.5, 18, 295.0), at(420.5, 18, 292.5), at(418.5, 18, 292.5), at(299.5, 37, 255.5), at(323.5, 37, 255.5), at(366.5, 117, 241.5)
    };
    /** Patrols above ground: corner to corner, there and back. */
    private static final double[][][] ROUNDS = {
        {{290, 104}, {290, 128}}, {{302, 106}, {330, 112}}, {{340, 118}, {372, 108}}, {{384, 118}, {400, 140}}, {{404, 160}, {404, 190}},
        {{406, 205}, {406, 236}}, {{398, 256}, {430, 256}}, {{388, 274}, {412, 276}}, {{384, 300}, {410, 304}}, {{352, 200}, {352, 240}},
        {{420, 262}, {440, 280}}, {{372, 284}, {380, 306}},
    };

    /** The way from the stairs to the north gate, a street at a time. */
    private static final double[][] FLIGHT = {{362.5, 253.5}, {343.5, 238.5}, {343.5, 203.5}, {342.5, 168.5}, {320.5, 159.5}, {313.5, 137.5}, {300.5, 126.5}, {296.5, 97.5}};
    private int leg;

    private final Army guards = new Army(170);
    private final List<Integer> beat = new ArrayList<>();
    @Nullable Hero wemmbu;
    private boolean opened;
    private int gate;
    /** Ticks till the lit TNT opens its gate, or -1. */
    private int lit = -1;
    /** The cell block's guards still to beat: the ones already down stay down after a death. */
    private int block = 40;
    /** How long one's stood there unlit. */
    private int waited;
    private int spotted;
    private int sent;
    private int nextGuard;
    private int killsBefore;
    private int playerKills;
    private boolean warned;
    private int chaseFrom;
    private boolean flew;
    private double nearest = 1000;
    private int said;

    Prison(Mission mission) {
        super(mission);
        Army.Orders orders = this.guards.orders;
        orders.damage = 6.5F;
        orders.room = 1.7;
        this.guards.onFall = man -> {
            net.minecraft.world.damagesource.DamageSource source = man.body.getLastDamageSource();
            if (source != null && source.getEntity() instanceof ServerPlayer) {
                this.playerKills++;
            }
        };
    }

    @Override
    Region region() {
        return Region.PRISON;
    }

    @Override
    Vec3 start() {
        return BACK[SNEAK];
    }

    @Override
    int opening() {
        return INTRO;
    }

    @Override
    void enter() {
        super.enter();
        this.mission.command("time set 11950"); // the sun going down: long light, and a sky worth breaking out under
        this.mission.command("weather clear 1000000");
    }

    // What's carried in.

    /** The box maz_35 packed: shut (nothing places here), and only for Wemmbu. */
    private static ItemStack box(ServerLevel level) {
        HolderLookup.RegistryLookup<Enchantment> e = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        List<ItemStack> inside = new ArrayList<>(List.of(Hero.plate(level)));
        inside.add(Hero.made(Items.NETHERITE_SWORD, e, Enchantments.SHARPNESS, 5, Enchantments.UNBREAKING, 3, Enchantments.MENDING, 1));
        inside.add(new ItemStack(Items.GOLDEN_APPLE, 64));
        inside.add(new ItemStack(Items.ENDER_CHEST, 15));
        ItemStack box = new ItemStack(Items.DYED_SHULKER_BOX.pick(net.minecraft.world.item.DyeColor.PURPLE));
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(inside));
        box.set(DataComponents.CUSTOM_NAME, Component.literal("Wemmbu\u2019s kit").withStyle(Style.EMPTY.withItalic(false).withColor(TextColor.fromRgb(0xD7A6FF))));
        net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
        tag.putString("unstable_item", "wemmbu_box");
        box.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return box;
    }

    static boolean isBox(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().getStringOr("unstable_item", "").equals("wemmbu_box");
    }

    private static int count(Inventory inventory, net.minecraft.world.item.Item item) {
        int count = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (inventory.getItem(i).is(item)) {
                count += inventory.getItem(i).getCount();
            }
        }
        return count;
    }

    /** Tops the player up to what the mission can't be done without: never more than that. */
    private void provide(ServerLevel level, ServerPlayer player) {
        Inventory inventory = player.getInventory();
        if (this.step <= GIVE) {
            boolean has = isBox(player.containerMenu.getCarried());
            for (int i = 0; i < inventory.getContainerSize(); i++) {
                has |= isBox(inventory.getItem(i));
            }
            if (!has) {
                this.mission.handSurely(player, box(level));
            }
        }
        int tnt = count(inventory, Items.TNT) + (player.containerMenu.getCarried().is(Items.TNT) ? 64 : 0);
        if (tnt < 10) {
            this.mission.handSurely(player, new ItemStack(Items.TNT, 16));
        }
        if (count(inventory, Items.FLINT_AND_STEEL) == 0 && !player.containerMenu.getCarried().is(Items.FLINT_AND_STEEL)) {
            this.mission.handSurely(player, new ItemStack(Items.FLINT_AND_STEEL));
        }
        if (this.step <= DIG && count(inventory, Items.DIAMOND_PICKAXE) + count(inventory, Items.NETHERITE_PICKAXE) == 0
                && !player.containerMenu.getCarried().is(Items.DIAMOND_PICKAXE)) {
            this.mission.handSurely(player, Deals.pickaxe(level.registryAccess()));
        }
    }

    // Steps.

    @Override
    void begin(ServerLevel level, ServerPlayer player) {
        this.step = SNEAK;
        this.age = 0;
        this.opened = false;
        this.gate = 0;
        this.playerKills = 0;
        this.killsBefore = 0;
        // Everything whole again (another go).
        for (Gate g : GATES) {
            this.build(level, g);
        }
        for (int y = VENT_TOP - 4; y <= VENT_TOP; y++) {
            level.setBlock(BlockPos.containing(at(VENT_X, y, VENT_Z)), Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState(), 2 | 16);
        }
        this.guards.ground.forget();
        Bag.tidy(player, java.util.Map.of());
        this.provide(level, player); // first, so that it gets its place
        // Four lives to go in with, however many are left from last time.
        for (int i = count(player.getInventory(), Items.TOTEM_OF_UNDYING); i < 4; i++) {
            this.mission.hand(player, new ItemStack(Items.TOTEM_OF_UNDYING));
        }
        this.to(level, player, SNEAK);
    }

    private void to(ServerLevel level, ServerPlayer player, int next) {
        this.step = next;
        this.age = 0;
        this.said = 0;
        this.sent = 0;
        this.nextGuard = 60;
        this.warned = false;
        this.playerKills = 0;
        this.block = 40;
        this.few = 0;
        Hero w = this.wemmbu;
        this.killsBefore = w == null ? 0 : w.kills;
        this.mission.checkpoint(player);
        LOGGER.info("[Unstable] Mission 03: step {}", next);
    }

    private void build(ServerLevel level, Gate g) {
        BlockState with = g.step == CELL ? null : g.step == HALLS ? Blocks.SMOOTH_STONE.defaultBlockState() : Blocks.CRACKED_STONE_BRICKS.defaultBlockState();
        for (int x = g.x0; x <= g.x1; x++) {
            for (int y = g.y0; y <= g.y1; y++) {
                for (int z = g.z0; z <= g.z1; z++) {
                    BlockState state = with != null ? with : Blocks.IRON_DOOR.defaultBlockState()
                            .setValue(net.minecraft.world.level.block.DoorBlock.FACING, net.minecraft.core.Direction.SOUTH)
                            .setValue(net.minecraft.world.level.block.DoorBlock.HALF, y == g.y0
                                    ? net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER : net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER);
                    level.setBlock(BlockPos.containing(at(x, y, z)), state, 2 | 16);
                }
            }
        }
    }

    /** The whole way through, however thick it is: walked, block by block, on the map ({@code tools/maps/walk.py}). */
    private void open(ServerLevel level, Gate g, boolean shown) {
        net.minecraft.core.Direction up = stairs(g);
        BlockState bottom = up == null ? Blocks.AIR.defaultBlockState()
                : Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, up);
        for (int x = g.x0; x <= g.x1; x++) {
            for (int y = g.y0; y <= g.y1; y++) {
                for (int z = g.z0; z <= g.z1; z++) {
                    BlockPos pos = BlockPos.containing(at(x, y, z));
                    if (shown) {
                        level.levelEvent(2001, pos, net.minecraft.world.level.block.Block.getId(level.getBlockState(pos)));
                    }
                    level.setBlock(pos, y == g.y0 ? bottom : Blocks.AIR.defaultBlockState(), 2 | 16);
                }
            }
        }
    }

    private void blow(ServerLevel level, ServerPlayer player, Gate g) {
        this.open(level, g, true);
        Vec3 middle = at((g.x0 + g.x1 + 1) / 2.0, (g.y0 + g.y1 + 1) / 2.0, (g.z0 + g.z1 + 1) / 2.0);
        Hero.boom(level, middle, 1.4F);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, middle.x, middle.y, middle.z, 24, 1.2, 1.0, 1.2, 0.02);
        this.guards.ground.forget();
        double near = player.position().distanceTo(at(g.tx + 0.5, g.ty, g.tz + 0.5));
        if (near < 4) {
            player.hurtServer(level, level.damageSources().explosion(null, null), (float) (14 - near * 3));
            this.mission.say(this.wemmbu != null && this.step > GIVE ? "Wemmbu" : "maz_35", "Maybe stand back next time?");
        }
        LOGGER.info("[Unstable] Blown open: {}", g.name);
    }

    /** The gate that's next in this step, its outline and its TNT. Returns true once every one of the step's is open. */
    private boolean gates(ServerLevel level, ServerPlayer player) {
        while (this.gate < GATES.length && GATES[this.gate].step < this.step) {
            this.gate++;
        }
        if (this.gate >= GATES.length || GATES[this.gate].step != this.step) {
            this.outline(null);
            return true;
        }
        Gate g = GATES[this.gate];
        BlockPos spot = BlockPos.containing(at(g.tx, g.ty, g.tz));
        Vec3 mark = at(g.tx + 0.5, g.ty + 0.6, g.tz + 0.5);
        PrimedTnt burning = null;
        for (PrimedTnt tnt : level.getEntitiesOfClass(PrimedTnt.class, new AABB(spot).inflate(this.lit >= 0 ? 24 : 6))) {
            burning = tnt;
        }
        if (this.lit < 0 && burning != null) {
            this.lit = Math.min(80, Math.max(5, burning.getFuse()));
            LOGGER.info("[Unstable] Lit: {}", g.name);
        }
        if (this.lit >= 0) {
            // Lit once, it opens: by this clock and nothing else, whatever knocks the TNT about or puts it out.
            this.lit--;
            this.waited = 0;
            this.goal = Goal.to("Get back!", "swords", "red", mark, "TNT");
            this.outline(null);
            if (burning != null) {
                burning.setPos(mark.x, g.ty, mark.z);
                burning.setDeltaMovement(Vec3.ZERO);
                burning.setFuse(Math.max(3, this.lit + 2));
            }
            if (this.lit <= 0) {
                this.lit = -1;
                if (burning != null) {
                    burning.discard();
                }
                if (level.getBlockState(spot).is(Blocks.TNT)) {
                    level.setBlock(spot, Blocks.AIR.defaultBlockState(), 2 | 16);
                }
                this.blow(level, player, g);
                this.gate++;
                this.mission.save();
            }
            return false;
        }
        Hero by = this.wemmbu;
        if (by != null && by.getBoundingBox().intersects(new AABB(spot))) {
            // Out of the way of it: nothing goes where somebody's standing.
            Vec3 off = mark.subtract(at((g.x0 + g.x1 + 1) / 2.0, mark.y, (g.z0 + g.z1 + 1) / 2.0)).multiply(1, 0, 1).normalize();
            by.setDeltaMovement(off.x * 0.4, by.getDeltaMovement().y, off.z * 0.4);
        }
        boolean placed = level.getBlockState(spot).is(Blocks.TNT);
        Spots.toLight(placed ? spot : null);
        if (placed) {
            if (++this.waited > 240) {
                // Nobody's stuck here for want of a spark.
                this.waited = 0;
                this.lit = 60;
                level.setBlock(spot, Blocks.AIR.defaultBlockState(), 2 | 16);
                PrimedTnt tnt = new PrimedTnt(level, mark.x, g.ty, mark.z, null);
                tnt.setFuse(62);
                level.addFreshEntity(tnt);
                level.playSound(null, spot, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 1.0F, 1.0F);
                this.mission.say(this.wemmbu != null && this.step > GIVE ? "Wemmbu" : "maz_35", "I\u2019ve got it, I\u2019ve got it. MOVE!");
                return false;
            }
            this.goal = Goal.to("Light the TNT, then get back", "swords", "red", mark, "TNT").prompt("Right Click \u2022 Light it with the flint and steel");
            this.outline(null);
        } else {
            this.waited = 0;
            Vec3 way = this.along(this.gate - 2, player.position());
            this.goal = Goal.to("Blow open: " + g.name, "stash", "red", way == null ? mark : way, way == null ? "Place TNT here" : "This way").prompt(
                    player.position().distanceTo(mark) < 5 ? "Right Click \u2022 Place TNT in the red box" : "");
            this.outline(new Outline("tnt", mark.x - 0.5, g.ty, mark.z - 0.5, mark.x + 0.5, g.ty + 1, mark.z + 0.5, "PLACE TNT HERE"));
        }
        return false;
    }

    private void outline(@Nullable Outline one) {
        if (one == null ? this.outlines.isEmpty() : this.outlines.size() == 1 && this.outlines.get(0).equals(one)) {
            return;
        }
        this.outlines.clear();
        if (one != null) {
            this.outlines.add(one);
        }
        this.mark();
    }

    @Override
    void tick(ServerLevel level, ServerPlayer player) {
        this.age++;
        Vec3 me = player.position();
        if (this.age % 40 == 0) {
            this.provide(level, player);
        }
        if (this.step >= CELL) {
            this.keepWemmbu(level, player);
        }
        switch (this.step) {
            case SNEAK, DIG -> this.sneak(level, player, me);
            case CELL -> {
                this.guards.clear();
                double near = me.distanceTo(BUNK);
                if (this.said == 0 && near < 13) {
                    this.said = 1;
                    this.mission.say("Wemmbu", "No way. NO way. You actually came down here?");
                    this.mission.say("Wemmbu", "Door\u2019s iron. You got anything that goes boom?");
                }
                if (this.said == 0) {
                    this.goal = Goal.to("Find Wemmbu\u2019s cell", "diamond", "gold", at(420.5, 19.5, 293.5), "Wemmbu\u2019s cell");
                    this.outline(null);
                } else if (this.gates(level, player)) {
                    this.mission.command("time set 12300");
                    level.playSound(null, player.blockPosition(), SoundEvents.BELL_RESONATE, SoundSource.BLOCKS, 4.0F, 0.6F);
                    this.mission.say("Wemmbu", "WOOO! Tell me you brought my stuff.");
                    this.to(level, player, GIVE);
                }
            }
            case GIVE -> {
                this.outline(null);
                boolean close = me.distanceTo(BUNK) < 7;
                this.goal = Goal.to("Drop the shulker for Wemmbu", "stash", "gold", BUNK.add(0, 2.3, 0), "Wemmbu")
                        .prompt(close ? "Hold the shulker and press Q \u2022 Drop it for Wemmbu" : "");
            }
            case HALLS -> {
                this.share(4 + this.playerKills * 4 + this.age / 240);
                this.flood(level, player, 20, 2400, 5);
                if (this.gates(level, player)) {
                    this.goal = Goal.to("Fight your way to the cell block", "swords", "red", at(312.5, 39, 255.5), "Cell block");
                    if (me.x > at(303.5, 0, 0).x && me.y > 30) {
                        this.ranks(level);
                        this.to(level, player, BLOCK);
                        this.mission.say("Wemmbu", "That\u2019s a lot of guards. Cover me. I\u2019ve got this.");
                    }
                }
                this.chatter();
            }
            case BLOCK -> this.block(level, player);
            case CLIMB -> {
                this.share(4 + this.playerKills * 4 + this.age / 240);
                this.flood(level, player, 14, 2600, 4);
                if (this.gates(level, player)) {
                    this.goal = Goal.to("Get outside", "diamond", "gold", at(366.5, 118.5, 241.5), "Outside");
                    if (me.x > at(363.2, 0, 0).x && me.y > 114) {
                        this.to(level, player, RUN);
                        this.surface(level, player);
                    }
                }
            }
            default -> this.run(level, player, me);
        }
        Hero w = this.wemmbu;
        List<Hero> allies = w == null ? List.of() : List.of(w);
        this.guards.tick(level, player, this.step >= HALLS ? allies : List.of(), this.step <= DIG);
        if (w != null) {
            w.think(level);
        }
        if (this.age % 100 == 0) {
            LOGGER.info("[Unstable] Mission 03: step {} age {} guards {} fell {} gate {} wemmbu {} hp {} kills {} ms {} player {} {} {} hp {}", this.step, this.age, this.guards.standing(),
                    this.guards.fallen, this.gate, w == null ? "-" : w.mode, w == null ? 0 : Math.round(w.getHealth()), w == null ? 0 : w.kills,
                    Math.round(this.guards.spent / 1.0E6) / 100.0, Math.round(me.x) - Region.PRISON.x - 512, Math.round(me.y), Math.round(me.z) - Region.PRISON.z - 512, Math.round(player.getHealth()));
            this.guards.spent = 0;
        }
    }

    // Above ground, unseen.

    private void sneak(ServerLevel level, ServerPlayer player, Vec3 me) {
        if (this.guards.standing() == 0 && this.beat.isEmpty() && this.age % 10 == 5) {
            // Two walk each round together, one behind the other.
            ItemStack[] kit = MissionKit.lawKit(level, 1, 2, false);
            for (int i = 0; i < ROUNDS.length; i++) {
                double[] from = ROUNDS[i][0];
                Vec3 at = at(from[0] + 0.5, 0, from[1] + 0.5);
                double y = Region.PRISON.top(Mth.floor(at.x), Mth.floor(at.z));
                if (!level.isPositionEntityTicking(BlockPos.containing(at.x, y, at.z))) {
                    continue;
                }
                Army.Fighter man = this.guards.add(level, new Vec3(at.x, y, at.z), 0, kit);
                if (man != null) {
                    this.beat.add(i * 2);
                }
            }
        }
        for (int i = 0; i < this.guards.men.size() && i < this.beat.size(); i++) {
            Army.Fighter man = this.guards.men.get(i);
            int beat = this.beat.get(i);
            double[] to = ROUNDS[beat / 2][1 - beat % 2];
            Vec3 at = at(to[0] + 0.5, man.body.getY(), to[1] + 0.5);
            man.post = at;
            man.postYaw = man.body.getYRot();
            if (Math.hypot(man.body.getX() - at.x, man.body.getZ() - at.z) < 1.2 || man.lost > 50) {
                man.lost = 0;
                this.beat.set(i, beat ^ 1);
            }
        }
        if (this.age % 40 == 0 && this.guards.standing() > 0 && this.guards.standing() < ROUNDS.length) {
            this.refillRounds(level);
        }
        boolean hidden = player.hasEffect(MobEffects.INVISIBILITY);
        boolean inside = me.z > at(0, 0, 92).z;
        if (this.spotted > 0) {
            this.goal = Goal.of("They\u2019ve seen you!", "swords", "red");
            if (--this.spotted == 0) {
                this.mission.fail(level, player, "Spotted \u00B7 back to the bridge");
            }
            return;
        }
        for (Army.Fighter man : this.guards.men) {
            Vec3 eye = man.body.getEyePosition();
            double d = eye.distanceTo(player.getEyePosition());
            Vec3 to = player.getEyePosition().subtract(eye).normalize();
            boolean ahead = to.dot(man.body.getLookAngle()) > 0.3;
            boolean noisy = player.isSprinting() && d < 6 && Math.abs(me.y - man.body.getY()) < 4;
            if (hidden ? d < 1.9 || (noisy && d < 3.6) : (d < 24 && ahead || d < 5) && man.body.hasLineOfSight(player)) {
                this.spotted = 34;
                man.post = null;
                this.mission.say("Law guard", hidden ? "Who\u2019s there?! INTRUDER!" : "HEY! You! Stop right there!");
                level.playSound(null, player.blockPosition(), SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 12.0F, 1.2F);
                return;
            }
        }
        if (!hidden && !(me.y < 122 && this.step == DIG)) {
            this.goal = inside ? Goal.of("Drink an invisibility potion, quick", "swords", "red")
                    : Goal.to("Drink an invisibility potion before the gate", "diamond", "gold", at(296.5, 122, 92.5), "North gate");
            this.goal = this.goal.prompt("Hold Right Click \u2022 Drink");
        } else if (this.step == SNEAK) {
            this.goal = Goal.to("Sneak to the vent above solitary", "diamond", "gold", inside ? VENT.add(0, 1.4, 0) : at(296.5, 121, 100.5), inside ? "Vent" : "North gate");
        }
        if (!this.warned && hidden) {
            this.warned = true;
            this.mission.say("maz_35", "Eight minutes on that potion. Don\u2019t bump into anyone, and don\u2019t sprint past them.");
        }
        double toVent = Math.hypot(me.x - VENT.x, me.z - VENT.z);
        if (this.step == SNEAK && toVent < 6) {
            this.to(level, player, DIG);
            this.mission.say("maz_35", "That\u2019s it. Solitary\u2019s right under you. Dig out the marked blocks.");
        }
        if (this.step == DIG) {
            int left = 0;
            for (int y = VENT_TOP - 4; y <= VENT_TOP; y++) {
                left += level.getBlockState(BlockPos.containing(at(VENT_X, y, VENT_Z))).isAir() ? 0 : 1;
            }
            Vec3 low = at(VENT_X, VENT_TOP - 4, VENT_Z);
            if (left > 0) {
                this.outline(new Outline("dig", low.x, low.y, low.z, low.x + 1, VENT_TOP + 1, low.z + 1, "MINE HERE"));
                this.goal = Goal.to("Mine down through the vent \u00B7 " + left + " left", "diamond", "gold", VENT, "Mine here").prompt("Hold Left Click \u2022 Mine");
            } else {
                this.outline(null);
                this.goal = Goal.to("Drop in", "diamond", "gold", VENT, "Down the vent");
            }
            if (me.y < 60) {
                player.resetFallDistance();
                if (player.onGround() || player.isInWater()) {
                    this.guards.clear();
                    this.beat.clear();
                    this.to(level, player, CELL);
                    this.mission.say("maz_35", "You\u2019re in solitary. He\u2019s on the south side. Look for the purple guy.");
                }
            }
        }
    }

    private void refillRounds(ServerLevel level) {
        ItemStack[] kit = MissionKit.lawKit(level, 1, 2, false);
        for (int i = 0; i < ROUNDS.length; i++) {
            if (this.beat.contains(i * 2) || this.beat.contains(i * 2 + 1)) {
                continue;
            }
            double[] from = ROUNDS[i][0];
            Vec3 at = at(from[0] + 0.5, 0, from[1] + 0.5);
            double y = Region.PRISON.top(Mth.floor(at.x), Mth.floor(at.z));
            if (level.isPositionEntityTicking(BlockPos.containing(at.x, y, at.z)) && this.guards.add(level, new Vec3(at.x, y, at.z), 0, kit) != null) {
                this.beat.add(i * 2);
                return;
            }
        }
    }

    // Wemmbu.

    private Hero keepWemmbu(ServerLevel level, ServerPlayer player) {
        Hero w = this.wemmbu;
        if (w == null || w.isRemoved()) {
            w = new Hero(level, Hero.Who.WEMMBU, this.guards);
            w.setPos(this.step <= GIVE ? BUNK : BACK[Math.min(this.step, BACK.length - 1)]);
            w.setYRot(this.step <= GIVE ? 200 : 90);
            w.setYHeadRot(w.getYRot());
            if (this.step > GIVE) {
                w.dress(level);
                w.mode = Hero.Mode.FOLLOW;
            }
            level.addFreshEntity(w);
            this.wemmbu = w;
        }
        w.leader = player;
        if (this.step <= GIVE && w.distanceTo(player) < 14) {
            double dx = player.getX() - w.getX(), dz = player.getZ() - w.getZ();
            float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
            w.setYRot(Mth.approachDegrees(w.getYRot(), yaw, 9));
            w.setYHeadRot(w.getYRot());
            if (this.age % 46 == 0 && w.onGround()) {
                w.setJumping(true); // can't keep still
            } else {
                w.setJumping(false);
            }
        }
        return w;
    }

    @Override
    boolean thrown(ServerPlayer player, ItemStack stack) {
        Hero w = this.wemmbu;
        if (!isBox(stack) || this.step != GIVE || w == null || player.distanceTo(w) > 9) {
            if (isBox(stack)) {
                this.mission.say("maz_35", "Not here. That box is for Wemmbu, and don\u2019t open it.");
            }
            return false;
        }
        player.removeEffect(MobEffects.INVISIBILITY); // no more hiding
        this.mission.play(FREED);
        return true;
    }

    // Down below.

    /** The nth point along the way through, and how far along it the player is. */
    private static Vec3 along(double d) {
        for (int i = 0; i + 1 < WAY.length; i++) {
            Vec3 a = at(WAY[i][0], WAY[i][1], WAY[i][2]), b = at(WAY[i + 1][0], WAY[i + 1][1], WAY[i + 1][2]);
            double length = a.distanceTo(b);
            if (d <= length) {
                return a.lerp(b, Math.max(0, d) / length);
            }
            d -= length;
        }
        double[] last = WAY[WAY.length - 1];
        return at(last[0], last[1], last[2]);
    }

    private static double where(Vec3 me) {
        double best = Double.MAX_VALUE, found = 0, so = 0;
        for (int i = 0; i + 1 < WAY.length; i++) {
            Vec3 a = at(WAY[i][0], WAY[i][1], WAY[i][2]), b = at(WAY[i + 1][0], WAY[i + 1][1], WAY[i + 1][2]);
            double length = a.distanceTo(b);
            double t = Mth.clamp(me.subtract(a).dot(b.subtract(a)) / (length * length), 0, 1);
            double d = me.distanceTo(a.lerp(b, t));
            if (d < best) {
                best = d;
                found = so + t * length;
            }
            so += length;
        }
        return found;
    }

    /** Guards keep coming, in twos and threes, from ahead and behind: {@code total} over {@code ticks}, {@code most} at once. */
    private void flood(ServerLevel level, ServerPlayer player, int total, int ticks, int most) {
        Army.Orders orders = this.guards.orders;
        this.press(orders);
        orders.open = false;
        orders.speed = 0.27;
        if (this.sent >= total || this.guards.standing() >= most || --this.nextGuard > 0) {
            return;
        }
        this.nextGuard = ticks * 2 / total;
        ItemStack[] kit = MissionKit.lawKit(level, 1, 2, true);
        int side = level.getRandom().nextInt(3) == 0 ? -1 : 1;
        for (int go = 0; go < 2; go++) {
            Vec3 at = this.step == CLIMB ? this.behindOnStairs(level, player) : along(where(player.position()) + side * (22 + level.getRandom().nextInt(10)));
            if (at == null || !this.reaches(level, player, at)) {
                side = -side;
                at = this.step == CLIMB ? null : along(where(player.position()) + side * (22 + level.getRandom().nextInt(10)));
                if (at == null || !this.reaches(level, player, at)) {
                    this.nextGuard = 20;
                    return;
                }
            }
            for (int i = 0; i < 2 && this.sent < total; i++) {
                if (this.guards.add(level, at.add(level.getRandom().nextDouble() - 0.5, 0, (i - 0.5) * 1.6), 90, kit) != null) {
                    this.sent++;
                }
            }
            break;
        }
    }

    /** Whether a guard put there could walk to the player: no shut gate between. */
    private boolean reaches(ServerLevel level, ServerPlayer player, Vec3 at) {
        int shut = this.gate < GATES.length ? this.gate : -1;
        if (shut < 0 || this.step == CLIMB || this.step == BLOCK) {
            return true;
        }
        Gate g = GATES[shut];
        double gateAt = where(at(g.x0 + 0.5, g.y0, g.z0 + 0.5));
        return where(at) < gateAt - 1 == where(player.position()) < gateAt - 1;
    }

    private @Nullable Vec3 behindOnStairs(ServerLevel level, ServerPlayer player) {
        Vec3 me = player.position();
        if (me.y < 44) {
            return at(306.5, 37, 255.5);
        }
        // Up from the cell block, or down the stair well from the last landing they passed.
        return me.y < 60 ? at(338.0, 47, 262.5) : at(351.5, 47, 249.5);
    }

    private void press(Army.Orders orders) {
        int hard = this.mission.hard();
        orders.engaged = 2 + hard;
        orders.pace = 26 - hard * 6;
    }

    /** Wemmbu's part of this step's guards, so far: the rest are the player's to finish. */
    private void share(int his) {
        if (this.wemmbu != null) {
            // Four in five are his. Past his share he only shoves them about.
            this.wemmbu.most = this.killsBefore + his;
            this.wemmbu.spares = 6;
            this.wemmbu.might = 2.4F;
        }
    }

    private void chatter() {
        Hero w = this.wemmbu;
        if (w == null) {
            return;
        }
        if (this.said == 0 && this.age > 80) {
            this.said = 1;
            this.mission.say("Wemmbu", "Guards are coming both ways. Stay behind me.");
        } else if (this.said == 1 && this.gate == 2) {
            this.said = 2;
            this.mission.say("Wemmbu", "Up the stairs! Keep that TNT handy.");
        } else if (this.said == 2 && w.kills > this.killsBefore + 2) {
            this.said = 3;
            this.mission.say("Wemmbu", "I missed this SO much.");
        }
    }

    /** The cell block's forty, all over its floor and every way round; after a death, whoever was left. */
    private void ranks(ServerLevel level) {
        this.guards.clear();
        ItemStack[] kit = MissionKit.lawKit(level, 1, 2, true);
        net.minecraft.util.RandomSource random = level.getRandom();
        for (int i = 0, tries = 0; i < this.block && tries < 400; tries++) {
            int n = tries % 45;
            Vec3 at = at(314.5 + n / 5 * 3.1 + random.nextDouble() * 1.8, 37, 255.5 + (n % 5 - 2) * 4.3 + random.nextDouble() * 2.4 - 1.2);
            Army.Fighter man = this.guards.add(level, at, 90, kit);
            if (man != null) {
                man.post = at;
                man.postYaw = 90 + random.nextInt(80) - 40;
                i++;
            }
        }
        this.guards.orders.open = false;
        this.guards.orders.speed = 0.26;
    }

    /** The cell block's floor between its cells, west to east and north to south: its doorways and side stairs aren't part of it. */
    private static final double BLOCK_W = 303.6, BLOCK_E = 343.4, BLOCK_N = 244.6, BLOCK_S = 266.4, BLOCK_Y = 37;
    /** So few that whoever's left is pointed out, and how long the player's kept waiting for them after that. */
    private static final int FEW = 7, PATIENCE = 20 * 60;
    /** How long the player's been in the room with only a few left. */
    private int few;

    private static boolean inBlock(double x, double y, double z) {
        return x >= at(BLOCK_W, 0, 0).x && x <= at(BLOCK_E, 0, 0).x && z >= at(0, 0, BLOCK_N).z && z <= at(0, 0, BLOCK_S).z && y > BLOCK_Y - 0.6 && y < BLOCK_Y + 6.4;
    }

    /** Nobody leaves the cell block: not up its side stairs, not onto its galleries, not into its walls. */
    private void hold(ServerLevel level) {
        for (Army.Fighter man : this.guards.men) {
            if (man.body.isDeadOrDying()) {
                continue;
            }
            double x = man.x(), y = man.y(), z = man.z();
            boolean walled = this.age % 10 == man.id % 10 && level.getBlockState(BlockPos.containing(x, y + 1.2, z)).isSuffocating(level, BlockPos.containing(x, y + 1.2, z));
            if (inBlock(x, y, z) && !walled) {
                continue;
            }
            double toX = Math.clamp(x, at(BLOCK_W, 0, 0).x + 0.2, at(BLOCK_E, 0, 0).x - 0.2), toZ = Math.clamp(z, at(0, 0, BLOCK_N).z + 0.2, at(0, 0, BLOCK_S).z - 0.2);
            boolean stepped = !walled && y > BLOCK_Y - 0.6 && y < BLOCK_Y + 6.4 && Math.hypot(toX - x, toZ - z) < 1.2;
            if (stepped) {
                man.body.setPos(toX, y, toZ); // only just over the edge: he stops there
                continue;
            }
            // Somewhere he can't be got at: back on the open floor down the middle, where he can.
            Vec3 back = at(309 + man.id % 10 * 3.2, BLOCK_Y, 253.5 + man.id % 3 * 2);
            man.body.teleportTo(back.x, back.y, back.z);
            man.air = false;
            man.leap = false;
            man.vy = 0;
            man.climb = 0;
            man.lost = 0;
            man.stuck = 0;
        }
    }

    private void block(ServerLevel level, ServerPlayer player) {
        this.hold(level);
        this.outline(null);
        this.press(this.guards.orders);
        this.guards.orders.playerShare = 0.3;
        this.guards.orders.brave = true;
        int left = this.guards.standing();
        this.block = Math.max(1, left);
        Hero w = this.wemmbu;
        boolean go = this.age > 50;
        for (Army.Fighter man : this.guards.men) {
            // At them, all of them; the ones at the back a moment after the front.
            if (man.post != null && (this.age > 50 + Math.max(0, man.post.x - at(314.5, 0, 0).x) * 1.1 + man.id % 5 * 4 || man.body.hurtTime > 0 || man.body.distanceTo(player) < 4)) {
                man.post = null;
            }
        }
        if (this.age == 50) {
            this.mission.say("Law captain", "They do NOT leave this room! GET THEM!");
        }
        this.goal = Goal.to("Clear the cell block \u00B7 " + left + " left", "swords", "red", at(323.5, 40, 255.5), "Cell block");
        if (left > 0 && left <= FEW) {
            // The last few are pointed out one after another, nearest first.
            Vec3 me = player.position(), nearest = null;
            for (Army.Fighter man : this.guards.men) {
                Vec3 there = man.body.position();
                if (!man.body.isDeadOrDying() && (nearest == null || there.distanceToSqr(me) < nearest.distanceToSqr(me))) {
                    nearest = there;
                }
            }
            if (nearest != null) {
                this.goal = Goal.to("Clear the cell block \u00B7 " + left + " left", "swords", "red", nearest.add(0, 2.4, 0), "Guard");
            }
            // In the room, or on its doorstep or its stairs; anywhere else it goes at half the pace, but it still goes.
            boolean here = me.distanceToSqr(at(323.5, 40, 255.5)) < 32 * 32;
            if ((here || this.age % 2 == 0) && ++this.few >= PATIENCE) {
                this.guards.clear();
                left = 0;
                go = true;
                this.mission.say("Wemmbu", "Forget the rest, they\u2019re done. We\u2019re leaving.");
            }
        }
        if (w != null) {
            int his = w.kills - this.killsBefore;
            // Thirty-five for him, five for the player; if the player's still at it a minute and a half in, he finishes it.
            this.share(this.age >= 2400 ? 99 : 35);
            boolean enough = his >= 35 && this.age < 2400;
            w.mode = !go || enough ? Hero.Mode.FOLLOW : Hero.Mode.FIGHT;
            if (enough && this.said == 0) {
                this.said = 1;
                this.mission.say("Wemmbu", "That\u2019s thirty-five. The rest are yours. Go on.");
            }
            if (this.age == 2400 && left > 0) {
                this.mission.say("Wemmbu", "Alright, alright, I\u2019ll finish this.");
            }
        }
        if (go && left == 0) {
            this.mission.say("Wemmbu", "Upstairs. There\u2019s a service stair behind that wall. Blow it.");
            this.to(level, player, CLIMB);
            if (w != null) {
                w.mode = Hero.Mode.FOLLOW;
            }
        }
    }

    // Out, and running.

    private void surface(ServerLevel level, ServerPlayer player) {
        this.guards.clear();
        this.chaseFrom = this.guards.fallen;
        this.leg = 0;
        this.flew = false;
        this.nearest = 0;
        this.outline(null);
        this.sent = 0;
        this.mission.say("Law captain", "THERE! Prisoner on the surface! ALL UNITS!");
        level.playSound(null, player.blockPosition(), SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 24.0F, 1.0F);
    }

    private void run(ServerLevel level, ServerPlayer player, Vec3 me) {
        Army.Orders orders = this.guards.orders;
        this.press(orders);
        orders.speed = 0.262;
        orders.playerShare = 1;
        orders.open = false;
        ItemStack[] kit = MissionKit.lawKit(level, 1, 2, true);
        // Thirty, in a loose line across, from the buildings behind.
        for (int i = 0; i < 2 && this.sent < 30 && this.age > 16; i++) {
            double angle = -0.2 + (this.sent % 15) / 14.0 * 2.0;
            double out = 15 + this.sent / 15 * 4;
            double x = me.x + Math.sin(angle) * out + 4, z = me.z + Math.cos(angle) * out;
            double y = Region.PRISON.top(Mth.floor(x), Mth.floor(z));
            if (Math.abs(y - me.y) > 9 || this.guards.add(level, new Vec3(x, y, z), 180, kit) == null) {
                Vec3 door = at(364.5, 117, 241.5 + this.sent % 3);
                this.guards.add(level, door, 270, kit);
            }
            this.sent++;
        }
        Hero w = this.wemmbu;
        if (w != null && !this.flew && this.age > 70) {
            this.flew = true;
            this.mission.say("Wemmbu", "I\u2019m taking the sky. RUN! North gate! I\u2019ll cover you!");
            w.takeOff(level, w.position().add(0, 40, -30));
        }
        if (w != null && w.mode == Hero.Mode.FLY) {
            this.cover(level, player, w);
        }
        double closest = 999;
        for (Army.Fighter man : this.guards.men) {
            closest = Math.min(closest, man.body.distanceTo(player));
        }
        this.nearest = closest;
        boolean outside = me.z < at(0, 0, 96).z;
        while (this.leg < FLIGHT.length && (outside || me.multiply(1, 0, 1).distanceTo(at(FLIGHT[this.leg][0], 0, FLIGHT[this.leg][1])) < 11)) {
            this.leg++;
        }
        Vec3 next = this.leg < FLIGHT.length ? at(FLIGHT[this.leg][0], 0, FLIGHT[this.leg][1]) : at(296.5, 0, -40);
        next = new Vec3(next.x, outside ? 122 : Region.PRISON.top(Mth.floor(next.x), Mth.floor(next.z)) + 1.6, next.z);
        this.goal = Goal.to("Run! \u00B7 " + (int) Math.min(50, closest) + "/50 blocks away", "swords", "red",
                next, outside ? "Keep going" : this.leg == FLIGHT.length - 1 ? "North gate" : "This way");
        if (this.sent >= 30 && this.age > 160 && closest >= 50) {
            this.mission.play(AWAY);
        }
    }

    /** Wemmbu overhead: round and down on whoever is closest behind the player, mace first, and up again. */
    private void cover(ServerLevel level, ServerPlayer player, Hero w) {
        int beat = this.age % 150;
        Army.Fighter prey = this.guards.nearest(player.position(), 30);
        if (beat < 100 || prey == null) {
            double a = this.age * 0.045;
            w.going = player.position().add(Math.cos(a) * 16, 22, Math.sin(a) * 16);
            return;
        }
        Vec3 at = prey.body.position();
        w.going = at;
        if (w.position().distanceTo(at) < 4.2) {
            w.setItemSlot(EquipmentSlot.MAINHAND, w.density.copy());
            w.swing(net.minecraft.world.InteractionHand.MAIN_HAND, w.density.getAttackAnimation(), false);
            prey.body.damageCooldownTime = 0;
            prey.body.hurtServer(level, level.damageSources().mace(w), 60);
            w.kills++;
            level.playSound(null, prey.body.blockPosition(), SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 1.4F, 1.0F);
            level.levelEvent(2013, prey.body.blockPosition().below(), 130);
            w.setDeltaMovement(w.getDeltaMovement().x * 0.4, 1.0, w.getDeltaMovement().z * 0.4);
            w.going = w.position().add(0, 30, 0);
            w.rocket(level);
            w.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.FIREWORK_ROCKET, 64));
            this.age += 150 - beat;
        }
    }

    // Scenes.

    @Override
    @Nullable Vec3 anchor(int scene, int shot) {
        return switch (scene) {
            case INTRO -> switch (shot) {
                // The land over the first two is the map's own; only the cell has to be there, so he's there from the start.
                case 0, 1, 2 -> at(398.5, 18, 292.5);
                default -> BACK[SNEAK];
            };
            case AWAY -> BACK[SNEAK];
            default -> null;
        };
    }

    @Override
    void scene(ServerLevel level, ServerPlayer player, int scene, int shot, int time) {
        Hero w = this.wemmbu;
        if (scene == INTRO) {
            if (shot == 2 && w == null) {
                Hero there = new Hero(level, Hero.Who.WEMMBU, this.guards);
                there.setPos(BUNK);
                there.setYRot(200);
                there.setYHeadRot(200);
                level.addFreshEntity(there);
                this.wemmbu = there;
            }
        } else if (scene == FREED && w != null) {
            this.freed(level, w, shot, time);
        } else if (scene == AWAY && w != null) {
            this.guards.clear();
            Vec3 bridge = at(296.5, 118, 44.5);
            if (shot == 0) {
                if (time <= 1) {
                    w.setPos(at(299.0, 118, 44.0));
                    w.setDeltaMovement(Vec3.ZERO);
                    w.setItemSlot(EquipmentSlot.MAINHAND, w.density.copy());
                    w.mode = Hero.Mode.STILL;
                    w.land();
                }
                w.setYRot(110);
                w.setYHeadRot(110);
            } else {
                if (w.mode != Hero.Mode.FLY) {
                    w.takeOff(level, w.position().add(0, 30, -20));
                }
                w.going = shot == 1 ? bridge.add(3, 18 + time * 0.4, -14 - time * 1.2) : bridge.add(8, 40, -160);
            }
        }
        if (w != null) {
            w.think(level);
        }
    }

    /** The box opened: armour on, piece by piece; the ender chest; the two maces. */
    private void freed(ServerLevel level, Hero w, int shot, int time) {
        BlockPos box = BlockPos.containing(BUNK.add(-1.2, 0, 1.4));
        BlockPos chest = BlockPos.containing(BUNK.add(1.4, 0, 1.4));
        if (shot == 0) {
            if (time == 1) {
                for (ItemEntity lying : level.getEntitiesOfClass(ItemEntity.class, new AABB(BlockPos.containing(BUNK)).inflate(8))) {
                    lying.discard();
                }
                w.setPos(BUNK);
                w.mode = Hero.Mode.STILL;
                w.setYRot(180);
                w.setYHeadRot(180);
                level.setBlock(box, Blocks.DYED_SHULKER_BOX.pick(net.minecraft.world.item.DyeColor.PURPLE).defaultBlockState(), 2 | 16);
                level.playSound(null, box, SoundEvents.SHULKER_BOX_OPEN, SoundSource.BLOCKS, 1.0F, 1.0F);
            }
            ItemStack[] set = Hero.wemmbuPlate(level);
            EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
            for (int i = 0; i < 4; i++) {
                if (time == 24 + i * 13) {
                    w.wear(slots[i], set[i]);
                    w.swing(net.minecraft.world.InteractionHand.MAIN_HAND, set[i].getAttackAnimation(), false);
                }
            }
            if (time == 70) {
                w.setItemSlot(EquipmentSlot.OFFHAND, Hero.wemmbuShield(level));
                level.playSound(null, w.blockPosition(), SoundEvents.ARMOR_EQUIP_GENERIC.value(), SoundSource.PLAYERS, 1.0F, 1.0F);
            }
            if (time == 80) {
                w.setItemSlot(EquipmentSlot.MAINHAND, w.sword.copy());
                w.swing(net.minecraft.world.InteractionHand.MAIN_HAND, w.sword.getAttackAnimation(), false);
                level.playSound(null, w.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.0F, 1.0F);
            }
        } else if (shot == 1) {
            if (time == 1) {
                level.setBlock(chest, Blocks.ENDER_CHEST.defaultBlockState(), 2 | 16);
                level.playSound(null, chest, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 1.0F, 0.9F);
                w.setYRot(-40);
                w.setYHeadRot(-40);
            }
            if (time == 16) {
                level.blockEvent(chest, Blocks.ENDER_CHEST, 1, 1);
                level.playSound(null, chest, SoundEvents.ENDER_CHEST_OPEN, SoundSource.BLOCKS, 1.0F, 1.0F);
            }
            if (time == 34) {
                w.setItemSlot(EquipmentSlot.MAINHAND, w.density.copy());
                level.playSound(null, w.blockPosition(), SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.0F, 1.0F);
            }
            if (time == 50) {
                w.setItemSlot(EquipmentSlot.OFFHAND, w.breach.copy());
                level.playSound(null, w.blockPosition(), SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1.0F, 1.2F);
            }
            if (time == 64) {
                w.setItemSlot(EquipmentSlot.OFFHAND, Hero.wemmbuShield(level));
                w.setYRot(180);
                w.setYHeadRot(180);
            }
        }
    }

    @Override
    void sceneOver(ServerLevel level, ServerPlayer player, int scene) {
        if (scene == INTRO) {
            Hero w = this.wemmbu;
            if (w != null) {
                w.discard();
                this.wemmbu = null;
            }
        } else if (scene == FREED) {
            level.setBlock(BlockPos.containing(BUNK.add(-1.2, 0, 1.4)), Blocks.AIR.defaultBlockState(), 2 | 16);
            level.setBlock(BlockPos.containing(BUNK.add(1.4, 0, 1.4)), Blocks.AIR.defaultBlockState(), 2 | 16);
            Hero w = this.keepWemmbu(level, player);
            w.dress(level);
            w.totems = 4;
            w.mode = Hero.Mode.FOLLOW;
            this.to(level, player, HALLS);
        } else if (scene == AWAY) {
            this.mission.passed(level, player);
        }
    }

    @Override
    void clear(ServerLevel level) {
        this.guards.clear();
        this.beat.clear();
        Hero w = this.wemmbu;
        if (w != null) {
            w.tidy(level);
            w.discard();
            this.wemmbu = null;
        }
        this.lit = -1;
        this.spotted = 0;
    }

    @Override
    void retry(ServerLevel level, ServerPlayer player) {
        if (this.lit >= 0 && this.gate < GATES.length) {
            this.gate++; // it was already burning: it's gone off by now
        }
        this.clear(level);
        this.outlines.clear();
        this.mark();
        if (this.step == DIG) {
            this.step = SNEAK;
        }
        this.mission.move(player, BACK[this.step], this.step == SNEAK ? 0 : this.step >= HALLS ? 90 : 0, 0);
        this.age = 0;
        this.sent = 0;
        this.said = this.step == CELL ? 0 : this.said;
        this.nextGuard = 60;
        if (this.step == BLOCK) {
            this.ranks(level);
        } else if (this.step == RUN) {
            this.surface(level, player);
        }
        // Blown gates are open and the rest are shut, whatever the world was saved with; a TNT left standing goes back in the bag.
        for (int i = 0; i < GATES.length; i++) {
            Gate g = GATES[i];
            if (i < this.gate) {
                this.open(level, g, false);
            } else if (g.step >= this.step) {
                this.build(level, g);
            }
            BlockPos spot = BlockPos.containing(at(g.tx, g.ty, g.tz));
            if (level.getBlockState(spot).is(Blocks.TNT)) {
                level.setBlock(spot, Blocks.AIR.defaultBlockState(), 2 | 16);
            }
        }
        this.guards.ground.forget();
        this.provide(level, player);
    }

    @Override
    void write(com.google.gson.JsonObject wire) {
        super.write(wire);
        wire.addProperty("gate", this.gate);
    }

    int gate() {
        return this.gate;
    }

    void gate(int open) {
        this.gate = open;
    }

    /** The developer's way through: on to a step, everything before it done. */
    @Override
    void dev(ServerLevel level, ServerPlayer player, int to) {
        this.clear(level);
        this.gate = 0;
        for (Gate g : GATES) {
            if (g.step < to) {
                this.blow(level, player, g);
                this.gate++;
            } else {
                this.build(level, g);
            }
        }
        this.outlines.clear();
        this.mark();
        this.to(level, player, to);
        this.mission.move(player, BACK[to], to >= HALLS ? 90 : 0, 0);
        if (to == BLOCK) {
            this.ranks(level);
        } else if (to == RUN) {
            this.surface(level, player);
        }
    }

    /** Things of the mission's that lie about go with it. */
    static void sweep(ServerLevel level) {
        List<net.minecraft.world.entity.Entity> gone = new ArrayList<>();
        for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
            if (entity instanceof ItemEntity || entity instanceof PrimedTnt) {
                gone.add(entity);
            }
        }
        gone.forEach(net.minecraft.world.entity.Entity::discard);
    }
}
