package incari.client.mods;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Something a mod puts on the screen: how big it is, what it draws, and where. A place is kept as the edge or
 * middle it's nearest to and how far from it, so it stays put whatever size the window is.
 */
abstract class Piece {

    static final double SMALLEST = 0.5, LARGEST = 3;

    final Mod mod;
    /** 0 the left or top, 1 the middle, 2 the right or bottom; then how far from there its same edge (or middle) is. */
    int sideX, sideY;
    double offX, offY, scale = 1;
    private final int firstX, firstY;
    private final double firstOffX, firstOffY;
    /** Its size unscaled, as {@link #measure} last found it. */
    int w = 10, h = 10;

    Piece(Mod mod, int sideX, int sideY, double offX, double offY) {
        this.mod = mod;
        this.firstX = this.sideX = sideX;
        this.firstY = this.sideY = sideY;
        this.firstOffX = this.offX = offX;
        this.firstOffY = this.offY = offY;
        mod.piece = this;
    }

    void reset() {
        this.sideX = this.firstX;
        this.sideY = this.firstY;
        this.offX = this.firstOffX;
        this.offY = this.firstOffY;
        this.scale = 1;
    }

    /** Works out {@link #w} and {@link #h}; false when there's nothing to show. {@code sample}: as the editor shows it. */
    abstract boolean measure(Minecraft minecraft, Font font, boolean sample);

    /** Draws it with its top left corner at 0, 0, just after {@link #measure}. */
    abstract void draw(GuiGraphicsExtractor graphics, Minecraft minecraft, Font font, boolean sample);

    double wide() {
        return this.w * this.scale;
    }

    double tall() {
        return this.h * this.scale;
    }

    double x(int screen) {
        double x = switch (this.sideX) {
            case 0 -> this.offX;
            case 1 -> screen / 2.0 - this.wide() / 2 + this.offX;
            default -> screen - this.wide() + this.offX;
        };
        return Math.max(0, Math.min(screen - this.wide(), x));
    }

    double y(int screen) {
        double y = switch (this.sideY) {
            case 0 -> this.offY;
            case 1 -> screen / 2.0 - this.tall() / 2 + this.offY;
            default -> screen - this.tall() + this.offY;
        };
        return Math.max(0, Math.min(screen - this.tall(), y));
    }

    /** Puts its top left corner there, kept from whichever side its middle is nearest. */
    void place(double x, double y, int screenW, int screenH) {
        x = Math.max(0, Math.min(screenW - this.wide(), x));
        y = Math.max(0, Math.min(screenH - this.tall(), y));
        double midX = x + this.wide() / 2, midY = y + this.tall() / 2;
        this.sideX = midX < screenW / 3.0 ? 0 : midX > screenW * 2 / 3.0 ? 2 : 1;
        this.sideY = midY < screenH / 3.0 ? 0 : midY > screenH * 2 / 3.0 ? 2 : 1;
        this.offX = switch (this.sideX) {
            case 0 -> x;
            case 1 -> x - (screenW / 2.0 - this.wide() / 2);
            default -> x - (screenW - this.wide());
        };
        this.offY = switch (this.sideY) {
            case 0 -> y;
            case 1 -> y - (screenH / 2.0 - this.tall() / 2);
            default -> y - (screenH - this.tall());
        };
    }

    void render(GuiGraphicsExtractor graphics, Minecraft minecraft, Font font, boolean sample) {
        graphics.pose().pushMatrix();
        double x = this.x(graphics.guiWidth()), y = this.y(graphics.guiHeight());
        graphics.pose().translate((float) Math.round(x), (float) Math.round(y));
        graphics.pose().scale((float) this.scale, (float) this.scale);
        this.draw(graphics, minecraft, font, sample);
        graphics.pose().popMatrix();
    }
}
