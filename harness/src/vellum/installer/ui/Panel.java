package vellum.installer.ui;

public final class Panel extends Widget {
    private final boolean raised;
    private final boolean shadow;

    public Panel(Scene scene, String id, boolean raised, boolean shadow) {
        super(scene, id);
        this.raised = raised;
        this.shadow = shadow;
    }

    @Override
    public void paint(Draw d) {
        if (shadow) {
            d.shadow(x, y, w, h, 18, 18, d.c.dark ? 0.55f : 0.10f);
        }
        d.fill(x, y, w, h, 18, raised ? d.c.raised : d.c.panel);
        d.stroke(x, y, w, h, 18, d.c.line, 1f);
    }
}
