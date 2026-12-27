package incari.client.mods;

import com.mojang.blaze3d.platform.InputConstants;
import incari.client.unstable.Backdrop;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

/**
 * Where everything the mods put on the screen is moved about: dragged, with the edges, the middle and each other to
 * snap to; sized by a corner or the wheel; nudged with the arrow keys; or put back.
 */
public final class HudEditorScreen extends Screen {

    private static final int SNAP = 5, HANDLE = 6;

    private final Screen parent;
    private final List<Piece> pieces = new ArrayList<>();
    private @Nullable Piece chosen;
    private boolean moving, sizing;
    private double grabX, grabY;
    private int guideX = -1, guideY = -1;
    /** Asked once more before everything's put back. */
    private long sureUntil;

    public HudEditorScreen(Screen parent, @Nullable Piece chosen) {
        super(Component.literal("HUD Editor"));
        this.parent = parent;
        this.chosen = chosen;
        for (Piece piece : Mods.PIECES) {
            if (piece.mod.on) {
                this.pieces.add(piece);
            }
        }
    }

    private int shownX(Piece piece) {
        return (int) Math.round(piece.x(this.width));
    }

    private int shownY(Piece piece) {
        return (int) Math.round(piece.y(this.height));
    }

    /** The one under the mouse: the smallest, where they overlap. */
    private @Nullable Piece at(double mx, double my) {
        Piece found = null;
        for (Piece piece : this.pieces) {
            if (Look.in(mx, my, this.shownX(piece) - 2, this.shownY(piece) - 2, piece.wide() + 4, piece.tall() + 4)
                    && (found == null || piece == this.chosen || found != this.chosen && piece.wide() * piece.tall() < found.wide() * found.tall())) {
                found = piece;
            }
        }
        return found;
    }

    private boolean onHandle(@Nullable Piece piece, double mx, double my) {
        return piece != null && Look.in(mx, my, this.shownX(piece) + piece.wide() - HANDLE + 2, this.shownY(piece) + piece.tall() - HANDLE + 2, HANDLE + 3, HANDLE + 3);
    }

    // The bar of buttons, in the middle where nothing starts out; gone while something's being moved.

    private static final String[] BUTTONS = {"Done", "Reset this", "Reset all"};
    private static final int BUTTON_W = 74, BUTTON_H = 18;

    private int buttonX(int i) {
        return this.width / 2 - (BUTTONS.length * (BUTTON_W + 4) - 4) / 2 + i * (BUTTON_W + 4);
    }

    private int buttonY() {
        return this.height / 2 - 48;
    }

    @Override
    public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {
        if (this.minecraft.level == null) {
            if (!Backdrop.draw(graphics, this.width, this.height)) {
                graphics.fill(0, 0, this.width, this.height, 0xFF0B0616);
            }
        }
        graphics.fill(0, 0, this.width, this.height, 0x5008040F);
    }

    @Override
    public void extractRenderState(final GuiGraphicsExtractor g, final int mouseX, final int mouseY, final float a) {
        int cx = this.width / 2, cy = this.height / 2;
        g.fill(cx, 0, cx + 1, this.height, 0x28F050FF);
        g.fill(0, cy, this.width, cy + 1, 0x28F050FF);
        if (this.minecraft.level == null) {
            // No game behind it: where the hotbar will be.
            Look.box(g, cx - 91, this.height - 22, 182, 22, 0x60000000, 0x60FFFFFF);
            g.centeredText(this.font, "Hotbar", cx, this.height - 15, 0x90FFFFFF);
        }
        for (Piece piece : this.pieces) {
            piece.measure(this.minecraft, this.font, true);
        }
        Piece over = this.moving || this.sizing ? this.chosen : this.at(mouseX, mouseY);
        for (Piece piece : this.pieces) {
            piece.render(g, this.minecraft, this.font, true);
        }
        g.nextStratum();
        for (Piece piece : this.pieces) {
            boolean one = piece == this.chosen;
            int x = this.shownX(piece) - 2, y = this.shownY(piece) - 2, w = (int) Math.round(piece.wide()) + 4, h = (int) Math.round(piece.tall()) + 4;
            if (one || piece == over) {
                g.fill(x, y, x + w, y + h, 0x28F050FF);
            }
            g.outline(x, y, w, h, one ? Look.PINK : piece == over ? 0xFFD08BFF : 0x809B2BE0);
            if (one) {
                Look.box(g, x + w - HANDLE + 1, y + h - HANDLE + 1, HANDLE, HANDLE, Look.TEXT, Look.PINK);
            }
        }
        if (this.moving || this.sizing) {
            if (this.guideX >= 0) {
                g.fill(this.guideX, 0, this.guideX + 1, this.height, 0xFFFFE34D);
            }
            if (this.guideY >= 0) {
                g.fill(0, this.guideY, this.width, this.guideY + 1, 0xFFFFE34D);
            }
        }
        if (over != null) {
            String name = over.mod.name + "  " + Math.round(over.scale * 100) + "%";
            int tw = this.font.width(name) + 6;
            int tx = Math.clamp(this.shownX(over) + (int) Math.round(over.wide() / 2) - tw / 2, 1, Math.max(1, this.width - tw - 1));
            int ty = this.shownY(over) - 16;
            if (ty < 1) {
                ty = this.shownY(over) + (int) Math.round(over.tall()) + 4;
            }
            Look.box(g, tx, ty, tw, 13, 0xF0160B2C, Look.PURPLE);
            g.text(this.font, name, tx + 3, ty + 3, Look.TEXT, true);
        }
        if (this.moving || this.sizing) {
            return;
        }
        int by = this.buttonY();
        for (int i = 0; i < BUTTONS.length; i++) {
            boolean usable = i != 1 || this.chosen != null;
            boolean hit = usable && Look.in(mouseX, mouseY, this.buttonX(i), by, BUTTON_W, BUTTON_H);
            String name = i == 2 && this.sureUntil > Util.getMillis() ? "Sure?" : BUTTONS[i];
            Look.box(g, this.buttonX(i), by, BUTTON_W, BUTTON_H, hit ? 0xFFC23BD6 : i == 0 ? 0xF07A1F9C : 0xF02A1849, hit ? Look.TEXT : usable ? Look.PINK : Look.LINE);
            g.centeredText(this.font, name, this.buttonX(i) + BUTTON_W / 2, by + 5, usable ? Look.TEXT : Look.DIM);
        }
        g.centeredText(this.font, this.pieces.isEmpty() ? "Nothing to move yet: turn on something from the HUD tab first"
                : "Drag to move, pull the corner or scroll to resize", cx, by + BUTTON_H + 6, 0xFFE6D6FF);
    }

    /** Moves the chosen one there, and to whatever's close enough to line up with. */
    private void move(Piece piece, double x, double y, boolean snap) {
        this.guideX = this.guideY = -1;
        double w = piece.wide(), h = piece.tall();
        if (snap) {
            double nearX = SNAP + 0.01, nearY = SNAP + 0.01, toX = x, toY = y;
            List<double[]> xs = new ArrayList<>(), ys = new ArrayList<>(); // where it'd go, and the line to show for it
            xs.add(new double[] {4, 4});
            xs.add(new double[] {this.width - 4 - w, this.width - 5});
            xs.add(new double[] {this.width / 2.0 - w / 2, this.width / 2.0});
            ys.add(new double[] {4, 4});
            ys.add(new double[] {this.height - 4 - h, this.height - 5});
            ys.add(new double[] {this.height / 2.0 - h / 2, this.height / 2.0});
            for (Piece other : this.pieces) {
                if (other != piece) {
                    double ox = this.shownX(other), oy = this.shownY(other), ow = other.wide(), oh = other.tall();
                    xs.add(new double[] {ox, ox});
                    xs.add(new double[] {ox + ow - w, ox + ow});
                    xs.add(new double[] {ox + ow / 2 - w / 2, ox + ow / 2});
                    xs.add(new double[] {ox + ow + 2, ox + ow + 1});
                    xs.add(new double[] {ox - w - 2, ox - 1});
                    ys.add(new double[] {oy, oy});
                    ys.add(new double[] {oy + oh - h, oy + oh});
                    ys.add(new double[] {oy + oh / 2 - h / 2, oy + oh / 2});
                    ys.add(new double[] {oy + oh + 2, oy + oh + 1});
                    ys.add(new double[] {oy - h - 2, oy - 1});
                }
            }
            for (double[] to : xs) {
                if (Math.abs(to[0] - x) < nearX) {
                    nearX = Math.abs(to[0] - x);
                    toX = to[0];
                    this.guideX = Math.clamp((int) to[1], 0, this.width - 1);
                }
            }
            for (double[] to : ys) {
                if (Math.abs(to[0] - y) < nearY) {
                    nearY = Math.abs(to[0] - y);
                    toY = to[0];
                    this.guideY = Math.clamp((int) to[1], 0, this.height - 1);
                }
            }
            x = toX;
            y = toY;
        }
        piece.place(x, y, this.width, this.height);
        Mods.changed();
    }

    /** Sizes it from its top left corner, which stays where it is unless that would put it off the screen. */
    private void size(Piece piece, double scale) {
        double x = piece.x(this.width), y = piece.y(this.height);
        double most = Math.min(Piece.LARGEST, Math.min(this.width / (double) piece.w, this.height / (double) piece.h));
        piece.scale = Math.clamp(Math.round(scale * 20) / 20.0, Piece.SMALLEST, Math.max(Piece.SMALLEST, most));
        piece.place(x, y, this.width, this.height);
        Mods.changed();
    }

    @Override
    public boolean mouseClicked(final MouseButtonEvent event, final boolean doubleClick) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return true;
        }
        double mx = event.x(), my = event.y();
        for (int i = 0; i < BUTTONS.length; i++) {
            if (Look.in(mx, my, this.buttonX(i), this.buttonY(), BUTTON_W, BUTTON_H)) {
                this.press(i);
                return true;
            }
        }
        if (this.onHandle(this.chosen, mx, my)) {
            this.sizing = true;
            return true;
        }
        Piece piece = this.at(mx, my);
        this.chosen = piece;
        if (piece != null) {
            this.moving = true;
            this.guideX = this.guideY = -1;
            this.grabX = mx - piece.x(this.width);
            this.grabY = my - piece.y(this.height);
        }
        return true;
    }

    private void press(int button) {
        switch (button) {
            case 0 -> this.onClose();
            case 1 -> {
                if (this.chosen != null) {
                    this.chosen.reset();
                    Mods.changed();
                }
            }
            default -> {
                if (this.sureUntil > Util.getMillis()) {
                    this.sureUntil = 0;
                    for (Piece piece : Mods.PIECES) {
                        piece.reset();
                    }
                    Mods.changed();
                } else {
                    this.sureUntil = Util.getMillis() + 3000;
                }
            }
        }
    }

    @Override
    public boolean mouseDragged(final MouseButtonEvent event, final double dx, final double dy) {
        Piece piece = this.chosen;
        if (piece == null) {
            return true;
        }
        if (this.moving) {
            this.move(piece, event.x() - this.grabX, event.y() - this.grabY, !event.hasShiftDown());
        } else if (this.sizing) {
            this.size(piece, Math.max((event.x() - piece.x(this.width)) / piece.w, (event.y() - piece.y(this.height)) / piece.h));
        }
        return true;
    }

    @Override
    public boolean mouseReleased(final MouseButtonEvent event) {
        this.moving = this.sizing = false;
        return true;
    }

    @Override
    public boolean mouseScrolled(final double x, final double y, final double scrollX, final double scrollY) {
        Piece piece = this.at(x, y);
        if (piece != null && scrollY != 0) {
            this.chosen = piece;
            this.size(piece, piece.scale + Math.signum(scrollY) * 0.1);
        }
        return true;
    }

    @Override
    public boolean keyPressed(final KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE || event.key() == InputConstants.KEY_RSHIFT) {
            this.onClose();
            return true;
        }
        int x = event.key() == InputConstants.KEY_LEFT ? -1 : event.key() == InputConstants.KEY_RIGHT ? 1 : 0;
        int y = event.key() == InputConstants.KEY_UP ? -1 : event.key() == InputConstants.KEY_DOWN ? 1 : 0;
        if (this.chosen != null && (x != 0 || y != 0)) {
            int by = event.hasShiftDown() ? 10 : 1;
            this.move(this.chosen, this.shownX(this.chosen) + x * by, this.shownY(this.chosen) + y * by, false);
            return true;
        }
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    @Override
    public void onClose() {
        Mods.save();
        this.minecraft.gui.setScreen(this.parent);
    }
}
