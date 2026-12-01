package vellum.ui;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import vellum.auto.ModList;

/** The installed mods as a grid of tiles under the Vellum tab bar, with the picked mod described underneath. */
public final class ModsScreen extends Screen {
    static final int TOP = 36;
    static final int STRIP = 44;

    final Screen parent;
    List<ModContainer> all = List.of();
    List<ModContainer> libraries = List.of();
    final Map<String, Boolean> configurable = new HashMap<>();
    ModContainer selected;
    TileGrid<ModContainer> grid;
    EditBox search;
    Chips chips;
    Button settings;
    String filter = "";
    int side;

    public ModsScreen(Screen parent) {
        super(Component.literal("Mods"));
        this.parent = parent;
    }

    boolean has(ModContainer m) {
        return configurable.computeIfAbsent(m.getMetadata().getId(), id -> ModConfigs.of(id) != null);
    }

    boolean fits(ModContainer m, int filter) {
        ModEnvironment env = m.getMetadata().getEnvironment();
        return switch (filter) {
            case 1 -> env == ModEnvironment.CLIENT;
            case 2 -> env == ModEnvironment.SERVER;
            case 3 -> has(m);
            default -> true;
        };
    }

    List<ModContainer> pool() {
        return side == 4 ? libraries : all;
    }

    @Override
    protected void init() {
        addRenderableWidget(new TabBar(parent, 0, width));
        all = ModList.installed(FabricLoader.getInstance().getAllMods());
        libraries = ModList.libraries(FabricLoader.getInstance().getAllMods());
        int[] n = new int[4];
        for (int f = 0; f < 4; f++) {
            for (ModContainer m : all) {
                if (fits(m, f)) {
                    n[f]++;
                }
            }
        }
        chips = addRenderableWidget(new Chips(8, TOP, List.of("All " + n[0], "Client " + n[1], "Server " + n[2], "Has settings " + n[3], "Libraries " + libraries.size()), i -> {
            side = i;
            fill();
        }));
        chips.picked = side;
        int sw = Math.min(170, width - 8 - chips.getWidth() - 16);
        search = new EditBox(font, width - 8 - sw, TOP, sw, 16, Component.literal("Search mods"));
        search.setHint(Component.literal("Search"));
        search.setMaxLength(48);
        search.setValue(filter);
        search.setResponder(text -> {
            filter = text;
            fill();
        });
        addRenderableWidget(search);
        int stripY = height - 30 - STRIP - 6;
        grid = addRenderableWidget(new TileGrid<>(8, TOP + 22, width - 16, stripY - TOP - 22 - 4, this::select));
        settings = addRenderableWidget(Button.builder(Component.literal("Settings"), b -> openSettings())
                .bounds(width - 8 - 74, stripY + (STRIP - 18) / 2, 70, 18).build());
        int buttons = Math.min(130, (width - 32) / 2);
        addRenderableWidget(Button.builder(Component.literal("Open mods folder"), b -> ProblemScreen.openFolder())
                .bounds(width / 2 - buttons - 2, height - 25, buttons, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(width / 2 + 2, height - 25, buttons, 20).build());
        ModContainer keep = selected;
        fill();
        if (keep != null) {
            grid.select(keep);
        }
        if (grid.picked < 0 && !grid.tiles.isEmpty()) {
            grid.choose(0);
        }
    }

    void fill() {
        String f = filter.strip().toLowerCase(Locale.ROOT);
        List<ModContainer> shown = pool().stream().filter(m -> fits(m, side) && (f.isEmpty()
                || m.getMetadata().getName().toLowerCase(Locale.ROOT).contains(f) || m.getMetadata().getId().toLowerCase(Locale.ROOT).contains(f))).toList();
        grid.fill(shown, m -> m.getMetadata().getName(), IconStore::mod);
    }

    void select(ModContainer mod) {
        selected = mod;
        if (settings != null) {
            settings.active = mod != null && has(mod);
        }
    }

    void openSettings() {
        ConfigScreenFactory<?> factory = selected == null ? null : ModConfigs.of(selected.getMetadata().getId());
        if (factory == null) {
            return;
        }
        try {
            Screen screen = factory.create(this);
            if (screen != null) {
                Minecraft.getInstance().setScreenAndShow(screen);
            } else {
                settings.active = false;
            }
        } catch (Throwable t) {
            System.err.println("  settings screen of " + selected.getMetadata().getId() + " failed: " + t);
            settings.active = false;
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.fill(0, height - 30, width, height, Style.BODY);
        g.fill(0, height - 30, width, height - 29, Style.EDGE);
        int y = height - 30 - STRIP - 6;
        Style.card(g, 8, y, width - 8, y + STRIP);
        if (selected == null) {
            g.text(font, all.isEmpty() ? "No mods installed" : "No mod matches", 18, y + 18, Style.GREY);
            return;
        }
        ModMetadata m = selected.getMetadata();
        IconStore.draw(g, IconStore.mod(selected), 14, y + 6, 32);
        int room = width - 16 - 60 - 90;
        g.text(font, PickList.Row.fit(m.getName(), room), 54, y + 7, Style.WHITE);
        int cx = 54 + Math.min(font.width(m.getName()), room) + 8;
        g.text(font, m.getVersion().getFriendlyString(), cx, y + 7, Style.GREY);
        String by = m.getAuthors().isEmpty() ? "" : "By " + m.getAuthors().iterator().next().getName();
        g.text(font, PickList.Row.fit(by.isEmpty() ? m.getId() : by + "   " + m.getId(), room), 54, y + 18, Style.GREY);
        g.text(font, PickList.Row.fit(m.getDescription().replace('\n', ' '), room), 54, y + 30, 0xFFE0DBF2);
    }
}
