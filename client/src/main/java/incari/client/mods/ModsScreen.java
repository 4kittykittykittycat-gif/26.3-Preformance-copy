package incari.client.mods;

import com.mojang.blaze3d.platform.InputConstants;
import incari.client.unstable.Backdrop;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/** The mods' menu: tabs, a search, a card for each mod, and each one's own settings behind its wrench. */
public final class ModsScreen extends Screen {

    private static final int HEAD = 50, GAP = 6, CARD_H = 52, ROW = 22;
    private static Mod.@Nullable Tab tab;
    private static double keptScroll;

    private final @Nullable Screen parent;
    private @Nullable EditBox search;
    private String words = "";
    /** The mod whose settings are open, or null for the cards. */
    private @Nullable Mod open;
    private final List<Mod> shown = new ArrayList<>();

    private int x, y, w, h;
    private double scroll, wanted;
    private long drawnAt, openedAt;
    /** What the mouse is holding: the scroll bar's thumb, the list itself, or a slider. */
    private enum Held { NOTHING, THUMB, LIST, SLIDER }

    private Held held = Held.NOTHING;
    private double grab, pressY, pressScroll;
    private boolean dragged;
    private Mod.@Nullable Option slider;

    public ModsScreen(@Nullable Screen parent) {
        super(Component.literal("Mods"));
        this.parent = parent;
        this.scroll = this.wanted = keptScroll;
        this.openedAt = Util.getMillis();
        Mods.load();
    }

    @Override
    protected void init() {
        this.w = Math.min(this.width - 12, 400);
        this.h = Math.min(this.height - 12, 260);
        this.x = (this.width - this.w) / 2;
        this.y = (this.height - this.h) / 2;
        int sw = Math.clamp(this.w - 230, 70, 120);
        EditBox box = new EditBox(this.font, this.x + this.w - sw - 24, this.y + 11, sw - 8, 10, Component.literal("Search mods"));
        box.setBordered(false);
        box.setMaxLength(24);
        box.setHint(Component.literal("Search..."));
        box.setTextColor(Look.TEXT);
        box.setValue(this.words);
        box.setResponder(to -> {
            if (!to.equals(this.words)) {
                this.words = to;
                this.wanted = this.scroll = 0;
                this.list();
            }
        });
        this.search = box;
        box.visible = this.open == null;
        this.addRenderableWidget(box);
        this.list();
    }

    private void list() {
        this.shown.clear();
        for (Mod mod : Mods.ALL) {
            if ((tab == null || !this.words.isBlank() || mod.tab == tab) && Mods.matches(mod, this.words)) {
                this.shown.add(mod);
            }
        }
    }

    // Where things are.

    private int top() {
        return this.y + HEAD;
    }

    private int bottom() {
        return this.y + this.h - 8;
    }

    private int left() {
        return this.x + 8;
    }

    /** The cards' width all together: the scroll bar's to the right of it. */
    private int wide() {
        return this.w - 16 - 10;
    }

    private int columns() {
        return Math.max(1, (this.wide() + GAP) / (86 + GAP));
    }

    private int cardWidth() {
        return (this.wide() - GAP * (this.columns() - 1)) / this.columns();
    }

    private int content() {
        Mod mod = this.open;
        if (mod != null) {
            return this.about(mod).size() * 10 + 8 + this.rows(mod) * ROW;
        }
        int rows = (this.shown.size() + this.columns() - 1) / this.columns();
        return Math.max(0, rows * (CARD_H + GAP) - GAP);
    }

    private double most() {
        return Math.max(0, this.content() - (this.bottom() - this.top()));
    }

    private int thumb() {
        int room = this.bottom() - this.top();
        return Math.clamp((long) room * room / Math.max(1, this.content()), 18, room);
    }

    private double thumbY() {
        double most = this.most();
        return this.top() + (most <= 0 ? 0 : this.scroll / most * (this.bottom() - this.top() - this.thumb()));
    }

    /** A mod's settings, then its place on the screen if it has one, then the way back to how it started. */
    private int rows(Mod mod) {
        return mod.options.size() + (mod.piece == null ? 0 : 1) + 1;
    }

    private List<FormattedCharSequence> about(Mod mod) {
        return this.font.split(Component.literal(mod.about), this.wide() - 70);
    }

    // Drawn.

    @Override
    public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {
        if (this.minecraft.level == null) {
            if (!Backdrop.draw(graphics, this.width, this.height)) {
                graphics.fill(0, 0, this.width, this.height, 0xFF0B0616);
            }
        }
        graphics.fill(0, 0, this.width, this.height, 0x8008040F);
    }

    @Override
    public void extractRenderState(final GuiGraphicsExtractor g, final int mouseX, final int mouseY, final float a) {
        long now = Util.getMillis();
        double passed = Math.min(0.1, (now - this.drawnAt) / 1000.0);
        this.drawnAt = now;
        this.wanted = Math.clamp(this.wanted, 0, this.most());
        this.scroll += (this.wanted - this.scroll) * (1 - Math.exp(-passed * 22));
        if (Math.abs(this.wanted - this.scroll) < 0.3) {
            this.scroll = this.wanted;
        }
        double in = Math.min(1, (now - this.openedAt) / 160.0);
        g.pose().pushMatrix();
        g.pose().translate(0, (float) ((1 - in) * (1 - in) * 10));

        Look.box(g, this.x - 1, this.y - 1, this.w + 2, this.h + 2, Look.BACK, Look.PURPLE);
        Look.glow(g, this.x, this.y, this.w, 26, 0xFF6A1FA8, 0xFF3A1063);
        g.fill(this.x, this.y + 26, this.x + this.w, this.y + 27, Look.PINK);
        this.head(g, mouseX, mouseY);
        this.tabs(g, mouseX, mouseY);

        int from = this.top(), to = this.bottom();
        g.enableScissor(this.x + 2, from, this.x + this.w - 2, to);
        boolean inside = this.held != Held.THUMB && mouseY >= from && mouseY < to;
        if (this.open == null) {
            this.cards(g, inside ? mouseX : -1, inside ? mouseY : -1);
        } else {
            this.settings(g, this.open, inside ? mouseX : -1, inside ? mouseY : -1);
        }
        g.disableScissor();
        this.bar(g, mouseX, mouseY);
        super.extractRenderState(g, mouseX, mouseY, a);
        g.pose().popMatrix();
    }

    private void head(GuiGraphicsExtractor g, int mx, int my) {
        g.pose().pushMatrix();
        g.pose().translate(this.x + 9, this.y + 7);
        g.pose().scale(1.5F, 1.5F);
        g.text(this.font, "UNSTABLE", 1, 1, 0xFF2A0A45, false);
        g.text(this.font, "UNSTABLE", 0, 0, 0xFFFF9BFF, false);
        int after = this.font.width("UNSTABLE ");
        g.text(this.font, "MODS", after + 1, 1, 0xFF2A0A45, false);
        g.text(this.font, "MODS", after, 0, Look.TEXT, false);
        g.pose().popMatrix();
        EditBox box = this.search;
        if (box != null && box.visible) {
            Look.box(g, box.getX() - 5, box.getY() - 4, box.getWidth() + 9, 16, 0xFF1A0B2E, box.isFocused() ? Look.PINK : 0xFF7A3DB8);
        }
        boolean over = Look.in(mx, my, this.x + this.w - 20, this.y + 6, 15, 15);
        Look.box(g, this.x + this.w - 20, this.y + 6, 15, 15, over ? 0xFFB83268 : 0xFF1A0B2E, over ? 0xFFFFA0C8 : 0xFF7A3DB8);
        cross(g, this.x + this.w - 16, this.y + 10, Look.TEXT);
    }

    private static void cross(GuiGraphicsExtractor g, int x, int y, int color) {
        for (int i = 0; i < 7; i++) {
            g.fill(x + i, y + i, x + i + 1, y + i + 1, color);
            g.fill(x + 6 - i, y + i, x + 7 - i, y + i + 1, color);
        }
    }

    private static final int TAB_Y = 31, TAB_H = 14;

    private int tabWidth(int i) {
        return this.font.width(i == 0 ? "All" : Mod.Tab.values()[i - 1].title) + 12;
    }

    private int editorWidth() {
        return this.font.width("Move HUD") + 12;
    }

    private void tabs(GuiGraphicsExtractor g, int mx, int my) {
        if (this.open != null) {
            boolean over = Look.in(mx, my, this.left(), this.y + TAB_Y, 50, TAB_H);
            Look.box(g, this.left(), this.y + TAB_Y, 50, TAB_H, over ? Look.CARD_HOVER : Look.CARD, over ? Look.PINK : Look.LINE);
            g.text(this.font, "< Back", this.left() + 9, this.y + TAB_Y + 3, Look.TEXT, true);
            g.text(this.font, this.open.name, this.left() + 58, this.y + TAB_Y + 3, 0xFFFF9BFF, true);
            return;
        }
        int at = this.left();
        for (int i = 0; i <= Mod.Tab.values().length; i++) {
            boolean here = this.words.isBlank() && (i == 0 ? tab == null : tab == Mod.Tab.values()[i - 1]);
            int tw = this.tabWidth(i);
            boolean over = Look.in(mx, my, at, this.y + TAB_Y, tw, TAB_H);
            Look.box(g, at, this.y + TAB_Y, tw, TAB_H, here ? Look.PURPLE : over ? Look.CARD_HOVER : Look.CARD, here ? Look.PINK : over ? Look.LINE_HOVER : Look.LINE);
            g.text(this.font, i == 0 ? "All" : Mod.Tab.values()[i - 1].title, at + 6, this.y + TAB_Y + 3, here || over ? Look.TEXT : Look.SOFT, true);
            at += tw + 3;
        }
        int ew = this.editorWidth(), ex = this.x + this.w - 8 - ew;
        boolean over = Look.in(mx, my, ex, this.y + TAB_Y, ew, TAB_H);
        Look.box(g, ex, this.y + TAB_Y, ew, TAB_H, over ? 0xFFC23BD6 : 0xFF7A1F9C, over ? Look.TEXT : Look.PINK);
        g.text(this.font, "Move HUD", ex + 6, this.y + TAB_Y + 3, Look.TEXT, true);
    }

    private int cardX(int i) {
        return this.left() + i % this.columns() * (this.cardWidth() + GAP);
    }

    private int cardY(int i) {
        return this.top() + i / this.columns() * (CARD_H + GAP) - (int) Math.round(this.scroll);
    }

    private void cards(GuiGraphicsExtractor g, int mx, int my) {
        if (this.shown.isEmpty()) {
            g.centeredText(this.font, "Nothing's called that", this.x + this.w / 2, this.top() + 40, Look.SOFT);
            return;
        }
        int cw = this.cardWidth();
        for (int i = 0; i < this.shown.size(); i++) {
            int cx = this.cardX(i), cy = this.cardY(i);
            if (cy + CARD_H < this.top() || cy > this.bottom()) {
                continue;
            }
            Mod mod = this.shown.get(i);
            boolean over = Look.in(mx, my, cx, cy, cw, CARD_H);
            boolean wrench = over && Look.in(mx, my, cx + 3, cy + CARD_H - 18, 16, 16);
            Look.box(g, cx, cy, cw, CARD_H, mod.on ? Look.CARD_ON : over ? Look.CARD_HOVER : Look.CARD, mod.on ? Look.PURPLE : over ? Look.LINE_HOVER : Look.LINE);
            if (mod.on) {
                Look.glow(g, cx + 1, cy + 1, cw - 2, 14, 0x50F050FF, 0x00F050FF);
            }
            List<FormattedCharSequence> name = this.font.split(Component.literal(mod.name), cw - 8);
            int ty = cy + (CARD_H - 16) / 2 - name.size() * 5 + 1;
            for (FormattedCharSequence part : name) {
                g.centeredText(this.font, part, cx + cw / 2, ty, mod.on || over ? Look.TEXT : 0xFFD9CCEF);
                ty += 10;
            }
            wrench(g, cx + 6, cy + CARD_H - 15, wrench ? Look.PINK : mod.on ? Look.SOFT : Look.DIM);
            String state = mod.on ? "ON" : "OFF";
            int bx = cx + cw - 29, by = cy + CARD_H - 17;
            Look.box(g, bx, by, 25, 13, mod.on ? 0xFFB02BD0 : 0xFF150A26, mod.on ? 0xFFFFA6FF : over && !wrench ? Look.LINE_HOVER : Look.LINE);
            g.text(this.font, state, bx + (25 - this.font.width(state) + 1) / 2, by + 3, mod.on ? Look.TEXT : Look.DIM, mod.on);
        }
    }

    private static final String[] WRENCH = {"......##.", ".....##..", ".....#..#", ".....####", "....####.", "...###...", ".####....", "####.....", ".##......"};

    private static void wrench(GuiGraphicsExtractor g, int x, int y, int color) {
        for (int row = 0; row < WRENCH.length; row++) {
            String line = WRENCH[row];
            for (int from = line.indexOf('#'); from >= 0; ) {
                int to = from;
                while (to < line.length() && line.charAt(to) == '#') {
                    to++;
                }
                g.fill(x + from, y + row, x + to, y + row + 1, color);
                from = line.indexOf('#', to);
            }
        }
    }

    // A mod's settings: its rows from the top, the same places drawn and clicked.

    private int rowY(Mod mod, int row) {
        return this.top() + this.about(mod).size() * 10 + 8 + row * ROW - (int) Math.round(this.scroll);
    }

    private int controlX() {
        return this.left() + this.wide() - 150;
    }

    private void settings(GuiGraphicsExtractor g, Mod mod, int mx, int my) {
        int lx = this.left(), ly = this.top() - (int) Math.round(this.scroll);
        int at = ly + 1;
        for (FormattedCharSequence part : this.about(mod)) {
            g.text(this.font, part, lx + 2, at, Look.SOFT, true);
            at += 10;
        }
        toggle(g, lx + this.wide() - 46, ly, 46, 16, mod.on, Look.in(mx, my, lx + this.wide() - 46, ly, 46, 16));
        int cx = this.controlX();
        for (int i = 0; i < this.rows(mod); i++) {
            int ry = this.rowY(mod, i);
            boolean over = Look.in(mx, my, lx, ry, this.wide(), ROW - 3);
            Look.box(g, lx, ry, this.wide(), ROW - 3, over ? Look.CARD_HOVER : Look.CARD, over ? Look.LINE_HOVER : Look.LINE);
            if (i >= mod.options.size()) {
                boolean place = mod.piece != null && i == mod.options.size();
                g.text(this.font, place ? "Place and size" : "Back to default", lx + 7, ry + 6, Look.TEXT, true);
                button(g, cx + 72, ry + 2, 74, ROW - 7, place ? "Move it" : "Reset", over && mx >= cx + 72);
                continue;
            }
            Mod.Option option = mod.options.get(i);
            g.text(this.font, option.name, lx + 7, ry + 6, Look.TEXT, true);
            switch (option.kind) {
                case SLIDER -> {
                    int sw = 100;
                    double part = (option.value - option.least) / (option.most - option.least);
                    int knob = cx + (int) Math.round(part * (sw - 6));
                    Look.box(g, cx, ry + 7, sw, 5, 0xFF12081F, Look.LINE);
                    g.fill(cx + 1, ry + 8, knob + 3, ry + 11, Look.PURPLE);
                    boolean lit = this.slider == option || over && mx >= cx && mx < cx + sw;
                    Look.box(g, knob, ry + 3, 6, 13, lit ? Look.PINK : 0xFFD9A6FF, 0xFFFFFFFF);
                    String shown = option.shown();
                    g.text(this.font, shown, cx + 146 - this.font.width(shown), ry + 6, 0xFFFF9BFF, true);
                }
                case CHOICE -> {
                    boolean back = over && mx >= cx + 46 && mx < cx + 62, on = over && mx >= cx + 130 && mx < cx + 146;
                    button(g, cx + 46, ry + 2, 16, ROW - 7, "<", back);
                    button(g, cx + 130, ry + 2, 16, ROW - 7, ">", on);
                    boolean color = option.names == Look.COLORS;
                    String shown = option.shown();
                    int tw = this.font.width(shown) + (color ? 11 : 0), tx = cx + 96 - tw / 2;
                    if (color) {
                        Look.box(g, tx, ry + 5, 8, 8, Look.color(option.pick()), 0xFF000000);
                        tx += 11;
                    }
                    g.text(this.font, shown, tx, ry + 6, Look.TEXT, true);
                }
                case SWITCH -> toggle(g, cx + 100, ry + 2, 46, ROW - 7, option.on(), over && mx >= cx + 100);
                case BUTTON -> button(g, cx + 72, ry + 2, 74, ROW - 7, "Restart", over && mx >= cx + 72);
            }
        }
    }

    private void toggle(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean on, boolean over) {
        Look.box(g, x, y, w, h, on ? 0xFFB02BD0 : 0xFF150A26, over ? Look.TEXT : on ? 0xFFFFA6FF : Look.LINE_HOVER);
        String state = on ? "ON" : "OFF";
        g.text(this.font, state, x + (w - this.font.width(state) + 1) / 2, y + (h - 8) / 2 + 1, on ? Look.TEXT : Look.SOFT, on);
    }

    private void button(GuiGraphicsExtractor g, int x, int y, int w, int h, String name, boolean over) {
        Look.box(g, x, y, w, h, over ? 0xFFC23BD6 : Look.DEEP, over ? Look.TEXT : Look.LINE_HOVER);
        g.text(this.font, name, x + (w - this.font.width(name) + 1) / 2, y + (h - 8) / 2 + 1, Look.TEXT, true);
    }

    private int barX() {
        return this.x + this.w - 14;
    }

    private void bar(GuiGraphicsExtractor g, int mx, int my) {
        if (this.most() <= 0) {
            return;
        }
        int bx = this.barX(), from = this.top(), ty = (int) Math.round(this.thumbY());
        g.fill(bx, from, bx + 7, this.bottom(), 0xFF1A0E2C);
        boolean over = this.held == Held.THUMB || Look.in(mx, my, bx - 2, ty, 11, this.thumb());
        Look.box(g, bx, ty, 7, this.thumb(), over ? Look.PINK : Look.PURPLE, over ? Look.TEXT : 0xFFD08BFF);
    }

    // Used.

    private void tap() {
        this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    private void go(@Nullable Mod mod) {
        this.open = mod;
        this.slider = null;
        this.held = Held.NOTHING;
        if (mod != null) {
            keptScroll = this.wanted;
            this.scroll = this.wanted = 0;
        } else {
            this.scroll = this.wanted = keptScroll;
        }
        EditBox box = this.search;
        if (box != null) {
            box.visible = mod == null;
            box.setFocused(false);
        }
        this.setFocused(null);
        this.tap();
    }

    private void slide(double mx) {
        Mod.Option option = this.slider;
        if (option != null) {
            double before = option.value;
            option.set(option.least + Math.clamp((mx - this.controlX() - 3) / 94, 0, 1) * (option.most - option.least));
            if (option.value != before) {
                Mods.changed();
            }
        }
    }

    @Override
    public boolean mouseClicked(final MouseButtonEvent event, final boolean doubleClick) {
        double mx = event.x(), my = event.y();
        EditBox box = this.search;
        if (box != null && box.visible && Look.in(mx, my, box.getX() - 5, box.getY() - 4, box.getWidth() + 9, 16)) {
            if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
                box.setValue("");
            }
            this.setFocused(box);
            box.setFocused(true);
            box.mouseClicked(event, doubleClick);
            return true;
        }
        this.setFocused(null);
        boolean left = event.button() == InputConstants.MOUSE_BUTTON_LEFT;
        if (!left && event.button() != InputConstants.MOUSE_BUTTON_RIGHT) {
            return false;
        }
        if (left && Look.in(mx, my, this.x + this.w - 20, this.y + 6, 15, 15) || left && !Look.in(mx, my, this.x - 1, this.y - 1, this.w + 2, this.h + 2)) {
            this.tap();
            this.onClose();
            return true;
        }
        if (left && this.most() > 0 && Look.in(mx, my, this.barX() - 3, this.top(), 13, this.bottom() - this.top())) {
            // On the thumb it's held where it was taken; anywhere else on the bar, the thumb comes to the mouse.
            double ty = this.thumbY();
            this.held = Held.THUMB;
            this.grab = my >= ty && my < ty + this.thumb() ? my - ty : this.thumb() / 2.0;
            this.pull(my);
            return true;
        }
        if (Look.in(mx, my, this.left(), this.y + TAB_Y, this.w - 16, TAB_H)) {
            return left && this.tabClicked(mx);
        }
        if (my < this.top() || my >= this.bottom()) {
            return true;
        }
        if (this.open != null && left) {
            Mod mod = this.open;
            int row = this.rowAt(mod, my);
            if (row >= 0 && row < mod.options.size() && mod.options.get(row).kind == Mod.Option.Kind.SLIDER
                    && mx >= this.controlX() - 3 && mx < this.controlX() + 103) {
                this.held = Held.SLIDER;
                this.slider = mod.options.get(row);
                this.slide(mx);
                return true;
            }
        }
        if (left) {
            // Let go in the same place it's a click; moved first, it pulls the list along (a finger's way to scroll).
            this.held = Held.LIST;
            this.dragged = false;
            this.pressY = my;
            this.pressScroll = this.wanted;
        } else if (this.open == null) {
            Mod mod = this.cardAt(mx, my);
            if (mod != null) {
                this.go(mod);
            }
        }
        return true;
    }

    private boolean tabClicked(double mx) {
        if (this.open != null) {
            if (mx < this.left() + 50) {
                this.go(null);
            }
            return true;
        }
        if (mx >= this.x + this.w - 8 - this.editorWidth()) {
            this.tap();
            keptScroll = this.wanted;
            this.minecraft.gui.setScreen(new HudEditorScreen(this, null));
            return true;
        }
        int at = this.left();
        for (int i = 0; i <= Mod.Tab.values().length; i++) {
            int tw = this.tabWidth(i);
            if (mx >= at && mx < at + tw) {
                tab = i == 0 ? null : Mod.Tab.values()[i - 1];
                this.words = "";
                EditBox box = this.search;
                if (box != null) {
                    box.setValue("");
                }
                this.scroll = this.wanted = 0;
                this.list();
                this.tap();
            }
            at += tw + 3;
        }
        return true;
    }

    private @Nullable Mod cardAt(double mx, double my) {
        for (int i = 0; i < this.shown.size(); i++) {
            if (Look.in(mx, my, this.cardX(i), this.cardY(i), this.cardWidth(), CARD_H)) {
                return this.shown.get(i);
            }
        }
        return null;
    }

    private int rowAt(Mod mod, double my) {
        for (int i = 0; i < this.rows(mod); i++) {
            int ry = this.rowY(mod, i);
            if (my >= ry && my < ry + ROW - 3) {
                return i;
            }
        }
        return -1;
    }

    private void pull(double my) {
        double room = this.bottom() - this.top() - this.thumb();
        this.wanted = this.scroll = room <= 0 ? 0 : Math.clamp((my - this.grab - this.top()) / room, 0, 1) * this.most();
    }

    @Override
    public boolean mouseDragged(final MouseButtonEvent event, final double dx, final double dy) {
        switch (this.held) {
            case THUMB -> this.pull(event.y());
            case SLIDER -> this.slide(event.x());
            case LIST -> {
                if (Math.abs(event.y() - this.pressY) > 4 && this.most() > 0) {
                    this.dragged = true;
                }
                if (this.dragged) {
                    this.wanted = this.scroll = Math.clamp(this.pressScroll + this.pressY - event.y(), 0, this.most());
                }
            }
            case NOTHING -> {
                return super.mouseDragged(event, dx, dy);
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(final MouseButtonEvent event) {
        Held was = this.held;
        this.held = Held.NOTHING;
        this.slider = null;
        if (was == Held.LIST && !this.dragged) {
            Mod mod = this.open;
            if (mod != null) {
                this.settingClicked(mod, event.x(), event.y());
            } else {
                this.cardClicked(event.x(), event.y());
            }
        }
        return was != Held.NOTHING || super.mouseReleased(event);
    }

    private void cardClicked(double mx, double my) {
        for (int i = 0; i < this.shown.size(); i++) {
            int cx = this.cardX(i), cy = this.cardY(i);
            if (Look.in(mx, my, cx, cy, this.cardWidth(), CARD_H)) {
                Mod mod = this.shown.get(i);
                if (Look.in(mx, my, cx, cy + CARD_H - 21, 22, 21)) {
                    this.go(mod);
                } else {
                    this.flip(mod);
                }
                return;
            }
        }
    }

    private void flip(Mod mod) {
        mod.on = !mod.on;
        Mods.changed();
        this.tap();
    }

    private void settingClicked(Mod mod, double mx, double my) {
        int cx = this.controlX();
        int ly = this.top() - (int) Math.round(this.scroll);
        if (Look.in(mx, my, this.left() + this.wide() - 46, ly, 46, 16)) {
            this.flip(mod);
            return;
        }
        int row = this.rowAt(mod, my);
        if (row < 0 || mx < cx || mx >= this.left() + this.wide()) {
            return;
        }
        if (row >= mod.options.size()) {
            if (mx < cx + 72) {
                return;
            }
            this.tap();
            if (mod.piece != null && row == mod.options.size()) {
                if (!mod.on) {
                    mod.on = true; // to be seen while it's moved
                    Mods.changed();
                }
                this.minecraft.gui.setScreen(new HudEditorScreen(this, mod.piece));
            } else {
                boolean on = mod.on;
                mod.reset();
                mod.on = on;
                Mods.changed();
            }
            return;
        }
        Mod.Option option = mod.options.get(row);
        switch (option.kind) {
            case SWITCH -> option.value = option.on() ? 0 : 1;
            case CHOICE -> {
                if (mx < cx + 46) {
                    return;
                }
                option.value = Math.floorMod(option.pick() + (mx < cx + 80 ? -1 : 1), option.names.length);
            }
            case BUTTON -> {
                if (mx >= cx + 72 && option.press != null) {
                    option.press.run();
                }
            }
            case SLIDER -> {
                return;
            }
        }
        Mods.changed();
        this.tap();
    }

    @Override
    public boolean mouseScrolled(final double x, final double y, final double scrollX, final double scrollY) {
        this.wanted = Math.clamp(this.wanted - scrollY * 30, 0, this.most());
        return true;
    }

    @Override
    public boolean keyPressed(final KeyEvent event) {
        EditBox box = this.search;
        boolean typing = box != null && box.visible && box.isFocused();
        if (event.key() == InputConstants.KEY_ESCAPE) {
            if (this.open != null) {
                this.go(null);
            } else {
                this.onClose();
            }
            return true;
        }
        if (event.key() == InputConstants.KEY_RSHIFT && !typing) {
            this.onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    @Override
    public void onClose() {
        keptScroll = this.open == null ? this.wanted : keptScroll;
        Mods.save();
        this.minecraft.gui.setScreen(this.parent);
    }
}
