package incari.client.mods;

import com.google.common.collect.Ordering;
import incari.client.mission.CampaignInventoryScreen;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** What each mod with something on the screen draws there ({@link Piece}). */
final class Pieces {

    private Pieces() {}

    /** An item by its texture alone: the main menu has no world's data to make a stack of it with. */
    private static void icon(GuiGraphicsExtractor g, Item item, int x, int y) {
        TextureAtlasSprite sprite = CampaignInventoryScreen.sprite(BuiltInRegistries.ITEM.getKey(item));
        if (sprite != null) {
            g.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, 16, 16);
        }
    }

    /** A line of text on a dark box: most of them. */
    abstract static class Line extends Piece {
        private String text = "";
        private final Mod.Option color, box;

        Line(Mod mod, int sideX, int sideY, double offX, double offY) {
            super(mod, sideX, sideY, offX, offY);
            this.color = mod.choice("color", "Text color", 0, Look.COLORS);
            this.box = mod.flag("box", "Background", true);
        }

        /** What it says now, or "" for nothing. */
        abstract String words(Minecraft minecraft, LocalPlayer player);

        abstract String sample();

        @Override
        boolean measure(Minecraft minecraft, Font font, boolean sample) {
            LocalPlayer player = minecraft.player;
            this.text = sample || player == null ? this.sample() : this.words(minecraft, player);
            this.w = font.width(this.text) + 8;
            this.h = 14;
            return !this.text.isEmpty();
        }

        @Override
        void draw(GuiGraphicsExtractor g, Minecraft minecraft, Font font, boolean sample) {
            if (this.box.on()) {
                g.fill(0, 0, this.w, this.h, Look.BOX);
                g.fill(0, 0, 1, this.h, Look.PINK);
            }
            g.text(font, this.text, 5, 3, Look.color(this.color.pick()), true);
        }
    }

    /** The movement keys, the space bar and the mouse, lit while they're down. */
    static final class Keys extends Piece {
        private final Mod.Option mouse, space, color;

        Keys(Mod mod) {
            super(mod, 2, 2, -4, -34);
            this.mouse = mod.flag("mouse", "Mouse buttons", true);
            this.space = mod.flag("space", "Space bar", true);
            this.color = mod.choice("color", "Lit color", 1, Look.COLORS);
        }

        @Override
        boolean measure(Minecraft minecraft, Font font, boolean sample) {
            this.w = 58;
            this.h = 38 + (this.mouse.on() ? 20 : 0) + (this.space.on() ? 12 : 0);
            return true;
        }

        private void key(GuiGraphicsExtractor g, Font font, String name, int x, int y, int w, int h, boolean down) {
            g.fill(x, y, x + w, y + h, down ? Look.color(this.color.pick()) & 0xFFFFFF | 0xD0000000 : Look.BOX);
            if (name.isEmpty()) {
                g.fill(x + 12, y + h / 2, x + w - 12, y + h / 2 + 1, down ? 0xFF100820 : Look.TEXT);
            } else {
                String fit = Look.fit(font, name, w - 1);
                g.text(font, fit, x + (w - font.width(fit) + 1) / 2, y + (h - 8) / 2 + 1, down ? 0xFF100820 : Look.TEXT, !down);
            }
        }

        private static String name(net.minecraft.client.KeyMapping key) {
            String name = key.getTranslatedKeyMessage().getString();
            return name.length() > 2 ? name.substring(0, 1) : name.toUpperCase(java.util.Locale.ROOT);
        }

        @Override
        void draw(GuiGraphicsExtractor g, Minecraft minecraft, Font font, boolean sample) {
            Options o = minecraft.options;
            boolean live = !sample;
            this.key(g, font, name(o.keyUp), 20, 0, 18, 18, sample || o.keyUp.isDown());
            this.key(g, font, name(o.keyLeft), 0, 20, 18, 18, live && o.keyLeft.isDown());
            this.key(g, font, name(o.keyDown), 20, 20, 18, 18, live && o.keyDown.isDown());
            this.key(g, font, name(o.keyRight), 40, 20, 18, 18, live && o.keyRight.isDown());
            int y = 40;
            if (this.mouse.on()) {
                this.key(g, font, "LMB", 0, y, 28, 18, live && o.keyAttack.isDown());
                this.key(g, font, "RMB", 30, y, 28, 18, live && o.keyUse.isDown());
                y += 20;
            }
            if (this.space.on()) {
                this.key(g, font, "", 0, y, 58, 10, live && o.keyJump.isDown());
            }
        }
    }

    /** What's worn, in slots of the game's own hotbar, level with it, each with the game's own bar for its wear. */
    static final class Armor extends Piece {
        private static final Identifier HOTBAR = Identifier.withDefaultNamespace("hud/hotbar");
        private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        private static final Item[] SAMPLE = {Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS};
        private final Mod.Option layout, slots, shown;
        private final List<ItemStack> worn = new ArrayList<>();
        private boolean bare;

        Armor(Mod mod) {
            super(mod, 1, 2, 138, 0);
            this.layout = mod.choice("layout", "Layout", 0, "Row", "Column");
            this.slots = mod.flag("slots", "Hotbar slots", true);
            this.shown = mod.choice("wear", "Numbers", 0, "None", "Percent", "Uses left");
        }

        @Override
        boolean measure(Minecraft minecraft, Font font, boolean sample) {
            this.worn.clear();
            LocalPlayer player = minecraft.player;
            if (player != null) {
                for (EquipmentSlot slot : SLOTS) {
                    ItemStack stack = player.getItemBySlot(slot);
                    if (!stack.isEmpty()) {
                        this.worn.add(stack);
                    }
                }
            }
            this.bare = sample && this.worn.isEmpty();
            boolean row = this.layout.pick() == 0, numbers = this.shown.pick() != 0;
            int n = this.bare ? SAMPLE.length : this.worn.size();
            this.w = row ? n * 20 + 2 : 22 + (numbers ? 26 : 0);
            this.h = row ? 22 + (numbers ? 9 : 0) : n * 20 + 2;
            return n > 0;
        }

        /** {@code n} slots of the hotbar's own picture: its first ones, or its first over and over, and its far edge. */
        private static void slots(GuiGraphicsExtractor g, int n, boolean row, int y) {
            if (row) {
                g.blitSprite(RenderPipelines.GUI_TEXTURED, HOTBAR, 182, 22, 0, 0, 0, y, n * 20 + 1, 22);
                g.blitSprite(RenderPipelines.GUI_TEXTURED, HOTBAR, 182, 22, 181, 0, n * 20 + 1, y, 1, 22);
                return;
            }
            for (int i = 0; i < n; i++) {
                int from = i == 0 ? 0 : 1, to = i == n - 1 ? 22 : 21;
                g.blitSprite(RenderPipelines.GUI_TEXTURED, HOTBAR, 182, 22, 0, from, 0, i * 20 + from, 21, to - from);
                g.blitSprite(RenderPipelines.GUI_TEXTURED, HOTBAR, 182, 22, 181, from, 21, i * 20 + from, 1, to - from);
            }
        }

        @Override
        void draw(GuiGraphicsExtractor g, Minecraft minecraft, Font font, boolean sample) {
            boolean row = this.layout.pick() == 0;
            int n = this.bare ? SAMPLE.length : this.worn.size(), top = row && this.shown.pick() != 0 ? 9 : 0;
            if (this.slots.on()) {
                slots(g, n, row, top);
            }
            for (int i = 0; i < n; i++) {
                int x = 3 + (row ? i * 20 : 0), y = 3 + (row ? top : i * 20), most = 400, left = 400;
                if (this.bare) {
                    icon(g, SAMPLE[i], x, y);
                } else {
                    ItemStack stack = this.worn.get(i);
                    g.fakeItem(stack, x, y);
                    g.itemDecorations(font, stack, x, y);
                    most = stack.getMaxDamage();
                    left = most - stack.getDamageValue();
                }
                if (this.shown.pick() == 0 || most <= 0) {
                    continue;
                }
                double part = left / (double) most;
                int color = part > 0.5 ? 0xFF7CF0A2 : part > 0.2 ? 0xFFFFE34D : 0xFFFF5B5B;
                String text = this.shown.pick() == 1 ? (int) Math.ceil(part * 100) + "%" : Integer.toString(left);
                if (row) {
                    g.pose().pushMatrix();
                    g.pose().translate(x + 8, 0);
                    float small = Math.min(1, 18.0F / Math.max(1, font.width(text)));
                    g.pose().scale(small, small);
                    g.text(font, text, -font.width(text) / 2, 0, color, true);
                    g.pose().popMatrix();
                } else {
                    g.text(font, text, 24, y + 4, color, true);
                }
            }
        }
    }

    /** One item and how many of it there are. */
    static final class Count extends Piece {
        private final boolean totems;
        private ItemStack stack = ItemStack.EMPTY;
        private boolean bare;
        private int many;

        Count(Mod mod, boolean totems, int sideX, int sideY, double offX, double offY) {
            super(mod, sideX, sideY, offX, offY);
            this.totems = totems;
        }

        @Override
        boolean measure(Minecraft minecraft, Font font, boolean sample) {
            LocalPlayer player = minecraft.player;
            this.stack = player == null ? ItemStack.EMPTY : this.totems ? new ItemStack(Items.TOTEM_OF_UNDYING) : player.getMainHandItem();
            this.many = 0;
            if (player != null && !this.stack.isEmpty()) {
                for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                    ItemStack one = player.getInventory().getItem(i);
                    this.many += one.is(this.stack.getItem()) ? one.getCount() : 0;
                }
            }
            this.bare = sample && this.many == 0;
            if (this.bare) {
                this.many = this.totems ? 2 : 64;
            }
            this.w = 20 + font.width(Integer.toString(this.many));
            this.h = 16;
            return this.many > (this.totems || sample ? 0 : 1);
        }

        @Override
        void draw(GuiGraphicsExtractor g, Minecraft minecraft, Font font, boolean sample) {
            if (this.bare) {
                icon(g, this.totems ? Items.TOTEM_OF_UNDYING : Items.GOLDEN_APPLE, 0, 0);
            } else {
                g.fakeItem(this.stack, 0, 0);
            }
            g.text(font, Integer.toString(this.many), 18, 5, this.totems && this.many == 1 ? 0xFFFF5B5B : Look.TEXT, true);
        }
    }

    /** Every effect on the player, with its name and how long it has left. */
    static final class Effects extends Piece {
        private record Row(Holder<MobEffect> effect, String name, String time) {}

        private final List<Row> rows = new ArrayList<>();

        Effects(Mod mod) {
            super(mod, 2, 0, -4, 44);
        }

        private static String time(int ticks) {
            int s = ticks / 20;
            return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
        }

        @Override
        boolean measure(Minecraft minecraft, Font font, boolean sample) {
            this.rows.clear();
            LocalPlayer player = minecraft.player;
            if (player != null) {
                for (MobEffectInstance one : Ordering.natural().reverse().sortedCopy(player.getActiveEffects())) {
                    if (one.showIcon()) {
                        int level = one.getAmplifier() + 1;
                        this.rows.add(new Row(one.getEffect(), one.getEffect().value().getDisplayName().getString() + (level > 1 ? " " + level : ""),
                                one.isInfiniteDuration() ? "\u221E" : time(one.getDuration())));
                    }
                }
            }
            if (sample && this.rows.isEmpty()) {
                this.rows.add(new Row(MobEffects.STRENGTH, MobEffects.STRENGTH.value().getDisplayName().getString() + " 2", "1:30"));
                this.rows.add(new Row(MobEffects.SPEED, MobEffects.SPEED.value().getDisplayName().getString() + " 2", "1:30"));
            }
            this.w = 40;
            for (Row row : this.rows) {
                this.w = Math.max(this.w, 25 + font.width(row.name));
            }
            this.h = this.rows.size() * 22;
            return !this.rows.isEmpty();
        }

        @Override
        void draw(GuiGraphicsExtractor g, Minecraft minecraft, Font font, boolean sample) {
            int y = 0;
            for (Row row : this.rows) {
                g.fill(0, y, this.w, y + 21, Look.BOX);
                g.blitSprite(RenderPipelines.GUI_TEXTURED, Hud.getMobEffectSprite(row.effect), 2, y + 2, 18, 18);
                g.text(font, row.name, 22, y + 2, Look.TEXT, true);
                g.text(font, row.time, 22, y + 11, Look.SOFT, true);
                y += 22;
            }
        }
    }
}
