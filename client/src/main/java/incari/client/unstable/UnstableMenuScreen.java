package incari.client.unstable;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The main menu while the page draws the Unstable SMP menu over the game ({@link MenuBridge}): a
 * screen with nothing of its own, so the game draws only a plain backdrop under the page's menu.
 * It takes the title screen's place ({@link Unstable#tick}).
 */
public final class UnstableMenuScreen extends Screen {

    private final boolean inWorld;

    public UnstableMenuScreen() {
        this(false);
    }

    /** With a world behind it: Settings from the pause menu, and the world stays stopped. */
    public UnstableMenuScreen(final boolean inWorld) {
        super(Component.literal("Unstable SMP"));
        this.inWorld = inWorld;
    }

    @Override
    public boolean isPauseScreen() {
        return this.inWorld;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    /** A key bound on the menu's Key Binds page takes the next key pressed. */
    @Override
    public boolean keyPressed(final KeyEvent event) {
        return Unstable.keyPressed(InputConstants.getKey(event)) || super.keyPressed(event);
    }

    @Override
    public void extractBackground(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {
        graphics.fill(0, 0, this.width, this.height, 0xFF12122C);
    }
}
