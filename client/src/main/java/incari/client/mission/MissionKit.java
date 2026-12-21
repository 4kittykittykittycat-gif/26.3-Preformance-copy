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

    /** The checkpoint pass from Oskar (Mission 02's first exchange). */
    static ItemStack pass() {
        ItemStack pass = new ItemStack(Items.PAPER);
        pass.set(DataComponents.CUSTOM_NAME, Component.literal("Checkpoint Pass").withStyle(Style.EMPTY.withItalic(false).withColor(TextColor.fromRgb(0xFFD479))));
        pass.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(List.of(
                Component.literal("Signed by Oskar, trader at the south bridge").withStyle(Style.EMPTY.withItalic(true).withColor(TextColor.fromRgb(0xA0A0A0))))));
        CompoundTag tag = new CompoundTag();
        tag.putString("unstable_item", "checkpoint_pass");
        pass.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return pass;
    }

    static boolean hasPass(ServerPlayer player) {
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            CustomData data = inventory.getItem(i).get(DataComponents.CUSTOM_DATA);
            if (data != null && "checkpoint_pass".equals(data.copyTag().getStringOr("unstable_item", ""))) {
                return true;
            }
        }
        return false;
    }

    /** Marks gear taken from the Law: it's the player's to keep only once the mission is passed. */
    static ItemStack loot(ItemStack stack) {
        CompoundTag tag = new CompoundTag();
        tag.putString("unstable_item", "law_loot");
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    static boolean isLoot(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && "law_loot".equals(data.copyTag().getStringOr("unstable_item", ""));
    }

    /** The mission is passed: the Law's gear is the player's own now, and stacks with the rest. */
    static void keepLoot(Inventory inventory) {
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!isLoot(stack)) {
                continue;
            }
            ItemStack kept = stack.copy();
            kept.remove(DataComponents.CUSTOM_DATA);
            if (kept.getMaxStackSize() > 1) {
                inventory.setItem(i, ItemStack.EMPTY);
                Mission.addTo(inventory, kept);
            } else {
                inventory.setItem(i, kept);
            }
        }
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
