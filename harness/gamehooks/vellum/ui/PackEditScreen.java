package vellum.ui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import vellum.auto.Packs;
import vellum.pack.PackBuilder;

/** Puts mods in a pack or takes them out: the pack on the left, the mods folder on the right. */
public final class PackEditScreen extends Screen {
    static final int TOP = 44;

    final Screen parent;
    final Packs.Pack pack;
    PickList<Path> inPack;
    PickList<Path> installed;
    Button add;
    Button remove;
    String status = "";

    public PackEditScreen(Screen parent, Packs.Pack pack) {
        super(Component.literal(pack.name().isEmpty() ? "Modpack" : pack.name()));
        this.parent = parent;
        this.pack = pack;
    }

    static Path modsFolder() {
        return Path.of(System.getProperty("vellum.mods", "mods"));
    }

    @Override
    protected void init() {
        int w = (width - 24) / 2;
        inPack = new PickList<>(w, height - TOP - 62, TOP, p -> update());
        inPack.setX(8);
        installed = new PickList<>(w, height - TOP - 62, TOP, p -> update());
        installed.setX(width - 8 - w);
        addRenderableWidget(inPack);
        addRenderableWidget(installed);
        int b = (width - 16 - 12) / 4;
        add = addRenderableWidget(Button.builder(Component.literal("Add >"), x -> add()).bounds(8, height - 28, b, 20).build());
        remove = addRenderableWidget(Button.builder(Component.literal("< Remove"), x -> remove()).bounds(12 + b, height - 28, b, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Find on Modrinth"), x -> Minecraft.getInstance().setScreenAndShow(
                new ModBrowserScreen(this, pack.dir().resolve("mods"), "this pack"))).bounds(16 + b * 2, height - 28, b, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, x -> onClose()).bounds(20 + b * 3, height - 28, b, 20).build());
        refresh();
    }

    void refresh() {
        try {
            List<Path> mine = PackBuilder.jars(pack.dir());
            List<String> names = mine.stream().map(p -> p.getFileName().toString()).toList();
            inPack.fill(mine, p -> p.getFileName().toString(), p -> size(p));
            List<Path> rest;
            try (Stream<Path> s = Files.isDirectory(modsFolder()) ? Files.list(modsFolder()) : Stream.<Path>empty()) {
                rest = s.filter(p -> p.getFileName().toString().endsWith(".jar") && !names.contains(p.getFileName().toString())).sorted().toList();
            }
            installed.fill(rest, p -> p.getFileName().toString(), p -> size(p));
        } catch (IOException e) {
            status = "Could not read the folders: " + e.getMessage();
        }
        update();
    }

    static String size(Path p) {
        try {
            return (Files.size(p) >> 10) + " KB";
        } catch (IOException e) {
            return "";
        }
    }

    void update() {
        if (add != null) {
            add.active = installed.picked() != null;
            remove.active = inPack.picked() != null;
        }
    }

    void add() {
        Path jar = installed.picked();
        if (jar == null) {
            return;
        }
        try {
            PackBuilder.add(pack.dir(), jar);
            status = "Added " + jar.getFileName() + (Packs.isActive(pack.id()) ? ". Reload mods to use it." : ".");
        } catch (IOException e) {
            status = e.getMessage();
        }
        refresh();
    }

    void remove() {
        Path jar = inPack.picked();
        if (jar == null) {
            return;
        }
        try {
            PackBuilder.remove(pack.dir(), jar.getFileName().toString());
            status = "Removed " + jar.getFileName() + ".";
        } catch (IOException e) {
            status = e.getMessage();
        }
        refresh();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.centeredText(font, title, width / 2, 10, 0xFFFFFFFF);
        g.text(font, "In this pack", 8, TOP - 12, 0xFFA0A0A0);
        g.text(font, "In your mods folder", width - 8 - (width - 24) / 2, TOP - 12, 0xFFA0A0A0);
        g.text(font, status, 8, height - 28 - 14, 0xFFA0A0A0);
    }
}
