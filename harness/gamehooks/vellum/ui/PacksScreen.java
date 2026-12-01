package vellum.ui;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import vellum.auto.Packs;
import vellum.auto.ReloadRequest;
import vellum.pack.PackBuilder;
import vellum.pack.PackImport;

/** Lists the packs, makes new ones, imports .mrpack and .zip files, and picks which pack the game loads. */
public final class PacksScreen extends Screen {
    static final int TOP = 54;

    final Screen parent;
    PickList<Packs.Pack> list;
    EditBox file;
    Button use;
    Button edit;
    Button delete;
    Packs.Pack chosen;
    volatile String status = "Drop a .mrpack or .zip file on the window, or type its path.";
    volatile boolean busy;
    int listWidth;

    public PacksScreen(Screen parent) {
        super(Component.literal("Modpacks"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        listWidth = Math.max(140, Math.min(240, width * 9 / 20));
        file = new EditBox(font, 8, 28, width - 196, 18, Component.literal("Pack file"));
        file.setHint(Component.literal("Path of a .mrpack or .zip file"));
        file.setMaxLength(512);
        addRenderableWidget(file);
        addRenderableWidget(Button.builder(Component.literal("Import"), b -> importFile(file.getValue())).bounds(width - 184, 27, 84, 20).build());
        addRenderableWidget(Button.builder(Component.literal("New pack"), b -> Minecraft.getInstance().setScreenAndShow(
                new PromptScreen(this, "New pack", "Name the pack", this::create))).bounds(width - 92, 27, 84, 20).build());
        list = new PickList<>(listWidth, height - TOP - 62, TOP, p -> {
            chosen = p;
            update();
        });
        list.setX(8);
        addRenderableWidget(list);
        int b = (width - 16 - 16) / 5;
        use = addRenderableWidget(Button.builder(Component.literal("Use"), x -> use()).bounds(8, height - 28, b, 20).build());
        edit = addRenderableWidget(Button.builder(Component.literal("Edit mods"), x -> edit()).bounds(12 + b, height - 28, b, 20).build());
        delete = addRenderableWidget(Button.builder(Component.literal("Delete"), x -> delete()).bounds(16 + b * 2, height - 28, b, 20).build());
        addRenderableWidget(Button.builder(Component.literal("No pack"), x -> noPack()).bounds(20 + b * 3, height - 28, b, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, x -> onClose()).bounds(24 + b * 4, height - 28, b, 20).build());
        refresh(null);
    }

    void refresh(String select) {
        List<Packs.Pack> packs = Packs.list();
        list.fill(packs, p -> (p.name().isEmpty() ? p.id() : p.name()) + (Packs.isActiveId(p.id()) ? " (in use)" : ""),
                p -> p.mods() + (p.mods() == 1 ? " mod" : " mods"));
        if (select != null) {
            for (var row : list.children()) {
                if (row.value.id().equals(select)) {
                    list.setSelected(row);
                }
            }
        }
        update();
    }

    void update() {
        if (use != null) {
            boolean can = chosen != null && !busy;
            use.active = can && Boolean.getBoolean("vellum.session") && !Packs.isActiveId(chosen.id());
            edit.active = can;
            delete.active = can;
        }
    }

    void create(String name) {
        try {
            Path dir = PackBuilder.create(Packs.root(), name);
            refresh(dir.getFileName().toString());
            status = "Made " + name.strip() + ". Add mods with Edit mods.";
        } catch (Exception e) {
            status = e.getMessage();
        }
    }

    void use() {
        if (chosen == null) {
            return;
        }
        String problem = ReloadRequest.check(chosen.dir());
        if (problem != null) {
            Minecraft.getInstance().setScreenAndShow(new ProblemScreen(this, problem));
            return;
        }
        ReloadRequest.request(ReloadRequest.pack(chosen.dir()));
    }

    void noPack() {
        if (Boolean.getBoolean("vellum.session")) {
            ReloadRequest.request(ReloadRequest.pack(null));
        } else {
            status = "Reloading is only available when the game is started by Vellum.";
        }
    }

    void edit() {
        if (chosen != null) {
            Minecraft.getInstance().setScreenAndShow(new PackEditScreen(this, chosen));
        }
    }

    void delete() {
        Packs.Pack p = chosen;
        if (p == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new ConfirmScreen(yes -> {
            if (yes) {
                PackBuilder.delete(p.dir());
            }
            mc.setScreenAndShow(this);
            refresh(null);
        }, Component.literal("Delete " + p.name() + "?"), Component.literal("The pack folder and its mods are removed. Your own mods folder is not touched."),
                Component.literal("Delete"), Component.literal("Cancel")));
    }

    @Override
    public void onFilesDrop(List<Path> paths) {
        if (!paths.isEmpty()) {
            importFile(paths.get(0).toString());
        }
    }

    void importFile(String path) {
        if (busy || path.isBlank()) {
            return;
        }
        Path source = Path.of(path.strip());
        busy = true;
        status = "Reading " + source.getFileName() + "...";
        Background.run("vellum-import", () -> {
            try {
                PackImport.Result r = PackImport.importFile(source, Packs.root(), null, (m, f) -> status = m, new AtomicBoolean());
                Minecraft.getInstance().execute(() -> refresh(r.id()));
                status = "Imported " + r.name() + " (" + r.files() + " files)." + (r.notes().isEmpty() ? "" : " " + String.join(" ", r.notes()));
            } catch (Exception e) {
                status = "Import failed: " + e.getMessage();
            } finally {
                busy = false;
                Minecraft.getInstance().execute(this::update);
            }
        });
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        String active = Packs.active();
        g.centeredText(font, "Modpacks   in use: " + (active.isEmpty() ? "none" : active), width / 2, 12, 0xFFFFFFFF);
        int x = listWidth + 20;
        int room = width - x - 8;
        if (chosen != null) {
            g.text(font, chosen.name().isEmpty() ? chosen.id() : chosen.name(), x, TOP + 4, 0xFFFFFFFF);
            g.text(font, chosen.mods() + (chosen.mods() == 1 ? " mod" : " mods"), x, TOP + 16, 0xFFA0A0A0);
            if (!chosen.servers().isEmpty()) {
                g.textWithWordWrap(font, Component.literal("Servers: " + String.join(", ", chosen.servers())), x, TOP + 30, room, 0xFFA0A0A0);
            }
        } else if (Packs.list().isEmpty()) {
            g.textWithWordWrap(font, Component.literal("No packs yet. Make one, import a file, or join a server that offers one."), x, TOP + 4, room, 0xFFA0A0A0);
        }
        Component s = Component.literal(status);
        g.textWithWordWrap(font, s, 8, height - 28 - font.wordWrapHeight(s, width - 16) - 4, width - 16, 0xFFA0A0A0);
    }
}
