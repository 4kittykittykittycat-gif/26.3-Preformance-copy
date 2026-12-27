package incari.client.mission;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Mission 02, The Market Run, in Capital City: nine trades down Market Street ({@link Deals}), the
 * crowd ({@link Crowd}) and the Law ({@link Army}). Two armed blows at anyone within eight seconds,
 * with somebody near enough to see, bring fifty soldiers. Dying costs nothing: back to the last trader, the Law gone. {@link Mission} owns the
 * stage and the save; this keeps which trades are made. Server thread.
 */
final class City implements CityPerson.Watcher {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** On the south road just inside the city, facing up it. */
    static final Vec3 START = new Vec3(CityMap.CITY + 560.5, 41, CityMap.CITY + 1116.5);
    /** Where the player stands, out of the picture, during each shot of the opening (Cinema.CITY). */
    static final Vec3[] ANCHORS = {
        new Vec3(CityMap.CITY + 556.5, 41, CityMap.CITY + 1060.5), new Vec3(CityMap.CITY + 594.5, 41, CityMap.CITY + 1027.5), new Vec3(CityMap.CITY + 779.5, 41, CityMap.CITY + 1024.5), START
    };
    /** Blows within this many ticks count together, and how near someone has to be to see them and call the Law. */
    private static final int TEMPER = 160;
    private static final double WITNESS = 10;
    static final int SOLDIERS = 50;

    private final Mission mission;
    private final @Nullable Crowd crowd;
    /** The Law, when it's called: fifty, in ranks, all round. */
    private final Army law = new Army(120);
    private final Works works = new Works(Region.CITY);
    private int toCome;
    private final CityPerson[] traders = new CityPerson[Deals.SHOPS.length];
    private final boolean[] dressed = new boolean[Deals.SHOPS.length];
    /** The trades made, a bit each, and the last trader dealt with. */
    int done;
    int last = -1;
    /** The conversation: its number, with whom, and whether it's a trade (0) or a chat (1). */
    private int talks;
    private int talkShop = -1;
    private int talkKind;
    private int talkedAt;
    private boolean talking;
    private int lastBlow = -1000;
    private int tick;
    private int lawSince;
    boolean here;

    City(Mission mission) {
        this.mission = mission;
        CityMap map = CityMap.get();
        this.crowd = map == null ? null : new Crowd(map, this);
        // They come to end it: Protection IV, Sharpness V, Strength II, Speed II.
        this.law.orders.damage = 17.0F;
        this.law.orders.speed = 0.36;
        this.law.orders.engaged = 7;
        this.law.orders.pace = 13;
        this.law.orders.room = 1.25;
        this.law.works = this.works;
    }

    static boolean contains(Vec3 at) {
        return at.x > CityMap.ORIGIN - 64 && at.x < CityMap.ORIGIN + CityMap.WIDTH + 64;
    }

    int next() {
        for (int shop : Deals.ORDER) {
            if ((this.done & 1 << shop) == 0) {
                return shop;
            }
        }
        return -1;
    }

    boolean talking() {
        return this.talking;
    }

    boolean lawOut() {
        return this.toCome > 0 || this.law.standing() > 0;
    }

    /** The world's edges and the place a death leads back to, for the city. */
    void enter() {
        this.here = true;
        this.works.undo(this.mission.level()); // the page was closed on them
        this.mission.command("worldborder center " + (CityMap.ORIGIN + CityMap.WIDTH / 2) + " " + (CityMap.ORIGIN + CityMap.DEPTH / 2));
        this.mission.command("worldborder set " + (CityMap.WIDTH - 12));
        this.mission.command("time set 3200"); // a bright morning
        this.checkpoint();
    }

    void leave() {
        this.here = false;
        this.talking = false;
        this.sendAway();
        if (this.crowd != null) {
            this.crowd.clear();
        }
        this.mission.command("worldborder center 0 0");
        this.mission.command("worldborder set 500");
        this.mission.command("time set 23200");
        this.mission.command("spawnpoint @a 0 65 110 180");
    }

    Vec3 retry() {
        return this.last < 0 ? START : new Vec3(Deals.SHOPS[this.last].door().x, 41, CityMap.CITY + 1034.5);
    }

    private void checkpoint() {
        Vec3 at = this.retry();
        this.mission.command(String.format(Locale.ROOT, "spawnpoint @a %d %d %d 180", Mth.floor(at.x), (int) at.y, Mth.floor(at.z)));
    }

    // Each tick.

    void tick(ServerLevel level, ServerPlayer player, boolean briefing) {
        this.tick++;
        if (!this.here) {
            this.enter();
        }
        if (this.talking && this.tick - this.talkedAt > 20 * 120) {
            this.talking = false;
        }
        if (this.tick % 10 == 0) {
            this.dress(level, player);
        }
        if (this.tick % 40 == 0 && !briefing) {
            this.keepGear(level, player);
        }
        for (CityPerson trader : this.traders) {
            if (trader != null && trader.distanceToSqr(player) < 100) {
                lookAt(trader, player);
            }
        }
        Crowd people = this.crowd;
        if (people == null) {
            return;
        }
        boolean out = this.lawOut();
        people.tick(level, player, out);
        if (!out) {
            return;
        }
        this.arrive(level, player, 3);
        this.law.tick(level, player, List.of(), this.talking || briefing);
        if (this.tick % 20 == 0) {
            this.law.regroup(level, () -> people.street(level, player, 14, 30), 46);
        }
        if (this.tick % 100 == 0) {
            LOGGER.info("[Unstable] The Law: {} out, {} to come, {} ms", this.law.standing(), this.toCome, Math.round(this.law.spent / 1.0E6) / 100.0);
            this.law.spent = 0;
        }
        if (!this.lawOut()) {
            LOGGER.info("[Unstable] The Law is beaten");
            this.works.undo(level);
            this.mission.say("Law captain", "Fifty of us... How? Fall back! FALL BACK!");
        } else if (this.tick - this.lawSince > 20 * 240) {
            this.sendAway();
            this.mission.say("Law captain", "Lost them. Back to the garrison.");
        }
    }

    /** A few a tick, from the streets all round. */
    private void arrive(ServerLevel level, ServerPlayer player, int many) {
        Crowd people = this.crowd;
        if (people == null || this.toCome <= 0) {
            return;
        }
        ItemStack[] kit = MissionKit.lawKit(level, 4, 5, true);
        for (int i = 0; i < many && this.toCome > 0; i++) {
            Vec3 at = people.street(level, player, 15, 40);
            if (at == null) {
                at = people.street(level, player, 6, 60);
            }
            if (at == null || this.law.add(level, at.add(level.getRandom().nextDouble() - 0.5, 0, level.getRandom().nextDouble() - 0.5), 0, kit) == null) {
                return;
            }
            this.toCome--;
        }
    }

    private void sendAway() {
        this.toCome = 0;
        this.law.clear();
        this.works.undo(this.mission.level());
        this.law.orders.hold = 0;
    }

    private void callLaw(ServerPlayer by) {
        this.lastBlow = -1000;
        this.lawSince = this.tick;
        this.toCome = SOLDIERS;
        this.law.orders.hold = 7;
        by.level().playSound(null, by.blockPosition(), SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 24.0F, 1.0F);
        LOGGER.info("[Unstable] The Law is called: {} soldiers", SOLDIERS);
        this.mission.play(LAW_SCENE);
    }

    /** The Law's arrival (Cinema.SCENES). */
    static final int LAW_SCENE = 10;

    /** The ring closes while the camera goes round it; nobody strikes until it's shut. */
    void scene(ServerLevel level, ServerPlayer player, int shot, int time) {
        this.tick++;
        Crowd people = this.crowd;
        if (people != null) {
            people.tick(level, player, true);
        }
        this.arrive(level, player, 5);
        this.law.tick(level, player, List.of(), true);
    }

    void sceneOver(ServerLevel level, ServerPlayer player) {
        while (this.toCome > 0) {
            int before = this.toCome;
            this.arrive(level, player, 10);
            if (this.toCome == before) {
                break;
            }
        }
        this.law.orders.hold = 0;
        this.lawSince = this.tick;
    }

    private static void lookAt(CityPerson trader, ServerPlayer player) {
        float want = (float) (Mth.atan2(player.getZ() - trader.getZ(), player.getX() - trader.getX()) * Mth.RAD_TO_DEG) - 90.0F;
        float home = Deals.SHOPS[trader.index].yaw();
        float turn = Mth.clamp(Mth.wrapDegrees(want - home), -70, 70);
        trader.setYHeadRot(Mth.approachDegrees(trader.getYHeadRot(), home + turn, 12));
        trader.setYRot(home + turn * 0.4F);
    }

    // The shops.

    /** Each shop's trader, sign and goods on show, made new each session once its ground is there. */
    private void dress(ServerLevel level, ServerPlayer player) {
        for (int i = 0; i < Deals.SHOPS.length; i++) {
            Deals.Shop shop = Deals.SHOPS[i];
            BlockPos at = BlockPos.containing(shop.at());
            if (this.dressed[i]) {
                CityPerson trader = this.traders[i];
                if (level.isPositionEntityTicking(at) && (trader == null || trader.isRemoved())) {
                    this.traders[i] = this.trader(level, i);
                }
                continue;
            }
            if (shop.at().distanceTo(player.position()) > 110 || !level.isPositionEntityTicking(at)
                    || !level.areEntitiesLoaded(ChunkPos.pack(BlockPos.containing(shop.door())))) {
                continue;
            }
            String tag = "unstable_shop_" + i;
            List<Entity> old = new ArrayList<>();
            for (Entity entity : level.getAllEntities()) {
                if (entity.entityTags().contains(tag)) {
                    old.add(entity);
                }
            }
            old.forEach(Entity::discard);
            this.dressed[i] = true;
            this.traders[i] = this.trader(level, i);
            this.show(i, tag);
            LOGGER.info("[Unstable] Shop {} open: {}", i, shop.shop());
        }
    }

    private CityPerson trader(ServerLevel level, int i) {
        Deals.Shop shop = Deals.SHOPS[i];
        CityPerson trader = new CityPerson(level, CityPerson.Kind.TRADER, i, this);
        Mission.introduce(trader, Skins.trader(i));
        trader.setPos(shop.at());
        trader.setYRot(shop.yaw());
        trader.setYHeadRot(shop.yaw());
        trader.setYBodyRot(shop.yaw());
        trader.setCustomName(Component.literal(shop.name()));
        trader.setCustomNameVisible(true);
        if (i == Deals.ARMORY) {
            // He wears what he sells, but for the piece on the counter.
            trader.setItemSlot(EquipmentSlot.LEGS, new ItemStack(net.minecraft.world.item.Items.NETHERITE_LEGGINGS));
            trader.setItemSlot(EquipmentSlot.FEET, new ItemStack(net.minecraft.world.item.Items.NETHERITE_BOOTS));
        }
        level.addFreshEntity(trader);
        return trader;
    }

    private void sign(String tag, double x, double y, double z, float yaw, float size, String color, String words) {
        this.mission.command(String.format(Locale.ROOT,
                "summon minecraft:text_display %.2f %.2f %.2f {text:{text:\"%s\",bold:true,color:\"%s\"},background:0,shadow:1b,line_width:400,billboard:\"fixed\",Rotation:[%.0ff,0f],"
                        + "brightness:{sky:15,block:15},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[%.2ff,%.2ff,%.2ff]},Tags:[\"%s\"]}",
                CityMap.CITY + x, y, CityMap.CITY + z, words, color, yaw, size, size, size, tag));
    }

    private void goods(String tag, double x, double y, double z, float size, String item) {
        this.mission.command(String.format(Locale.ROOT,
                "summon minecraft:item_display %.2f %.2f %.2f {item:{%s},billboard:\"vertical\",brightness:{sky:15,block:12},"
                        + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[%.2ff,%.2ff,%.2ff]},Tags:[\"%s\"]}",
                CityMap.CITY + x, y, CityMap.CITY + z, item, size, size, size, tag));
    }

    private static String plain(String id) {
        return "id:\"minecraft:" + id + "\",count:1";
    }

    private static String trimmed(String id) {
        return "id:\"minecraft:" + id + "\",count:1,components:{\"minecraft:trim\":{material:\"minecraft:diamond\",pattern:\"minecraft:rib\"}}";
    }

    private static String bottle(String potion) {
        return "id:\"minecraft:splash_potion\",count:1,components:{\"minecraft:potion_contents\":{potion:\"minecraft:" + potion + "\"}}";
    }

    private void stand(String tag, double x, double y, double z, float yaw, String wood, boolean trim) {
        String extra = trim ? ",components:{\"minecraft:trim\":{material:\"minecraft:diamond\",pattern:\"minecraft:rib\"}}" : "";
        StringBuilder worn = new StringBuilder();
        String[][] pieces = {{"head", "helmet"}, {"chest", "chestplate"}, {"legs", "leggings"}, {"feet", "boots"}};
        for (String[] piece : pieces) {
            worn.append(worn.isEmpty() ? "" : ",").append(piece[0]).append(":{id:\"minecraft:").append(wood).append('_').append(piece[1])
                    .append("\",count:1").append(extra).append('}');
        }
        this.mission.command(String.format(Locale.ROOT,
                "summon minecraft:armor_stand %.2f %.2f %.2f {Rotation:[%.0ff,0f],Invulnerable:1b,NoGravity:1b,ShowArms:1b,DisabledSlots:4144959,equipment:{%s},Tags:[\"%s\"]}",
                CityMap.CITY + x, y, CityMap.CITY + z, yaw, worn, tag));
    }

    /** The sign over the door and what's laid out inside. */
    private void show(int shop, String tag) {
        switch (shop) {
            case Deals.GROCER -> {
                this.sign(tag, 610.5, 45.05, 1048.9, 180, 3.0F, "#FFD75A", "The Golden Orchard");
                this.sign(tag, 610.5, 44.1, 1059.9, 180, 1.4F, "#FFF2C0", "Golden Apples");
                this.goods(tag, 608.9, 42.24, 1056.5, 0.45F, plain("golden_apple"));
                this.goods(tag, 609.4, 42.24, 1056.3, 0.45F, plain("golden_apple"));
                this.goods(tag, 611.6, 42.24, 1056.3, 0.45F, plain("golden_apple"));
                this.goods(tag, 612.1, 42.24, 1056.5, 0.45F, plain("golden_apple"));
                this.goods(tag, 607.5, 42.24, 1056.5, 0.45F, plain("apple"));
                this.goods(tag, 613.5, 42.24, 1056.5, 0.45F, plain("golden_carrot"));
                this.goods(tag, 605.5, 42.28, 1050.5, 0.55F, plain("apple"));
                this.goods(tag, 606.5, 42.28, 1050.5, 0.55F, plain("carrot"));
                this.goods(tag, 614.5, 42.28, 1050.5, 0.55F, plain("golden_apple"));
                this.goods(tag, 615.5, 42.28, 1050.5, 0.55F, plain("potato"));
            }
            case Deals.ARMORY -> {
                this.sign(tag, 657.5, 47.0, 1048.9, 180, 3.0F, "#8FF3EA", "Rib & Plate");
                this.goods(tag, 655.4, 43.35, 1058.5, 0.75F, trimmed("netherite_chestplate"));
                this.goods(tag, 659.6, 43.3, 1058.5, 0.6F, plain("netherite_ingot"));
                this.stand(tag, 653.5, 42.5, 1055.5, -60, "netherite", true);
                this.stand(tag, 663.5, 42.5, 1055.5, 60, "diamond", false);
                this.stand(tag, 653.5, 42.5, 1059.5, -90, "iron", false);
                this.stand(tag, 663.5, 42.5, 1059.5, 90, "golden", false);
            }
            case Deals.PEARLS -> {
                this.sign(tag, 681.5, 46.0, 1048.9, 180, 3.0F, "#D7A6FF", "Pearl & Void");
                this.goods(tag, 679.9, 42.26, 1057.5, 0.5F, plain("ender_pearl"));
                this.goods(tag, 680.4, 42.26, 1057.3, 0.5F, plain("ender_pearl"));
                this.goods(tag, 682.7, 42.26, 1057.4, 0.5F, plain("ender_eye"));
                this.goods(tag, 678.5, 42.26, 1057.5, 0.5F, plain("chorus_fruit"));
                this.goods(tag, 684.5, 42.26, 1057.5, 0.5F, plain("ender_pearl"));
            }
            case Deals.ALLEY -> {
                this.sign(tag, 731.5, 43.3, 1060.9, 180, 1.2F, "#B9B48A", "totally normal guy");
                this.goods(tag, 734.5, 41.45, 1059.5, 0.7F, plain("diamond_helmet"));
                this.goods(tag, 727.5, 43.3, 1060.5, 0.5F, plain("rotten_flesh"));
            }
            case Deals.SMITH -> {
                this.sign(tag, 754.5, 44.95, 1049.9, 180, 3.0F, "#FFA15A", "Hammer & Ash");
                this.goods(tag, 756.5, 42.4, 1056.5, 0.75F, plain("netherite_sword"));
                this.goods(tag, 752.5, 42.35, 1056.5, 0.6F, plain("iron_axe"));
                this.goods(tag, 750.5, 42.35, 1056.5, 0.6F, plain("diamond_sword"));
                this.goods(tag, 750.5, 42.4, 1050.5, 0.7F, plain("iron_sword"));
            }
            case Deals.TOTEMS -> {
                this.sign(tag, 633.5, 45.9, 1040.9, 180, 2.6F, "#FFE27A", "Second Chances");
                this.goods(tag, 632.2, 42.35, 1046.4, 0.55F, plain("totem_of_undying"));
                this.goods(tag, 634.8, 42.35, 1046.4, 0.55F, plain("totem_of_undying"));
                this.goods(tag, 633.5, 44.2, 1049.8, 0.9F, plain("totem_of_undying"));
            }
            case Deals.WEBS -> {
                this.sign(tag, 699.5, 45.9, 1040.9, 180, 2.8F, "#E6E6F2", "The Web");
                this.goods(tag, 698.4, 42.3, 1046.4, 0.55F, plain("cobweb"));
                this.goods(tag, 700.6, 42.3, 1046.4, 0.55F, plain("string"));
                this.goods(tag, 702.5, 42.3, 1046.5, 0.5F, plain("spider_eye"));
            }
            case Deals.BOOM -> {
                this.sign(tag, 821.5, 45.9, 1040.9, 180, 2.8F, "#FF7A5C", "Boom & Sons");
                this.goods(tag, 820.2, 42.3, 1046.4, 0.55F, plain("tnt"));
                this.goods(tag, 822.8, 42.3, 1046.4, 0.55F, plain("flint_and_steel"));
                this.goods(tag, 819.0, 43.4, 1049.4, 0.6F, plain("tnt"));
                this.goods(tag, 824.0, 43.4, 1049.4, 0.6F, plain("tnt_minecart"));
            }
            default -> {
                this.sign(tag, 779.5, 46.0, 1045.9, 180, 2.8F, "#FF9CF5", "The Bubbling Cauldron");
                String[] bottles = {"strong_healing", "strong_strength", "strong_swiftness", "strong_healing", "long_fire_resistance", "strong_strength"};
                double[] along = {774.8, 776.2, 777.8, 781.2, 782.6, 783.8};
                for (int i = 0; i < bottles.length; i++) {
                    this.goods(tag, along[i], 43.27, 1057.5, 0.5F, bottle(bottles[i]));
                }
            }
        }
    }

    // Trading.

    @Override
    public void used(CityPerson person, ServerPlayer by) {
        if (person.kind != CityPerson.Kind.TRADER || this.talking || by.isDeadOrDying()) {
            return;
        }
        if (this.lawOut()) {
            this.mission.say(Deals.SHOPS[person.index].name(), "Not with the Law on you! Lose them first!");
            return;
        }
        this.talk(by, person.index);
    }

    void talk(ServerPlayer player, int shop) {
        this.keepGear(this.mission.level(), player);
        this.talks++;
        this.talkShop = shop;
        this.talkKind = (this.done & 1 << shop) == 0 ? 0 : 1;
        this.talkedAt = this.tick;
        this.talking = true;
        LOGGER.info("[Unstable] Talking to {} ({})", Deals.SHOPS[shop].name(), this.talkKind == 0 ? "a trade" : "a chat");
    }

    void talkOver() {
        this.talking = false;
    }

    /** The trade as shown, all at once: the price goes, the goods come, and it's saved. */
    void deal(ServerLevel level, ServerPlayer player, int shop) {
        if (!this.talking || this.talkShop != shop || (this.done & 1 << shop) != 0
                || player.position().distanceTo(Deals.SHOPS[shop].at()) > 12 || !Deals.affords(player.getInventory(), shop)) {
            return;
        }
        Deals.pay(player.getInventory(), shop);
        this.give(player, shop);
        player.inventoryMenu.broadcastChanges();
        this.done |= 1 << shop;
        this.last = shop;
        this.checkpoint();
        level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.7F, 1.25F);
        LOGGER.info("[Unstable] Traded with {}: {} of {} done", Deals.SHOPS[shop].name(), Integer.bitCount(this.done), Deals.SHOPS.length);
        this.mission.save();
    }

    /** What the missions still ahead are played with. */
    private static final java.util.Set<net.minecraft.world.item.Item> USED = java.util.Set.of(net.minecraft.world.item.Items.GOLDEN_APPLE, net.minecraft.world.item.Items.ENDER_PEARL,
            net.minecraft.world.item.Items.WIND_CHARGE, net.minecraft.world.item.Items.COOKED_BEEF, net.minecraft.world.item.Items.TOTEM_OF_UNDYING, net.minecraft.world.item.Items.POTION,
            net.minecraft.world.item.Items.SPLASH_POTION, net.minecraft.world.item.Items.COBWEB, net.minecraft.world.item.Items.TNT, net.minecraft.world.item.Items.FLINT_AND_STEEL,
            net.minecraft.world.item.Items.FIREWORK_ROCKET, net.minecraft.world.item.Items.ELYTRA, net.minecraft.world.item.Items.SHIELD, net.minecraft.world.item.Items.WRITTEN_BOOK);

    /**
     * A full bag: something nobody has a use for any more goes, so nothing bought lands on the street. First the
     * Law's gear that no trader still wants, then armour with better already on, then the last few of a great many wind charges or apples; anything odd is put down.
     */
    private void room(ServerPlayer player, int selling) {
        net.minecraft.world.entity.player.Inventory bag = player.getInventory();
        java.util.Map<net.minecraft.world.item.Item, Integer> wanted = new java.util.HashMap<>();
        for (int i = 0; i < Deals.SHOPS.length; i++) {
            if (i != selling && (this.done & 1 << i) == 0) {
                for (Deals.Price price : Deals.SHOPS[i].price()) {
                    if (price.law()) {
                        wanted.merge(price.item(), price.count(), Integer::sum);
                    }
                }
            }
        }
        int spare = -1, worse = -1, wind = -1, winds = 0, odd = -1, apple = -1, apples = 0, empty = 0;
        for (int i = 0; i < net.minecraft.world.entity.player.Inventory.INVENTORY_SIZE; i++) {
            ItemStack stack = bag.getItem(i);
            if (stack.isEmpty()) {
                empty++;
                continue;
            }
            if (stack.is(net.minecraft.world.item.Items.WIND_CHARGE)) {
                winds++;
                wind = wind < 0 || stack.getCount() < bag.getItem(wind).getCount() ? i : wind;
            }
            if (stack.is(net.minecraft.world.item.Items.GOLDEN_APPLE)) {
                apples++;
                apple = apple < 0 || stack.getCount() < bag.getItem(apple).getCount() ? i : apple;
            }
            if (!stack.isEnchanted() && !USED.contains(stack.getItem())) {
                odd = i;
            }
            if (MissionKit.isLawGear(stack)) {
                int left = wanted.getOrDefault(stack.getItem(), 0);
                wanted.put(stack.getItem(), left - stack.getCount());
                spare = left <= 0 ? i : spare;
                continue;
            }
            net.minecraft.world.item.equipment.Equippable worn = stack.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
            if (worn != null && worn.slot().isArmor() && !stack.is(net.minecraft.world.item.Items.ELYTRA) && !player.getItemBySlot(worn.slot()).isEmpty()) {
                worse = i;
            }
        }
        int out = empty > 1 ? -1 : spare >= 0 ? spare : worse >= 0 ? worse : winds > 3 ? wind : odd >= 0 ? odd : apples > 3 ? apple : -1;
        if (out >= 0) {
            LOGGER.info("[Unstable] Made room: {}", bag.getItem(out));
            if (out == odd && out != spare && out != worse) {
                // Theirs, whatever it is: put down, not thrown away.
                ItemEntity down = new ItemEntity(player.level(), player.getX(), player.getY() + 0.3, player.getZ(), bag.getItem(out).copy());
                down.setPickUpDelay(200);
                player.level().addFreshEntity(down);
            }
            bag.setItem(out, ItemStack.EMPTY);
        }
    }

    /** What a shop sells, onto the player. */
    void give(ServerPlayer player, int shop) {
        for (ItemStack stack : Deals.goods(shop, player.level().registryAccess())) {
            this.room(player, shop);
            net.minecraft.world.item.equipment.Equippable worn = stack.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
            if (worn != null && worn.slot().isArmor() && !stack.is(net.minecraft.world.item.Items.ELYTRA)) {
                // Better armour goes straight on; what was worn goes in the bag.
                ItemStack before = player.getItemBySlot(worn.slot());
                player.setItemSlot(worn.slot(), stack);
                this.mission.hand(player, before);
            } else {
                this.mission.hand(player, stack);
            }
        }
    }

    /** The gear the traders still want can't be lost: dropped, it comes back; gone, it's made again. */
    private void keepGear(ServerLevel level, ServerPlayer player) {
        // What the rest still costs in food and the like, eaten or lost on the way: never short of it.
        java.util.Map<net.minecraft.world.item.Item, Integer> owed = new java.util.LinkedHashMap<>();
        for (int i = 0; i < Deals.SHOPS.length; i++) {
            if ((this.done & 1 << i) == 0) {
                for (Deals.Price price : Deals.SHOPS[i].price()) {
                    if (!price.law()) {
                        owed.merge(price.item(), price.count(), Integer::sum);
                    }
                }
            }
        }
        owed.forEach((item, count) -> {
            int lacking = count - player.getInventory().countItem(item);
            ItemStack held = player.containerMenu.getCarried();
            if (lacking > 0 && !held.is(item)) {
                this.mission.hand(player, new ItemStack(item, lacking));
                LOGGER.info("[Unstable] Still owed to the traders: {} {}", lacking, item);
            }
        });
        for (int i = 0; i < Deals.SHOPS.length; i++) {
            if ((this.done & 1 << i) != 0) {
                continue;
            }
            for (Deals.Price price : Deals.SHOPS[i].price()) {
                if (!price.law()) {
                    continue;
                }
                int missing = price.count() - Deals.held(player.getInventory(), price);
                ItemStack held = player.containerMenu.getCarried();
                if (missing <= 0 || held.is(price.item())) {
                    continue;
                }
                List<ItemEntity> dropped = new ArrayList<>();
                for (Entity entity : level.getAllEntities()) {
                    if (entity instanceof ItemEntity item && item.getItem().is(price.item()) && MissionKit.isLawGear(item.getItem())) {
                        dropped.add(item);
                    }
                }
                for (int n = 0; n < missing; n++) {
                    ItemStack piece = n < dropped.size() ? dropped.get(n).getItem().copy() : MissionKit.lawPiece(player, price.item());
                    if (n < dropped.size()) {
                        dropped.get(n).discard();
                    }
                    this.mission.hand(player, piece);
                }
                LOGGER.info("[Unstable] Law gear put back: {} {}", missing, price.item());
            }
        }
    }

    // Trouble.

    @Override
    public boolean struck(CityPerson person, ServerPlayer by) {
        if (person.kind == CityPerson.Kind.SOLDIER) {
            return true;
        }
        if (this.talking || this.lawOut() || this.crowd == null) {
            return person.kind == CityPerson.Kind.CITIZEN && this.lawOut();
        }
        this.crowd.scare(person);
        Component name = person.getCustomName();
        String who = name == null ? "Citizen" : name.getString();
        boolean armed = !by.getMainHandItem().isEmpty() && by.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) > 1.5;
        if (!armed) {
            this.mission.say(who, "Ow! What was that for?");
        } else if (this.tick - this.lastBlow > TEMPER) {
            this.lastBlow = this.tick;
            this.mission.say(who, "Hey! Do that again and I'm calling the Law!");
        } else if (this.crowd.seenBy(person, by.position(), WITNESS)) {
            this.mission.say("Law captain", "You there! Weapon down! Circle them, nobody gets out!");
            this.callLaw(by);
        } else {
            this.lastBlow = this.tick;
            this.mission.say(who, "HELP! Is nobody seeing this?!");
        }
        return true;
    }

    /** Down in the city: nothing is lost, and the Law goes home. */
    void died() {
        this.talking = false;
        this.lastBlow = -1000;
        if (this.lawOut()) {
            this.sendAway();
            LOGGER.info("[Unstable] The Law got its way and left");
        }
    }

    // Developer controls.

    void devHit(ServerPlayer player) {
        CityPerson person = this.crowd == null ? null : this.crowd.anyone(player.position());
        if (person != null) {
            player.attack(person);
        }
    }

    // For the client.

    void write(JsonObject wire) {
        JsonObject city = new JsonObject();
        city.addProperty("done", this.done);
        city.addProperty("law", this.toCome + this.law.standing());
        if (this.talking) {
            city.addProperty("talk", this.talks);
            city.addProperty("shop", this.talkShop);
            city.addProperty("kind", this.talkKind);
        }
        wire.add("city", city);
    }
}
