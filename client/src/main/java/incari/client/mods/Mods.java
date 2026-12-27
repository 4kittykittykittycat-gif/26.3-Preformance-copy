package incari.client.mods;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import incari.client.mission.PauseMenuScreen;
import incari.client.unstable.MenuBridge;
import incari.client.unstable.Unstable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The mods: small changes to how the game looks and what it shows, each off or on, all kept in
 * {@code unstable-mods.json}. The game asks here from its own hooks; a mod that's off changes nothing. Right Shift
 * opens the menu ({@link ModsScreen}), which leads to the HUD editor ({@link HudEditorScreen}). Client thread only.
 */
public final class Mods {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final List<Mod> ALL = new ArrayList<>();
    /** What's drawn over the game, in the order it's drawn. */
    static final List<Piece> PIECES = new ArrayList<>();

    private static boolean loaded, unsaved;
    private static long changedAt;

    // Combat

    private static final Mod HIT_COLOR = mod("hit_color", "Hit Color", Mod.Tab.COMBAT, false, "The color anyone hit flashes in.");
    private static final Mod.Option HIT_SHADE = HIT_COLOR.choice("color", "Color", 2, Look.COLORS);
    private static final Mod.Option HIT_STRENGTH = HIT_COLOR.slider("strength", "Strength", 10, 90, 5, "%", 45);

    private static final Mod COMBO = mod("combo", "Combo Counter", Mod.Tab.COMBAT, false, "Counts your hits in a row. Getting hit starts it over.");
    private static final Mod HIT_DISTANCE = mod("hit_distance", "Hit Distance", Mod.Tab.COMBAT, false, "How far away your last hit landed.");

    private static final Mod POP_SIZE = mod("pop_size", "Totem Pop Size", Mod.Tab.COMBAT, false, "How big a totem gets on your screen when it pops.");
    private static final Mod.Option POP_SCALE = POP_SIZE.slider("size", "Size", 10, 150, 5, "%", 40);

    private static final Mod CROSSHAIR = mod("crosshair", "Dynamic Crosshair", Mod.Tab.COMBAT, false, "Opens up as you move, and lights up on someone you can hit.");
    private static final Mod.Option CROSS_COLOR = CROSSHAIR.choice("color", "Color", 0, Look.COLORS);
    private static final Mod.Option CROSS_HIT = CROSSHAIR.choice("target", "On a target", 1, Look.COLORS);
    private static final Mod.Option CROSS_LENGTH = CROSSHAIR.slider("length", "Length", 2, 8, 1, "", 4);
    private static final Mod.Option CROSS_GAP = CROSSHAIR.slider("gap", "Gap", 0, 6, 1, "", 2);
    private static final Mod.Option CROSS_DOT = CROSSHAIR.flag("dot", "Dot in the middle", false);
    private static final Mod.Option CROSS_MOVES = CROSSHAIR.flag("moves", "Opens as you move", true);

    // HUD

    private static final Mod KEYS = mod("keystrokes", "Keystrokes", Mod.Tab.HUD, false, "Shows the keys and mouse buttons you're pressing.");
    private static final Mod CPS = mod("cps", "CPS", Mod.Tab.HUD, false, "How many times a second you're clicking.");
    private static final Mod FPS = mod("fps", "FPS", Mod.Tab.HUD, false, "How many frames a second the game is running at.");
    private static final Mod COORDS = mod("coords", "Coordinates", Mod.Tab.HUD, false, "Where you are in the world.");
    private static final Mod.Option COORDS_FACING = COORDS.flag("facing", "Way you're facing", true);
    private static final Mod CLOCK = mod("clock", "Clock", Mod.Tab.HUD, false, "The time where you are.");
    private static final Mod.Option CLOCK_24 = CLOCK.flag("day", "24 hour clock", false);
    private static final Mod STOPWATCH = mod("stopwatch", "Speedrun Timer", Mod.Tab.HUD, false, "Counts the time you've played. It stops while the game's paused.");
    private static final Mod SPEED = mod("speed", "Speed Display", Mod.Tab.HUD, false, "How fast you're moving, in blocks a second.");

    // Player

    private static final Mod ARMOR = mod("armor", "Armor HUD", Mod.Tab.PLAYER, true, "What you're wearing, in slots beside your hotbar.");
    private static final Mod TOTEMS = mod("totems", "Totem Counter", Mod.Tab.PLAYER, true, "How many totems you have left.");
    private static final Mod ITEMS = mod("items", "Item Counter", Mod.Tab.PLAYER, false, "How many you have of what you're holding.");
    private static final Mod POTIONS = mod("potions", "Potion Status", Mod.Tab.PLAYER, false, "Your effects by name, with the time they have left.");
    private static final Mod SATURATION = mod("saturation", "Saturation", Mod.Tab.PLAYER, false, "A gold line over your food: how long until you get hungry.");
    private static final Mod SPRINT = mod("sprint", "Toggle Sprint", Mod.Tab.PLAYER, true, "Tap sprint once to keep sprinting, tap it again to stop. Holding it still works.");
    private static final Mod.Option SPRINT_SHOWN = SPRINT.flag("shown", "Show on screen", true);

    // Visuals

    private static final Mod LOW_FIRE = mod("low_fire", "Low Fire", Mod.Tab.VISUALS, false, "Keeps the flames low on your screen when you're burning.");
    private static final Mod.Option FIRE_HEIGHT = LOW_FIRE.slider("height", "Height", 0, 100, 5, "%", 40);
    private static final Mod ITEM_SIZE = mod("item_size", "Item Size", Mod.Tab.VISUALS, false, "How big the things in your hands look.");
    private static final Mod.Option MAIN_SIZE = ITEM_SIZE.slider("main", "Main hand", 40, 150, 5, "%", 80);
    private static final Mod.Option OFF_SIZE = ITEM_SIZE.slider("off", "Off hand", 40, 150, 5, "%", 80);
    private static final Mod HOTBAR = mod("hotbar", "Smooth Hotbar", Mod.Tab.VISUALS, true, "The box on your hotbar slides instead of jumping.");
    private static final Mod.Option HOTBAR_SPEED = HOTBAR.slider("speed", "Speed", 1, 10, 1, "", 7);
    private static final Mod OUTLINE = mod("outline", "Block Outline", Mod.Tab.VISUALS, false, "The line around the block you're looking at.");
    private static final Mod.Option OUTLINE_COLOR = OUTLINE.choice("color", "Color", 1, Look.COLORS);
    private static final Mod.Option OUTLINE_WIDTH = OUTLINE.slider("width", "Thickness", 50, 400, 25, "%", 150);
    private static final Mod PARTICLES = mod("particles", "Particles", Mod.Tab.VISUALS, false, "Fewer particles: a clearer screen in big fights.");
    private static final Mod.Option PARTICLE_PART = PARTICLES.slider("amount", "Amount", 0, 100, 5, "%", 40);
    private static final Mod NO_BOSS_BAR = mod("boss_bar", "Hide Boss Bar", Mod.Tab.VISUALS, false, "Takes the bar off the top of the screen.");
    private static final Mod BRIGHT = mod("fullbright", "Fullbright", Mod.Tab.VISUALS, false, "Everything lit up, even at night and deep in a cave.");

    private Mods() {}

    private static Mod mod(String id, String name, Mod.Tab tab, boolean first, String about) {
        Mod mod = new Mod(id, name, tab, first, about);
        ALL.add(mod);
        return mod;
    }

    private interface Words {
        String of(Minecraft minecraft, LocalPlayer player);
    }

    private static void line(Mod mod, int sideX, int sideY, double offX, double offY, String sample, Words words) {
        new Pieces.Line(mod, sideX, sideY, offX, offY) {
            @Override
            String words(Minecraft minecraft, LocalPlayer player) {
                return words.of(minecraft, player);
            }

            @Override
            String sample() {
                return sample;
            }
        };
    }

    // The numbers behind them.

    private static final long[][] CLICKED = new long[2][64];
    private static final int[] CLICK_AT = new int[2];
    private static double speed;
    private static @Nullable Vec3 stood;
    private static int combo;
    private static long comboAt;
    private static int struck = -1;
    private static long struckAt;
    private static double struckFar, hitFar;
    private static long hitShownUntil;
    private static long playedTicks;
    private static int unkept;
    private static boolean sprinting, sprintDown, sprintBefore;
    private static long sprintAt;
    private static double slot = -1;
    private static long slotAt;
    private static double spread;
    private static long spreadAt;
    private static int hitTint;

    static {
        new Pieces.Keys(KEYS);
        line(FPS, 0, 1, 4, -38, "120 FPS", (m, p) -> m.getFps() + " FPS");
        line(CPS, 0, 1, 4, -22, "8 | 3 CPS", (m, p) -> clicks(0) + " | " + clicks(1) + " CPS");
        line(SPEED, 0, 1, 4, -6, "5.61 blocks/s", (m, p) -> fixed(speed, 2) + " blocks/s");
        line(COORDS, 0, 1, 4, 10, "128, 64, -256 N", (m, p) -> p.getBlockX() + ", " + p.getBlockY() + ", " + p.getBlockZ()
                + (COORDS_FACING.on() ? " " + p.getDirection().name().charAt(0) : ""));
        line(CLOCK, 0, 1, 4, 26, "4:20 PM", (m, p) -> clock());
        line(STOPWATCH, 0, 1, 4, 42, "12:34.5", (m, p) -> played());
        STOPWATCH.button("restart", "Start over from 0:00", () -> {
            playedTicks = 0;
            changed();
        });
        line(COMBO, 1, 1, 0, 26, "5 combo", (m, p) -> combo > 0 ? combo + (combo == 1 ? " hit" : " combo") : "");
        line(HIT_DISTANCE, 1, 1, 0, 42, "2.94 blocks", (m, p) -> hitShownUntil > Util.getMillis() ? fixed(hitFar, 2) + " blocks" : "");
        new Pieces.Armor(ARMOR);
        new Pieces.Count(TOTEMS, true, 1, 2, 197, -3);
        new Pieces.Count(ITEMS, false, 1, 2, -140, -22);
        new Pieces.Effects(POTIONS);
        line(SPRINT, 0, 2, 4, -4, "Sprint: On", (m, p) -> SPRINT_SHOWN.on() ? sprinting ? "Sprint: On" : "Sprint: Off" : "");
        for (Mod mod : ALL) {
            if (mod.piece != null) {
                PIECES.add(mod.piece);
            }
        }
    }

    static String fixed(double value, int places) {
        long times = places == 1 ? 10 : 100;
        long whole = Math.round(Math.abs(value) * times);
        String rest = Long.toString(whole % times);
        return (value < 0 && whole > 0 ? "-" : "") + whole / times + "." + "0".repeat(places - rest.length()) + rest;
    }

    /** Hook ({@code MouseHandler.onButton}): a mouse button pressed in the game, 1 the left, 3 the right. */
    public static void clicked(int button) {
        int which = button == 1 ? 0 : button == 3 ? 1 : -1;
        if (which >= 0) {
            CLICKED[which][CLICK_AT[which]++ & 63] = Util.getMillis();
        }
    }

    private static int clicks(int which) {
        long since = Util.getMillis() - 1000;
        int n = 0;
        for (long at : CLICKED[which]) {
            n += at > since ? 1 : 0;
        }
        return n;
    }

    private static String clock() {
        MenuBridge bridge = Unstable.bridge();
        int minutes = bridge == null ? 0 : Math.floorMod(bridge.minutes(), 1440);
        int hour = minutes / 60;
        String rest = (minutes % 60 < 10 ? ":0" : ":") + minutes % 60;
        return CLOCK_24.on() ? hour + rest : (hour % 12 == 0 ? 12 : hour % 12) + rest + (hour < 12 ? " AM" : " PM");
    }

    private static String played() {
        long tenths = playedTicks / 2;
        long s = tenths / 10, m = s / 60, h = m / 60;
        return (h > 0 ? h + ":" + (m % 60 < 10 ? "0" : "") : "") + m % 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60 + "." + tenths % 10;
    }

    // Hooks.

    /** Hook ({@code KeyboardHandler.keyPress}): a key pressed with no screen open; true if it opened the menu. */
    public static boolean open(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null || minecraft.gui.overlay() != null || minecraft.gui.hud.isHidden()) {
            return false; // no menu over a scene
        }
        for (KeyMapping key : minecraft.options.keyMappings) {
            if (key.saveString().equals("key.keyboard.right.shift")) {
                return false; // it's one of the player's own controls
            }
        }
        minecraft.gui.setScreen(new ModsScreen(null));
        return true;
    }

    /** The menu from the pause menu or the main menu, which it goes back to. */
    public static void open(Minecraft minecraft, @Nullable Screen from) {
        minecraft.gui.setScreen(new ModsScreen(from instanceof PauseMenuScreen ? new PauseMenuScreen() : from));
        LOGGER.info("[Unstable] Mods opened: {}", describe());
    }

    /** Whether the menu is up, and the page's own HUD should make way for it. */
    public static boolean covering(Minecraft minecraft) {
        return minecraft.gui.screen() instanceof ModsScreen;
    }

    static String describe() {
        StringBuilder on = new StringBuilder();
        for (Mod mod : ALL) {
            if (mod.on) {
                on.append(on.isEmpty() ? "" : ",").append(mod.id);
            }
        }
        return on.toString();
    }

    /** Once a client tick. */
    public static void tick(Minecraft minecraft) {
        load();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) {
            stood = null;
            speed = 0;
            combo = 0;
            sprinting = false;
        } else if (!minecraft.isPaused()) {
            Vec3 at = player.position();
            double moved = stood == null ? 0 : Math.hypot(at.x - stood.x, at.z - stood.z) * 20;
            speed = moved > 200 ? 0 : speed + (moved - speed) * 0.5;
            if (speed < 0.05) {
                speed = 0;
            }
            stood = at;
            if (combo > 0 && Util.getMillis() - comboAt > 3000) {
                combo = 0;
            }
            if (STOPWATCH.on) {
                playedTicks++;
                if (++unkept >= 1200) {
                    changed();
                }
            }
        } else if (unkept > 0) {
            changed();
        }
        if (unsaved && Util.getMillis() - changedAt > 1500) {
            save();
        }
    }

    /** Hook ({@code Hud.extractRenderState}): what the mods put on the screen, over the game's own HUD. */
    public static void draw(GuiGraphicsExtractor graphics, Minecraft minecraft) {
        load();
        if (minecraft.gui.screen() instanceof HudEditorScreen || minecraft.player == null) {
            return;
        }
        if (minecraft.getDebugOverlay().showDebugScreen()) {
            return;
        }
        for (Piece piece : PIECES) {
            if (piece.mod.on && piece.measure(minecraft, minecraft.font, false)) {
                piece.render(graphics, minecraft, minecraft.font, false);
            }
        }
    }

    /** Hook ({@code MultiPlayerGameMode.attack}): someone attacked. */
    public static void attacked(Entity target, LocalPlayer player) {
        Vec3 eye = player.getEyePosition();
        AABB box = target.getBoundingBox();
        double x = Math.max(0, Math.max(box.minX - eye.x, eye.x - box.maxX));
        double y = Math.max(0, Math.max(box.minY - eye.y, eye.y - box.maxY));
        double z = Math.max(0, Math.max(box.minZ - eye.z, eye.z - box.maxZ));
        struck = target.getId();
        struckAt = Util.getMillis();
        struckFar = Math.sqrt(x * x + y * y + z * z);
    }

    /** Hook ({@code ClientPacketListener.handleDamageEvent}): someone was hurt. */
    public static void hurt(Entity hurt, DamageSource source, Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }
        long now = Util.getMillis();
        if (hurt == player) {
            if (source.getEntity() instanceof LivingEntity by && by != player) {
                combo = 0;
            }
        } else if (hurt.getId() == struck && now - struckAt < 1000 && source.getEntity() == player) {
            combo++;
            comboAt = now;
            hitFar = struckFar;
            hitShownUntil = now + 4000;
            struck = -1;
        }
    }

    /**
     * Hook ({@code KeyboardInput.tick}): whether to sprint. A tap turns it on or off; held, it's on until it's let go.
     */
    public static boolean sprint(KeyMapping key, boolean gameToggles) {
        boolean down = key.isDown(), tapped = false;
        while (key.consumeClick()) {
            tapped = true;
        }
        if (!SPRINT.on || gameToggles) {
            sprinting = down;
            sprintDown = down;
            return down;
        }
        long now = Util.getMillis();
        if (down && !sprintDown) {
            sprintBefore = sprinting;
            sprintAt = now;
            sprinting = true;
        } else if (!down && sprintDown) {
            sprinting = now - sprintAt < 300 && !sprintBefore;
        } else if (tapped && !down) {
            sprinting = !sprinting; // pressed and let go between two ticks
        }
        sprintDown = down;
        return sprinting;
    }

    /** Hook ({@code Hud.extractItemHotbar}): how far along the hotbar the box is. */
    public static float slot(int selected) {
        if (!HOTBAR.on) {
            slot = selected;
            return selected * 20;
        }
        long now = Util.getMillis();
        double passed = Math.min(0.1, (now - slotAt) / 1000.0);
        slotAt = now;
        if (slot < 0) {
            slot = selected;
        }
        slot += (selected - slot) * (1 - Math.exp(-passed * HOTBAR_SPEED.value * 5));
        if (Math.abs(selected - slot) < 0.02) {
            slot = selected;
        }
        return (float) (slot * 20);
    }

    /** Hook ({@code HudCache}): whether something on the HUD is sliding, and wants drawing every frame. */
    public static boolean moving(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        return HOTBAR.on && player != null && slot >= 0 && slot != player.getInventory().getSelectedSlot();
    }

    /** Hook ({@code Hud.extractCrosshair}): draws the crosshair; false to leave it to the game. */
    public static boolean crosshair(GuiGraphicsExtractor g, Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (!CROSSHAIR.on || player == null) {
            return false;
        }
        long now = Util.getMillis();
        double passed = Math.min(0.1, (now - spreadAt) / 1000.0);
        spreadAt = now;
        double want = CROSS_MOVES.on() ? Math.min(4, speed * 0.45) + (player.onGround() ? 0 : 1.5) : 0;
        spread += (want - spread) * (1 - Math.exp(-passed * 14));
        boolean target = minecraft.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof LivingEntity one && one.isAlive();
        int color = Look.color((target ? CROSS_HIT : CROSS_COLOR).pick()), dark = 0x90000000;
        // The screen's middle pixel, as the game's own crosshair has it.
        int x = (g.guiWidth() - 15) / 2 + 7, y = (g.guiHeight() - 15) / 2 + 7;
        int gap = (int) Math.round(CROSS_GAP.value + spread) + 1, n = (int) Math.round(CROSS_LENGTH.value);
        bar(g, x - gap - n, y, n, 1, dark, color);
        bar(g, x + gap + 1, y, n, 1, dark, color);
        bar(g, x, y - gap - n, 1, n, dark, color);
        bar(g, x, y + gap + 1, 1, n, dark, color);
        if (CROSS_DOT.on()) {
            bar(g, x, y, 1, 1, dark, color);
        }
        return true;
    }

    private static void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, int dark, int color) {
        g.fill(x, y, x + w + (h > w ? 1 : 0), y + h + (w >= h ? 1 : 0), dark);
        g.fill(x, y, x + w, y + h, color);
    }

    /** Hook ({@code Hud.extractFood}): the saturation line over the food. */
    public static void saturation(GuiGraphicsExtractor g, float saturation, int y, int right) {
        if (SATURATION.on) {
            int w = (int) Math.round(Math.clamp(saturation / 20.0, 0.0, 1.0) * 80);
            g.fill(right - 81, y - 1, right, y, 0x90000000);
            g.fill(right - w, y - 1, right, y, 0xFFFFC83D);
        }
    }

    /** Hook ({@code Hud.extractEffects}): whether Potion Status shows the effects instead. */
    public static boolean effects() {
        return POTIONS.on;
    }

    /** Hook ({@code BossHealthOverlay}): whether the bar's hidden. */
    public static boolean noBossBar() {
        return NO_BOSS_BAR.on;
    }

    /** Hook ({@code LightmapRenderStateExtractor}): whether everything's lit. */
    public static boolean bright() {
        return BRIGHT.on;
    }

    /** Hook ({@code ScreenEffectRenderer}): how much further down the flames are. */
    public static float fireDrop() {
        return LOW_FIRE.on ? (float) (1 - FIRE_HEIGHT.value / 100) * 0.42F : 0;
    }

    /** Hook ({@code ScreenEffectRenderer}): how big a popped totem is. */
    public static float popSize() {
        return POP_SIZE.on ? (float) POP_SCALE.value / 100 : 1;
    }

    /** Hook ({@code FirstPersonHandsAndItemsRenderer}): how big what's held is. */
    public static float itemSize(boolean main) {
        return ITEM_SIZE.on ? (float) (main ? MAIN_SIZE : OFF_SIZE).value / 100 : 1;
    }

    /** Hook ({@code GameRenderer}): whether the block outline's wanted everywhere. */
    public static boolean outlined() {
        return OUTLINE.on;
    }

    /** Hook ({@code LevelRenderer}): the block outline's color, {@code game} the game's own. */
    public static int outline(int game) {
        return OUTLINE.on ? Look.color(OUTLINE_COLOR.pick()) : game;
    }

    /** Hook ({@code LevelRenderer}): the block outline's width. */
    public static float outlineWidth(float game) {
        return OUTLINE.on ? game * (float) OUTLINE_WIDTH.value / 100 : game;
    }

    /** Hook ({@code ParticleEngine.createParticle}): whether to leave this one out. */
    public static boolean noParticle(net.minecraft.util.RandomSource random) {
        return PARTICLES.on && random.nextFloat() * 100 >= PARTICLE_PART.value;
    }

    /** Hook ({@code OverlayTexture}): the color a hit flashes in, and how much of what's under it shows. */
    public static int hitTint() {
        if (!HIT_COLOR.on) {
            return 0xB2FF0000;
        }
        int keep = Mth.clamp((int) Math.round((1 - HIT_STRENGTH.value / 100) * 255), 0, 255);
        return keep << 24 | Look.color(HIT_SHADE.pick()) & 0xFFFFFF;
    }

    /** Hook ({@code GameRenderer}): whether the hit color changed since the last time this was asked. */
    public static boolean newTint() {
        int now = hitTint();
        boolean changed = hitTint != now && (hitTint != 0 || now != 0xB2FF0000);
        hitTint = now;
        return changed;
    }

    // Kept.

    private static Path file() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("unstable-mods.json");
    }

    static void changed() {
        unsaved = true;
        unkept = 0;
        changedAt = Util.getMillis();
    }

    static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        try {
            if (Files.isRegularFile(file())) {
                read(JsonParser.parseString(Files.readString(file(), StandardCharsets.UTF_8)).getAsJsonObject());
            }
        } catch (Exception e) {
            LOGGER.warn("Couldn't read the mods' settings: starting them over", e);
        }
    }

    private static double number(JsonObject json, String name, double otherwise) {
        JsonElement found = json.get(name);
        if (found == null || !found.isJsonPrimitive() || !found.getAsJsonPrimitive().isNumber()) {
            return otherwise;
        }
        double value = found.getAsDouble();
        return Double.isFinite(value) ? value : otherwise;
    }

    private static void read(JsonObject json) {
        playedTicks = Math.max(0, (long) number(json, "played", 0));
        boolean moved = number(json, "version", 1) < 2;
        for (Mod mod : ALL) {
            if (!(json.get(mod.id) instanceof JsonObject kept)) {
                continue;
            }
            mod.on = number(kept, "on", mod.on ? 1 : 0) > 0;
            for (Mod.Option option : mod.options) {
                option.set(number(kept, "o." + option.id, option.value));
            }
            Piece piece = mod.piece;
            if (moved && (mod == ARMOR || mod == TOTEMS)) {
                continue; // from before they were level with the hotbar
            }
            if (piece != null && kept.get("at") instanceof JsonArray at && at.size() == 5) {
                try {
                    piece.sideX = Math.clamp(at.get(0).getAsInt(), 0, 2);
                    piece.sideY = Math.clamp(at.get(1).getAsInt(), 0, 2);
                    piece.offX = Math.clamp(at.get(2).getAsDouble(), -4000, 4000);
                    piece.offY = Math.clamp(at.get(3).getAsDouble(), -4000, 4000);
                    piece.scale = Math.clamp(at.get(4).getAsDouble(), Piece.SMALLEST, Piece.LARGEST);
                } catch (RuntimeException e) {
                    piece.reset();
                }
            }
        }
    }

    static void save() {
        unsaved = false;
        JsonObject json = new JsonObject();
        json.addProperty("version", 2);
        json.addProperty("played", playedTicks);
        for (Mod mod : ALL) {
            JsonObject kept = new JsonObject();
            kept.addProperty("on", mod.on ? 1 : 0);
            for (Mod.Option option : mod.options) {
                if (option.kind != Mod.Option.Kind.BUTTON) {
                    kept.addProperty("o." + option.id, option.value);
                }
            }
            Piece piece = mod.piece;
            if (piece != null) {
                JsonArray at = new JsonArray();
                at.add(piece.sideX);
                at.add(piece.sideY);
                at.add(piece.offX);
                at.add(piece.offY);
                at.add(piece.scale);
                kept.add("at", at);
            }
            json.add(mod.id, kept);
        }
        try {
            Files.writeString(file(), json.toString(), StandardCharsets.UTF_8);
            LOGGER.info("[Unstable] Mods saved: {}", describe());
        } catch (Exception e) {
            LOGGER.warn("Couldn't keep the mods' settings", e);
        }
    }

    static boolean matches(Mod mod, String search) {
        String words = search.strip().toLowerCase(Locale.ROOT);
        return words.isEmpty() || mod.name.toLowerCase(Locale.ROOT).contains(words) || mod.about.toLowerCase(Locale.ROOT).contains(words);
    }
}
