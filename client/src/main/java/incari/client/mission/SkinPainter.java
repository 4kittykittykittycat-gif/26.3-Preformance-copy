package incari.client.mission;

import java.util.Random;
import org.jspecify.annotations.Nullable;

/**
 * Paints the people of Capital City: 64 x 64 player skins, drawn here from a number, so everyone has
 * a face, hair and clothes of their own and nobody else's work is used. The traders and the Law's
 * soldiers have outfits of theirs. Plain arrays of ARGB, no game code.
 */
final class SkinPainter {

    private static final int[] SKIN = {0xFFF2CDB0, 0xFFE8B88F, 0xFFD49A6A, 0xFFB67A4B, 0xFF8C5A38, 0xFF6B4329, 0xFFF6D9C4, 0xFFC68A5E};
    private static final int[] HAIR = {0xFF2B1D14, 0xFF4A2F1B, 0xFF7A4B24, 0xFFB07A3A, 0xFFD9B25A, 0xFF1A1A20, 0xFF8E3B1E, 0xFF9A9AA0, 0xFF5B3A6E, 0xFF35566E};
    private static final int[] EYES = {0xFF3B6EA8, 0xFF4B7A3A, 0xFF5A3A1E, 0xFF2E2E36, 0xFF6A8E96, 0xFF7A5A2A};
    private static final int[] CLOTH = {
        0xFF3D4A6B, 0xFF7A2E33, 0xFF2F5D46, 0xFFC9A24B, 0xFF5C4A72, 0xFF8A8F98, 0xFF2B2E36, 0xFFB5603A, 0xFF4F7C8C, 0xFFD8D2C4, 0xFF6B7A45, 0xFF9C5A6E,
    };
    private static final int[] TROUSERS = {0xFF2C3A57, 0xFF3B3B40, 0xFF5A4632, 0xFF46516B, 0xFF6E6350, 0xFF24262C, 0xFF3E4A38};
    private static final int[] SHOES = {0xFF2A2320, 0xFFE4E1DA, 0xFF5A3A24, 0xFF8C2F2F, 0xFF1D2026};

    private final int[] px = new int[64 * 64];
    private final Random random;

    private SkinPainter(long seed) {
        this.random = new Random(seed * 7919L + 17);
    }

    /** The skin a mission character's profile name asks for, or null for a name that isn't one's. */
    static int @Nullable [] paint(String name) {
        if (name.startsWith("citizen_")) {
            int id = Integer.parseInt(name.substring(8));
            SkinPainter painter = new SkinPainter(id + 100);
            painter.citizen(id);
            return painter.px;
        }
        SkinPainter painter = new SkinPainter(name.hashCode());
        switch (name) {
            case "Law Bandit", "law_soldier" -> painter.law();
            case "trader_mabel" -> painter.mabel();
            case "trader_kairo" -> painter.kairo();
            case "trader_vesper" -> painter.vesper();
            case "trader_pete" -> painter.pete();
            case "trader_brona" -> painter.brona();
            case "trader_nyx" -> painter.nyx();
            default -> {
                return null;
            }
        }
        return painter.px;
    }

    // Brushes.

    private static int shade(int color, double by) {
        int r = (int) Math.max(0, Math.min(255, (color >> 16 & 255) * by));
        int g = (int) Math.max(0, Math.min(255, (color >> 8 & 255) * by));
        int b = (int) Math.max(0, Math.min(255, (color & 255) * by));
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private void dot(int x, int y, int color) {
        this.px[y * 64 + x] = color;
    }

    /** A patch with a little grain, lighter at its top and darker at its edges, as cloth looks. */
    private void patch(int x, int y, int w, int h, int color, double light) {
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                double by = light * (1.05 - 0.13 * j / Math.max(1, h - 1)) * (0.965 + this.random.nextDouble() * 0.07);
                if (w > 3 && (i == 0 || i == w - 1)) {
                    by *= 0.93;
                }
                this.dot(x + i, y + j, shade(color, by));
            }
        }
    }

    /** A box's six faces from its corner in the skin: {@code from} to {@code to} are the rows drawn of its height. */
    private void box(int u, int v, int w, int h, int d, int color, int from, int to) {
        if (from == 0) {
            this.patch(u + d, v, w, d, color, 1.06);
        }
        if (to == h) {
            this.patch(u + d + w, v, w, d, color, 0.72);
        }
        int y = v + d + from, rows = to - from;
        this.patch(u, y, d, rows, color, 0.86);
        this.patch(u + d, y, w, rows, color, 1.0);
        this.patch(u + d + w, y, d, rows, color, 0.86);
        this.patch(u + 2 * d + w, y, w, rows, color, 0.93);
    }

    private void head(int color) {
        this.box(0, 0, 8, 8, 8, color, 0, 8);
    }

    private void body(int color, int from, int to) {
        this.box(16, 16, 8, 12, 4, color, from, to);
    }

    private void jacket(int color, int from, int to) {
        this.box(16, 32, 8, 12, 4, color, from, to);
    }

    private void arms(int color, int from, int to) {
        this.box(40, 16, 4, 12, 4, color, from, to);
        this.box(32, 48, 4, 12, 4, color, from, to);
    }

    private void sleeves(int color, int from, int to) {
        this.box(40, 32, 4, 12, 4, color, from, to);
        this.box(48, 48, 4, 12, 4, color, from, to);
    }

    private void legs(int color, int from, int to) {
        this.box(0, 16, 4, 12, 4, color, from, to);
        this.box(16, 48, 4, 12, 4, color, from, to);
    }

    private void overLegs(int color, int from, int to) {
        this.box(0, 32, 4, 12, 4, color, from, to);
        this.box(0, 48, 4, 12, 4, color, from, to);
    }

    // Front of the head and body, by their own rows and columns; {@code over} draws on the outer layer.

    private void face(int x, int y, int color, boolean over) {
        this.dot((over ? 40 : 8) + x, 8 + y, color);
    }

    private void chest(int x, int y, int color, boolean over) {
        this.dot(20 + x, (over ? 36 : 20) + y, color);
    }

    private void eyes(int iris, int brow, int skin) {
        this.face(1, 4, 0xFFFFFFFF, false);
        this.face(2, 4, iris, false);
        this.face(5, 4, iris, false);
        this.face(6, 4, 0xFFFFFFFF, false);
        for (int x : new int[] {1, 2, 5, 6}) {
            this.face(x, 3, shade(brow, 0.95), false);
        }
        this.face(3, 5, shade(skin, 0.9), false);
        this.face(4, 5, shade(skin, 0.9), false);
        this.face(3, 6, shade(skin, 0.7), false);
        this.face(4, 6, shade(skin, 0.7), false);
    }

    /** Hair on the head itself, and its volume on the outer layer: 0 short, 1 parted, 2 long, 3 curly, 4 cropped. */
    private void hair(int style, int color) {
        this.patch(8, 0, 8, 8, color, 1.05);
        int side = style == 2 ? 8 : style == 4 ? 2 : 4;
        this.patch(0, 8, 8, side, color, 0.85);
        this.patch(16, 8, 8, side, color, 0.85);
        this.patch(24, 8, 8, style == 2 ? 8 : style == 4 ? 4 : 6, color, 0.9);
        this.patch(8, 8, 8, style == 4 ? 1 : 2, color, 1.0);
        if (style == 1) {
            this.face(0, 2, shade(color, 0.95), false);
            this.face(1, 2, shade(color, 0.95), false);
            this.face(2, 2, shade(color, 0.9), false);
        } else if (style == 0) {
            this.face(0, 2, color, false);
            this.face(7, 2, color, false);
        }
        if (style != 4) {
            this.patch(40, 0, 8, 8, color, 1.1);
            this.patch(40, 8, 8, 1, color, 1.08);
            this.patch(32, 8, 8, side - 1, color, 0.92);
            this.patch(48, 8, 8, side - 1, color, 0.92);
            this.patch(56, 8, 8, style == 2 ? 8 : 5, color, 0.95);
        }
        if (style == 2) {
            // Down over the shoulders.
            this.face(0, 2, color, true);
            this.face(7, 2, color, true);
            this.face(0, 3, color, true);
            this.face(7, 3, color, true);
            this.patch(33, 36, 6, 4, color, 0.92);
        } else if (style == 3) {
            for (int i = 0; i < 8; i++) {
                if (this.random.nextInt(3) > 0) {
                    this.face(i, 1, shade(color, 0.9 + this.random.nextDouble() * 0.25), true);
                }
            }
        }
    }

    private void beard(int color, boolean full) {
        for (int x = 1; x < 7; x++) {
            this.face(x, 7, shade(color, 0.95), false);
            if (full && (x < 3 || x > 4)) {
                this.face(x, 6, shade(color, 0.9), false);
            }
        }
        if (full) {
            this.face(0, 6, color, false);
            this.face(7, 6, color, false);
            this.patch(0, 14, 8, 2, color, 0.85);
            this.patch(16, 14, 8, 2, color, 0.85);
        }
    }

    private void glasses(int color) {
        for (int x = 0; x < 8; x++) {
            this.face(x, 3, color, true);
        }
        for (int x : new int[] {0, 3, 4, 7}) {
            this.face(x, 4, color, true);
        }
    }

    private void cap(int color, boolean beanie) {
        this.patch(40, 0, 8, 8, color, 1.08);
        int rows = 3;
        this.patch(32, 8, 8, rows, color, 0.88);
        this.patch(40, 8, 8, beanie ? rows : 2, color, 1.0);
        this.patch(48, 8, 8, rows, color, 0.88);
        this.patch(56, 8, 8, rows, color, 0.93);
        int band = shade(color, beanie ? 0.75 : 0.6);
        for (int x = 32; x < 64; x++) {
            if (beanie || x >= 40 && x < 48) {
                this.dot(x, 8 + (beanie ? 2 : 2), band);
            }
        }
    }

    private int pick(int[] from) {
        return from[this.random.nextInt(from.length)];
    }

    // People.

    private void citizen(int id) {
        int skin = SKIN[(id * 3 + this.random.nextInt(2)) % SKIN.length];
        int hair = this.pick(HAIR);
        this.head(skin);
        this.arms(skin, 0, 12);
        this.legs(skin, 0, 12);
        int style = this.random.nextInt(5);
        this.hair(style, hair);
        this.eyes(this.pick(EYES), hair, skin);
        if (style != 2 && this.random.nextInt(4) == 0) {
            this.beard(hair, this.random.nextBoolean());
        }
        int main = CLOTH[(id * 5 + this.random.nextInt(3)) % CLOTH.length];
        int second = this.pick(CLOTH);
        int trousers = this.pick(TROUSERS);
        int shoes = this.pick(SHOES);
        boolean shorts = this.random.nextInt(6) == 0;
        this.legs(trousers, 0, shorts ? 6 : 10);
        this.legs(shoes, 10, 12);
        if (this.random.nextInt(3) == 0) {
            this.overLegs(shade(trousers, 0.9), shorts ? 5 : 8, shorts ? 6 : 10);
        }
        switch (id % 8) {
            case 0, 5 -> this.hoodie(main);
            case 1 -> this.openJacket(main, second);
            case 2 -> this.stripes(main, second);
            case 3 -> this.plaid(main, second);
            case 4 -> this.overalls(shade(trousers, 1.15), second);
            case 6 -> this.vest(main, second);
            default -> {
                // A plain tee with a print.
                this.body(main, 0, 12);
                this.arms(main, 0, 4);
                int print = shade(second, 1.1);
                for (int[] at : new int[][] {{3, 3}, {4, 3}, {2, 4}, {5, 4}, {3, 5}, {4, 5}}) {
                    this.chest(at[0], at[1], print, false);
                }
            }
        }
        this.belt(0xFF3A2A1C);
        int extra = this.random.nextInt(9);
        if (extra == 0) {
            this.glasses(0xFF26262C);
        } else if (extra == 1) {
            this.cap(second, true);
        } else if (extra == 2) {
            this.cap(main, false);
        }
    }

    private void belt(int color) {
        for (int x = 0; x < 24; x++) {
            this.dot(16 + x, 31, shade(color, x > 3 && x < 12 ? 1 : 0.85));
        }
        this.chest(3, 11, 0xFFCFA84A, false);
        this.chest(4, 11, 0xFFCFA84A, false);
    }

    private void hoodie(int color) {
        this.body(color, 0, 12);
        this.arms(color, 0, 11);
        this.sleeves(shade(color, 0.85), 9, 11);
        this.jacket(shade(color, 0.82), 10, 12);
        for (int x = 1; x < 7; x++) {
            this.chest(x, 7, shade(color, 0.78), true);
            this.chest(x, 8, shade(color, 1.05), true);
        }
        for (int x = 2; x < 6; x++) {
            this.chest(x, 0, shade(color, 0.7), true);
        }
        for (int y = 1; y < 4; y++) {
            this.chest(2, y, 0xFFECE8DE, true);
            this.chest(5, y, 0xFFECE8DE, true);
        }
        // The hood, down.
        this.patch(33, 36, 6, 3, shade(color, 0.85), 1.0);
    }

    private void openJacket(int color, int shirt) {
        this.body(shirt, 0, 12);
        this.arms(color, 0, 11);
        this.jacket(color, 0, 11);
        for (int y = 0; y < 11; y++) {
            for (int x = 3; x < 5; x++) {
                this.chest(x, y, 0, true);
            }
            this.chest(2, y, shade(color, 0.7), true);
            this.chest(5, y, shade(color, 0.7), true);
        }
        this.sleeves(shade(color, 0.8), 10, 11);
    }

    private void stripes(int color, int stripe) {
        this.body(color, 0, 12);
        this.arms(color, 0, 9);
        for (int y = 1; y < 11; y += 3) {
            for (int x = 16; x < 40; x++) {
                this.dot(x, 20 + y, shade(stripe, x < 20 || x >= 28 && x < 32 ? 0.85 : 1.0));
            }
            if (y < 9) {
                for (int x = 0; x < 16; x++) {
                    this.dot(40 + x, 20 + y, shade(stripe, 0.92));
                    this.dot(32 + x, 52 + y, shade(stripe, 0.92));
                }
            }
        }
    }

    private void plaid(int color, int cross) {
        this.body(color, 0, 12);
        this.arms(color, 0, 10);
        int mix = shade(cross, 0.75);
        for (int y = 0; y < 12; y++) {
            for (int x = 0; x < 24; x++) {
                if (y % 4 == 1 || x % 4 == 2) {
                    this.dot(16 + x, 20 + y, shade(y % 4 == 1 && x % 4 == 2 ? cross : mix, 1.0));
                }
            }
            for (int x = 0; x < 16 && y < 10; x++) {
                if (y % 4 == 1 || x % 4 == 2) {
                    this.dot(40 + x, 20 + y, mix);
                    this.dot(32 + x, 52 + y, mix);
                }
            }
        }
        for (int y = 0; y < 11; y++) {
            this.chest(3, y, shade(color, 0.6), false);
        }
    }

    private void overalls(int denim, int shirt) {
        this.body(shirt, 0, 12);
        this.arms(shirt, 0, 6);
        this.patch(20, 24, 8, 8, denim, 1.0);
        this.patch(16, 26, 4, 6, denim, 0.86);
        this.patch(28, 26, 4, 6, denim, 0.86);
        this.patch(32, 25, 8, 7, denim, 0.93);
        for (int y = 0; y < 4; y++) {
            for (int x : new int[] {1, 6}) {
                this.chest(x, y, denim, false);
                this.dot(32 + x, 20 + y, denim);
            }
        }
        this.chest(1, 4, 0xFFD8C36A, true);
        this.chest(6, 4, 0xFFD8C36A, true);
        for (int x = 3; x < 5; x++) {
            this.chest(x, 6, shade(denim, 0.75), false);
        }
    }

    private void vest(int color, int shirt) {
        this.body(0xFFE6E1D6, 0, 12);
        this.arms(0xFFE6E1D6, 0, 10);
        this.jacket(color, 0, 10);
        this.chest(3, 0, 0, true);
        this.chest(4, 0, 0, true);
        this.chest(3, 1, 0, true);
        this.chest(4, 1, 0, true);
        this.chest(3, 1, shade(shirt, 0.9), false);
        this.chest(4, 1, shade(shirt, 0.9), false);
        for (int y = 3; y < 10; y += 2) {
            this.chest(3, y, 0xFFD8C36A, true);
        }
    }

    // The Law and the traders.

    /** White over green with the yellow flower, as on their shields. */
    private void law() {
        int skin = SKIN[1];
        this.head(skin);
        this.hair(4, HAIR[1]);
        this.eyes(EYES[3], HAIR[0], skin);
        this.arms(0xFF2F4A34, 0, 9);
        this.arms(0xFF3A2C20, 9, 12);
        this.body(0xFFEDEAE0, 0, 12);
        this.legs(0xFF2F4A34, 0, 8);
        this.legs(0xFF2A211A, 8, 12);
        for (int y = 0; y < 12; y++) {
            this.chest(0, y, 0xFF2F4A34, false);
            this.chest(7, y, 0xFF2F4A34, false);
        }
        int gold = 0xFFF0C53C;
        for (int[] at : new int[][] {{3, 3}, {4, 3}, {2, 4}, {5, 4}, {2, 5}, {5, 5}, {3, 6}, {4, 6}}) {
            this.chest(at[0], at[1], gold, false);
        }
        this.chest(3, 4, 0xFFB5782A, false);
        this.chest(4, 4, 0xFFB5782A, false);
        this.chest(3, 5, 0xFFB5782A, false);
        this.chest(4, 5, 0xFFB5782A, false);
        this.belt(0xFF3A2A1C);
        // A dark scarf up over the chin.
        for (int x = 0; x < 8; x++) {
            this.face(x, 6, 0xFF2B4030, true);
            this.face(x, 7, 0xFF24372A, true);
        }
        this.patch(32, 14, 8, 2, 0xFF2B4030, 0.9);
        this.patch(48, 14, 8, 2, 0xFF2B4030, 0.9);
        this.patch(56, 14, 8, 2, 0xFF2B4030, 0.9);
    }

    private void mabel() {
        int skin = SKIN[0], hair = 0xFFC2632E;
        this.head(skin);
        this.arms(skin, 0, 12);
        this.hair(2, hair);
        this.eyes(EYES[1], hair, skin);
        this.face(1, 5, 0xFFEBA58F, false);
        this.face(6, 5, 0xFFEBA58F, false);
        this.legs(0xFF5A6B3C, 0, 10);
        this.legs(0xFF5A3A24, 10, 12);
        this.stripes(0xFFF1E7CF, 0xFFD7553A);
        // Apron, with an apple on it.
        for (int y = 3; y < 12; y++) {
            for (int x = 1; x < 7; x++) {
                this.chest(x, y, shade(0xFF6F8F45, 1.05 - y * 0.012), true);
            }
        }
        for (int[] at : new int[][] {{3, 6}, {4, 6}, {3, 7}, {4, 7}}) {
            this.chest(at[0], at[1], 0xFFF3C93B, true);
        }
        this.chest(4, 5, 0xFF7A4B24, true);
        this.overLegs(0xFF6F8F45, 0, 4);
        // Straw hat.
        this.cap(0xFFE2C26B, true);
    }

    private void kairo() {
        int skin = SKIN[4], hair = 0xFF17171C;
        this.head(skin);
        this.arms(skin, 0, 12);
        this.hair(4, hair);
        this.eyes(0xFF5FD9CF, hair, skin);
        this.beard(hair, false);
        this.legs(0xFF26262E, 0, 12);
        this.body(0xFF2A2A33, 0, 12);
        this.arms(0xFF2A2A33, 0, 5);
        this.jacket(0xFF3A2D26, 3, 12);
        for (int x = 2; x < 6; x++) {
            this.chest(x, 4, 0xFF6BE3D8, true);
            this.chest(x, 6, 0xFF6BE3D8, true);
            this.chest(x, 8, 0xFF6BE3D8, true);
        }
        this.sleeves(0xFF4A3A30, 7, 11);
        this.face(6, 2, 0xFF7A4B38, false); // a scar through the brow
        this.face(6, 5, 0xFF7A4B38, false);
    }

    private void vesper() {
        int skin = 0xFFE9DCE8, hair = 0xFFEDE8F6;
        this.head(skin);
        this.arms(skin, 0, 12);
        this.hair(2, hair);
        this.eyes(0xFFB34DFF, 0xFFB9A9CC, skin);
        this.legs(0xFF2B1E3A, 0, 12);
        this.body(0xFF3A2752, 0, 12);
        this.arms(0xFF3A2752, 0, 11);
        this.jacket(0xFF22162F, 0, 12);
        for (int y = 0; y < 12; y++) {
            for (int x = 2; x < 6; x++) {
                this.chest(x, y, 0, true);
            }
        }
        for (int[] at : new int[][] {{3, 2}, {4, 2}, {3, 3}, {4, 3}}) {
            this.chest(at[0], at[1], 0xFF2FC7A8, false);
        }
        this.sleeves(0xFF22162F, 6, 12);
        this.overLegs(0xFF22162F, 0, 9);
    }

    private void pete() {
        int skin = 0xFFD9B892, hair = 0xFF7D6A4C;
        this.head(skin);
        this.arms(skin, 0, 12);
        this.legs(skin, 0, 12);
        this.hair(3, hair);
        // Eyes wide open, looking two ways.
        this.eyes(0xFF6B8E3A, hair, skin);
        this.face(1, 4, 0xFF5E7A34, false);
        this.face(2, 4, 0xFFFFFFFF, false);
        this.face(1, 5, 0xFFB88F6C, false);
        this.face(2, 5, 0xFFB88F6C, false);
        this.face(5, 5, 0xFFB88F6C, false);
        this.face(6, 5, 0xFFB88F6C, false);
        this.beard(hair, true);
        this.face(3, 6, 0xFF4A2A22, false);
        this.face(4, 6, 0xFFEDE6CF, false);
        this.body(0xFF8A8268, 0, 12);
        this.arms(0xFF6E6852, 0, 8);
        this.jacket(0xFF5F5A43, 0, 11);
        for (int y = 0; y < 11; y++) {
            for (int x = 3; x < 6; x++) {
                this.chest(x, y, 0, true);
            }
        }
        for (int[] at : new int[][] {{1, 8}, {2, 3}, {6, 6}}) {
            this.chest(at[0], at[1], 0xFF9C7A3C, true); // patches
        }
        this.chest(4, 5, 0xFF5C5642, false);
        this.chest(3, 9, 0xFF5C5642, false);
        this.legs(0xFF5B5648, 0, 9);
        this.dot(5, 27, skin); // a hole at the knee
        this.dot(6, 27, skin);
        this.legs(0xFF8C2F2F, 10, 12);
        this.cap(0xFF7A4A3A, true);
    }

    private void brona() {
        int skin = SKIN[2], hair = 0xFF8E3B1E;
        this.head(skin);
        this.arms(skin, 0, 12);
        this.hair(1, hair);
        this.eyes(EYES[4], hair, skin);
        this.face(1, 6, 0xFF6B5848, false); // soot
        this.face(6, 3, 0xFF7A6552, false);
        this.legs(0xFF3B3B40, 0, 9);
        this.legs(0xFF2A2320, 9, 12);
        this.body(0xFF8A8F98, 0, 12);
        this.jacket(0xFF5B3B24, 2, 12);
        for (int x = 0; x < 8; x++) {
            this.chest(x, 2, x == 1 || x == 6 ? 0xFF5B3B24 : 0, true);
        }
        this.patch(32, 38, 8, 7, 0xFF5B3B24, 0);
        for (int y = 2; y < 9; y++) {
            for (int x = 0; x < 8; x++) {
                this.dot(32 + x, 36 + y, 0);
            }
        }
        this.sleeves(0xFF3E2A1B, 7, 12);
        this.overLegs(0xFF5B3B24, 0, 5);
        for (int x = 0; x < 8; x++) {
            this.face(x, 1, 0xFF3B2A20, true); // goggles pushed up
        }
        for (int x : new int[] {1, 2, 5, 6}) {
            this.face(x, 1, 0xFFE88A2E, true);
        }
    }

    private void nyx() {
        int skin = SKIN[7], hair = 0xFF2F1A3E;
        this.head(skin);
        this.arms(skin, 0, 12);
        this.hair(2, hair);
        this.eyes(0xFF58C46A, hair, skin);
        this.legs(0xFF35204A, 0, 12);
        this.body(0xFF6A2E7C, 0, 12);
        this.arms(0xFF6A2E7C, 0, 10);
        this.jacket(0xFF4A2058, 6, 12);
        this.overLegs(0xFF4A2058, 0, 10);
        int[] vials = {0xFFFF5E7A, 0xFF5EC8FF, 0xFF8CFF7A, 0xFFFFB84D};
        for (int i = 0; i < 4; i++) {
            this.chest(i * 2, 6, 0xFFD8D2C4, true);
            this.chest(i * 2, 7, vials[i], true);
            this.chest(i * 2, 8, vials[i], true);
        }
        this.sleeves(0xFF4A2058, 6, 10);
        // A pointed hat's band and brim.
        this.cap(0xFF3A1A4A, true);
        for (int x = 32; x < 64; x++) {
            this.dot(x, 10, 0xFFE8A6FF);
        }
    }
}
