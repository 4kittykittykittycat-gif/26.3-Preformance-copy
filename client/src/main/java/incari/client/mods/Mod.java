package incari.client.mods;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** One of the mods ({@link Mods}): whether it's on, what can be set about it, and its place on the screen if it has one. */
public final class Mod {

    /** The menu's tabs. */
    enum Tab {
        COMBAT("Combat"), HUD("HUD"), PLAYER("Player"), VISUALS("Visuals");

        final String title;

        Tab(String title) {
            this.title = title;
        }
    }

    /** Something to set about a mod: a slider, a choice of a few, a switch, or a button that does something. */
    static final class Option {
        enum Kind { SLIDER, CHOICE, SWITCH, BUTTON }

        final Kind kind;
        final String id, name, unit;
        final double least, most, step, first;
        final String[] names;
        final @Nullable Runnable press;
        double value;

        private Option(Kind kind, String id, String name, double least, double most, double step, String unit, double first, String[] names, @Nullable Runnable press) {
            this.kind = kind;
            this.id = id;
            this.name = name;
            this.least = least;
            this.most = most;
            this.step = step;
            this.unit = unit;
            this.first = first;
            this.names = names;
            this.press = press;
            this.value = first;
        }

        void set(double to) {
            if (Double.isNaN(to)) {
                return;
            }
            double stepped = this.step <= 0 ? to : this.least + Math.round((to - this.least) / this.step) * this.step;
            this.value = Math.clamp(stepped, this.least, this.most);
        }

        boolean on() {
            return this.value > 0.5;
        }

        int pick() {
            return Math.clamp((int) Math.round(this.value), 0, Math.max(0, this.names.length - 1));
        }

        String shown() {
            return switch (this.kind) {
                case SLIDER -> Math.round(this.value) + this.unit;
                case CHOICE -> this.names[this.pick()];
                case SWITCH -> this.on() ? "On" : "Off";
                case BUTTON -> "";
            };
        }
    }

    final String id, name, about;
    final Tab tab;
    final boolean first;
    final List<Option> options = new ArrayList<>();
    boolean on;
    /** What it puts on the screen, if anything. */
    @Nullable Piece piece;

    Mod(String id, String name, Tab tab, boolean first, String about) {
        this.id = id;
        this.name = name;
        this.tab = tab;
        this.first = first;
        this.on = first;
        this.about = about;
    }

    Option slider(String id, String name, double least, double most, double step, String unit, double first) {
        return this.add(new Option(Option.Kind.SLIDER, id, name, least, most, step, unit, first, new String[0], null));
    }

    Option choice(String id, String name, int first, String... names) {
        return this.add(new Option(Option.Kind.CHOICE, id, name, 0, names.length - 1.0, 1, "", first, names, null));
    }

    Option flag(String id, String name, boolean first) {
        return this.add(new Option(Option.Kind.SWITCH, id, name, 0, 1, 1, "", first ? 1 : 0, new String[0], null));
    }

    void button(String id, String name, Runnable press) {
        this.add(new Option(Option.Kind.BUTTON, id, name, 0, 0, 0, "", 0, new String[0], press));
    }

    private Option add(Option option) {
        this.options.add(option);
        return option;
    }

    void reset() {
        this.on = this.first;
        for (Option option : this.options) {
            option.value = option.first;
        }
        if (this.piece != null) {
            this.piece.reset();
        }
    }
}
