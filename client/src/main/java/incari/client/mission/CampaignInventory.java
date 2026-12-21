package incari.client.mission;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.equipment.Equippable;

/**
 * The campaign's one inventory (Trading-Road.md), as kept in the campaign's file
 * ({@code unstable-mission.json}, key {@code inventory}): every slot (0-8 hotbar, 9-35 main, 36-39
 * feet to head, 40 offhand) and the supplies tray, each as the exact item ({@code raw}, the item
 * codec's JSON) with a {@code view} the main menu can draw without a world's registries (id,
 * count, damage, name, glint, tooltip lines, where it's worn). A revision number goes up with every
 * write; a write made from an older revision is refused. The server writes it on every change in
 * play; the main menu's Inventory edits it while no world is open; joining a world puts it on the
 * player, so no other copy of the inventory can bring back an older one.
 */
public final class CampaignInventory {

    public static final int SLOTS = 41;
    public static final int HOTBAR = 9;
    public static final int MAIN_END = 36;
    public static final int OFFHAND = 40;

    /** An empty slot (never null: no nulls in arrays). */
    public static final JsonObject EMPTY = new JsonObject();

    private CampaignInventory() {}

    public static boolean isEmpty(JsonObject entry) {
        return !entry.has("raw");
    }

    // The server: the player's inventory to the file and back.

    static JsonObject encode(MinecraftServer server, ServerPlayer player, List<ItemStack> tray, int revision) {
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        Inventory inventory = player.getInventory();
        JsonObject json = new JsonObject();
        json.addProperty("revision", revision);
        json.addProperty("writer", "game");
        json.addProperty("selected", inventory.getSelectedSlot());
        JsonArray slots = new JsonArray();
        for (int i = 0; i < Math.min(SLOTS, inventory.getContainerSize()); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty()) {
                JsonObject slot = entry(server, ops, stack);
                slot.addProperty("slot", i);
                slots.add(slot);
            }
        }
        json.add("slots", slots);
        JsonArray trayJson = new JsonArray();
        for (ItemStack stack : tray) {
            trayJson.add(entry(server, ops, stack));
        }
        json.add("tray", trayJson);
        return json;
    }

    private static JsonObject entry(MinecraftServer server, RegistryOps<JsonElement> ops, ItemStack stack) {
        JsonObject entry = new JsonObject();
        entry.add("raw", ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack).result().orElse(new JsonObject()));
        entry.add("view", view(stack, Item.TooltipContext.of(server.registryAccess())));
        return entry;
    }

    private static JsonObject view(ItemStack stack, Item.TooltipContext context) {
        JsonObject view = new JsonObject();
        view.addProperty("id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        view.addProperty("count", stack.getCount());
        view.addProperty("maxStack", stack.getMaxStackSize());
        if (stack.isDamageableItem()) {
            view.addProperty("damage", stack.getDamageValue());
            view.addProperty("maxDamage", stack.getMaxDamage());
        }
        if (stack.has(DataComponents.CUSTOM_NAME)) {
            view.addProperty("name", stack.getHoverName().getString());
        }
        view.addProperty("glint", stack.hasFoil());
        Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
        if (equippable != null && equippable.slot().getType() == EquipmentSlot.Type.HUMANOID_ARMOR) {
            view.addProperty("wear", equippable.slot().getName());
        }
        JsonArray lines = new JsonArray();
        List<Component> tooltip = stack.getTooltipLines(context, null, TooltipFlag.NORMAL);
        for (int i = 1; i < tooltip.size(); i++) {
            String line = tooltip.get(i).getString();
            if (!line.isBlank()) {
                lines.add(line);
            }
        }
        view.add("lines", lines);
        return view;
    }

    /** Puts the file's inventory on the player exactly (every slot; the tray returned). */
    static List<ItemStack> apply(MinecraftServer server, ServerPlayer player, JsonObject json) {
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        Inventory inventory = player.getInventory();
        inventory.clearContent();
        for (JsonElement element : json.getAsJsonArray("slots")) {
            JsonObject slot = element.getAsJsonObject();
            int index = slot.get("slot").getAsInt();
            if (index >= 0 && index < Math.min(SLOTS, inventory.getContainerSize())) {
                inventory.setItem(index, ItemStack.OPTIONAL_CODEC.parse(ops, slot.get("raw")).result().orElse(ItemStack.EMPTY));
            }
        }
        if (json.has("selected")) {
            inventory.setSelectedSlot(Math.max(0, Math.min(8, json.get("selected").getAsInt())));
        }
        List<ItemStack> tray = new ArrayList<>();
        if (json.has("tray")) {
            for (JsonElement element : json.getAsJsonArray("tray")) {
                ItemStack stack = ItemStack.OPTIONAL_CODEC.parse(ops, element.getAsJsonObject().get("raw")).result().orElse(ItemStack.EMPTY);
                if (!stack.isEmpty()) {
                    tray.add(stack);
                }
            }
        }
        player.inventoryMenu.broadcastChanges();
        return tray;
    }

    // The main menu: an entry's item, drawn without registries.

    /** The item to draw for an entry's view (its count, wear, name and glint; tooltips come from the view). */
    public static ItemStack display(JsonObject view) {
        Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(view.get("id").getAsString()));
        ItemStack stack = new ItemStack(item, Math.max(1, view.get("count").getAsInt()));
        if (view.has("damage")) {
            stack.set(DataComponents.DAMAGE, view.get("damage").getAsInt());
        }
        if (view.has("name")) {
            stack.set(DataComponents.CUSTOM_NAME, Component.literal(view.get("name").getAsString()));
        }
        if (view.has("glint") && view.get("glint").getAsBoolean()) {
            stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return stack;
    }

    /** Two entries that stack together: the same item and components, whatever the count. */
    public static boolean sameKind(JsonObject a, JsonObject b) {
        return kind(a).equals(kind(b));
    }

    /** The entry's item without its count, as a key. */
    public static String kind(JsonObject entry) {
        JsonObject raw = entry.get("raw").getAsJsonObject().deepCopy();
        raw.remove("count");
        return raw.toString();
    }

    public static int count(JsonObject entry) {
        return entry.getAsJsonObject("view").get("count").getAsInt();
    }

    public static int maxStack(JsonObject entry) {
        JsonObject view = entry.getAsJsonObject("view");
        return view.has("maxStack") ? view.get("maxStack").getAsInt() : 64;
    }

    /** A copy with another count (the item's raw JSON and its view kept together). */
    public static JsonObject withCount(JsonObject entry, int count) {
        JsonObject copy = entry.deepCopy();
        copy.getAsJsonObject("raw").addProperty("count", count);
        copy.getAsJsonObject("view").addProperty("count", count);
        return copy;
    }

    /** Whether an entry may go in a slot: armour only where it's worn; anything else anywhere else. */
    public static boolean fits(JsonObject entry, int slot) {
        if (isEmpty(entry) || slot < MAIN_END || slot == OFFHAND) {
            return true;
        }
        JsonObject view = entry.getAsJsonObject("view");
        String wear = view.has("wear") ? view.get("wear").getAsString() : "";
        return switch (slot) {
            case 36 -> wear.equals("feet");
            case 37 -> wear.equals("legs");
            case 38 -> wear.equals("chest");
            case 39 -> wear.equals("head");
            default -> false;
        };
    }

    /** The same rule for a live item: armour slots take only what's worn there. */
    static boolean wearable(ItemStack stack, int slot) {
        if (slot < MAIN_END || slot == OFFHAND) {
            return true;
        }
        Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
        return equippable != null && equippable.slot() == switch (slot) {
            case 36 -> EquipmentSlot.FEET;
            case 37 -> EquipmentSlot.LEGS;
            case 38 -> EquipmentSlot.CHEST;
            default -> EquipmentSlot.HEAD;
        };
    }

    /** Item totals by kind: what every transfer must keep the same. */
    public static Map<String, Integer> totals(JsonObject[] slots, List<JsonObject> tray) {
        Map<String, Integer> totals = new HashMap<>();
        for (JsonObject entry : slots) {
            if (!isEmpty(entry)) {
                totals.merge(kind(entry), count(entry), Integer::sum);
            }
        }
        for (JsonObject entry : tray) {
            totals.merge(kind(entry), count(entry), Integer::sum);
        }
        return totals;
    }
}
