package incari.client.mission;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The main menu's Inventory (Trading-Road.md): the uploaded skin wearing the equipped armour with
 * the four armour slots and the offhand, the 9x3 grid with the hotbar under it, the supplies tray
 * only when it holds something, and a Documents view. Click to pick up or place (drag works the
 * same), right click to split or place one, shift-click to move across or equip, 1-9 to swap with
 * the hotbar. Every move is checked (armour only where it's worn, stacks within their size, the
 * item totals unchanged) and written at once as one change with a new revision; a change made
 * elsewhere since this opened is never overwritten. Escape, losing focus or letting go outside a
 * slot puts a held stack back. Before the campaign exists it shows the starting kit, read only; a
 * second tab only reads. Client, render thread; no world open.
 */
public final class CampaignInventoryScreen extends Screen {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int S = 18;
    private static final int W = 300;
    private static final int H = 214;

    private final Screen parent;
    private final boolean writable;
    private final Path file;
    /** Slots 0-40 (CampaignInventory's numbering) and the tray; empty slots are CampaignInventory.EMPTY. */
    private JsonObject[] slots = new JsonObject[CampaignInventory.SLOTS];
    private List<JsonObject> tray = new ArrayList<>();
    private int selected;
    private int revision = -1;
    private boolean preview;
    private final List<String[]> documents = new ArrayList<>();
    private boolean showDocuments;
    private int docScroll;
    private int docHeight;
    /** The stack in hand, where it came from, and everything as it was before it was taken. */
    private JsonObject carried = CampaignInventory.EMPTY;
    private JsonObject[] beforeSlots = new JsonObject[0];
    private List<JsonObject> beforeTray = List.of();
    private int pressedSlot = Integer.MIN_VALUE;
    private String status = "";
    private int statusColor = 0xFFB8C4D0;
    private @Nullable Button retry;
    private net.minecraft.client.gui.components.@Nullable PlayerSkinWidget avatar;

    public CampaignInventoryScreen(Screen parent, String folder, boolean writable) {
        super(Component.literal("Inventory"));
        this.parent = parent;
        this.writable = writable;
        this.file = Minecraft.getInstance().getLevelSource().getBaseDir().resolve(folder).resolve("unstable-mission.json");
        Arrays.fill(this.slots, CampaignInventory.EMPTY);
        net.minecraft.client.player.LocalPlayer player = Minecraft.getInstance().player;
        net.minecraft.client.multiplayer.ClientLevel level = Minecraft.getInstance().level;
        if (player != null && level != null) {
            // In play the world's server holds the campaign: this shows the inventory it keeps, read only.
            this.live(player, level);
        } else {
            this.load();
        }
    }

    private void live(net.minecraft.client.player.LocalPlayer player, net.minecraft.client.multiplayer.ClientLevel level) {
        this.preview = false;
        net.minecraft.world.entity.player.Inventory inventory = player.getInventory();
        net.minecraft.world.item.Item.TooltipContext context = net.minecraft.world.item.Item.TooltipContext.of(level);
        for (int i = 0; i < Math.min(CampaignInventory.SLOTS, inventory.getContainerSize()); i++) {
            net.minecraft.world.item.ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty()) {
                this.slots[i] = CampaignInventory.live(stack, context);
            }
        }
        this.selected = inventory.getSelectedSlot();
        net.minecraft.world.scores.Objective objective = level.getScoreboard().getObjective(Mission.OBJECTIVE);
        if (objective != null) {
            net.minecraft.world.scores.ReadOnlyScoreInfo bits = level.getScoreboard().getPlayerScoreInfo(
                    net.minecraft.world.scores.ScoreHolder.forNameOnly("docs"), objective);
            int found = bits == null ? 0 : bits.value();
            for (int i = 0; i < Mission.DOCS.length; i++) {
                if ((found & (1 << i)) != 0) {
                    this.documents.add(MissionClient.DOC_TEXT[i]);
                }
            }
        }
        this.setStatus("In play: changes are saved as you go. Edit it here from the main menu.", 0xFFD3DBE4);
    }

    // The file.

    private void load() {
        Arrays.fill(this.slots, CampaignInventory.EMPTY);
        this.tray = new ArrayList<>();
        this.documents.clear();
        JsonObject inventory = null;
        try {
            if (Files.isRegularFile(this.file)) {
                JsonObject json = JsonParser.parseString(Files.readString(this.file, StandardCharsets.UTF_8)).getAsJsonObject();
                if (json.has("inventory") && json.get("inventory").isJsonObject()) {
                    inventory = json.getAsJsonObject("inventory");
                }
                if (json.has("docs")) {
                    for (JsonElement id : json.getAsJsonArray("docs")) {
                        for (int i = 0; i < Mission.DOCS.length; i++) {
                            if (Mission.DOCS[i].equals(id.getAsString())) {
                                this.documents.add(MissionClient.DOC_TEXT[i]);
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Couldn't read the campaign's inventory", e);
            this.setStatus("The campaign couldn't be read", 0xFFFF857B);
        }
        if (inventory == null) {
            this.preview = true;
            this.preview();
            return;
        }
        this.preview = false;
        this.revision = inventory.get("revision").getAsInt();
        this.selected = inventory.has("selected") ? inventory.get("selected").getAsInt() : 0;
        for (JsonElement element : inventory.getAsJsonArray("slots")) {
            JsonObject entry = element.getAsJsonObject();
            int slot = entry.get("slot").getAsInt();
            if (slot >= 0 && slot < CampaignInventory.SLOTS) {
                JsonObject copy = entry.deepCopy();
                copy.remove("slot");
                this.slots[slot] = copy;
            }
        }
        if (inventory.has("tray")) {
            for (JsonElement element : inventory.getAsJsonArray("tray")) {
                this.tray.add(element.getAsJsonObject());
            }
        }
        this.setStatus(this.writable ? "Saved" : "Read only: the game is open in another tab", this.writable ? 0xFF7CF0A2 : 0xFFFFD479);
    }

    /** The starting kit, as it will be given when the campaign is made (nothing to save yet). */
    private void preview() {
        String[][] kit = {
            {"0", "minecraft:diamond_sword", "1", "Sharpness IV|Fire Aspect I"},
            {"1", "minecraft:diamond_axe", "1", "Sharpness III"},
            {"2", "minecraft:golden_apple", "16", ""},
            {"3", "minecraft:ender_pearl", "6", ""},
            {"4", "minecraft:wind_charge", "5", ""},
            {"5", "minecraft:cooked_beef", "32", ""},
            {"36", "minecraft:diamond_boots", "1", "Protection III"},
            {"37", "minecraft:diamond_leggings", "1", "Protection III"},
            {"38", "minecraft:diamond_chestplate", "1", "Protection III"},
            {"39", "minecraft:diamond_helmet", "1", "Protection III"},
            {"40", "minecraft:shield", "1", "The Law's banner"},
        };
        for (String[] row : kit) {
            JsonObject view = new JsonObject();
            view.addProperty("id", row[1]);
            view.addProperty("count", Integer.parseInt(row[2]));
            view.addProperty("glint", !row[3].isEmpty() && !row[1].endsWith("shield"));
            JsonArray lines = new JsonArray();
            for (String line : row[3].split("\\|", -1)) {
                if (!line.isEmpty()) {
                    lines.add(line);
                }
            }
            view.add("lines", lines);
            JsonObject entry = new JsonObject();
            JsonObject raw = new JsonObject();
            raw.addProperty("id", row[1]);
            raw.addProperty("count", Integer.parseInt(row[2]));
            entry.add("raw", raw);
            entry.add("view", view);
            this.slots[Integer.parseInt(row[0])] = entry;
        }
        this.setStatus("Your starting kit: given once, when you start your journey", 0xFFFFD479);
    }

    /** One committed change: checked, then written whole with the next revision, or refused. */
    private boolean commit() {
        if (this.preview || !this.writable) {
            return false;
        }
        Map<String, Integer> before = this.beforeSlots.length == 0
                ? CampaignInventory.totals(this.slots, this.tray)
                : CampaignInventory.totals(this.beforeSlots, this.beforeTray);
        Map<String, Integer> after = CampaignInventory.totals(this.slots, this.tray);
        if (!before.equals(after)) {
            // Never: a move that would make or lose an item is undone.
            LOGGER.warn("[Unstable] Inventory move refused: the totals changed");
            this.cancel();
            this.setStatus("That move was refused", 0xFFFF857B);
            return false;
        }
        this.setStatus("Saving\u2026", 0xFFD3DBE4);
        try {
            JsonObject json = JsonParser.parseString(Files.readString(this.file, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject current = json.getAsJsonObject("inventory");
            if (current == null || current.get("revision").getAsInt() != this.revision) {
                // Changed elsewhere since this opened: theirs stands; this shows it.
                this.load();
                this.setStatus("Changed elsewhere: reloaded", 0xFFFFD479);
                return false;
            }
            JsonObject next = new JsonObject();
            next.addProperty("revision", this.revision + 1);
            next.addProperty("writer", "menu");
            next.addProperty("txn", Long.toHexString(System.nanoTime()));
            next.addProperty("selected", this.selected);
            JsonArray list = new JsonArray();
            for (int i = 0; i < CampaignInventory.SLOTS; i++) {
                if (!CampaignInventory.isEmpty(this.slots[i])) {
                    JsonObject entry = this.slots[i].deepCopy();
                    entry.addProperty("slot", i);
                    list.add(entry);
                }
            }
            next.add("slots", list);
            JsonArray trayJson = new JsonArray();
            this.tray.forEach(trayJson::add);
            next.add("tray", trayJson);
            json.add("inventory", next);
            // The tray is the inventory's: the server's own copy follows it.
            JsonArray raws = new JsonArray();
            this.tray.forEach(entry -> raws.add(entry.get("raw")));
            json.add("tray", raws);
            Path partial = this.file.resolveSibling("unstable-mission.json.partial");
            Files.writeString(partial, json.toString(), StandardCharsets.UTF_8);
            Files.move(partial, this.file, StandardCopyOption.REPLACE_EXISTING);
            this.revision++;
            this.setStatus("Saved", 0xFF7CF0A2);
            LOGGER.info("[Unstable] Inventory saved, revision {}: {}", this.revision, this.describe());
            return true;
        } catch (Exception e) {
            LOGGER.warn("Couldn't save the inventory", e);
            this.setStatus("Save failed: your change is kept here", 0xFFFF857B);
            return false;
        }
    }

    private void setStatus(String text, int color) {
        this.status = text;
        this.statusColor = color;
        Button button = this.retry;
        if (button != null) {
            button.visible = text.startsWith("Save failed");
        }
    }

    // The layout.

    private int left() {
        return (this.width - W) / 2;
    }

    private int top() {
        return (this.height - H) / 2;
    }

    private static final int[] NOWHERE = new int[0];

    /** A slot's top-left corner, or none: 0-8 hotbar, 9-35 grid, 36-39 armour, 40 offhand, -1-n the tray. */
    private int[] at(int slot) {
        int x = this.left(), y = this.top();
        if (slot >= 0 && slot < 9) {
            return new int[] {x + 112 + slot * S, y + 108};
        }
        if (slot >= 9 && slot < 36) {
            int i = slot - 9;
            return new int[] {x + 112 + (i % 9) * S, y + 46 + (i / 9) * S};
        }
        if (slot >= 36 && slot <= 39) {
            return new int[] {x + 86, y + 46 + (39 - slot) * S};
        }
        if (slot == 40) {
            return new int[] {x + 86, y + 124};
        }
        int t = -1 - slot;
        if (t >= 0 && t < 9 && t < this.tray.size()) {
            return new int[] {x + 112 + t * S, y + 146};
        }
        return NOWHERE;
    }

    private int slotAt(double mx, double my) {
        for (int slot = -9; slot <= 40; slot++) {
            int[] p = this.at(slot);
            if (p.length == 2 && mx >= p[0] && mx < p[0] + S && my >= p[1] && my < p[1] + S) {
                return slot;
            }
        }
        return Integer.MIN_VALUE;
    }

    private JsonObject get(int slot) {
        if (slot >= 0) {
            return this.slots[slot];
        }
        int t = -1 - slot;
        return t < this.tray.size() ? this.tray.get(t) : CampaignInventory.EMPTY;
    }

    private void set(int slot, JsonObject entry) {
        if (slot >= 0) {
            this.slots[slot] = entry;
            return;
        }
        int t = -1 - slot;
        if (t < this.tray.size()) {
            this.tray.set(t, entry);
        }
    }

    /** Empty tray places are dropped once a change is done (nothing goes into the tray). */
    private void compactTray() {
        this.tray.removeIf(CampaignInventory::isEmpty);
    }

    @Override
    protected void init() {
        int x = this.left(), y = this.top();
        // The uploaded skin (drag to turn it); the worn armour shows in the slots beside it.
        net.minecraft.client.gui.components.PlayerSkinWidget avatar = this.avatar = new net.minecraft.client.gui.components.PlayerSkinWidget(
                66, 96, Minecraft.getInstance().getEntityModels(), incari.client.unstable.LocalSkin::current);
        avatar.setPosition(x + 11, y + 46);
        this.addRenderableWidget(avatar);
        this.addRenderableWidget(Button.builder(Component.literal("Items"), b -> this.showDocuments = false).bounds(x + 8, y + 18, 60, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal("Documents"), b -> this.showDocuments = true).bounds(x + 72, y + 18, 70, 18).build());
        Button again = Button.builder(Component.literal("Retry"), b -> {
                    this.beforeSlots = this.slots.clone();
                    this.beforeTray = new ArrayList<>(this.tray);
                    this.commit();
                    this.beforeSlots = new JsonObject[0];
                    this.beforeTray = List.of();
                })
                .bounds(x + 8, y + H - 26, 50, 18)
                .build();
        again.visible = false;
        this.retry = this.addRenderableWidget(again);
        this.addRenderableWidget(Button.builder(Component.literal("Export"), b -> this.export()).bounds(x + 62, y + H - 26, 50, 18).build());
        this.addRenderableWidget(Button.builder(Component.literal("Done"), b -> this.onClose()).bounds(x + W - 78, y + H - 26, 70, 18).build());
    }

    private void export() {
        try {
            if (Files.isRegularFile(this.file)) {
                Minecraft.getInstance().keyboardHandler.setClipboard(Files.readString(this.file, StandardCharsets.UTF_8));
                this.setStatus("The campaign was copied to the clipboard", 0xFF7CF0A2);
            }
        } catch (Exception e) {
            this.setStatus("Export failed", 0xFFFF857B);
        }
    }

    // Moves.

    private boolean editable() {
        return this.writable && !this.preview && !this.showDocuments;
    }

    private void take(int slot, int count) {
        this.beforeSlots = this.slots.clone();
        this.beforeTray = new ArrayList<>(this.tray);
        JsonObject entry = this.get(slot);
        int have = CampaignInventory.count(entry);
        this.carried = CampaignInventory.withCount(entry, count);
        this.set(slot, count >= have ? CampaignInventory.EMPTY : CampaignInventory.withCount(entry, have - count));
    }

    /** Puts {@code count} of the held stack into a slot; false when the slot can't take it. */
    private boolean place(int slot, int count) {
        if (slot < 0 || !CampaignInventory.fits(this.carried, slot)) {
            return false; // nothing goes into the tray
        }
        JsonObject there = this.get(slot);
        int held = CampaignInventory.count(this.carried);
        if (CampaignInventory.isEmpty(there)) {
            int moved = Math.min(count, Math.min(held, CampaignInventory.maxStack(this.carried)));
            this.set(slot, CampaignInventory.withCount(this.carried, moved));
            this.carried = held - moved > 0 ? CampaignInventory.withCount(this.carried, held - moved) : CampaignInventory.EMPTY;
            return true;
        }
        if (CampaignInventory.sameKind(there, this.carried)) {
            int room = CampaignInventory.maxStack(there) - CampaignInventory.count(there);
            int moved = Math.min(room, Math.min(count, held));
            if (moved <= 0) {
                return false;
            }
            this.set(slot, CampaignInventory.withCount(there, CampaignInventory.count(there) + moved));
            this.carried = held - moved > 0 ? CampaignInventory.withCount(this.carried, held - moved) : CampaignInventory.EMPTY;
            return true;
        }
        if (count < held || !CampaignInventory.fits(this.carried, slot)) {
            return false;
        }
        // A swap: the slot's stack into the hand, if the hand's could have come from there.
        this.set(slot, this.carried);
        this.carried = there;
        return true;
    }

    /** Puts a held stack back as it was before it was taken. */
    private void cancel() {
        if (this.beforeSlots.length > 0) {
            this.slots = this.beforeSlots;
            this.tray = new ArrayList<>(this.beforeTray);
        }
        this.carried = CampaignInventory.EMPTY;
        this.beforeSlots = new JsonObject[0];
        this.beforeTray = List.of();
    }

    /** The hand is empty again: the change is done, checked and written. */
    private void settle() {
        if (CampaignInventory.isEmpty(this.carried) && this.beforeSlots.length > 0) {
            this.compactTray();
            List<JsonObject> trayBefore = new ArrayList<>(this.beforeTray);
            trayBefore.removeIf(CampaignInventory::isEmpty);
            this.beforeTray = trayBefore;
            this.commit();
            this.beforeSlots = new JsonObject[0];
            this.beforeTray = List.of();
        }
    }

    /** Shift-click: across (hotbar and grid), armour to where it's worn, the tray into the inventory. */
    private void quickMove(int slot) {
        JsonObject entry = this.get(slot);
        if (CampaignInventory.isEmpty(entry)) {
            return;
        }
        this.take(slot, CampaignInventory.count(entry));
        List<Integer> targets = new ArrayList<>();
        JsonObject view = this.carried.getAsJsonObject("view");
        String wear = view.has("wear") ? view.get("wear").getAsString() : "";
        if (slot < 36 && slot >= 0 && !wear.isEmpty()) {
            int armour = switch (wear) {
                case "feet" -> 36;
                case "legs" -> 37;
                case "chest" -> 38;
                default -> 39;
            };
            if (CampaignInventory.isEmpty(this.slots[armour])) {
                targets.add(armour);
            }
        }
        if (slot >= 0 && slot < 9) {
            for (int i = 9; i < 36; i++) {
                targets.add(i);
            }
        } else if (slot >= 9 && slot < 36) {
            for (int i = 0; i < 9; i++) {
                targets.add(i);
            }
        } else {
            for (int i = 9; i < 36; i++) {
                targets.add(i);
            }
            for (int i = 0; i < 9; i++) {
                targets.add(i);
            }
        }
        // Stacks of the same kind first, then empty places.
        for (int pass = 0; pass < 2 && !CampaignInventory.isEmpty(this.carried); pass++) {
            for (int target : targets) {
                JsonObject there = this.slots[target];
                boolean match = pass == 0 ? !CampaignInventory.isEmpty(there) && CampaignInventory.sameKind(there, this.carried)
                        : CampaignInventory.isEmpty(there);
                if (match && target != slot) {
                    this.place(target, CampaignInventory.count(this.carried));
                }
                if (CampaignInventory.isEmpty(this.carried)) {
                    break;
                }
            }
        }
        if (!CampaignInventory.isEmpty(this.carried)) {
            // What's left goes back where it came from.
            JsonObject back = this.get(slot);
            int rest = CampaignInventory.count(this.carried) + (CampaignInventory.isEmpty(back) ? 0 : CampaignInventory.count(back));
            this.set(slot, CampaignInventory.withCount(this.carried, rest));
            this.carried = CampaignInventory.EMPTY;
        }
        this.settle();
    }

    @Override
    public boolean mouseClicked(final MouseButtonEvent event, final boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        int slot = this.slotAt(event.x(), event.y());
        if (!this.editable() || slot == Integer.MIN_VALUE) {
            return false;
        }
        boolean right = event.button() == 1;
        if (CampaignInventory.isEmpty(this.carried)) {
            JsonObject entry = this.get(slot);
            if (CampaignInventory.isEmpty(entry)) {
                return true;
            }
            if (event.hasShiftDown()) {
                this.quickMove(slot);
                return true;
            }
            int have = CampaignInventory.count(entry);
            this.take(slot, right ? (have + 1) / 2 : have);
            this.pressedSlot = slot;
            return true;
        }
        if (!this.place(slot, right ? 1 : CampaignInventory.count(this.carried))) {
            this.setStatus("That can't go there", 0xFFFFD479);
        }
        this.pressedSlot = Integer.MIN_VALUE;
        this.settle();
        return true;
    }

    @Override
    public boolean mouseReleased(final MouseButtonEvent event) {
        boolean handled = super.mouseReleased(event);
        if (CampaignInventory.isEmpty(this.carried) || this.pressedSlot == Integer.MIN_VALUE) {
            return handled;
        }
        int slot = this.slotAt(event.x(), event.y());
        if (slot == this.pressedSlot) {
            // A click: the stack stays in hand until placed.
            this.pressedSlot = Integer.MIN_VALUE;
            return true;
        }
        this.pressedSlot = Integer.MIN_VALUE;
        // A drag: let go on a slot places it there; anywhere else puts it back.
        if (slot == Integer.MIN_VALUE || !this.place(slot, CampaignInventory.count(this.carried)) || !CampaignInventory.isEmpty(this.carried)) {
            this.cancel();
            return true;
        }
        this.settle();
        return true;
    }

    @Override
    public boolean keyPressed(final KeyEvent event) {
        if (event.isEscape()) {
            if (!CampaignInventory.isEmpty(this.carried)) {
                this.cancel();
                return true;
            }
            this.onClose();
            return true;
        }
        int key = event.key();
        if (this.editable() && key >= 49 && key <= 57 && CampaignInventory.isEmpty(this.carried)) {
            // 1-9 over a slot: swap with that hotbar place.
            Minecraft minecraft = Minecraft.getInstance();
            double scale = (double) minecraft.getWindow().getGuiScaledWidth() / minecraft.getWindow().getScreenWidth();
            int slot = this.slotAt(minecraft.mouseHandler.xpos() * scale, minecraft.mouseHandler.ypos() * scale);
            int hotbar = key - 49;
            if (slot != Integer.MIN_VALUE && slot != hotbar) {
                JsonObject a = this.get(slot), b = this.slots[hotbar];
                if (CampaignInventory.fits(b, slot) && (slot >= 0 || CampaignInventory.isEmpty(b))) {
                    this.beforeSlots = this.slots.clone();
                    this.beforeTray = new ArrayList<>(this.tray);
                    this.set(slot, b);
                    this.slots[hotbar] = a;
                    this.settle();
                }
            }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void tick() {
        if (!Minecraft.getInstance().isWindowActive() && !CampaignInventory.isEmpty(this.carried)) {
            this.cancel(); // focus lost mid-move
        }
    }

    @Override
    public void onClose() {
        this.cancel();
        Minecraft.getInstance().gui.setScreen(this.parent);
    }

    // Drawing.

    @Override
    public void extractRenderState(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {
        net.minecraft.client.gui.components.PlayerSkinWidget skin = this.avatar;
        if (skin != null) {
            skin.visible = !this.showDocuments;
        }
        super.extractRenderState(graphics, mouseX, mouseY, a);
        int x = this.left(), y = this.top();
        graphics.text(this.font, this.preview ? "Inventory \u00B7 preview" : "Inventory", x + 8, y + 6, 0xFFFFFFFF);
        if (this.showDocuments) {
            this.drawDocuments(graphics, x, y);
        } else {
            this.drawItems(graphics, x, y, mouseX, mouseY);
        }
        // The save state, on its own line above the buttons.
        var lines = this.font.split(Component.literal(this.status), W - 20);
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            graphics.text(this.font, lines.get(i), x + 10, y + H - 48 + i * 10, this.statusColor);
        }
    }

    @Override
    public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {
        super.extractBackground(graphics, mouseX, mouseY, a);
        int x = this.left(), y = this.top();
        graphics.fill(x - 2, y - 2, x + W + 2, y + H + 2, 0xFF05060B);
        graphics.fill(x, y, x + W, y + H, 0xF0141A26);
        graphics.outline(x + 2, y + 2, W - 4, H - 4, 0xFFFFD479);
        if (!this.showDocuments) {
            graphics.fill(x + 8, y + 44, x + 80, y + 144, 0xFF0B0F18); // under the skin
        }
    }

    private void drawItems(GuiGraphicsExtractor graphics, int x, int y, int mouseX, int mouseY) {
        graphics.text(this.font, "Supplies", x + 112, y + 37, 0xFFD3DBE4);
        for (int slot = -9; slot <= 40; slot++) {
            int[] p = this.at(slot);
            if (p.length != 2) {
                continue;
            }
            boolean chosen = slot == this.selected;
            graphics.fill(p[0], p[1], p[0] + S, p[1] + S, chosen ? 0xFFFFD479 : 0xFF373B46);
            graphics.fill(p[0] + 1, p[1] + 1, p[0] + S - 1, p[1] + S - 1, 0xFF8B8B8B);
            JsonObject entry = this.get(slot);
            if (!CampaignInventory.isEmpty(entry)) {
                this.drawEntry(graphics, entry, p[0] + 1, p[1] + 1);
            } else if (slot >= 36) {
                // The armour and offhand places, marked when empty.
                String[] marks = {"F", "L", "C", "H", "O"};
                graphics.centeredText(this.font, marks[slot - 36], p[0] + 9, p[1] + 5, 0xFF5A5F6A);
            }
            if (mouseX >= p[0] && mouseX < p[0] + S && mouseY >= p[1] && mouseY < p[1] + S) {
                graphics.fill(p[0] + 1, p[1] + 1, p[0] + S - 1, p[1] + S - 1, 0x80FFFFFF);
                if (!CampaignInventory.isEmpty(entry) && CampaignInventory.isEmpty(this.carried)) {
                    graphics.setComponentTooltipForNextFrame(this.font, this.tooltip(entry), mouseX, mouseY);
                }
            }
        }
        if (!this.tray.isEmpty()) {
            graphics.text(this.font, "Supplies tray \u00B7 move these into your inventory", x + 112, y + 134, 0xFFFFD479);
        }
        if (!CampaignInventory.isEmpty(this.carried)) {
            this.drawEntry(graphics, this.carried, mouseX - 8, mouseY - 8);
        }
    }

    /**
     * An item from its view, drawn from the item and block textures: no item stack is made, as the
     * main menu has no world's data for one (its components aren't bound until a world loads).
     */
    private void drawEntry(GuiGraphicsExtractor graphics, JsonObject entry, int x, int y) {
        JsonObject view = entry.getAsJsonObject("view");
        Identifier id = Identifier.parse(view.get("id").getAsString());
        TextureAtlasSprite sprite = sprite(id);
        if (sprite != null) {
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, 16, 16);
        } else {
            graphics.fill(x + 2, y + 2, x + 14, y + 14, 0xFF4A5060);
            graphics.centeredText(this.font, id.getPath().substring(0, 1).toUpperCase(java.util.Locale.ROOT), x + 8, y + 4, 0xFFFFFFFF);
        }
        if (view.has("glint") && view.get("glint").getAsBoolean()) {
            graphics.fill(x, y, x + 16, y + 16, 0x337A3CFF);
        }
        if (view.has("maxDamage") && view.get("damage").getAsInt() > 0) {
            int max = Math.max(1, view.get("maxDamage").getAsInt());
            float left = 1.0F - view.get("damage").getAsInt() / (float) max;
            int width = Math.round(13.0F * left);
            int color = 0xFF000000 | net.minecraft.util.Mth.hsvToRgb(left / 3.0F, 1.0F, 1.0F);
            graphics.fill(x + 2, y + 13, x + 15, y + 15, 0xFF000000);
            graphics.fill(x + 2, y + 13, x + 2 + width, y + 14, color);
        }
        int count = view.get("count").getAsInt();
        if (count > 1) {
            String text = String.valueOf(count);
            graphics.text(this.font, text, x + 17 - this.font.width(text), y + 9, 0xFFFFFFFF, true);
        }
    }

    /** The item's texture, else its block's; null when neither is there (a model drawn another way). */
    private static @Nullable TextureAtlasSprite sprite(Identifier id) {
        net.minecraft.client.resources.model.sprite.AtlasManager atlases = Minecraft.getInstance().getAtlasManager();
        String path = id.getPath().equals("shield") ? "shield_base" : id.getPath();
        for (Identifier[] look : new Identifier[][] {
            {net.minecraft.data.AtlasIds.ITEMS, id.withPath("item/" + path)},
            {net.minecraft.data.AtlasIds.BLOCKS, id.withPath("block/" + path)},
        }) {
            try {
                TextureAtlasSprite found = atlases.getAtlasOrThrow(look[0]).getSprite(look[1]);
                if (found.contents().name().equals(look[1])) {
                    return found;
                }
            } catch (RuntimeException e) {
                // no such atlas: try the next
            }
        }
        return null;
    }

    private List<Component> tooltip(JsonObject entry) {
        JsonObject view = entry.getAsJsonObject("view");
        List<Component> lines = new ArrayList<>();
        if (view.has("name")) {
            lines.add(Component.literal(view.get("name").getAsString()).withStyle(net.minecraft.ChatFormatting.ITALIC));
        } else {
            Identifier id = Identifier.parse(view.get("id").getAsString());
            lines.add(Component.translatable(BuiltInRegistries.ITEM.getValue(id).getDescriptionId()));
        }
        if (view.has("lines")) {
            for (JsonElement line : view.getAsJsonArray("lines")) {
                lines.add(Component.literal(line.getAsString()).withStyle(net.minecraft.ChatFormatting.GRAY));
            }
        }
        if (view.has("maxDamage")) {
            int max = view.get("maxDamage").getAsInt();
            lines.add(Component.literal("Durability: " + (max - view.get("damage").getAsInt()) + " / " + max)
                    .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        }
        return lines;
    }

    @Override
    public boolean mouseScrolled(final double mx, final double my, final double scrollX, final double scrollY) {
        if (this.showDocuments) {
            int room = H - 52 - 44;
            this.docScroll = Math.max(0, Math.min(Math.max(0, this.docHeight - room), this.docScroll - (int) (scrollY * 12)));
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    private void drawDocuments(GuiGraphicsExtractor graphics, int x, int y) {
        if (this.documents.isEmpty()) {
            graphics.text(this.font, "No documents found yet.", x + 12, y + 48, 0xFFD3DBE4);
            return;
        }
        // Scrolls within the panel (the wheel), above the save line.
        graphics.enableScissor(x + 6, y + 42, x + W - 6, y + H - 52);
        int top = y + 44 - this.docScroll;
        int row = top;
        for (String[] doc : this.documents) {
            graphics.text(this.font, doc[0], x + 12, row, 0xFFFFD479);
            row += 11;
            for (var line : this.font.split(Component.literal(doc[1]), W - 28)) {
                graphics.text(this.font, line, x + 12, row, 0xFFFFFFFF);
                row += 10;
            }
            row += 6;
        }
        graphics.disableScissor();
        this.docHeight = row - top;
        if (this.docHeight > H - 96) {
            graphics.text(this.font, "Scroll for more", x + W - 10 - this.font.width("Scroll for more"), y + H - 62, 0xFF8B93A1);
        }
    }

    /**
     * The browser check's moves (the page's developer hook, never a menu): {@code inv click N},
     * {@code inv right N}, {@code inv shift N}, {@code inv key N K} (1-9 over slot N),
     * {@code inv drag A B}, {@code inv docs}; tray places are -1, -2...
     */
    public void dev(String command) {
        String[] part = command.trim().split(" ", -1);
        try {
            switch (part[1]) {
                case "click", "right", "shift" -> {
                    int[] p = this.at(Integer.parseInt(part[2]));
                    if (p.length == 2) {
                        int button = part[1].equals("right") ? 1 : 0;
                        int modifiers = part[1].equals("shift") ? 1 : 0;
                        MouseButtonEvent event = new MouseButtonEvent(p[0] + 9, p[1] + 9,
                                new net.minecraft.client.input.MouseButtonInfo(button, modifiers));
                        this.mouseClicked(event, false);
                        this.mouseReleased(event);
                    }
                }
                case "drag" -> {
                    int[] from = this.at(Integer.parseInt(part[2])), to = this.at(Integer.parseInt(part[3]));
                    if (from.length == 2 && to.length == 2) {
                        this.mouseClicked(new MouseButtonEvent(from[0] + 9, from[1] + 9, new net.minecraft.client.input.MouseButtonInfo(0, 0)), false);
                        this.mouseReleased(new MouseButtonEvent(to[0] + 9, to[1] + 9, new net.minecraft.client.input.MouseButtonInfo(0, 0)));
                    }
                }
                case "key" -> {
                    int slot = Integer.parseInt(part[2]);
                    int hotbar = Integer.parseInt(part[3]) - 1;
                    JsonObject a = this.get(slot), b = this.slots[hotbar];
                    if (this.editable() && CampaignInventory.fits(b, slot) && (slot >= 0 || CampaignInventory.isEmpty(b))) {
                        this.beforeSlots = this.slots.clone();
                        this.beforeTray = new ArrayList<>(this.tray);
                        this.set(slot, b);
                        this.slots[hotbar] = a;
                        this.settle();
                    }
                }
                case "escape" -> this.cancel();
                case "docs" -> this.showDocuments = true;
                case "items" -> this.showDocuments = false;
                default -> {}
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[Unstable] Inventory check command failed: {}", command, e);
        }
        LOGGER.info("[Unstable] Inventory after '{}': {} | hand {}", command, this.describe(),
                CampaignInventory.isEmpty(this.carried) ? "empty" : this.carried.getAsJsonObject("view").get("id").getAsString());
    }

    /** For the browser check: the slots as id x count, as the HUD's {@code inv} lists them. */
    public String describe() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < CampaignInventory.SLOTS; i++) {
            if (!CampaignInventory.isEmpty(this.slots[i])) {
                JsonObject view = this.slots[i].getAsJsonObject("view");
                out.append(i).append('=').append(view.get("id").getAsString().replace("minecraft:", ""))
                        .append('x').append(view.get("count").getAsInt()).append(' ');
            }
        }
        out.append("tray=").append(this.tray.size()).append(" rev=").append(this.revision);
        return out.toString().trim();
    }
}
