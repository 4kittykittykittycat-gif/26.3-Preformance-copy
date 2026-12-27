package incari.client.mods;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The colours and shapes the mods' screens are drawn with: the Unstable logo's purples. */
final class Look {

    static final int BACK = 0xF2100820, SIDE = 0xF2160B2C, CARD = 0xFF1E1136, CARD_HOVER = 0xFF2A1849, CARD_ON = 0xFF34174F;
    static final int LINE = 0xFF3B2465, LINE_HOVER = 0xFF6D40B0, PINK = 0xFFF050FF, PURPLE = 0xFF9B2BE0, DEEP = 0xFF5B1494;
    static final int TEXT = 0xFFFFFFFF, SOFT = 0xFFBFAFDC, DIM = 0xFF85739F, BOX = 0x90100820;

    static final String[] COLORS = {"White", "Pink", "Purple", "Red", "Orange", "Yellow", "Green", "Aqua", "Blue"};
    private static final int[] VALUES = {0xFFFFFFFF, 0xFFFF6BF5, 0xFFB45CFF, 0xFFFF4B4B, 0xFFFFA23A, 0xFFFFE34D, 0xFF62F07A, 0xFF58F0F0, 0xFF5B8CFF};

    private Look() {}

    static int color(int n) {
        return VALUES[Math.floorMod(n, VALUES.length)];
    }

    /** A box with its four corner pixels cut, and a line round it. */
    static void box(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int line) {
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
        g.fill(x + 1, y, x + w - 1, y + 1, line);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, line);
        g.fill(x, y + 1, x + 1, y + h - 1, line);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, line);
    }

    static void glow(GuiGraphicsExtractor g, int x, int y, int w, int h, int top, int bottom) {
        g.fillGradient(x, y, x + w, y + h, top, bottom);
    }

    static String fit(Font font, String text, int wide) {
        return font.width(text) <= wide ? text : font.plainSubstrByWidth(text, Math.max(0, wide - font.width("..."))) + "...";
    }

    static boolean in(double mx, double my, double x, double y, double w, double h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }
}
