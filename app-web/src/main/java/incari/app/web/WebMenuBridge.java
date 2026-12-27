package incari.app.web;

import incari.client.unstable.MenuBridge;
import org.teavm.jso.JSBody;

/**
 * The page's Unstable SMP menu ({@code src/main/ts/unstable.ts}) through {@code window.__unstable},
 * which the page sets up before the game starts. Game thread (the page's).
 */
final class WebMenuBridge implements MenuBridge {

    @Override
    public boolean available() {
        return present();
    }

    @Override
    public void setVisible(boolean visible) {
        show(visible);
    }

    @Override
    public String takeAction() {
        return action();
    }

    @Override
    public String takeEvents() {
        return events();
    }

    @Override
    public boolean wantsModel() {
        return wants();
    }

    @Override
    public void putModel(String json) {
        model(json);
    }

    @Override
    public void hud(String json) {
        setHud(json);
    }

    @Override
    public int difficulty() {
        return difficultyLevel();
    }

    @Override
    public String takeDev() {
        return dev();
    }

    @Override
    public String takeBackdrop() {
        return backdrop();
    }

    @Override
    public boolean canSave() {
        return storageSaves();
    }

    @Override
    public boolean muted() {
        return isMuted();
    }

    @Override
    public String playerName() {
        return chosenName();
    }

    @Override
    public double picture() {
        return pictureScale();
    }

    @JSBody(script = "return window.__incariScale || 1;")
    private static native double pictureScale();

    @Override
    public int minutes() {
        return minutesToday();
    }

    @JSBody(script = "var d = new Date(); return d.getHours() * 60 + d.getMinutes();")
    private static native int minutesToday();

    @JSBody(script = "return window.__unstable.playerName || '';")
    private static native String chosenName();

    @Override
    public int skinVersion() {
        return version();
    }

    @Override
    public String skinData() {
        return data();
    }

    @Override
    public boolean skinSlim() {
        return slim();
    }

    @Override
    public String asset(String name) {
        return file(name);
    }

    @Override
    public void campaign(String json) {
        progress(json);
    }

    @JSBody(params = "json", script = "window.__unstable.campaign(json);")
    private static native void progress(String json);

    @JSBody(params = "name", script = "return window.__unstable.asset(name);")
    private static native String file(String name);

    @JSBody(script = "return !!window.__unstable;")
    private static native boolean present();

    @JSBody(params = "visible", script = "window.__unstable.setVisible(visible);")
    private static native void show(boolean visible);

    @JSBody(script = "return window.__unstable.takeAction() || '';")
    private static native String action();

    @JSBody(script = "return window.__unstable.takeEvents() || '';")
    private static native String events();

    @JSBody(script = "return !!window.__unstable.wantsModel;")
    private static native boolean wants();

    @JSBody(params = "json", script = "window.__unstable.putModel(json);")
    private static native void model(String json);

    @JSBody(params = "json", script = "window.__unstable.hud(json);")
    private static native void setHud(String json);

    @JSBody(script = "var d = window.__unstable.difficulty; return typeof d === 'number' ? d : -1;")
    private static native int difficultyLevel();

    @JSBody(script = "var s = window.incariStorage; if (!s || !s.status) return true; var t = s.status(); return !!t.saving;")
    private static native boolean storageSaves();

    @JSBody(script = "return window.__unstable.takeDev() || '';")
    private static native String dev();

    @JSBody(script = "var u = window.__unstable; var b = u.backdrop || ''; if (b) u.backdrop = ''; return b;")
    private static native String backdrop();

    @JSBody(script = "return !!window.__unstable.muted;")
    private static native boolean isMuted();

    @JSBody(script = "return window.__unstable.skinVersion | 0;")
    private static native int version();

    @JSBody(script = "return window.__unstable.skinData || '';")
    private static native String data();

    @JSBody(script = "return !!window.__unstable.skinSlim;")
    private static native boolean slim();
}
