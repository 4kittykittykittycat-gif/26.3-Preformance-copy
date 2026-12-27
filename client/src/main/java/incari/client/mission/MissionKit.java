package incari.client.mission;

import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.entity.BannerPattern;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;

/**
 * The mission's items: the player's kit (Story.md's table), a bandit's, the Law shield and the red
 * book with the prison's coordinates. Server thread.
 */
final class MissionKit {

    /** The quest book's tag in its custom data. */
    static final String BOOK_TAG = "unstable_quest";
    static final String BOOK_ID = "prison_book";
    static final String RUN_TAG = "unstable_run";

    private MissionKit() {}

    /** Story.md's kit: diamond with Protection III, the weapons, food, pearls and wind charges; the shield in the offhand. */
    static void give(ServerPlayer player) {
        HolderLookup.RegistryLookup<Enchantment> enchantments = enchantments(player);
        Inventory inventory = player.getInventory();
        inventory.clearContent();
        player.setItemSlot(EquipmentSlot.HEAD, enchanted(Items.DIAMOND_HELMET, enchantments, Enchantments.PROTECTION, 3));
        player.setItemSlot(EquipmentSlot.CHEST, enchanted(Items.DIAMOND_CHESTPLATE, enchantments, Enchantments.PROTECTION, 3));
        player.setItemSlot(EquipmentSlot.LEGS, enchanted(Items.DIAMOND_LEGGINGS, enchantments, Enchantments.PROTECTION, 3));
        player.setItemSlot(EquipmentSlot.FEET, enchanted(Items.DIAMOND_BOOTS, enchantments, Enchantments.PROTECTION, 3));
        ItemStack sword = enchanted(Items.DIAMOND_SWORD, enchantments, Enchantments.SHARPNESS, 4);
        sword.enchant(enchantments.getOrThrow(Enchantments.FIRE_ASPECT), 1);
        inventory.setItem(0, sword);
        inventory.setItem(1, enchanted(Items.DIAMOND_AXE, enchantments, Enchantments.SHARPNESS, 3));
        inventory.setItem(2, new ItemStack(Items.GOLDEN_APPLE, 16));
        inventory.setItem(3, new ItemStack(Items.ENDER_PEARL, 6));
        inventory.setItem(4, new ItemStack(Items.WIND_CHARGE, 5));
        inventory.setItem(5, new ItemStack(Items.COOKED_BEEF, 32));
        player.setItemSlot(EquipmentSlot.OFFHAND, shield(player));
        inventory.setSelectedSlot(0);
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5.0F);
        player.clearFire();
        player.removeAllEffects();
        player.inventoryMenu.broadcastChanges();
    }

    /** A bandit's kit: diamond with Protection I, a Sharpness I sword, the Law shield. */
    static void equipBandit(LivingEntity bandit) {
        HolderLookup.RegistryLookup<Enchantment> enchantments = enchantments(bandit);
        bandit.setItemSlot(EquipmentSlot.HEAD, enchanted(Items.DIAMOND_HELMET, enchantments, Enchantments.PROTECTION, 1));
        bandit.setItemSlot(EquipmentSlot.CHEST, enchanted(Items.DIAMOND_CHESTPLATE, enchantments, Enchantments.PROTECTION, 1));
        bandit.setItemSlot(EquipmentSlot.LEGS, enchanted(Items.DIAMOND_LEGGINGS, enchantments, Enchantments.PROTECTION, 1));
        bandit.setItemSlot(EquipmentSlot.FEET, enchanted(Items.DIAMOND_BOOTS, enchantments, Enchantments.PROTECTION, 1));
        bandit.setItemSlot(EquipmentSlot.MAINHAND, enchanted(Items.DIAMOND_SWORD, enchantments, Enchantments.SHARPNESS, 1));
        bandit.setItemSlot(EquipmentSlot.OFFHAND, shield(bandit));
    }

    /**
     * The Law shield: a white field with a yellow flower charge, the infantry crest of the
     * Playtest-Update (REFERENCES.md). The same layer makes the banners (Mission.dressVault) and the
     * cloth on the map (build.cjs), and it's the same for the gate's soldiers and the vault's bandits.
     */
    static ItemStack shield(LivingEntity holder) {
        ItemStack shield = new ItemStack(Items.SHIELD);
        shield.set(DataComponents.BASE_COLOR, DyeColor.WHITE);
        shield.set(DataComponents.BANNER_PATTERNS, crest(holder));
        return shield;
    }

    static BannerPatternLayers crest(LivingEntity holder) {
        HolderLookup.RegistryLookup<BannerPattern> patterns = holder.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
        Holder<BannerPattern> flower = patterns.getOrThrow(BannerPatterns.FLOWER);
        return new BannerPatternLayers(List.of(new BannerPatternLayers.Layer(flower, DyeColor.YELLOW)));
    }

    /** The Law's own: diamond from helmet to boots, a sword, an axe for one in six, the shield. */
    /** The second army's: all netherite, Protection I. */
    static ItemStack[] greatKit(net.minecraft.server.level.ServerLevel level) {
        HolderLookup.RegistryLookup<Enchantment> e = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        ItemStack[] kit = lawKit(level, 1, 1, true);
        kit[6].remove(DataComponents.ITEM_MODEL); // as good as invisible, like whoever's holding it
        net.minecraft.world.item.Item[] items = {Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS};
        for (int i = 0; i < 4; i++) {
            kit[i] = enchanted(items[i], e, Enchantments.PROTECTION, 1);
        }
        kit[4] = enchanted(Items.NETHERITE_SWORD, e, Enchantments.SHARPNESS, 1);
        kit[5] = enchanted(Items.NETHERITE_AXE, e, Enchantments.SHARPNESS, 1);
        return kit;
    }

    static ItemStack[] lawKit(net.minecraft.server.level.ServerLevel level, int protection, int sharpness, boolean shields) {
        HolderLookup.RegistryLookup<Enchantment> e = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        boolean great = sharpness >= 5;
        ItemStack guard = ItemStack.EMPTY;
        if (shields) {
            guard = new ItemStack(Items.SHIELD);
            guard.set(DataComponents.BASE_COLOR, DyeColor.WHITE);
            guard.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers(List.of(new BannerPatternLayers.Layer(
                    level.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN).getOrThrow(BannerPatterns.FLOWER), DyeColor.YELLOW))));
        }
        return new ItemStack[] {
            enchanted(Items.DIAMOND_HELMET, e, Enchantments.PROTECTION, protection), enchanted(Items.DIAMOND_CHESTPLATE, e, Enchantments.PROTECTION, protection),
            enchanted(Items.DIAMOND_LEGGINGS, e, Enchantments.PROTECTION, protection), enchanted(Items.DIAMOND_BOOTS, e, Enchantments.PROTECTION, protection),
            enchanted(great ? Items.NETHERITE_SWORD : Items.DIAMOND_SWORD, e, Enchantments.SHARPNESS, sharpness),
            enchanted(great ? Items.NETHERITE_AXE : Items.DIAMOND_AXE, e, Enchantments.SHARPNESS, sharpness), guard
        };
    }

    static void shieldFor(ServerPlayer player) {
        player.setItemSlot(EquipmentSlot.OFFHAND, shield(player));
    }

    /** The red book: the prison transfer record, stamped with the run it belongs to (never a display name). */
    static ItemStack book(int run) {
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        Campaign.Site prison = Campaign.PRISON;
        Component page = Component.empty()
                .append(Component.literal("THE LAW\n").withStyle(Style.EMPTY.withBold(true).withColor(TextColor.fromRgb(0x1B5E20))))
                .append(Component.literal("Prison transfer record\n\n"))
                .append(Component.literal("Prison coordinates\n").withStyle(Style.EMPTY.withBold(true)))
                .append(Component.literal(prison.x() + " " + prison.y() + " " + prison.z() + "\n\n"))
                .append(Component.literal("Prisoner arrived last night."));
        book.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                Filterable.passThrough("The Law"), "The Law", 0, List.of(Filterable.passThrough(page)), true));
        book.set(DataComponents.CUSTOM_NAME, Component.literal("Red Book").withStyle(Style.EMPTY.withItalic(false).withColor(TextColor.fromRgb(0xE0453A))));
        CompoundTag tag = new CompoundTag();
        tag.putString(BOOK_TAG, BOOK_ID);
        tag.putInt(RUN_TAG, run);
        book.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return book;
    }

    /**
     * Marks gear taken from the Law's guards: Market Street's traders ask for exactly these pieces
     * (Mission 02). Food is never marked, so it stacks with the player's own.
     */
    static ItemStack lawGear(ItemStack stack) {
        CompoundTag tag = new CompoundTag();
        tag.putString("unstable_item", "law_gear");
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(List.of(
                Component.literal("Law issue").withStyle(Style.EMPTY.withItalic(false).withColor(TextColor.fromRgb(0xFFD479))))));
        return stack;
    }

    static boolean isLawGear(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return false;
        }
        // "law_loot" is build 54 to 56's mark for the same gear.
        String mark = data.copyTag().getStringOr("unstable_item", "");
        return mark.equals("law_gear") || mark.equals("law_loot");
    }

    /** A guard's piece as it drops: what {@link #equipBandit} wears, marked. */
    static ItemStack lawPiece(LivingEntity holder, Item item) {
        HolderLookup.RegistryLookup<Enchantment> enchantments = enchantments(holder);
        if (item == Items.SHIELD) {
            return lawGear(shield(holder));
        }
        if (item == Items.DIAMOND_PICKAXE) {
            return lawGear(new ItemStack(item));
        }
        return lawGear(enchanted(item, enchantments, item == Items.DIAMOND_SWORD ? Enchantments.SHARPNESS : Enchantments.PROTECTION, 1));
    }

    /** This run's genuine book. */
    static boolean isBook(ItemStack stack, int run) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return false;
        }
        CompoundTag tag = data.copyTag();
        return BOOK_ID.equals(tag.getStringOr(BOOK_TAG, "")) && tag.getIntOr(RUN_TAG, -1) == run;
    }

    /** Any run's quest book (temporary: never traded, kept or carried into Mission 02). */
    static boolean isQuestBook(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && BOOK_ID.equals(data.copyTag().getStringOr(BOOK_TAG, ""));
    }

    static boolean isAxe(ItemStack stack) {
        return stack.is(Items.DIAMOND_AXE) || stack.is(Items.IRON_AXE) || stack.is(Items.STONE_AXE)
                || stack.is(Items.WOODEN_AXE) || stack.is(Items.GOLDEN_AXE) || stack.is(Items.NETHERITE_AXE);
    }

    private static HolderLookup.RegistryLookup<Enchantment> enchantments(LivingEntity entity) {
        return entity.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
    }

    private static ItemStack enchanted(Item item, HolderLookup.RegistryLookup<Enchantment> enchantments,
            ResourceKey<Enchantment> key, int level) {
        ItemStack stack = new ItemStack(item);
        stack.enchant(enchantments.getOrThrow(key), level);
        return stack;
    }
}
