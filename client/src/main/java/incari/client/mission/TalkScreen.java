package incari.client.mission;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * A conversation with one of Market Street's traders, played as a scene: the camera cuts between the
 * two, the lines type themselves out over the black bars (the page draws them, {@link #write}), a
 * click or Space goes on, and then the trade is laid out, item for item. Nothing goes to the chat.
 * The server makes the trade; this shows its last line once it has. Client, render thread.
 */
final class TalkScreen extends Screen {

    private enum Phase { TALK, OFFER, WAIT, AFTER }

    private static final int W = 268, H = 112, FOUR = 4;

    private final int shop;
    private final Deals.Shop who;
    private final List<ItemStack> goods;
    private final List<ItemStack> asked = new ArrayList<>();
    private String[] lines;
    private int line;
    private long since;
    private Phase phase = Phase.TALK;
    private boolean told;
    private String problem = "";
    /** Whether the game's own HUD was off already (F1). */
    private final boolean hudWasHidden;

    TalkScreen(int shop, boolean chat) {
        super(Component.literal(Deals.SHOPS[shop].name()));
        this.shop = shop;
        // No hotbar, hand or crosshair in the picture, as in the briefings.
        var hud = Minecraft.getInstance().gui.hud;
        this.hudWasHidden = hud.isHidden();
        if (!this.hudWasHidden) {
            hud.toggle();
        }
        this.who = Deals.SHOPS[shop];
        LocalPlayer player = Minecraft.getInstance().player;
        List<ItemStack> all = new ArrayList<>();
        if (player != null) {
            for (ItemStack stack : Deals.goods(shop, player.registryAccess())) {
                // Bottles of a kind as one, with their number.
                ItemStack same = null;
                for (ItemStack seen : all) {
                    if (ItemStack.isSameItemSameComponents(seen, stack)) {
                        same = seen;
                    }
                }
                if (same == null) {
                    all.add(stack.copy());
                } else {
                    same.setCount(same.getCount() + stack.getCount());
                }
            }
            for (Deals.Price price : this.who.price()) {
                ItemStack shown = price.law() ? MissionKit.lawPiece(player, price.item()) : new ItemStack(price.item());
                shown.setCount(Deals.asked(player.getInventory(), price));
                this.asked.add(shown);
            }
        }
        this.goods = all;
        this.lines = chat ? this.who.again() : this.who.greeting();
        if (chat) {
            this.phase = Phase.AFTER;
        }
        this.say(0);
    }

    // The scene.

    private void say(int next) {
        this.line = next;
        this.since = Util.getMillis();
        boolean mine = this.lines[next].startsWith("-");
        Vec3 there = this.who.at();
        double yaw = this.who.yaw() * Mth.DEG_TO_RAD;
        Vec3 ahead = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        Vec3 side = new Vec3(ahead.z, 0, -ahead.x);
        LocalPlayer player = Minecraft.getInstance().player;
        if (mine && player != null) {
            Cinema.talk(there.add(ahead.scale(0.75)).add(side.scale(this.shop == Deals.ALLEY ? 0.9 : -0.9)).add(0, 1.9, 0), player.getEyePosition().add(0, -0.18, 0));
        } else {
            double turn = next % 2 == 0 ? 0.85 : -0.7;
            // In front of the player's own body, however close they stand.
            double back = player == null ? 2.3 : Mth.clamp(player.position().distanceTo(there) - 0.75, 1.6, 2.3);
            Cinema.talk(there.add(ahead.scale(back)).add(side.scale(turn)).add(0, 1.86, 0), there.add(0, 1.52, 0));
        }
    }

    private String text() {
        String text = this.lines[this.line];
        return text.startsWith("-") ? text.substring(1) : text;
    }

    private int typed() {
        return Math.min(this.text().length(), (int) ((Util.getMillis() - this.since) / 24));
    }

    private void go() {
        if (this.phase == Phase.OFFER || this.phase == Phase.WAIT) {
            return;
        }
        if (this.typed() < this.text().length()) {
            this.since = Util.getMillis() - 100_000; // the whole line at once
        } else if (this.line + 1 < this.lines.length) {
            this.say(this.line + 1);
        } else if (this.phase == Phase.TALK) {
            this.phase = Phase.OFFER;
            this.since = Util.getMillis();
        } else {
            this.onClose();
        }
    }

    /** What the page draws: the bars, the line so far, and the hint. */
    void write(JsonObject hud, int done) {
        if (this.phase == Phase.WAIT) {
            if ((done & 1 << this.shop) != 0) {
                this.phase = Phase.AFTER;
                this.lines = this.who.thanks();
                this.say(0);
            } else if (Util.getMillis() - this.since > 3000) {
                this.phase = Phase.OFFER;
                this.problem = "You don't have everything they want";
            }
        }
        hud.addProperty("cine", true);
        hud.addProperty("talk", this.phase.name());
        if (this.phase == Phase.TALK || this.phase == Phase.AFTER) {
            boolean mine = this.lines[this.line].startsWith("-");
            hud.addProperty("speaker", mine ? Minecraft.getInstance().getUser().getName() : this.who.name());
            hud.addProperty("caption", this.text().substring(0, this.typed()));
            hud.addProperty("whole", this.text());
            hud.addProperty("hint", "Click \u2022 Next");
            // A line left alone goes on by itself.
            if (Util.getMillis() - this.since > 2600 + this.text().length() * 62L && Util.getMillis() - this.since < 90_000) {
                this.go();
            }
        } else {
            hud.addProperty("hint", "Esc \u2022 Leave");
        }
    }

    // The trade.

    /** A second row of goods makes it taller. */
    private int tall() {
        return this.goods.size() > FOUR ? H + 22 : H;
    }

    private int left() {
        return (this.width - W) / 2;
    }

    private int top() {
        return (this.height - this.tall()) / 2 + 6;
    }

    private boolean over(double x, double y, int button) {
        int bx = this.left() + (button == 0 ? 20 : W / 2 + 6), by = this.top() + this.tall() - 26;
        return x >= bx && x < bx + W / 2 - 26 && y >= by && y < by + 18;
    }

    private void accept() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || this.phase != Phase.OFFER) {
            return;
        }
        this.problem = "";
        this.phase = Phase.WAIT;
        this.since = Util.getMillis();
        player.connection.sendCommand("unstable deal " + this.shop);
    }

    @Override
    public void extractRenderState(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {
        super.extractRenderState(graphics, mouseX, mouseY, a);
        if (this.phase != Phase.OFFER && this.phase != Phase.WAIT) {
            return;
        }
        int x = this.left(), y = this.top();
        graphics.fill(x - 2, y - 2, x + W + 2, y + this.tall() + 2, 0xFF05060B);
        graphics.fill(x, y, x + W, y + this.tall(), 0xF0141A26);
        graphics.outline(x + 2, y + 2, W - 4, this.tall() - 4, 0xFFFFD479);
        graphics.centeredText(this.font, this.who.shop(), x + W / 2, y + 9, 0xFFFFD479);
        graphics.centeredText(this.font, "You give", x + 64, y + 24, 0xFFD3DBE4);
        graphics.centeredText(this.font, "You get", x + W - 64, y + 24, 0xFFD3DBE4);
        ItemStack hovered = this.row(graphics, this.asked, x + 64, y + 37, mouseX, mouseY);
        ItemStack hovered2 = this.row(graphics, this.goods, x + W - 64, y + 37, mouseX, mouseY);
        // The arrow between them.
        int ax = x + W / 2, ay = y + 46;
        graphics.fill(ax - 9, ay - 2, ax + 3, ay + 2, 0xFF7CF0A2);
        for (int i = 0; i < 6; i++) {
            graphics.fill(ax + 3 + i, ay - 6 + i, ax + 4 + i, ay + 6 - i, 0xFF7CF0A2);
        }
        graphics.centeredText(this.font, this.problem.isEmpty() ? "Hover an item to see what it does" : this.problem, x + W / 2, y + this.tall() - 44,
                this.problem.isEmpty() ? 0xFF8B96C0 : 0xFFFF857B);
        String[] labels = {this.phase == Phase.WAIT ? "..." : "Trade", "Not now"};
        for (int button = 0; button < 2; button++) {
            int bx = x + (button == 0 ? 20 : W / 2 + 6), by = y + this.tall() - 26, bw = W / 2 - 26;
            boolean lit = this.over(mouseX, mouseY, button);
            graphics.fill(bx, by, bx + bw, by + 18, lit ? 0xFFFFD479 : button == 0 ? 0xFF7CF0A2 : 0xFF6C7BB8);
            graphics.fill(bx + 1, by + 1, bx + bw - 1, by + 17, lit ? 0xFF34406E : button == 0 ? 0xFF1B4A33 : 0xFF1C2440);
            graphics.centeredText(this.font, labels[button], bx + bw / 2, by + 5, 0xFFFFFFFF);
        }
        ItemStack tip = hovered.isEmpty() ? hovered2 : hovered;
        if (!tip.isEmpty()) {
            graphics.setComponentTooltipForNextFrame(this.font, Screen.getTooltipFromItem(Minecraft.getInstance(), tip), mouseX, mouseY);
        }
    }

    private ItemStack row(GuiGraphicsExtractor graphics, List<ItemStack> stacks, int middle, int y, int mouseX, int mouseY) {
        ItemStack hovered = ItemStack.EMPTY;
        int put = 0, x = middle - Math.min(FOUR, stacks.size()) * 11;
        for (ItemStack stack : stacks) {
            if (put++ == FOUR) {
                x = middle - (stacks.size() - FOUR) * 11;
                y += 22;
            }
            graphics.fill(x, y, x + 20, y + 20, 0xFF4A5684);
            graphics.fill(x + 1, y + 1, x + 19, y + 19, 0xFF222B4A);
            graphics.item(stack, x + 2, y + 2);
            graphics.itemDecorations(this.font, stack, x + 2, y + 2);
            if (mouseX >= x && mouseX < x + 20 && mouseY >= y && mouseY < y + 20) {
                hovered = stack;
            }
            x += 22;
        }
        return hovered;
    }

    @Override
    public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {}

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(final KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE) {
            this.onClose();
        } else if (key == InputConstants.KEY_SPACE || key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            if (this.phase == Phase.OFFER) {
                this.accept();
            } else {
                this.go();
            }
        }
        return true;
    }

    @Override
    public boolean mouseClicked(final MouseButtonEvent event, final boolean doubleClick) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return true;
        }
        if (this.phase == Phase.OFFER) {
            if (this.over(event.x(), event.y(), 0)) {
                this.accept();
            } else if (this.over(event.x(), event.y(), 1)) {
                this.onClose();
            }
        } else {
            this.go();
        }
        return true;
    }

    @Override
    public void removed() {
        super.removed();
        Cinema.talkOver();
        var hud = Minecraft.getInstance().gui.hud;
        if (hud.isHidden() != this.hudWasHidden) {
            hud.toggle();
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (!this.told && player != null) {
            this.told = true;
            player.connection.sendCommand("unstable talkover");
        }
    }
}
