package incari.client.mission;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterial;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.item.equipment.trim.TrimPattern;
import net.minecraft.world.item.equipment.trim.TrimPatterns;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BannerPattern;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Wemmbu, FlameFrags and LettuceK: the story's fighters. Unlike the crowd they move by the game's own
 * physics (the mannequin's, a player's body): what goes up must have jumped, thrown a wind charge or
 * hit something with Wind Burst, and it comes down at the game's pace; only a fall gives a mace its
 * weight. They never die: a blow that would end them pops a totem, and they back off to eat.
 * Written for this game from its own rules. Server thread.
 */
final class Hero extends Mannequin {

    enum Who {
        WEMMBU("Wemmbu", 0, Style.MACE), FLAME("FlameFrags", 1, Style.CART), LETTUCE("LettuceK", 2, Style.LAW),
        PARROT("ParrotX2", 4, Style.SWORD), THEO("TheobaldTheBird", 5, Style.CART), ZAM("PrinceZam", 6, Style.SWORD),
        SPOKE("SpokeIsHere", 7, Style.SWORD), EGG("Eggchan", 8, Style.SWORD), LOMEDY("Lomedy", 9, Style.SWORD),
        MAPICC("Mapicc", 10, Style.SWORD), JADEN("Jaden_Man", 11, Style.MACE), MINUTE("minutetech", 12, Style.WINGS),
        GOD("TheG0DofWar", 13, Style.LAW);

        final String title;
        /** Which of the sheet's guests he looks like. */
        final int skin;
        final Style style;

        Who(String title, int skin, Style style) {
            this.title = title;
            this.skin = skin;
            this.style = style;
        }
    }

    /** How he fights: with a sword; rail, cart and bow; a mace off wind charges; a mace off an elytra; or for the Law. */
    enum Style { SWORD, CART, MACE, WINGS, LAW }

    enum Mode { STILL, FOLLOW, FIGHT, WALK, FLY }

    final Who who;
    private final Army foes;
    private final Ground ground;
    Mode mode = Mode.STILL;
    /** Whom he stays by. */
    @Nullable ServerPlayer leader;
    /** WALK: where to; then he stands. FLY: the way to point. */
    @Nullable Vec3 going;
    double pace = 1;
    int totems = 4;
    int kills;
    /** Behind the plan (above 1: hurry, below: hold back). */
    double drive = 1;
    /** How many he may finish by now. Past that he still throws them about, and leaves the last blow. */
    int most = Integer.MAX_VALUE;
    /** How much harder his blows land than the kit says (Wemmbu in the prison). */
    float might = 1;
    /** What he leaves a man at least once he's done his share. */
    float spares = 5;
    boolean armed;
    /** The part of the field that's his: he comes back to it, so they're never all in one place. */
    @Nullable Vec3 home;
    /** The Law's commander: whom he's after. */
    @Nullable LivingEntity rival;
    /** Ticks till his next cart may be thought of. */
    private int nextCart = 120;
    private boolean soaring;
    int soared;
    private Vec3 pearlTo = Vec3.ZERO;
    private int pearl;
    /** What flew out of whoever he blew up, for a scene; swept up after. */
    private final List<net.minecraft.world.entity.item.ItemEntity> spilled = new java.util.ArrayList<>();
    private int spilledFor;

    private List<BlockPos> path = List.of();
    private int step;
    private int repath;
    private int stuck;
    private Vec3 lastAt = Vec3.ZERO;
    private int sinceSwing;
    private int sinceLaunch = 100;
    private int sinceCart = 60;
    private int spearFor;
    private int eating;
    private int refill;
    private double launchedAt = Double.NaN;
    private int strafe = 1;
    private int rocket;
    private @Nullable MinecartTNT cart;
    private Army.@Nullable Fighter mark;
    /** The kit in hand. */
    ItemStack sword = ItemStack.EMPTY;
    ItemStack density = ItemStack.EMPTY;
    ItemStack breach = ItemStack.EMPTY;
    ItemStack spear = ItemStack.EMPTY;
    ItemStack shield = ItemStack.EMPTY;

    Hero(ServerLevel level, Who who, Army foes) {
        super(level);
        this.who = who;
        this.foes = foes;
        this.ground = foes.ground;
        Mission.introduce(this, who == Who.WEMMBU ? "vip_3" : "vip_" + who.skin); // his own skin, everywhere
        this.setCustomName(Component.literal(who.title));
        this.setCustomNameVisible(true);
        set(Attributes.MAX_HEALTH, 40.0);
        set(Attributes.MOVEMENT_SPEED, 0.1);
        set(Attributes.STEP_HEIGHT, 0.6);
        set(Attributes.KNOCKBACK_RESISTANCE, 0.35);
        this.setHealth(40.0F);
        this.kit(level);
    }

    private void set(Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute, double value) {
        AttributeInstance instance = this.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    // What they own.

    private void kit(ServerLevel level) {
        HolderLookup.RegistryLookup<Enchantment> e = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        this.sword = made(Items.NETHERITE_SWORD, e, Enchantments.SHARPNESS, 5, Enchantments.UNBREAKING, 3, Enchantments.MENDING, 1);
        this.density = mace(level, true);
        this.breach = mace(level, false);
        this.spear = made(Items.NETHERITE_SPEAR, e, Enchantments.SHARPNESS, 5, Enchantments.UNBREAKING, 3);
    }

    static ItemStack mace(ServerLevel level, boolean density) {
        HolderLookup.RegistryLookup<Enchantment> e = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        return density
                ? made(Items.MACE, e, Enchantments.DENSITY, 5, Enchantments.WIND_BURST, 2, Enchantments.UNBREAKING, 3, Enchantments.MENDING, 1)
                : made(Items.MACE, e, Enchantments.BREACH, 4, Enchantments.UNBREAKING, 3, Enchantments.MENDING, 1);
    }

    /** An item with enchantments, given as key, level, key, level. */
    @SuppressWarnings("unchecked")
    static ItemStack made(Item item, HolderLookup.RegistryLookup<Enchantment> enchantments, Object... pairs) {
        ItemStack stack = new ItemStack(item);
        for (int i = 0; i < pairs.length; i += 2) {
            stack.enchant(enchantments.getOrThrow((ResourceKey<Enchantment>) pairs[i]), (Integer) pairs[i + 1]);
        }
        return stack;
    }

    static ItemStack[] plate(ServerLevel level) {
        HolderLookup.RegistryLookup<Enchantment> e = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        Item[] items = {Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS};
        ItemStack[] set = new ItemStack[4];
        for (int i = 0; i < 4; i++) {
            set[i] = made(items[i], e, Enchantments.PROTECTION, 4, Enchantments.UNBREAKING, 3, Enchantments.MENDING, 1);
        }
        return set;
    }

    private static void trim(ServerLevel level, ItemStack piece, ResourceKey<TrimMaterial> material, ResourceKey<TrimPattern> pattern) {
        piece.set(DataComponents.TRIM, new ArmorTrim(
                level.registryAccess().lookupOrThrow(Registries.TRIM_MATERIAL).getOrThrow(material),
                level.registryAccess().lookupOrThrow(Registries.TRIM_PATTERN).getOrThrow(pattern)));
    }

    private static final EquipmentSlot[] ARMOUR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    void wear(EquipmentSlot slot, ItemStack piece) {
        this.setItemSlot(slot, piece);
        this.level().playSound(null, this.blockPosition(), SoundEvents.ARMOR_EQUIP_NETHERITE.value(), SoundSource.PLAYERS, 1.0F, 1.0F);
    }

    private static ItemStack[] diamond(ServerLevel level) {
        HolderLookup.RegistryLookup<Enchantment> e = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        Item[] items = {Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS};
        ItemStack[] set = new ItemStack[4];
        for (int i = 0; i < 4; i++) {
            set[i] = made(items[i], e, Enchantments.PROTECTION, 4, Enchantments.UNBREAKING, 3, Enchantments.MENDING, 1);
        }
        return set;
    }

    /**
     * Wemmbu's set as he wears it: a plain helmet, Raiser on the chestplate and boots and Sentry on the
     * leggings, all in amethyst, and no shimmer over them.
     */
    static ItemStack[] wemmbuPlate(ServerLevel level) {
        ItemStack[] set = plate(level);
        trim(level, set[1], TrimMaterials.AMETHYST, TrimPatterns.RAISER);
        trim(level, set[2], TrimMaterials.AMETHYST, TrimPatterns.SENTRY);
        trim(level, set[3], TrimMaterials.AMETHYST, TrimPatterns.RAISER);
        for (ItemStack piece : set) {
            piece.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, false);
        }
        return set;
    }

    /** His purple shield: a black piglin with its top half painted over again, which leaves two eyes and a smile. */
    static ItemStack wemmbuShield(ServerLevel level) {
        HolderLookup.RegistryLookup<BannerPattern> patterns = level.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
        ItemStack guard = new ItemStack(Items.SHIELD);
        guard.set(DataComponents.BASE_COLOR, DyeColor.PURPLE);
        guard.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers(List.of(
                new BannerPatternLayers.Layer(patterns.getOrThrow(BannerPatterns.PIGLIN), DyeColor.BLACK),
                new BannerPatternLayers.Layer(patterns.getOrThrow(BannerPatterns.HALF_HORIZONTAL), DyeColor.PURPLE))));
        return guard;
    }

    /** What he holds when he isn't using anything else: Wemmbu his mace, the others a sword. */
    ItemStack own() {
        return this.who.style == Style.MACE || this.who.style == Style.WINGS || this.who == Who.GOD ? this.density : this.sword;
    }

    /** All of his own armour, trims and shield (the pictures the player sent). */
    void dress(ServerLevel level) {
        ItemStack[] set = this.who == Who.WEMMBU ? wemmbuPlate(level) : this.who.style == Style.SWORD ? diamond(level) : plate(level);
        HolderLookup.RegistryLookup<BannerPattern> patterns = level.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
        ItemStack guard = new ItemStack(Items.SHIELD);
        switch (this.who) {
            case FLAME -> {
                trim(level, set[0], TrimMaterials.REDSTONE, TrimPatterns.RIB);
                trim(level, set[1], TrimMaterials.REDSTONE, TrimPatterns.RIB);
                trim(level, set[2], TrimMaterials.GOLD, TrimPatterns.RIB);
                trim(level, set[3], TrimMaterials.GOLD, TrimPatterns.SILENCE);
                // The loom's own steps, in order, on a black banner.
                guard.set(DataComponents.BASE_COLOR, DyeColor.BLACK);
                guard.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers(List.of(
                        new BannerPatternLayers.Layer(patterns.getOrThrow(BannerPatterns.MOJANG), DyeColor.YELLOW),
                        new BannerPatternLayers.Layer(patterns.getOrThrow(BannerPatterns.TRIANGLE_BOTTOM), DyeColor.YELLOW),
                        new BannerPatternLayers.Layer(patterns.getOrThrow(BannerPatterns.RHOMBUS_MIDDLE), DyeColor.BLACK),
                        new BannerPatternLayers.Layer(patterns.getOrThrow(BannerPatterns.GRADIENT_UP), DyeColor.RED),
                        new BannerPatternLayers.Layer(patterns.getOrThrow(BannerPatterns.TRIANGLES_BOTTOM), DyeColor.RED),
                        new BannerPatternLayers.Layer(patterns.getOrThrow(BannerPatterns.TRIANGLES_BOTTOM), DyeColor.YELLOW))));
            }
            case LETTUCE -> {
                trim(level, set[0], TrimMaterials.QUARTZ, TrimPatterns.DUNE);
                trim(level, set[1], TrimMaterials.GOLD, TrimPatterns.DUNE);
                trim(level, set[2], TrimMaterials.GOLD, TrimPatterns.DUNE);
                trim(level, set[3], TrimMaterials.QUARTZ, TrimPatterns.DUNE);
                guard.set(DataComponents.BASE_COLOR, DyeColor.LIME);
                guard.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers(List.of(
                        new BannerPatternLayers.Layer(patterns.getOrThrow(BannerPatterns.FLOWER), DyeColor.YELLOW))));
            }
            case WEMMBU -> guard = wemmbuShield(level);
            case GOD -> {
                // Silence in amethyst on all but the chestplate.
                trim(level, set[0], TrimMaterials.AMETHYST, TrimPatterns.SILENCE);
                trim(level, set[2], TrimMaterials.AMETHYST, TrimPatterns.SILENCE);
                trim(level, set[3], TrimMaterials.AMETHYST, TrimPatterns.SILENCE);
                guard.set(DataComponents.BASE_COLOR, DyeColor.BLACK);
                guard.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers(List.of(
                        new BannerPatternLayers.Layer(patterns.getOrThrow(BannerPatterns.FLOWER), DyeColor.YELLOW))));
            }
            case THEO -> {}
            default -> {
                guard = new ItemStack(Items.TOTEM_OF_UNDYING);
                this.totems = 10;
            }
        }
        for (int i = 0; i < 4; i++) {
            this.setItemSlot(ARMOUR[i], set[i]);
        }
        this.shield = guard;
        this.armed = true;
        this.setItemSlot(EquipmentSlot.MAINHAND, this.own().copy());
        this.setItemSlot(EquipmentSlot.OFFHAND, guard.copy());
    }

    // Being hurt.

    /** Whether the Law goes after him. */
    boolean hunted() {
        return this.armed && !this.soaring && this.mode != Mode.FLY && this.mode != Mode.STILL && this.who.style != Style.LAW;
    }

    /** The crater's still hot, and so are the carts' fires: neither is what anyone here dies of. */
    @Override
    public boolean fireImmune() {
        return true;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        // Nobody hurts his own side, and the Law's two only ever feel the player.
        boolean law = this.who.style == Style.LAW;
        if (this.mode == Mode.STILL || this.mode == Mode.FLY || this.soaring
                || (source.getEntity() instanceof Hero by && (law || by.who.style != Style.LAW))
                || (source.getEntity() instanceof ServerPlayer && !law)) {
            return false;
        }
        // What would kill him pops a totem instead, and that's the most any one blow does.
        boolean hurt = super.hurtServer(level, source, Math.min(damage, 13.0F));
        if (this.getHealth() <= 6.0F) {
            this.pop(level);
        }
        return hurt;
    }

    /** His time's come (the commander's only). */
    boolean doomed;

    /** Down he goes, for good, with everything that goes with it. */
    void fall(ServerLevel level, @Nullable Hero by) {
        this.doomed = true;
        this.setHealth(0);
        level.broadcastEntityEvent(this, (byte) 3);
        Vec3 at = this.position();
        level.playSound(null, at.x, at.y, at.z, SoundEvents.MACE_SMASH_GROUND_HEAVY, SoundSource.PLAYERS, 4.0F, 0.8F);
        level.levelEvent(2013, this.blockPosition().below(), 400);
        Fallen.announce(this.who.title, by == null ? "died" : "was smashed by", by == null ? "" : by.who.title, at);
    }

    /** For a scene: a blow, and then the last one. */
    void slay(ServerLevel level, Army.Fighter foe, boolean last) {
        this.hold(this.own());
        this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
        this.most = Integer.MAX_VALUE;
        this.damage(level, foe, level.damageSources().mobAttack(this), last ? 90 : 4, last ? 0.8 : 0.1);
        level.playSound(null, this.blockPosition(), last ? SoundEvents.PLAYER_ATTACK_CRIT : SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 1.0F, 1.0F);
    }

    /** For a scene: a wind charge toward a place, and whatever he does when he comes down on it. */
    void leap(ServerLevel level, Vec3 at) {
        this.mode = Mode.FIGHT;
        this.home = at;
        this.most = Integer.MAX_VALUE;
        this.launch(level, at);
    }

    @Override
    public void die(DamageSource source) {
        if (this.doomed) {
            return;
        }
        this.setHealth(12.0F); // never: the story needs them
    }

    private void pop(ServerLevel level) {
        this.setHealth(this.totems > 0 ? 22.0F : 14.0F);
        this.damageCooldownTime = 20;
        this.clearFire();
        if (this.totems > 0) {
            this.totems--;
            this.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            this.refill = 14;
            level.broadcastEntityEvent(this, (byte) 35);
            level.playSound(null, this.blockPosition(), SoundEvents.TOTEM_USE, SoundSource.PLAYERS, 1.0F, 1.0F);
        }
        this.eating = 34;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public net.minecraft.world.InteractionResult interact(net.minecraft.world.entity.player.Player player, InteractionHand hand, Vec3 location) {
        if (hand == InteractionHand.MAIN_HAND && player instanceof ServerPlayer by) {
            Mission.clicked(by, this);
        }
        return net.minecraft.world.InteractionResult.PASS;
    }

    /** A wind charge's fall is counted from where it began, as the game does for whoever threw it. */
    @Override
    public boolean causeFallDamage(double distance, float multiplier, DamageSource source) {
        if (!Double.isNaN(this.launchedAt)) {
            distance = Math.min(distance, Math.max(0, this.launchedAt - this.getY()));
        }
        return super.causeFallDamage(distance, multiplier * 0.4F, source);
    }

    // Each tick, before the game moves him (called by the mission).

    void think(ServerLevel level) {
        if (this.doomed) {
            return;
        }
        this.sinceSwing++;
        this.sinceLaunch++;
        this.sinceCart++;
        if (this.refill > 0 && --this.refill == 0 && this.armed) {
            this.setItemSlot(EquipmentSlot.OFFHAND, this.shield.copy());
        }
        if (this.onGround()) {
            this.launchedAt = Double.NaN;
        }
        if (this.getHealth() < 40 && this.tickCount % 12 == 0) {
            this.heal(1.0F);
        }
        if (this.pearl > 0 && --this.pearl == 0) {
            level.sendParticles(ParticleTypes.PORTAL, this.getX(), this.getY() + 1, this.getZ(), 30, 0.3, 0.8, 0.3, 0.4);
            this.setPos(this.pearlTo);
            this.setDeltaMovement(Vec3.ZERO);
            level.sendParticles(ParticleTypes.PORTAL, this.getX(), this.getY() + 1, this.getZ(), 30, 0.3, 0.8, 0.3, 0.4);
            level.playSound(null, this.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.2F, 1.0F);
        }
        if (this.spilledFor > 0 && --this.spilledFor == 0) {
            this.sweep();
        }
        this.carts(level);
        switch (this.mode) {
            case STILL -> this.halt();
            case WALK -> {
                Vec3 to = this.going;
                if (to == null || this.go(level, to, 0.35)) {
                    this.halt();
                    this.mode = Mode.STILL;
                }
            }
            case FOLLOW -> this.follow(level);
            case FIGHT -> {
                if (this.who.style == Style.LAW) {
                    this.menace(level);
                } else {
                    this.fight(level);
                }
            }
            case FLY -> this.fly(level);
        }
    }

    private int casting;
    private Vec3 castAt = Vec3.ZERO;

    /** The rod out, the hook thrown up over a place, and it breaks (the strike's the council's to drop). */
    void cast(Vec3 at, int ticks) {
        this.casting = ticks;
        this.castAt = at;
    }

    private boolean casts(ServerLevel level) {
        if (this.casting <= 0) {
            return false;
        }
        this.casting--;
        this.halt();
        this.face(this.castAt, 30);
        if (this.casting > 6) {
            this.hold(new ItemStack(Items.FISHING_ROD));
        } else if (this.casting == 6) {
            level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM, net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(new ItemStack(Items.FISHING_ROD))),
                    this.getX(), this.getEyeY() - 0.4, this.getZ(), 16, 0.2, 0.3, 0.2, 0.08);
            this.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        } else if (this.casting == 0) {
            this.hold(this.own());
        }
        if (this.casting == 18) {
            this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
            level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.FISHING_BOBBER_THROW, SoundSource.PLAYERS, 3.0F, 0.8F);
        }
        return true;
    }

    private void halt() {
        this.zza = 0;
        this.xxa = 0;
        this.setJumping(false);
        this.setSprinting(false);
    }

    private void follow(ServerLevel level) {
        ServerPlayer lead = this.leader;
        if (lead == null) {
            this.halt();
            return;
        }
        Army.Fighter near = this.armed ? this.foes.nearest(this.position(), 14) : null;
        if (near != null) {
            this.fight(level);
            return;
        }
        double away = this.distanceTo(lead);
        if (away > 40 && lead.onGround()) {
            // Left far behind (a fall, a pearl): he catches up out of sight.
            Vec3 back = lead.position().subtract(lead.getLookAngle().multiply(2.5, 0, 2.5));
            double floor = this.ground.under(level, Mth.floor(back.x), Mth.floor(back.y + 0.3), Mth.floor(back.z));
            this.teleportTo(Double.isNaN(floor) ? lead.getX() : back.x, Double.isNaN(floor) ? lead.getY() : floor, Double.isNaN(floor) ? lead.getZ() : back.z);
            return;
        }
        if (this.go(level, lead.position(), 3.2)) {
            this.halt();
            this.face(lead.getEyePosition(), 25);
        }
    }

    /** Steers there by a path over real blocks; true once within {@code hold}. */
    private boolean go(ServerLevel level, Vec3 goal, double hold) {
        Vec3 me = this.position();
        double flat = Math.hypot(goal.x - me.x, goal.z - me.z);
        if (flat <= hold && Math.abs(goal.y - me.y) < 2.2) {
            this.path = List.of();
            return true;
        }
        if (this.repath-- <= 0 || (this.path.isEmpty() && this.repath < 12)) {
            this.path = GridPath.find(level, BlockPos.containing(me.add(0, 0.2, 0)), BlockPos.containing(goal.add(0, 0.2, 0)));
            this.step = 0;
            this.repath = 16;
        }
        Vec3 next = goal;
        boolean up = false;
        while (this.step < this.path.size()) {
            BlockPos node = this.path.get(this.step);
            double dx = node.getX() + 0.5 - me.x, dz = node.getZ() + 0.5 - me.z;
            if (dx * dx + dz * dz < 0.3 && Math.abs(node.getY() - me.y) < 1.3) {
                this.step++;
                continue;
            }
            next = new Vec3(node.getX() + 0.5, node.getY(), node.getZ() + 0.5);
            up = node.getY() > me.y + 0.7 && dx * dx + dz * dz < 2.2;
            break;
        }
        this.face(new Vec3(next.x, this.getEyeY(), next.z), 40);
        this.push(next, this.pace);
        if (this.lastAt.distanceToSqr(me) < 0.0009) {
            this.stuck++;
        } else {
            this.stuck = 0;
        }
        this.lastAt = me;
        this.setJumping(up || (this.horizontalCollision && this.onGround()) || (this.stuck > 8 && this.onGround()));
        if (this.stuck > 50) {
            this.repath = 0;
            this.stuck = 0;
        }
        return false;
    }

    /** Forward, or any way, in his own frame, as the keys would. */
    private void push(Vec3 to, double strength) {
        double dx = to.x - this.getX(), dz = to.z - this.getZ();
        double length = Math.max(1.0E-3, Math.hypot(dx, dz));
        dx /= length;
        dz /= length;
        float sin = Mth.sin(this.getYRot() * Mth.DEG_TO_RAD), cos = Mth.cos(this.getYRot() * Mth.DEG_TO_RAD);
        float ahead = (float) ((dx * -sin + dz * cos) * strength), left = (float) ((dx * cos + dz * sin) * strength);
        this.zza = ahead * 0.98F;
        this.xxa = left * 0.98F;
        this.setSprinting(ahead > 0.6F && !this.isUsingItem());
        this.setSpeed((float) this.getAttributeValue(Attributes.MOVEMENT_SPEED));
    }

    private void face(Vec3 at, float most) {
        double dx = at.x - this.getX(), dz = at.z - this.getZ();
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
        float pitch = (float) (-Mth.atan2(at.y - this.getEyeY(), Math.max(0.1, Math.hypot(dx, dz))) * Mth.RAD_TO_DEG);
        this.setYRot(Mth.approachDegrees(this.getYRot(), yaw, most));
        this.setYHeadRot(this.getYRot());
        this.setXRot(Mth.approachDegrees(this.getXRot(), pitch, most));
    }

    private void hold(ItemStack item) {
        if (!ItemStack.isSameItemSameComponents(this.getMainHandItem(), item)) {
            this.setItemSlot(EquipmentSlot.MAINHAND, item.copy());
        }
    }

    // Fighting.

    private Vec3 stoodAt = Vec3.ZERO;
    private int mired, killsThen;

    /** Ten seconds in the same hole with nobody to hit: a pearl out of it, to where they are. */
    private boolean mired(ServerLevel level) {
        if (this.position().distanceToSqr(this.stoodAt) > 16 || this.kills != this.killsThen || this.eating > 0 || this.shotFor > 0) {
            this.stoodAt = this.position();
            this.killsThen = this.kills;
            this.mired = 0;
        }
        if (++this.mired < 200 || this.pearl > 0 || !this.onGround() || !this.foes.orders.open || this.casting > 0) {
            return false;
        }
        this.mired = 0;
        Vec3 at = this.foes.thickest(this.position(), 5, 40), to = at != null ? at : this.home;
        if (to == null) {
            return false;
        }
        this.pearl(level, to);
        return true;
    }

    private void fight(ServerLevel level) {
        if (this.mired(level)) {
            return;
        }
        if (this.onGround() && this.casts(level)) {
            return;
        }
        if (this.eating > 0) {
            this.eat(level);
            return;
        }
        if (this.who.style == Style.WINGS && this.wings(level)) {
            return;
        }
        Army.Fighter prey = this.mark;
        if (prey == null || !prey.body.isAlive() || this.tickCount % 25 == 0) {
            prey = this.foes.nearest(this.position(), 48);
            this.mark = prey;
        }
        if (this.home == null && prey != null && this.foes.orders.open && this.sinceSwing > 50 && this.pearl == 0 && this.shotFor == 0 && this.onGround() && this.casting <= 0
                && this.tickCount % 40 == 0 && prey.body.distanceTo(this) > 3.5) {
            // Holes and walls between them: a pearl's quicker.
            this.pearl(level, prey.body.position().lerp(this.position(), 0.08));
            return;
        }
        Vec3 place = this.home;
        if (place != null && this.onGround() && this.shotFor == 0) {
            double away = Math.hypot(place.x - this.getX(), place.z - this.getZ());
            if (prey == null ? away > 4 : away > 17 && prey.body.distanceTo(this) > 2.6) {
                this.hold(this.own());
                this.go(level, place, 3);
                return;
            }
        }
        if (prey == null) {
            if (this.foes.orders.open && this.home == null) {
                // Nobody left round here: pearl after pearl to wherever they still are.
                Vec3 far = this.foes.closest(this.position());
                if (far != null) {
                    if (this.pearl == 0 && this.onGround() && this.tickCount % 26 == 0) {
                        double away = Math.max(1, Math.hypot(far.x - this.getX(), far.z - this.getZ()));
                        this.pearl(level, this.position().lerp(far, Math.min(1, 26 / away)));
                    } else if (this.pearl == 0) {
                        this.face(far.add(0, 1.5, 0), 40);
                        this.push(far, 1);
                        this.setJumping(this.onGround());
                    }
                    return;
                }
            }
            if (this.leader != null && this.go(level, this.leader.position(), 4)) {
                this.halt();
            }
            return;
        }
        if (this.who.style == Style.CART) {
            this.cartFight(level);
            if (this.shotFor > 0) {
                if (this.bolt) {
                    return; // stock still while he sets it up
                }
                // Bow up, eyes on the spot, stepping back from it all the while.
                this.aim();
                this.push(this.position().add(this.position().subtract(this.landing).multiply(1, 0, 1).normalize().scale(4)), this.shotFor < 6 ? 0.4 : 0.9);
                this.setJumping(this.horizontalCollision && this.onGround());
                return;
            }
        }
        boolean maces = this.who.style == Style.WINGS || this.who.style == Style.MACE && this.roomy(this.position());
        if (!this.onGround() && !Double.isNaN(this.launchedAt)) {
            this.dive(level);
            return;
        }
        Vec3 at = prey.body.position();
        double reach = Math.sqrt(prey.body.getBoundingBox().distanceToSqr(this.getEyePosition()));
        double flat = Math.hypot(at.x - this.getX(), at.z - this.getZ());
        if (maces && this.sinceLaunch > (this.who == Who.JADEN ? 60 : 34) / this.drive && flat < 7 && this.onGround()
                && (this.who.style == Style.WINGS || this.roomy(at) && this.roomy(this.position().lerp(at, 0.5)))) {
            this.launch(level, at);
            return;
        }
        this.hold(this.sword);
        this.face(prey.body.getEyePosition().add(0, -0.3, 0), 45);
        if (flat > 3.4) {
            this.go(level, at, 2.4);
            return;
        }
        // Round them, never standing still; back out of the thick of it when it closes in.
        if (this.tickCount % 23 == 0) {
            this.strafe = this.random.nextBoolean() ? 1 : -1;
        }
        Vec3 way = new Vec3(at.x - this.getX(), 0, at.z - this.getZ()).normalize();
        Vec3 aim = this.position().add(way.scale(flat > 2.5 ? 1 : -0.6)).add(-way.z * this.strafe, 0, way.x * this.strafe);
        this.push(aim, 1);
        this.setJumping(this.onGround() && this.sinceSwing == 7 && this.random.nextInt(3) == 0);
        if (this.sinceSwing >= 13 && reach < 3.0 && this.hasLineOfSight(prey.body)) {
            boolean crit = !this.onGround() && this.getDeltaMovement().y < 0;
            this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
            this.sinceSwing = 0;
            this.damage(level, prey, level.damageSources().mobAttack(this), crit ? 16.5F : 11.0F, 0.42);
            level.playSound(null, this.blockPosition(), crit ? SoundEvents.PLAYER_ATTACK_CRIT : SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 0.9F, 1.0F);
        }
    }

    private boolean damage(ServerLevel level, Army.Fighter foe, DamageSource source, float amount, double knock) {
        foe.body.damageCooldownTime = 0;
        Vec3 before = foe.body.getDeltaMovement();
        amount *= this.might;
        if (this.kills >= this.most) {
            amount = Math.min(amount, foe.body.getHealth() - this.spares);
        }
        if (amount > 0) {
            foe.body.hurtServer(level, source, amount);
        }
        Vec3 way = new Vec3(foe.body.getX() - this.getX(), 0, foe.body.getZ() - this.getZ());
        way = way.lengthSqr() < 1.0E-4 ? new Vec3(1, 0, 0) : way.normalize();
        foe.body.setDeltaMovement(before.x + way.x * knock, Math.max(before.y, knock > 0.6 ? 0.42 : 0.3), before.z + way.z * knock);
        if (foe.body.isDeadOrDying()) {
            this.kills++;
            return true;
        }
        return false;
    }

    /** Eight blocks of nothing over a place: a mace needs a fall, and under a ceiling there's none to be had. */
    private boolean roomy(Vec3 at) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 8; i++) {
            if (!GridPath.open((ServerLevel) this.level(), pos.set(at.x, at.y + 2.01 + i, at.z))) {
                return false;
            }
        }
        return true;
    }

    /** A wind charge at his own feet: up as high as one sends you, and toward them. */
    private void launch(ServerLevel level, Vec3 at) {
        this.sinceLaunch = 0;
        this.launchedAt = this.getY();
        this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
        level.playSound(null, this.blockPosition(), SoundEvents.WIND_CHARGE_THROW, SoundSource.PLAYERS, 0.7F, 1.0F);
        level.playSound(null, this.blockPosition(), SoundEvents.WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.0F, 1.0F);
        level.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, this.getX(), this.getY() + 0.1, this.getZ(), 1, 0, 0, 0, 0);
        Vec3 way = new Vec3(at.x - this.getX(), 0, at.z - this.getZ());
        double far = Math.min(way.horizontalDistance(), 7);
        way = way.normalize().scale(far * 0.045);
        this.setDeltaMovement(way.x, 1.02, way.z);
        this.setOnGround(false);
        this.needsSync = true;
        this.spearFor = this.random.nextInt(3) == 0 && !this.spear.isEmpty() ? 1 : 0;
        this.hold(this.spearFor > 0 ? this.spear : this.density);
    }

    /**
     * In the air: he steers as anyone can, a little, and swings once he's falling and they're in reach.
     * The blow's weight is the game's: 4 a block for the first three fallen, 2 for the next five, 1 from
     * there, and half a point a level of Density. Holding the spear for a second first lets the swap
     * strike at its reach.
     */
    private void dive(ServerLevel level) {
        Vec3 me = this.position(), speed = this.getDeltaMovement();
        Army.Fighter prey = this.foes.nearest(new Vec3(me.x + speed.x * 5, Math.min(me.y, me.y - 3), me.z + speed.z * 5), 16);
        if (prey == null) {
            return;
        }
        this.mark = prey;
        if (this.spearFor > 0) {
            this.spearFor++;
        }
        Vec3 at = prey.body.position();
        this.face(prey.body.getEyePosition(), 60);
        this.push(at, 1);
        this.setJumping(false);
        double fallen = this.fallDistance;
        double reach = Math.sqrt(prey.body.getBoundingBox().distanceToSqr(this.getEyePosition()));
        boolean spear = this.spearFor > 21;
        if (speed.y < -0.35 && fallen > 1.5 && reach < (spear ? 4.4 : 3.0) && this.hasLineOfSight(prey.body)) {
            boolean heavy = fallen > 5;
            boolean wind = this.sinceLaunch < 200 && (this.who.style == Style.WINGS || this.roomy(me));
            this.hold(wind ? this.density : this.breach);
            double blow = 6 + 4 * Math.min(3, fallen) + 2 * Mth.clamp(fallen - 3, 0, 5) + Math.max(0, fallen - 8) + 2.5 * fallen;
            this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
            this.sinceSwing = 0;
            this.spearFor = 0;
            DamageSource smash = level.damageSources().mace(this);
            this.damage(level, prey, smash, (float) blow, 0.5);
            if ((this.who == Who.MINUTE && heavy) || this.splash > 2) {
                // From that high up, whoever's beside the one he lands on goes with him.
                int more = 0;
                for (Army.Fighter near : List.copyOf(this.foes.men)) {
                    if (near != prey && more < this.splash && near.body.isAlive() && near.body.position().distanceTo(at) < (this.splash > 2 ? 5 : 3.6)) {
                        this.damage(level, near, smash, 60, 0.9);
                        more++;
                    }
                }
            }
            // The ground shakes: whoever stands close is thrown.
            for (Army.Fighter near : List.copyOf(this.foes.men)) {
                double d = near.body.position().distanceTo(at);
                if (near != prey && d < 3.5 && near.body.isAlive()) {
                    Vec3 away = near.body.position().subtract(at);
                    double power = (3.5 - d) * 0.7 * (heavy ? 0.42 : 0.24);
                    double length = Math.max(0.2, away.horizontalDistance());
                    near.body.setDeltaMovement(away.x / length * power, 0.45 + power * 0.3, away.z / length * power);
                }
            }
            level.playSound(null, BlockPos.containing(at), heavy ? SoundEvents.MACE_SMASH_GROUND_HEAVY : SoundEvents.MACE_SMASH_GROUND, SoundSource.PLAYERS, 1.0F, 1.0F);
            level.levelEvent(2013, BlockPos.containing(at).below(), 130);
            this.resetFallDistance();
            if (wind) {
                // Wind Burst II: up again off the hit, about as high as the game throws you.
                this.launchedAt = this.getY();
                this.setDeltaMovement(speed.x * 0.4, 0.98, speed.z * 0.4);
                level.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, this.getX(), this.getY(), this.getZ(), 1, 0, 0, 0, 0);
                level.playSound(null, this.blockPosition(), SoundEvents.WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 1.0F, 1.0F);
                this.sinceLaunch = Math.max(this.sinceLaunch, 100) + 40; // the chain runs out
            } else {
                this.setDeltaMovement(speed.x, 0.05, speed.z);
            }
            this.needsSync = true;
        }
    }

    private void eat(ServerLevel level) {
        this.eating--;
        this.hold(new ItemStack(this.who == Who.MINUTE ? Items.ENCHANTED_GOLDEN_APPLE : Items.GOLDEN_APPLE));
        Army.Fighter near = this.foes.nearest(this.position(), 9);
        if (near != null) {
            Vec3 away = this.position().add(this.position().subtract(near.body.position()).multiply(1, 0, 1).normalize().scale(6));
            this.face(near.body.getEyePosition(), 40);
            this.push(away, 1);
            this.setJumping(this.horizontalCollision && this.onGround());
        } else {
            this.halt();
        }
        if (this.eating % 5 == 0) {
            level.playSound(null, this.blockPosition(), SoundEvents.GENERIC_EAT.value(), SoundSource.PLAYERS, 0.5F, 1.0F);
        }
        if (this.eating == 0) {
            this.setHealth(Math.min(this.getMaxHealth(), this.getHealth() + 14));
            this.hold(this.own());
        }
    }

    // Cart PvP, the insta cart: the burning arrow goes up first, a little over their heads; then the rail and
    // the TNT minecart go down just where it's about to land.

    /** Ticks from the bow being drawn to the arrow leaving, and to the rail and the cart. */
    private static final int DRAW = 6, RAIL = 10, CART = 13;
    private int shotFor;
    private int flight;
    private int kill;
    private Vec3 landing = Vec3.ZERO;
    private @Nullable LitArrow arrow;
    /** How much loot his next cart throws up, for a scene. */
    int spills;

    /** A burning arrow that keeps to the arc it was shot in, so the cart under it is always where it lands. */
    private static final class LitArrow extends net.minecraft.world.entity.projectile.arrow.Arrow {
        /** A bolt: straight, and alight only once it's been through the fire there. */
        @Nullable BlockPos through;

        LitArrow(ServerLevel level, Vec3 from, Vec3 speed) {
            super(level, from.x, from.y, from.z, new ItemStack(Items.ARROW), null);
            this.setDeltaMovement(speed);
            this.setRemainingFireTicks(400);
            this.turn();
        }

        private void turn() {
            Vec3 v = this.getDeltaMovement();
            this.setYRot((float) (Mth.atan2(v.x, v.z) * Mth.RAD_TO_DEG));
            this.setXRot((float) (Mth.atan2(v.y, v.horizontalDistance()) * Mth.RAD_TO_DEG));
        }

        @Override
        public void tick() {
            this.xo = this.getX();
            this.yo = this.getY();
            this.zo = this.getZ();
            this.setPos(this.position().add(this.getDeltaMovement()));
            BlockPos lit = this.through;
            if (lit == null) {
                this.setDeltaMovement(this.getDeltaMovement().scale(0.99).add(0, -0.05, 0));
            } else if (this.getRemainingFireTicks() <= 0 && Vec3.atCenterOf(lit).distanceToSqr(this.position()) < 0.8) {
                this.setRemainingFireTicks(400);
                if (this.level() instanceof ServerLevel on) {
                    on.sendParticles(ParticleTypes.FLAME, this.getX(), this.getY(), this.getZ(), 8, 0.1, 0.1, 0.1, 0.02);
                }
            }
            this.turn();
            this.setSharedFlagOnFire(this.getRemainingFireTicks() > 0);
            if (this.tickCount++ > 200) {
                this.discard();
            }
        }

        @Override
        public boolean shouldBeSaved() {
            return false;
        }
    }

    boolean shooting() {
        return this.shotFor > 0;
    }

    /** Where the arrow is, or the cart, for whoever films it. */
    Vec3 landing() {
        return this.landing;
    }

    private void cartFight(ServerLevel level) {
        if (this.shotFor > 0 || this.pearl > 0 || this.sinceCart < this.nextCart || this.kills >= this.most) {
            return;
        }
        Vec3 at = this.foes.thickest(this.position(), 4.2, 15);
        if (at == null) {
            return;
        }
        if (this.who == Who.THEO && at.distanceTo(this.position()) > 6.6) {
            this.pearl(level, this.position().lerp(at, 5 / at.distanceTo(this.position())));
            return;
        }
        if (this.who == Who.THEO) {
            this.nextCart = this.xbox(level, at, Math.min(14, this.most - this.kills), false) ? 420 + this.random.nextInt(180) : this.nextCart + 15;
            return;
        }
        this.shoot(level, at, 13, Math.min(14, this.most - this.kills));
        // One every twenty to thirty seconds: he has to load up again.
        this.nextCart = 400 + this.random.nextInt(200);
    }

    /** A pearl to somewhere close; he's there when it lands. */
    void pearl(ServerLevel level, Vec3 to) {
        double floor = this.foes.ground.column(level, Mth.floor(to.x), Mth.floor(to.z));
        this.pearlTo = Double.isNaN(floor) ? to : new Vec3(to.x, floor, to.z);
        this.pearl = 9;
        this.hold(new ItemStack(Items.ENDER_PEARL));
        this.face(this.pearlTo.add(0, 2, 0), 180);
        this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
        level.playSound(null, this.blockPosition(), SoundEvents.ENDER_PEARL_THROW, SoundSource.PLAYERS, 1.0F, 1.0F);
        net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl seen =
                new net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl(EntityTypes.ENDER_PEARL, level);
        Vec3 from = this.getEyePosition(), way = this.pearlTo.subtract(from);
        seen.setPos(from);
        seen.setDeltaMovement(way.x / 9, way.y / 9 + 0.13, way.z / 9);
        level.addFreshEntity(seen);
    }

    /** Everything those he blew up were carrying, thrown up over them. */
    void spill(ServerLevel level, Vec3 at, int many) {
        ItemStack[] kit = MissionKit.lawKit(level, 1, 1, true);
        ItemStack[] more = {new ItemStack(Items.GOLDEN_APPLE, 8), new ItemStack(Items.ENDER_PEARL, 16), new ItemStack(Items.TOTEM_OF_UNDYING), new ItemStack(Items.EXPERIENCE_BOTTLE, 32)};
        for (int i = 0; i < many; i++) {
            ItemStack one = i % 3 == 2 ? more[i / 3 % more.length] : kit[(i - i / 3) % kit.length];
            net.minecraft.world.entity.item.ItemEntity item = new net.minecraft.world.entity.item.ItemEntity(level, at.x, at.y + 0.8, at.z, one.copy());
            double a = this.random.nextDouble() * Mth.TWO_PI, out = 0.05 + this.random.nextDouble() * 0.28;
            item.setDeltaMovement(Math.cos(a) * out, 0.45 + this.random.nextDouble() * 0.55, Math.sin(a) * out);
            item.setPickUpDelay(32767);
            level.addFreshEntity(item);
            this.spilled.add(item);
        }
        this.spilledFor = 240;
    }

    void sweep() {
        this.spilled.forEach(net.minecraft.world.entity.Entity::discard);
        this.spilled.clear();
        this.spilledFor = 0;
    }

    // The elytra and the mace: up on rockets, over the thick of them, wings folded, and down.

    /** How many beside the one he lands on go too. */
    int splash = 2;

    /** True while he's on his wings (or taking off): nothing else to think about. */
    private boolean wings(ServerLevel level) {
        if (this.soaring) {
            this.soared++;
            Vec3 to = this.going;
            if (to == null) {
                this.fold();
                return false;
            }
            if (this.soared == 34) {
                // High enough: over whoever's thickest.
                Vec3 at = this.foes.thickest(this.position().multiply(1, 0, 1).add(0, Council.MIDDLE.y, 0), 2, 34);
                this.going = at == null ? to : at.add(0, 13, 0);
            }
            this.fly(level);
            if (this.soared > 34 && (Math.hypot(to.x - this.getX(), to.z - this.getZ()) < 3.2 || this.soared > 110)) {
                this.fold();
                this.setDeltaMovement(this.getDeltaMovement().multiply(0.15, 0.2, 0.15));
            }
            return true;
        }
        if (this.onGround() && this.sinceLaunch > 45 && this.eating == 0) {
            double a = this.random.nextDouble() * Mth.TWO_PI;
            Vec3 over = this.home == null ? this.position() : this.home;
            this.soar(level, over.add(Math.cos(a) * 16, 26, Math.sin(a) * 16));
            return true;
        }
        return false;
    }

    void soar(ServerLevel level, Vec3 toward) {
        Mode was = this.mode;
        this.takeOff(level, toward);
        this.mode = was;
        this.soaring = true;
        this.soared = 0;
        this.sinceLaunch = 0;
    }

    /** Wings in: from here he falls, mace first. */
    void fold() {
        this.soaring = false;
        this.land();
        this.launchedAt = this.getY();
        this.sinceLaunch = 0;
        this.hold(this.density);
        this.level().playSound(null, this.blockPosition(), SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 2.0F, 0.8F);
    }

    // The Law's commander: a mace and wind charges, and not much good with either.

    private void menace(ServerLevel level) {
        LivingEntity on = this.rival;
        if (on == null || !on.isAlive()) {
            this.halt();
            return;
        }
        Vec3 at = on.position();
        double flat = Math.hypot(at.x - this.getX(), at.z - this.getZ());
        double reach = Math.sqrt(on.getBoundingBox().distanceToSqr(this.getEyePosition()));
        this.hold(this.density);
        if (!this.onGround()) {
            this.face(on.getEyePosition(), 40);
            this.push(at, 0.8);
            this.setJumping(false);
            if (this.getDeltaMovement().y < -0.35 && this.fallDistance > 1.5 && reach < 3.0 && this.sinceSwing > 12) {
                this.sinceSwing = 0;
                this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
                if (this.random.nextInt(5) < 2) {
                    level.playSound(null, this.blockPosition(), SoundEvents.PLAYER_ATTACK_NODAMAGE, SoundSource.PLAYERS, 1.0F, 1.0F);
                    return; // swung too early, as he does
                }
                on.hurtServer(level, level.damageSources().mace(this), on instanceof ServerPlayer ? 11.0F : 6.0F);
                level.playSound(null, on.blockPosition(), SoundEvents.MACE_SMASH_GROUND, SoundSource.PLAYERS, 1.0F, 1.0F);
                level.levelEvent(2013, on.blockPosition().below(), 60);
                this.resetFallDistance();
            }
            return;
        }
        if (this.sinceLaunch > 110 && flat < 8 && flat > 1.5) {
            this.launch(level, at);
            this.hold(this.density);
            return;
        }
        if (flat > 4.5) {
            this.go(level, at, 3);
            return;
        }
        this.face(on.getEyePosition(), 30);
        Vec3 way = new Vec3(at.x - this.getX(), 0, at.z - this.getZ()).normalize();
        this.push(this.position().add(way.scale(flat < 3 ? -1 : 0.2)).add(-way.z * this.strafe, 0, way.x * this.strafe), 0.8);
        this.setJumping(false);
        if (this.tickCount % 40 == 0) {
            this.strafe = -this.strafe;
        }
    }

    // Theobald's way: the rail and the TNT minecart first, then flint and steel to the ground between, and a
    // bolt from the crossbow straight through the fire: it comes out burning, and into the cart.

    /** When each part of it comes, in ticks: the rail, the cart, the fire, the crossbow up, and the shot. */
    private static final int[] QUICK = {3, 9, 17, 24, 31}, SLOW = {14, 34, 56, 74, 1 << 20};
    private int[] beats = QUICK;
    private boolean bolt;
    private @Nullable BlockPos fire;
    /** Held for the camera: he shoots when it's looking. */
    private int let;

    /** Lines one up on a place a few steps off; false if there's no straight line to it over ground a fire can stand on. */
    boolean xbox(ServerLevel level, Vec3 at, int kills, boolean slowly) {
        double floor = this.foes.ground.column(level, Mth.floor(at.x), Mth.floor(at.z));
        BlockPos rail = BlockPos.containing(at.x, (Double.isNaN(floor) ? at.y : floor) + 0.01, at.z);
        Vec3 to = new Vec3(rail.getX() + 0.5, rail.getY() + 0.0625, rail.getZ() + 0.5), from = this.position().add(0, 1.45, 0);
        if (!level.getBlockState(rail).isAir()) {
            return false;
        }
        BlockPos lit = null;
        for (double part = 0.66; part > 0.4 && lit == null; part -= 0.08) {
            Vec3 on = from.lerp(to.add(0, 0.5, 0), part);
            double under = this.foes.ground.column(level, Mth.floor(on.x), Mth.floor(on.z));
            BlockPos cell = BlockPos.containing(on);
            if (!Double.isNaN(under) && Math.abs(under - cell.getY()) < 0.01 && level.getBlockState(cell).isAir() && !cell.equals(rail) && cell.getX() + cell.getZ() != this.getBlockX() + this.getBlockZ()) {
                lit = cell;
            }
        }
        if (lit == null) {
            return false;
        }
        this.landing = to;
        this.fire = lit;
        this.kill = kills;
        this.bolt = true;
        this.beats = slowly ? SLOW : QUICK;
        this.let = 0;
        this.sinceCart = 0;
        this.shotFor = 1;
        return true;
    }

    /** The camera's on it: go. */
    void let() {
        this.let = this.shotFor;
    }

    /** The scene's over before he did. */
    void unheld(ServerLevel level) {
        if (this.shotFor > 0 && this.bolt) {
            this.goes(level);
        }
    }

    private void bolts(ServerLevel level) {
        int now = this.shotFor++;
        MinecartTNT on = this.cart;
        if (on != null) {
            on.setPos(this.landing);
            on.setDeltaMovement(Vec3.ZERO);
        }
        this.halt();
        BlockPos rail = BlockPos.containing(this.landing), lit = this.fire;
        boolean lighting = now >= this.beats[2] - 5 && now < this.beats[3];
        this.face(lighting && lit != null ? Vec3.atBottomCenterOf(lit) : this.landing.add(0, 0.5, 0), 25);
        if (now == 1) {
            this.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY); // both hands
            this.refill = this.beats == SLOW ? 220 : 40;
            this.hold(new ItemStack(Items.RAIL));
        }
        if (now == this.beats[0]) {
            this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
            level.setBlock(rail, Blocks.RAIL.defaultBlockState(), 2 | 16);
            level.playSound(null, rail, SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 1.0F, 1.0F);
        }
        if (now == this.beats[0] + 2) {
            this.hold(new ItemStack(Items.TNT_MINECART));
        }
        if (now == this.beats[1]) {
            this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
            MinecartTNT made = new MinecartTNT(EntityTypes.TNT_MINECART, level);
            made.setPos(this.landing);
            made.addTag("unstable_cart");
            level.addFreshEntity(made);
            this.cart = made;
            level.playSound(null, rail, SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 0.7F, 0.7F);
        }
        if (now == this.beats[1] + 3) {
            this.hold(new ItemStack(Items.FLINT_AND_STEEL));
        }
        if (now == this.beats[2] && lit != null) {
            this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
            level.setBlock(lit, Blocks.FIRE.defaultBlockState(), 2 | 16);
            level.playSound(null, lit, SoundEvents.FLINTANDSTEEL_USE, SoundSource.PLAYERS, 1.2F, 1.0F);
        }
        if (now == this.beats[3] - 2) {
            ItemStack loaded = new ItemStack(Items.CROSSBOW);
            loaded.set(DataComponents.CHARGED_PROJECTILES, net.minecraft.world.item.component.ChargedProjectiles.of(net.minecraft.world.item.ItemStackTemplate.fromNonEmptyStack(new ItemStack(Items.ARROW))));
            this.hold(loaded);
            level.playSound(null, this.blockPosition(), SoundEvents.CROSSBOW_LOADING_END.value(), SoundSource.PLAYERS, 1.0F, 1.0F);
        }
        if (this.arrow == null && now >= this.beats[3] + 4 && (now == this.beats[4] || this.let > 0)) {
            this.hold(new ItemStack(Items.CROSSBOW));
            level.playSound(null, this.blockPosition(), SoundEvents.CROSSBOW_SHOOT, SoundSource.PLAYERS, 1.2F, 1.0F);
            Vec3 from = this.position().add(0, 1.45, 0).add(this.getLookAngle().multiply(0.5, 0, 0.5)), way = this.landing.add(0, 0.5, 0).subtract(from);
            LitArrow shot = new LitArrow(level, from, way.normalize().scale(0.95));
            shot.through = lit;
            shot.setRemainingFireTicks(0);
            level.addFreshEntity(shot);
            this.arrow = shot;
        }
        LitArrow shot = this.arrow;
        if (shot != null && shot.position().distanceToSqr(this.landing.add(0, 0.5, 0)) < 0.75 || now > 400) {
            this.goes(level);
        }
    }

    /** Up it goes, and whoever's round it. */
    private void goes(ServerLevel level) {
        Vec3 at = this.landing;
        this.tidy(level);
        boom(level, at.add(0, 0.6, 0), 1.3F);
        Scars scars = this.foes.scars;
        if (scars != null) {
            scars.dig(level, at);
            this.foes.ground.changed(at, 8);
        }
        this.kills += this.foes.blast(level, at, this.kill > 12 ? 6.5 : 4.8, 60.0F, this, this.kill);
        if (this.spills > 0) {
            this.spill(level, at, this.spills);
            this.spills = 0;
        }
        this.hold(this.sword);
    }

    /** Begins one: the arrow's {@code flight} ticks in the air, and kills at most so many. */
    void shoot(ServerLevel level, Vec3 at, int flight, int kills) {
        double floor = this.foes.ground.column(level, Mth.floor(at.x), Mth.floor(at.z));
        BlockPos rail = BlockPos.containing(at.x, (Double.isNaN(floor) ? at.y : floor) + 0.01, at.z);
        if (!level.getBlockState(rail).isAir()) {
            return;
        }
        this.landing = new Vec3(rail.getX() + 0.5, rail.getY() + 0.0625, rail.getZ() + 0.5);
        this.flight = flight;
        this.kill = kills;
        this.sinceCart = 0;
        this.shotFor = 1;
        this.hold(new ItemStack(Items.BOW));
        this.startUsingItem(InteractionHand.MAIN_HAND);
    }

    /** Eyes on the landing place, the bow a little up. */
    private void aim() {
        this.face(new Vec3(this.landing.x, this.getEyeY() + 4, this.landing.z), 40);
    }

    private void carts(ServerLevel level) {
        if (this.shotFor == 0) {
            return;
        }
        if (this.bolt) {
            this.bolts(level);
            return;
        }
        int now = this.shotFor++;
        MinecartTNT on = this.cart;
        if (on != null) {
            on.setPos(this.landing);
            on.setDeltaMovement(Vec3.ZERO);
        }
        if (this.mode != Mode.FIGHT) {
            this.aim();
        }
        if (now == DRAW) {
            this.stopUsingItem();
            this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
            level.playSound(null, this.blockPosition(), SoundEvents.ARROW_SHOOT, SoundSource.PLAYERS, 1.2F, 1.1F);
            Vec3 from = this.getEyePosition().add(this.getLookAngle().multiply(0.6, 0, 0.6)), to = this.landing.add(0, 0.55, 0);
            // The speed that lands it there on the tick: an arrow keeps 99% of its speed a tick, and falls 0.05 faster.
            double carried = 0, keep = 1, dropped = 0, falling = 0;
            for (int i = 0; i < this.flight; i++) {
                carried += keep;
                keep *= 0.99;
                dropped += falling;
                falling = falling * 0.99 - 0.05;
            }
            LitArrow lit = new LitArrow(level, from, new Vec3((to.x - from.x) / carried, (to.y - from.y - dropped) / carried, (to.z - from.z) / carried));
            level.addFreshEntity(lit);
            this.arrow = lit;
        }
        if (now == RAIL) {
            this.hold(new ItemStack(Items.RAIL));
            this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
            level.setBlock(BlockPos.containing(this.landing), Blocks.RAIL.defaultBlockState(), 2 | 16);
            level.playSound(null, BlockPos.containing(this.landing), SoundEvents.METAL_PLACE, SoundSource.BLOCKS, 1.0F, 1.0F);
        }
        if (now == CART) {
            this.hold(new ItemStack(Items.TNT_MINECART));
            this.swing(InteractionHand.MAIN_HAND, this.getMainHandItem().getAttackAnimation(), false);
            MinecartTNT made = new MinecartTNT(EntityTypes.TNT_MINECART, level);
            made.setPos(this.landing);
            made.addTag("unstable_cart");
            level.addFreshEntity(made);
            this.cart = made;
        }
        if (now >= DRAW + this.flight) {
            this.goes(level);
        }
    }

    static void boom(ServerLevel level, Vec3 at, float loud) {
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, at.x, at.y, at.z, 1, 0, 0, 0, 0);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 4.0F * loud, 0.9F + level.getRandom().nextFloat() * 0.2F);
    }

    /** Takes the arrow, the cart and the rail back (they're spent, a scene begins, or he leaves). */
    void tidy(ServerLevel level) {
        if (this.shotFor > 0) {
            BlockPos rail = BlockPos.containing(this.landing);
            if (level.getBlockState(rail).is(Blocks.RAIL)) {
                level.setBlock(rail, Blocks.AIR.defaultBlockState(), 2 | 16);
            }
        }
        BlockPos lit = this.fire;
        if (lit != null && level.getBlockState(lit).is(Blocks.FIRE)) {
            level.setBlock(lit, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        this.fire = null;
        this.bolt = false;
        this.shotFor = 0;
        if (this.cart != null) {
            this.cart.discard();
            this.cart = null;
        }
        if (this.arrow != null) {
            this.arrow.discard();
            this.arrow = null;
        }
        this.stopUsingItem();
        if (this.soaring) {
            this.soaring = false;
            this.land();
        }
    }

    // Elytra: the game's own gliding, with rockets.

    /** Off he goes. */
    void takeOff(ServerLevel level, Vec3 toward) {
        ItemStack wings = new ItemStack(Items.ELYTRA);
        this.setItemSlot(EquipmentSlot.CHEST, wings);
        this.hold(new ItemStack(Items.FIREWORK_ROCKET, 64));
        this.mode = Mode.FLY;
        this.going = toward;
        this.setOnGround(false);
        this.setDeltaMovement(this.getDeltaMovement().add(0, 0.9, 0));
        this.setSharedFlag(7, true);
        this.setPose(Pose.FALL_FLYING);
        this.rocket(level);
    }

    void rocket(ServerLevel level) {
        this.rocket = 24;
        level.playSound(null, this.blockPosition(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 3.0F, 1.0F);
    }

    private void fly(ServerLevel level) {
        this.halt();
        Vec3 to = this.going;
        if (to == null) {
            return;
        }
        this.setSharedFlag(7, true);
        this.setPose(Pose.FALL_FLYING);
        this.resetFallDistance();
        this.face(to, 7);
        if (this.rocket > 0) {
            this.rocket--;
            Vec3 look = this.getLookAngle(), v = this.getDeltaMovement();
            this.setDeltaMovement(v.add(look.x * 0.1 + (look.x * 1.5 - v.x) * 0.5, look.y * 0.1 + (look.y * 1.5 - v.y) * 0.5, look.z * 0.1 + (look.z * 1.5 - v.z) * 0.5));
            level.sendParticles(ParticleTypes.FIREWORK, this.getX(), this.getY(), this.getZ(), 2, 0.05, 0.05, 0.05, 0.02);
        } else if (this.getDeltaMovement().length() < 0.9 || to.y > this.getY() + 4) {
            this.rocket(level);
        }
    }

    void land() {
        this.setSharedFlag(7, false);
        this.setPose(Pose.STANDING);
        this.soaring = false;
        this.going = null;
    }
}
