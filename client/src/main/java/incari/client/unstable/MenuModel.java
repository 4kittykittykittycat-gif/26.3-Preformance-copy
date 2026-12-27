package incari.client.unstable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.WinScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionModel;
import net.minecraft.client.resources.language.LanguageInfo;
import net.minecraft.client.resources.language.LanguageManager;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackMetadataResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.CommonLinks;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Game Options in the Unstable SMP menu: the game's own options, key binds, languages and resource
 * packs, laid out as the menu's pages and handed to the page as JSON ({@link MenuBridge#putModel}).
 * The page only draws them; every change comes back as an event ({@link MenuBridge#takeEvents}) and
 * goes through the game's own setters, so ranges, defaults, side effects and saving are the game's.
 * What the game's screens do when they close (video settings, language, packs) happens when the
 * player leaves that page. Game thread.
 *
 * <p>Pages follow the game's own option screens (OptionsScreen, VideoSettingsScreen and the rest):
 * every option they show is here, split into the design's tabs.
 */
final class MenuModel {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final net.minecraft.resources.Identifier UNKNOWN_ICON =
            net.minecraft.resources.Identifier.withDefaultNamespace("textures/misc/unknown_pack.png");
    private static final int MAX_ICON_BYTES = 262_144;
    private static final int MAX_PACK_BYTES = 268_435_456;

    private final Map<String, OptionInstance<?>> registry = new HashMap<>();
    private final Map<String, Object> pending = new HashMap<>();
    private final Map<String, String> icons = new HashMap<>();
    private String page = "";
    private @Nullable String capturing;
    private @Nullable PackSelectionModel packs;
    private List<String> packsAtOpen = List.of();
    private @Nullable String chosenLanguage;
    private int oldMipmaps;
    private int oldAnisotropy;
    private @Nullable Object oldFiltering;
    private boolean dirty = true;
    private boolean everything = true;

    /** Whether a key press should go to the key being bound ({@link UnstableMenuScreen#keyPressed}). */
    boolean capturing() {
        return this.capturing != null;
    }

    /** The key pressed while binding: Escape cancels, Backspace and Delete unbind. */
    void captured(InputConstants.Key key) {
        String id = this.capturing;
        this.capturing = null;
        this.dirty = true;
        if (id == null) {
            return;
        }
        if (key.getValue() == InputConstants.KEY_ESCAPE) {
            return;
        }
        if (key.getValue() == InputConstants.KEY_BACKSPACE || key.getValue() == InputConstants.KEY_DELETE) {
            key = InputConstants.UNKNOWN;
        }
        bind(id, key);
    }

    /** The page asked for everything again (it was hidden, or the game reloaded). */
    void invalidate() {
        this.dirty = true;
        this.everything = true;
    }

    /** Runs the page's events; then, if anything changed, hands it the pages again. */
    void tick(Minecraft minecraft, MenuBridge menu) {
        String events = menu.takeEvents();
        if (!events.isEmpty()) {
            try {
                for (JsonElement event : JsonParser.parseString(events).getAsJsonArray()) {
                    handle(minecraft, event.getAsJsonObject());
                }
            } catch (RuntimeException e) {
                LOGGER.warn("The menu sent something the game couldn't use", e);
            }
            this.dirty = true;
        }
        if (this.dirty && menu.wantsModel()) {
            this.dirty = false;
            boolean all = this.everything;
            this.everything = false;
            menu.putModel(model(minecraft, all).toString());
        }
    }

    // Events from the page.

    private void handle(Minecraft minecraft, JsonObject event) {
        String type = string(event, "t");
        Options options = minecraft.options;
        switch (type) {
            case "page" -> open(minecraft, string(event, "id"));
            case "slide" -> slide(string(event, "id"), event.get("pos").getAsDouble(), bool(event, "done"));
            case "nudge" -> nudge(string(event, "id"), event.get("dir").getAsInt());
            case "cycle" -> cycle(string(event, "id"), event.has("dir") ? event.get("dir").getAsInt() : 1);
            case "part" -> {
                PlayerModelPart part = PlayerModelPart.valueOf(string(event, "id"));
                options.setModelPart(part, !options.isModelPartEnabled(part));
            }
            case "capture" -> this.capturing = string(event, "id");
            case "cancel" -> this.capturing = null;
            case "mouse" -> {
                String id = this.capturing;
                this.capturing = null;
                this.dirty = true;
                LOGGER.info("[Unstable] Mouse button {} for '{}'", event.get("button").getAsInt(), id);
                if (id != null) {
                    bind(id, InputConstants.Type.MOUSE.getOrCreate(event.get("button").getAsInt()));
                }
            }
            case "reset" -> {
                KeyMapping mapping = KeyMapping.get(string(event, "id"));
                if (mapping != null) {
                    bind(mapping.getName(), mapping.getDefaultKey());
                }
            }
            case "resetsave" -> StoryWorld.reset(minecraft);
            case "resetkeys" -> {
                for (KeyMapping mapping : options.keyMappings) {
                    mapping.setKey(mapping.getDefaultKey());
                }
                KeyMapping.resetMapping();
                options.save();
            }
            case "lang" -> this.chosenLanguage = string(event, "id");
            case "pack" -> pack(string(event, "id"), string(event, "op"));
            case "packfile" -> importPack(minecraft, string(event, "name"), string(event, "data"));
            case "credits" -> minecraft.gui.setScreen(new WinScreen(false, () -> minecraft.gui.setScreen(new UnstableMenuScreen())));
            default -> LOGGER.warn("The menu sent '{}', which the game doesn't know", type);
        }
    }

    /** The player moved to another page: what the game's screen would do on closing, for the one left. */
    private void open(Minecraft minecraft, String next) {
        if (next.equals(this.page)) {
            return;
        }
        leave(minecraft, this.page);
        this.page = next;
        this.capturing = null;
        Options options = minecraft.options;
        switch (next) {
            case "video" -> {
                this.oldMipmaps = options.mipmapLevels().get();
                this.oldAnisotropy = options.maxAnisotropyBit().get();
                this.oldFiltering = options.textureFiltering().get();
            }
            case "packs" -> {
                PackRepository repository = minecraft.getResourcePackRepository();
                repository.reload();
                this.packs = new PackSelectionModel(entry -> this.dirty = true, pack -> UNKNOWN_ICON, repository, options::updateResourcePacks);
                this.packsAtOpen = selectedIds(this.packs);
            }
            case "lang" -> this.chosenLanguage = minecraft.getLanguageManager().getSelected();
            default -> {}
        }
        this.everything = true;
    }

    private static List<String> selectedIds(PackSelectionModel model) {
        return model.getSelected().map(PackSelectionModel.Entry::getId).toList();
    }

    private void leave(Minecraft minecraft, String last) {
        Options options = minecraft.options;
        this.pending.clear();
        switch (last) {
            case "video" -> {
                // VideoSettingsScreen.onClose and removed
                minecraft.getWindow().changeFullscreenVideoMode();
                if (options.mipmapLevels().get() != this.oldMipmaps
                        || options.maxAnisotropyBit().get() != this.oldAnisotropy
                        || options.textureFiltering().get() != this.oldFiltering) {
                    minecraft.updateMaxMipLevel(options.mipmapLevels().get());
                    minecraft.delayTextureReload();
                }
            }
            case "packs" -> {
                // PackSelectionScreen.onClose: commit, which reloads if the packs changed
                PackSelectionModel model = this.packs;
                this.packs = null;
                // Only when the packs changed: committing reloads every resource.
                if (model != null && !selectedIds(model).equals(this.packsAtOpen)) {
                    model.commit();
                }
            }
            case "lang" -> {
                // LanguageSelectScreen.onDone
                LanguageManager languages = minecraft.getLanguageManager();
                String code = this.chosenLanguage;
                if (code != null && !code.equals(languages.getSelected())) {
                    languages.setSelected(code);
                    options.languageCode = code;
                    var _ = minecraft.reloadResourcePacks();
                }
            }
            default -> {}
        }
        if (!last.isEmpty()) {
            options.save();
        }
    }

    private void slide(String id, double pos, boolean done) {
        OptionInstance<?> option = this.registry.get(id);
        if (option != null && option.values() instanceof OptionInstance.SliderableValueSet<?> values) {
            slideTo(id, option, values, Math.clamp(pos, 0.0, 1.0), done);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> void slideTo(String id, OptionInstance<?> raw, OptionInstance.SliderableValueSet<?> rawValues, double pos, boolean done) {
        OptionInstance<T> option = (OptionInstance<T>) raw;
        OptionInstance.SliderableValueSet<T> values = (OptionInstance.SliderableValueSet<T>) rawValues;
        T value = values.fromSliderValue(pos);
        // Like the game's slider: some options apply only once the slider is let go.
        if (values.applyValueImmediately() || done) {
            this.pending.remove(id);
            option.set(value);
        } else {
            this.pending.put(id, value);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> void nudge(String id, int dir) {
        OptionInstance<T> option = (OptionInstance<T>) this.registry.get(id);
        if (option == null || !(option.values() instanceof OptionInstance.SliderableValueSet<?> raw)) {
            return;
        }
        OptionInstance.SliderableValueSet<T> values = (OptionInstance.SliderableValueSet<T>) raw;
        T now = option.get();
        Optional<T> next = dir > 0 ? values.next(now) : values.previous(now);
        if (next.isEmpty() && values instanceof OptionInstance.IntRangeBase range) {
            int v = Math.clamp((Integer) now + dir, range.minInclusive(), range.maxInclusive());
            next = Optional.of((T) (Integer) v);
        }
        option.set(next.orElseGet(() -> values.fromSliderValue(Math.clamp(values.toSliderValue(now) + dir * 0.01, 0.0, 1.0))));
    }

    @SuppressWarnings("unchecked")
    private <T> void cycle(String id, int dir) {
        OptionInstance<T> option = (OptionInstance<T>) this.registry.get(id);
        if (option == null || !(option.values() instanceof OptionInstance.CycleableValueSet<?> raw)) {
            return;
        }
        List<T> list = ((OptionInstance.CycleableValueSet<T>) raw).valueListSupplier().getSelectedList();
        if (list.isEmpty()) {
            return;
        }
        int index = list.indexOf(option.get());
        option.set(list.get(Math.floorMod(index + dir, list.size())));
    }

    private void bind(String id, InputConstants.Key key) {
        KeyMapping mapping = KeyMapping.get(id);
        if (mapping != null) {
            mapping.setKey(key);
            KeyMapping.resetMapping();
            Minecraft.getInstance().options.save();
        }
    }

    private void pack(String id, String op) {
        PackSelectionModel model = this.packs;
        if (model == null) {
            return;
        }
        for (PackSelectionModel.Entry entry : (Iterable<PackSelectionModel.Entry>) () ->
                java.util.stream.Stream.concat(model.getSelected(), model.getUnselected()).iterator()) {
            if (!entry.getId().equals(id)) {
                continue;
            }
            switch (op) {
                case "toggle" -> {
                    if (entry.canSelect()) {
                        entry.select();
                    } else if (entry.canUnselect()) {
                        entry.unselect();
                    }
                }
                case "up" -> {
                    if (entry.canMoveUp()) {
                        entry.moveUp();
                    }
                }
                case "down" -> {
                    if (entry.canMoveDown()) {
                        entry.moveDown();
                    }
                }
                default -> {}
            }
            return;
        }
    }

    /** A ZIP the player dropped or chose: into the resource packs folder, as the game's pack screen copies them. */
    private void importPack(Minecraft minecraft, String name, String data) {
        String file = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (!file.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
            file += ".zip";
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(data);
            if (bytes.length > MAX_PACK_BYTES) {
                return;
            }
            Path target = minecraft.getResourcePackDirectory().resolve(file);
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
            PackSelectionModel model = this.packs;
            if (model != null) {
                model.findNewPacks();
            } else {
                minecraft.getResourcePackRepository().reload();
            }
            LOGGER.info("Added the resource pack {}", file);
        } catch (Exception e) {
            LOGGER.warn("Couldn't add the resource pack {}", file, e);
        }
    }

    // The pages.

    private JsonObject model(Minecraft minecraft, boolean all) {
        Options options = minecraft.options;
        this.registry.clear();
        JsonObject pages = new JsonObject();
        Map<String, Page> built = new LinkedHashMap<>();
        build(minecraft, options, built, all ? null : this.page);
        for (Page p : built.values()) {
            pages.add(p.id, p.json());
        }
        JsonObject model = new JsonObject();
        model.add("pages", pages);
        model.addProperty("all", all);
        model.addProperty("capture", this.capturing == null ? "" : this.capturing);
        model.addProperty("master", options.getSoundSourceOptionInstance(SoundSource.MASTER).get());
        model.addProperty("ui", options.getSoundSourceOptionInstance(SoundSource.UI).get());
        return model;
    }

    private void build(Minecraft minecraft, Options options, Map<String, Page> out, @Nullable String only) {
        Page p;
        if (wanted(only, "options")) {
            p = page(out, "options", Component.literal("Game Options"), "capital-city");
            p.tab("Game Options")
                    .add(wide(option(options.fov())))
                    .add(nav("options.skinCustomisation", "skin", "skin"))
                    .add(nav("options.sounds", "audio", "sound"))
                    .add(nav("options.video", "video", "video"))
                    .add(nav("options.controls", "ctrl", "keys"))
                    .add(nav("options.language", "lang", "globe"))
                    .add(nav("options.chat", "chat", "chat"))
                    .add(nav("options.resourcepack", "packs", "box"))
                    .add(nav("options.accessibility", "access", "person"))
                    .add(nav("options.online", "online", "lock"))
                    .add(nav("options.credits_and_attribution", "credits", "book"));
        }
        if (wanted(only, "skin")) {
            p = page(out, "skin", Component.translatable("options.skinCustomisation.title"), "spawn");
            Page.Tab tab = p.tab("Player layers");
            for (PlayerModelPart part : PlayerModelPart.values()) {
                JsonObject item = item("c", "part:" + part.name(), part.getName());
                boolean on = options.isModelPartEnabled(part);
                item.addProperty("tog", on);
                item.addProperty("val", Component.translatable(on ? "options.on" : "options.off").getString());
                item.addProperty("part", part.getSerializedName());
                tab.add(item);
            }
            tab.add(option(options.mainHand()));
            JsonObject upload = item("r", "upload", Component.literal("Upload Skin"));
            upload.addProperty("ico", "skin");
            upload.addProperty("js", "skin");
            tab.add(wide(upload));
        }
        if (wanted(only, "audio")) {
            p = page(out, "audio", Component.translatable("options.sounds.title"), "cave");
            Page.Tab volume = p.tab("Volume").add(wide(option(options.getSoundSourceOptionInstance(SoundSource.MASTER))));
            for (SoundSource source : SoundSource.values()) {
                if (source != SoundSource.MASTER) {
                    volume.add(option(options.getSoundSourceOptionInstance(source)));
                }
            }
            p.tab("Playback")
                    .add(wide(option(options.soundDevice())))
                    .add(option(options.showSubtitles()))
                    .add(option(options.directionalAudio()))
                    .add(option(options.musicFrequency()))
                    .add(option(options.musicToast()));
        }
        if (wanted(only, "video")) {
            p = page(out, "video", Component.translatable("options.videoTitle"), "highwater-city");
            JsonObject mode = item("l", "", Component.literal(Component.translatable("options.fullscreen.exclusive.mode").getString()
                    + " - " + Component.translatable("options.fullscreen.current").getString()));
            p.tab(Component.translatable("options.video.display.header").getString())
                    .add(wide(mode))
                    .add(option(options.framerateLimit()))
                    .add(option(options.enableVsync()))
                    .add(option(options.inactivityFpsLimit()))
                    .add(option(options.guiScale()))
                    .add(option(options.fullscreen()))
                    .add(option(options.exclusiveFullscreen()))
                    .add(option(options.gamma()))
                    .add(option(options.preferredGraphicsBackend()));
            JsonObject anisotropy = option(options.maxAnisotropyBit());
            if (options.textureFiltering().get() != net.minecraft.client.TextureFilteringMethod.ANISOTROPIC) {
                anisotropy.addProperty("off", true);
            }
            p.tab(Component.translatable("options.video.quality.header").getString())
                    .add(wide(option(options.graphicsPreset())))
                    .add(option(options.biomeBlendRadius()))
                    .add(option(options.renderDistance()))
                    .add(option(options.prioritizeChunkUpdates()))
                    .add(option(options.simulationDistance()))
                    .add(option(options.ambientOcclusion()))
                    .add(option(options.cloudStatus()))
                    .add(option(options.particles()))
                    .add(option(options.mipmapLevels()))
                    .add(option(options.entityShadows()))
                    .add(option(options.entityDistanceScaling()))
                    .add(option(options.menuBackgroundBlurriness()))
                    .add(option(options.cloudRange()))
                    .add(option(options.cutoutLeaves()))
                    .add(option(options.improvedTransparency()))
                    .add(option(options.textureFiltering()))
                    .add(anisotropy)
                    .add(option(options.weatherRadius()));
            p.tab(Component.translatable("options.video.preferences.header").getString())
                    .add(option(options.showAutosaveIndicator()))
                    .add(option(options.vignette()))
                    .add(option(options.attackIndicator()))
                    .add(option(options.chunkSectionFadeInTime()));
        }
        if (wanted(only, "ctrl")) {
            p = page(out, "ctrl", Component.translatable("controls.title"), "clownpierce-castle");
            p.tab("Controls")
                    .add(nav("options.mouse_settings", "mouse", "mouse"))
                    .add(nav("controls.keybinds", "keys", "keys"))
                    .add(option(options.toggleCrouch()))
                    .add(option(options.toggleSprint()))
                    .add(option(options.toggleAttack()))
                    .add(option(options.toggleUse()))
                    .add(option(options.autoJump()))
                    .add(option(options.sprintWindow()))
                    .add(option(options.quitShortcuts()));
        }
        if (wanted(only, "mouse")) {
            p = page(out, "mouse", Component.translatable("options.mouse_settings.title"), "clownpierce-castle");
            p.tab("Mouse")
                    .add(option(options.sensitivity()))
                    .add(option(options.mouseWheelSensitivity()))
                    .add(option(options.discreteMouseScroll()))
                    .add(option(options.invertMouseX()))
                    .add(option(options.invertMouseY()))
                    .add(option(options.allowCursorChanges()));
        }
        if (wanted(only, "keys")) {
            p = page(out, "keys", Component.translatable("controls.keybinds.title"), "clownpierce-castle");
            Map<KeyMapping.Category, Page.Tab> tabs = new LinkedHashMap<>();
            KeyMapping[] mappings = options.keyMappings.clone();
            java.util.Arrays.sort(mappings);
            for (KeyMapping mapping : mappings) {
                Page.Tab tab = tabs.get(mapping.getCategory());
                if (tab == null) {
                    tab = p.tab(mapping.getCategory().label().getString());
                    tabs.put(mapping.getCategory(), tab);
                }
                JsonObject item = item("k", mapping.getName(), Component.translatable(mapping.getName()));
                item.addProperty("key", mapping.getTranslatedKeyMessage().getString());
                item.addProperty("def", mapping.isDefault());
                boolean clash = false;
                if (!mapping.isUnbound()) {
                    for (KeyMapping other : options.keyMappings) {
                        // As vanilla's list: two keys left at their defaults never count (some share by design).
                        if (other != mapping && mapping.same(other) && (!other.isDefault() || !mapping.isDefault())) {
                            clash = true;
                            break;
                        }
                    }
                }
                item.addProperty("clash", clash);
                item.addProperty("wide", true);
                tab.add(item);
            }
        }
        if (wanted(only, "chat")) {
            p = page(out, "chat", Component.translatable("options.chat.title"), "merchant-city");
            p.tab("Messages")
                    .add(option(options.chatVisibility()))
                    .add(option(options.chatColors()))
                    .add(option(options.chatLinks()))
                    .add(option(options.chatLinksPrompt()))
                    .add(option(options.chatOpacity()))
                    .add(option(options.textBackgroundOpacity()))
                    .add(option(options.chatScale()))
                    .add(option(options.chatLineSpacing()))
                    .add(option(options.chatDelay()))
                    .add(option(options.chatWidth()))
                    .add(option(options.chatHeightFocused()))
                    .add(option(options.chatHeightUnfocused()));
            p.tab("Preferences")
                    .add(option(options.narrator()))
                    .add(option(options.autoSuggestions()))
                    .add(option(options.hideMatchedNames()))
                    .add(option(options.reducedDebugInfo()))
                    .add(option(options.onlyShowSecureChat()))
                    .add(option(options.saveChatDrafts()));
        }
        if (wanted(only, "access")) {
            p = page(out, "access", Component.translatable("options.accessibility.title"), "spawn");
            p.tab("Reading")
                    .add(option(options.narrator()))
                    .add(nav("options.controls", "ctrl", "keys"))
                    .add(option(options.showSubtitles()))
                    .add(option(options.highContrast()))
                    .add(option(options.menuBackgroundBlurriness()))
                    .add(option(options.backgroundForChatOnly()))
                    .add(option(options.textBackgroundOpacity()))
                    .add(option(options.chatOpacity()))
                    .add(option(options.chatLineSpacing()))
                    .add(option(options.chatDelay()))
                    .add(option(options.narratorHotkey()))
                    .add(option(options.highContrastBlockOutline()))
                    .add(nav("options.accessibility.link", "guide", "book"))
                    .add(nav("options.font", "font", "book"));
            p.tab("Effects")
                    .add(option(options.notificationDisplayTime()))
                    .add(option(options.bobView()))
                    .add(option(options.screenEffectScale()))
                    .add(option(options.fovEffectScale()))
                    .add(option(options.darknessEffectScale()))
                    .add(option(options.damageTiltStrength()))
                    .add(option(options.glintSpeed()))
                    .add(option(options.glintStrength()))
                    .add(option(options.hideLightningFlash()))
                    .add(option(options.darkMojangStudiosBackground()))
                    .add(option(options.panoramaSpeed()))
                    .add(option(options.hideSplashTexts()))
                    .add(option(options.rotateWithMinecart()));
        }
        if (wanted(only, "guide")) {
            p = page(out, "guide", Component.translatable("options.accessibility.link"), "capital-city");
            Page.Tab tab = p.tab("Information");
            for (String line : new String[] {
                "Use Tab to focus a control.",
                "Press Enter or Space to select.",
                "Use arrows to fine-tune a slider.",
                "Press Esc to return one screen.",
                "Turn off Motion in Settings to stop animations."
            }) {
                tab.add(wide(item("i", "", Component.literal(line))));
            }
            tab.add(wide(link("Open the full guide", CommonLinks.ACCESSIBILITY_HELP.toString())));
        }
        if (wanted(only, "font")) {
            p = page(out, "font", Component.translatable("options.font.title"), "spawn");
            p.tab("Font").add(option(options.forceUnicodeFont())).add(option(options.japaneseGlyphVariants()));
        }
        if (wanted(only, "online")) {
            p = page(out, "online", Component.translatable("options.online.title"), "capital-city");
            Page.Tab tab = p.tab("Singleplayer only");
            for (String line : new String[] {
                "Friends List", "Allow Requests", "In-Game Notifications", "Visibility", "Xbox Settings", "Server Listings",
                "Realms News & Invites"
            }) {
                tab.add(item("l", "", Component.literal(line)));
            }
        }
        if (wanted(only, "credits")) {
            p = page(out, "credits", Component.translatable("credits_and_attribution.screen.title"), "capital-city");
            JsonObject credits = item("r", "credits", Component.translatable("credits_and_attribution.button.credits"));
            credits.addProperty("ico", "book");
            credits.addProperty("ev", "credits");
            p.tab("Unstable SMP")
                    .add(wide(link("Final battle music by AZALI, used with permission", "https://azali.bandcamp.com")))
                    .add(wide(item("i", "", Component.literal("Altered Obsidian, Chaos Construct, Playful Massacre, Battle Under a Broken Sky"))))
                    .add(wide(link("Based on: Wemmbu\u2019s \u201CUnstable SMP: The LAW\u201D", "https://www.youtube.com/watch?v=f_aRA-KcTQs")))
                    .add(wide(link("Skins: the community at skin_db, Creative Commons", "https://github.com/shivajiva101/skin_db")))
                    .add(wide(item("i", "", Component.literal("Maps: Capital City by cosmic_gamerYT, prison and council by abfielder"))))
                    .add(wide(item("i", "", Component.literal("Orbital strike: after Shanahan_7\u2019s Orbital Strike Cannon"))));
            p.tab("Minecraft")
                    .add(wide(credits))
                    .add(wide(link(Component.translatable("credits_and_attribution.button.attribution").getString(),
                            CommonLinks.ATTRIBUTION.toString())))
                    .add(wide(link(Component.translatable("credits_and_attribution.button.licenses").getString(),
                            CommonLinks.LICENSES.toString())));
        }
        if (wanted(only, "lang")) {
            p = page(out, "lang", Component.translatable("options.language.title"), "merchant-city");
            Page.Tab tab = p.tab("Languages");
            String selected = this.chosenLanguage != null ? this.chosenLanguage : minecraft.getLanguageManager().getSelected();
            for (Map.Entry<String, LanguageInfo> language : minecraft.getLanguageManager().getLanguages().entrySet()) {
                JsonObject item = item("g", language.getKey(), language.getValue().toComponent());
                item.addProperty("sel", language.getKey().equals(selected));
                tab.add(item);
            }
            p.json.addProperty("note", Component.translatable("options.languageAccuracyWarning").getString());
        }
        if (wanted(only, "packs")) {
            p = page(out, "packs", Component.translatable("resourcePack.title"), "merchant-city");
            Page.Tab tab = p.tab("Packs");
            PackSelectionModel model = this.packs;
            if (model == null) {
                model = new PackSelectionModel(
                        entry -> this.dirty = true, pack -> UNKNOWN_ICON, minecraft.getResourcePackRepository(), options::updateResourcePacks);
            }
            PackRepository repository = minecraft.getResourcePackRepository();
            model.getSelected().forEach(entry -> tab.add(pack(repository, entry, true)));
            model.getUnselected().forEach(entry -> tab.add(pack(repository, entry, false)));
            p.json.addProperty("available", Component.translatable("pack.available.title").getString());
            p.json.addProperty("selected", Component.translatable("pack.selected.title").getString());
        }
    }

    private static boolean wanted(@Nullable String only, String id) {
        return only == null || only.equals(id);
    }

    private JsonObject pack(PackRepository repository, PackSelectionModel.Entry entry, boolean selected) {
        JsonObject item = item("p", entry.getId(), entry.getTitle());
        item.addProperty("desc", entry.getExtendedDescription().getString());
        item.addProperty("sel", selected);
        item.addProperty("can", selected ? entry.canUnselect() : entry.canSelect());
        item.addProperty("up", selected && entry.canMoveUp());
        item.addProperty("down", selected && entry.canMoveDown());
        if (!entry.getCompatibility().isCompatible()) {
            item.addProperty("bad", entry.getCompatibility().getDescription().getString());
        }
        Pack pack = repository.getPack(entry.getId());
        item.addProperty("img", pack == null ? "" : icon(pack));
        return item;
    }

    /** The pack's own pack.png, as a data URL the page draws; "" if it has none the page can show. */
    private String icon(Pack pack) {
        String cached = this.icons.get(pack.getId());
        if (cached != null) {
            return cached;
        }
        String url = "";
        try (PackMetadataResources resources = pack.openMetadata()) {
            IoSupplier<InputStream> resource = resources.getRootResource("pack.png");
            if (resource != null) {
                try (InputStream stream = resource.get()) {
                    byte[] bytes = stream.readNBytes(MAX_ICON_BYTES + 1);
                    if (bytes.length <= MAX_ICON_BYTES) {
                        url = "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes);
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Couldn't read the icon of the pack {}", pack.getId(), e);
        }
        this.icons.put(pack.getId(), url);
        return url;
    }

    // Items.

    private static JsonObject item(String kind, String id, Component name) {
        JsonObject item = new JsonObject();
        item.addProperty("k", kind);
        item.addProperty("id", id);
        item.addProperty("name", name.getString());
        return item;
    }

    private static JsonObject wide(JsonObject item) {
        item.addProperty("wide", true);
        return item;
    }

    private static JsonObject nav(String key, String to, String icon) {
        String label = Component.translatable(key).getString();
        if (label.endsWith("...")) {
            label = label.substring(0, label.length() - 3);
        } else if (label.endsWith("\u2026")) {
            label = label.substring(0, label.length() - 1);
        }
        JsonObject item = item("n", "nav:" + to, Component.literal(label));
        item.addProperty("to", to);
        item.addProperty("ico", icon);
        return item;
    }

    private static JsonObject link(String name, String url) {
        JsonObject item = item("r", "link:" + url, Component.literal(name));
        item.addProperty("ico", "globe");
        item.addProperty("url", url);
        return item;
    }

    /** An option as the page draws it: a slider, or a button that cycles (On/Off for a switch). */
    private <T> JsonObject option(OptionInstance<T> option) {
        Component caption = option.caption();
        String id = caption.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents translatable
                ? translatable.getKey()
                : caption.getString();
        this.registry.put(id, option);
        @SuppressWarnings("unchecked")
        T value = this.pending.containsKey(id) ? (T) this.pending.get(id) : option.get();
        boolean slider = option.values() instanceof OptionInstance.SliderableValueSet<?>
                && !(option.values() instanceof OptionInstance.SliderableOrCyclableValueSet<?> both && both.createCycleButton());
        // The option's own label ("Chat Delay: None"): its caption can be a key the game never shows.
        String full = option.label(value).getString();
        int colon = full.indexOf(": ");
        JsonObject item = item(slider ? "s" : "c", id, colon > 0 ? Component.literal(full.substring(0, colon)) : caption);
        item.addProperty("val", colon > 0 ? full.substring(colon + 2) : valueText(option, value));
        if (slider) {
            @SuppressWarnings("unchecked")
            OptionInstance.SliderableValueSet<T> values = (OptionInstance.SliderableValueSet<T>) option.values();
            item.addProperty("pos", values.toSliderValue(value));
        } else if (option.values() == OptionInstance.BOOLEAN_VALUES && isOnOff(item.get("val").getAsString())) {
            // A switch; a yes/no option with labels of its own (Text Background: Chat) cycles instead.
            item.addProperty("tog", (Boolean) value);
        }
        Tooltip tooltip = option.tooltip(value);
        if (tooltip != null) {
            StringBuilder text = new StringBuilder();
            for (var line : tooltip.toCharSequence(Minecraft.getInstance())) {
                if (!text.isEmpty()) {
                    text.append('\n');
                }
                line.accept((index, style, codePoint) -> {
                    text.appendCodePoint(codePoint);
                    return true;
                });
            }
            item.addProperty("tip", text.toString());
        }
        try {
            AbstractWidget widget = option.createButton(Minecraft.getInstance().options);
            if (!widget.active) {
                item.addProperty("off", true);
            }
        } catch (RuntimeException e) {
            item.addProperty("off", true);
        }
        return item;
    }

    private static boolean isOnOff(String text) {
        return text.equals(net.minecraft.network.chat.CommonComponents.OPTION_ON.getString())
                || text.equals(net.minecraft.network.chat.CommonComponents.OPTION_OFF.getString());
    }

    /** The value part of the option's own label ("Normal" of "FOV: Normal"). */
    private static <T> String valueText(OptionInstance<T> option, T value) {
        String full = option.label(value).getString();
        String caption = option.caption().getString();
        if (full.startsWith(caption + ": ")) {
            return full.substring(caption.length() + 2);
        }
        if (full.startsWith(caption + ":")) {
            return full.substring(caption.length() + 1).trim();
        }
        return full;
    }

    private static String string(JsonObject event, String key) {
        JsonElement value = event.get(key);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }

    private static boolean bool(JsonObject event, String key) {
        JsonElement value = event.get(key);
        return value != null && value.getAsBoolean();
    }

    private static Page page(Map<String, Page> out, String id, Component title, String place) {
        Page page = new Page(id, title.getString(), place);
        out.put(id, page);
        return page;
    }

    /** One page: its title, location and tabs of items, as the page's menu() takes them. */
    private static final class Page {
        final String id;
        final JsonObject json = new JsonObject();
        private final List<Tab> tabs = new ArrayList<>();

        Page(String id, String title, String place) {
            this.id = id;
            this.json.addProperty("id", id);
            this.json.addProperty("title", title);
            this.json.addProperty("place", place);
        }

        Tab tab(String name) {
            Tab tab = new Tab(name);
            this.tabs.add(tab);
            return tab;
        }

        JsonObject json() {
            JsonArray blocks = new JsonArray();
            for (Tab tab : this.tabs) {
                JsonArray entry = new JsonArray();
                entry.add(tab.name);
                entry.add(tab.items);
                blocks.add(entry);
            }
            this.json.add("blocks", blocks);
            return this.json;
        }

        static final class Tab {
            final String name;
            final JsonArray items = new JsonArray();

            Tab(String name) {
                this.name = name;
            }

            Tab add(JsonObject item) {
                this.items.add(item);
                return this;
            }
        }
    }
}
