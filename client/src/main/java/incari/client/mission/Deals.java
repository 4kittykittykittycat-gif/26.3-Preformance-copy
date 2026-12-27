package incari.client.mission;

import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.item.equipment.trim.TrimPatterns;
import net.minecraft.world.phys.Vec3;

/**
 * Market Street's nine traders (Mission 02): who they are, where they stand, what they say and the one
 * trade each makes, item for item. The server checks and makes a trade; the client shows the same
 * one from the same table. Positions are the world's ({@link CityMap#CITY} plus the shop street's).
 */
final class Deals {

    /** One side of a trade: a kind of item and how many; {@code law} counts only the Law guards' own gear. */
    record Price(Item item, int count, boolean law) {}

    /** What's said, line by line: "-" before a line the player says. */
    record Shop(String name, String shop, String skin, Vec3 at, float yaw, Vec3 door, String goal,
            String[] greeting, String[] thanks, String[] again, List<Price> price) {}

    private static Vec3 at(double x, double y, double z) {
        return new Vec3(CityMap.CITY + x, y, CityMap.CITY + z);
    }

    private static Price law(Item item) {
        return new Price(item, 2, true);
    }

    static final int GROCER = 0, ARMORY = 1, PEARLS = 2, ALLEY = 3, SMITH = 4, POTIONS = 5, TOTEMS = 6, WEBS = 7, BOOM = 8;
    /** The way down the street: the order they're visited in. */
    static final int[] ORDER = {GROCER, TOTEMS, ARMORY, PEARLS, WEBS, ALLEY, SMITH, POTIONS, BOOM};

    static final Shop[] SHOPS = {
        new Shop("Mabel", "The Golden Orchard", "mabel", at(610.5, 41, 1058.5), 180, at(610.5, 43, 1051), "Trade for golden apples at The Golden Orchard",
                new String[] {
                    "Welcome to the Golden Orchard! Fresh, shiny, and technically still fruit.",
                    "-I need golden apples. A lot of them.",
                    "Ooh, are those Law pickaxes? My orchard is nothing but rocks. Rocks!",
                    "Two of those, and FOUR STACKS of golden apples are yours."},
                new String[] {"Four stacks of my best! Don't eat them all at once. I did. Never again."},
                new String[] {"Back already? Next harvest isn't ready yet, hon."},
                List.of(law(Items.DIAMOND_PICKAXE))),
        new Shop("Kairo", "Rib & Plate", "kairo", at(657.5, 42, 1059.5), 180, at(657.5, 44, 1050), "Get the netherite chestplate at Rib & Plate",
                new String[] {
                    "Careful. Everything on that wall costs more than your house.",
                    "-What about the netherite chestplate? The one with the diamond ribs.",
                    "Protection four, unbreaking three, mending. I set every one of those trims by hand.",
                    "I'm short on diamond. Bring me two Law chestplates and two Law leggings and it's yours."},
                new String[] {"Look at that. Fits like I made it for you. Try not to bleed on it."},
                new String[] {"No refunds. You look good, though."},
                List.of(law(Items.DIAMOND_CHESTPLATE), law(Items.DIAMOND_LEGGINGS))),
        new Shop("Vesper", "Pearl & Void", "vesper", at(681.5, 41, 1059.5), 180, at(681.5, 43, 1050), "Trade for ender pearls at Pearl & Void",
                new String[] {
                    "You blinked. I like that. Most people run when they see the purple.",
                    "-I'm after ender pearls.",
                    "Everyone is after them. The Law bought me out for months and never paid.",
                    "Two of their shields. I want to hang them upside down. Sixteen pearls, and five stacks of wind charges."},
                new String[] {"There. Throw them far, and never look down."},
                new String[] {"The shields look perfect. Upside down, just like I said."},
                List.of(law(Items.SHIELD))),
        new Shop("Twitchy Pete", "Nobody's House", "pete", at(732.5, 41, 1056.5), 125, at(727.5, 42.5, 1051), "Find the guy under the stilt house",
                new String[] {
                    "Hey. HEY. You're not Law. Are you Law? You gotta tell me if you're Law.",
                    "-I'm not Law. Why are you under a house?",
                    "It's rent free, man. Listen. Helmet, legs, boots. Prot four, all of it. Don't ask where from.",
                    "-Where did you get...",
                    "I SAID don't ask. There's a mace too. And a spear. And wings, man. WINGS. Rockets and everything.",
                    "Two Law helmets, two pairs of boots, and it's all yours. I'm gonna wear all of them at once."},
                new String[] {"Pleasure doing business. You never saw me. I never saw me either."},
                new String[] {"Double helmet, man. Nobody can read my mind now."},
                List.of(law(Items.DIAMOND_HELMET), law(Items.DIAMOND_BOOTS))),
        new Shop("Brona", "Hammer & Ash", "brona", at(754.5, 41, 1057.5), 180, at(754.5, 43, 1051), "Get a netherite sword at Hammer & Ash",
                new String[] {
                    "Mind the lava. Last customer didn't.",
                    "-I need a sword that ends fights.",
                    "Netherite. Sharpness five. I folded it until my arm gave out, then I used the other arm.",
                    "Two Law swords for it. I'll melt them down and enjoy every second."},
                new String[] {"She's yours. Keep her away from the street, the Law loves an excuse."},
                new String[] {"Blade still sharp? Course it is. I made it."},
                List.of(law(Items.DIAMOND_SWORD))),
        new Shop("Nyx", "The Bubbling Cauldron", "nyx", at(779.5, 42, 1058.5), 180, at(779.5, 44, 1048), "Buy potions at The Bubbling Cauldron",
                new String[] {
                    "Don't touch the green one. Don't touch the red one. Actually, hands in your pockets.",
                    "-I'm breaking somebody out of the Law's prison. What have you got?",
                    "Now that is my kind of customer. Ten Strength, four Invisibility. Eight minutes each, so don't dawdle.",
                    "Speed and healing on top. Eight golden apples for the lot, they hide the taste."},
                new String[] {"Drink the clear ones BEFORE the gate. And give the Law my worst."},
                new String[] {"Still alive? The potions work, then. Good to know."},
                List.of(new Price(Items.GOLDEN_APPLE, 8, false))),
        new Shop("Sol", "Second Chances", "sol", at(633.5, 41, 1047.9), 180, at(633.5, 43, 1044), "Get totems at Second Chances",
                new String[] {
                    "Everybody dies once, friend. My customers get a few more goes at it.",
                    "-Totems. How many can you spare?",
                    "Four. Hold one in your off hand and death just sort of... bounces.",
                    "Four golden apples, and may you never need a single one."},
                new String[] {"Keep them close. If one pops, run first and thank me later."},
                new String[] {"Still on your first life? Lovely. Keep it that way."},
                List.of(new Price(Items.GOLDEN_APPLE, 4, false))),
        new Shop("Silk", "The Web", "silk", at(699.5, 41, 1047.9), 180, at(699.5, 43, 1044), "Pick up cobwebs at The Web",
                new String[] {
                    "Don't mind the strings. They mind you.",
                    "-You sell... cobwebs?",
                    "I sell a man standing perfectly still while you hit him. It just looks like cobwebs.",
                    "Thirty-two of them for sixteen steaks. The spiders eat better than I do."},
                new String[] {"Pleasure. Watch your hair on the way out."},
                new String[] {"More string? Give the girls a day, they're tired."},
                List.of(new Price(Items.COOKED_BEEF, 16, false))),
        new Shop("Boomer", "Boom & Sons", "boomer", at(821.5, 41, 1047.9), 180, at(821.5, 43, 1044), "Buy TNT at Boom & Sons",
                new String[] {
                    "WHAT? SPEAK UP! YEARS IN THE TRADE!",
                    "-I NEED TNT. FOR A DOOR. SEVERAL DOORS.",
                    "DOORS! LOVE DOORS! A whole stack, a lighter, and a pickaxe for the fiddly bits!",
                    "Six golden apples! And if anyone asks, it's for FARMING!"},
                new String[] {"LIGHT IT, THEN LEG IT! In THAT order! My son got it backwards!"},
                new String[] {"WHAT? NO, IT WASN'T ME! Oh. It's you. HELLO!"},
                List.of(new Price(Items.GOLDEN_APPLE, 6, false))),
    };

    static final int ALL = (1 << SHOPS.length) - 1;

    private Deals() {}

    private static List<ItemStack> stacks(Item item, int many) {
        List<ItemStack> all = new java.util.ArrayList<>();
        for (int i = 0; i < many; i++) {
            all.add(new ItemStack(item, 64));
        }
        return all;
    }

    /** What a trader gives. */
    static List<ItemStack> goods(int shop, HolderLookup.Provider registries) {
        HolderLookup.RegistryLookup<Enchantment> enchantments = registries.lookupOrThrow(Registries.ENCHANTMENT);
        return switch (shop) {
            case GROCER -> stacks(Items.GOLDEN_APPLE, 4);
            case ARMORY -> {
                ItemStack plate = armour(Items.NETHERITE_CHESTPLATE, enchantments);
                plate.set(DataComponents.TRIM, new ArmorTrim(
                        registries.lookupOrThrow(Registries.TRIM_MATERIAL).getOrThrow(TrimMaterials.DIAMOND),
                        registries.lookupOrThrow(Registries.TRIM_PATTERN).getOrThrow(TrimPatterns.RIB)));
                yield List.of(plate);
            }
            case PEARLS -> {
                List<ItemStack> all = new java.util.ArrayList<>(stacks(Items.WIND_CHARGE, 5));
                all.add(new ItemStack(Items.ENDER_PEARL, 16));
                yield all;
            }
            case ALLEY -> {
                List<ItemStack> all = new java.util.ArrayList<>(List.of(armour(Items.DIAMOND_HELMET, enchantments), armour(Items.DIAMOND_LEGGINGS, enchantments),
                        armour(Items.DIAMOND_BOOTS, enchantments)));
                all.addAll(arms(registries));
                yield all;
            }
            case SMITH -> {
                ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
                enchant(sword, enchantments, Enchantments.SHARPNESS, 5);
                yield List.of(sword);
            }
            case TOTEMS -> List.of(new ItemStack(Items.TOTEM_OF_UNDYING), new ItemStack(Items.TOTEM_OF_UNDYING), new ItemStack(Items.TOTEM_OF_UNDYING), new ItemStack(Items.TOTEM_OF_UNDYING));
            case WEBS -> List.of(new ItemStack(Items.COBWEB, 32));
            case BOOM -> List.of(new ItemStack(Items.TNT, 64), new ItemStack(Items.FLINT_AND_STEEL), pickaxe(registries));
            default -> {
                // Bottles that stack: twenty of them would fill the bag otherwise.
                List<ItemStack> bottles = List.of(potion(Items.POTION, Potions.STRONG_STRENGTH, 10), potion(Items.POTION, Potions.LONG_INVISIBILITY, 4),
                        potion(Items.SPLASH_POTION, Potions.STRONG_SWIFTNESS, 2), potion(Items.SPLASH_POTION, Potions.STRONG_HEALING, 4));
                yield bottles;
            }
        };
    }

    /** The heavy things: a mace, a spear, wings and the rockets for them. */
    static List<ItemStack> arms(HolderLookup.Provider registries) {
        HolderLookup.RegistryLookup<Enchantment> enchantments = registries.lookupOrThrow(Registries.ENCHANTMENT);
        ItemStack mace = new ItemStack(Items.MACE), spear = new ItemStack(Items.NETHERITE_SPEAR), wings = new ItemStack(Items.ELYTRA);
        enchant(mace, enchantments, Enchantments.DENSITY, 5);
        enchant(mace, enchantments, Enchantments.WIND_BURST, 2);
        enchant(spear, enchantments, Enchantments.LUNGE, 3);
        enchant(spear, enchantments, Enchantments.SHARPNESS, 5);
        for (ItemStack one : List.of(mace, spear, wings)) {
            lasting(one, enchantments);
        }
        return List.of(mace, spear, wings, rockets(64));
    }

    static ItemStack rockets(int count) {
        ItemStack rockets = new ItemStack(Items.FIREWORK_ROCKET, count);
        rockets.set(DataComponents.FIREWORKS, new net.minecraft.world.item.component.Fireworks(3, List.of()));
        return rockets;
    }

    /** Unbreaking III and Mending. */
    private static void lasting(ItemStack stack, HolderLookup.RegistryLookup<Enchantment> enchantments) {
        enchant(stack, enchantments, Enchantments.UNBREAKING, 3);
        enchant(stack, enchantments, Enchantments.MENDING, 1);
    }

    /** The player's own shield, made to last; the ones the traders want are left as they were. */
    static void toughen(net.minecraft.server.level.ServerPlayer player) {
        Inventory inventory = player.getInventory();
        ItemStack held = player.getOffhandItem();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.is(Items.SHIELD) && !stack.isEnchanted() && (stack == held || !MissionKit.isLawGear(stack))) {
                lasting(stack, player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT));
                stack.setDamageValue(0);
            }
        }
    }

    /** For the vent: quick enough that the digging's no chore. */
    static ItemStack pickaxe(HolderLookup.Provider registries) {
        ItemStack stack = new ItemStack(Items.DIAMOND_PICKAXE);
        enchant(stack, registries.lookupOrThrow(Registries.ENCHANTMENT), Enchantments.EFFICIENCY, 5);
        return stack;
    }

    static ItemStack potion(Item item, Holder<Potion> potion, int count) {
        ItemStack stack = PotionContents.createItemStack(item, potion);
        stack.set(DataComponents.MAX_STACK_SIZE, 16);
        stack.setCount(count);
        return stack;
    }

    /** Protection IV, Unbreaking III, Mending. */
    private static ItemStack armour(Item item, HolderLookup.RegistryLookup<Enchantment> enchantments) {
        ItemStack stack = new ItemStack(item);
        enchant(stack, enchantments, Enchantments.PROTECTION, 4);
        enchant(stack, enchantments, Enchantments.UNBREAKING, 3);
        enchant(stack, enchantments, Enchantments.MENDING, 1);
        return stack;
    }

    private static void enchant(ItemStack stack, HolderLookup.RegistryLookup<Enchantment> enchantments, ResourceKey<Enchantment> key, int level) {
        stack.enchant(enchantments.getOrThrow(key), level);
    }

    private static boolean pays(Price price, ItemStack stack) {
        return stack.is(price.item()) && (!price.law() || MissionKit.isLawGear(stack));
    }

    static int held(Inventory inventory, Price price) {
        int count = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (pays(price, inventory.getItem(i))) {
                count += inventory.getItem(i).getCount();
            }
        }
        return count;
    }

    /** What a price comes to for this player: the potions cost what golden apples are left, at most their price. */
    static int asked(Inventory inventory, Price price) {
        return price.law() ? price.count() : Math.min(price.count(), Math.max(1, held(inventory, price)));
    }

    static boolean affords(Inventory inventory, int shop) {
        for (Price price : SHOPS[shop].price()) {
            if (price.law() && held(inventory, price) < price.count()) {
                return false; // anything else is given for whatever is left, so nobody gets stuck
            }
        }
        return true;
    }

    /** Takes the price out of the inventory (checked first). */
    static void pay(Inventory inventory, int shop) {
        for (Price price : SHOPS[shop].price()) {
            int left = Math.min(asked(inventory, price), held(inventory, price));
            for (int i = 0; i < inventory.getContainerSize() && left > 0; i++) {
                ItemStack stack = inventory.getItem(i);
                if (pays(price, stack)) {
                    int take = Math.min(left, stack.getCount());
                    stack.shrink(take);
                    left -= take;
                    if (stack.isEmpty()) {
                        inventory.setItem(i, ItemStack.EMPTY);
                    }
                }
            }
        }
    }
}
