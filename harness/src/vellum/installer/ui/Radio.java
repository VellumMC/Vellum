package vellum.installer.ui;

import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

public final class Radio extends Widget {
    public static final class Group {
        private final List<Radio> members = new ArrayList<>();
        private Radio selected;

        public Radio selected() {
            return selected;
        }

        public List<Radio> members() {
            return members;
        }

        public void select(Radio r) {
            if (selected == r) {
                return;
            }
            selected = r;
            for (Radio m : members) {
                m.on.to(m == r ? 1f : 0f);
            }
            if (r != null) {
                r.scene.invalidate();
                r.chosen.run();
            }
        }
    }

    private final String text;
    private final Group group;
    private final Anim on;
    private Runnable chosen = () -> {
    };

    public Radio(Scene scene, String id, String text, Group group) {
        super(scene, id);
        this.text = text;
        this.group = group;
        this.on = scene.anim(0f, 22f);
        group.members.add(this);
    }

    public void onChosen(Runnable r) {
        chosen = r;
    }

    public void choose() {
        group.select(this);
    }

    public boolean isSelected() {
        return group.selected == this;
    }

    public float preferredWidth() {
        return 32f + Type.width(Type.body(13f, false), text);
    }

    @Override
    public boolean focusable() {
        return group.selected == this || group.selected == null && group.members.get(0) == this;
    }

    @Override
    public void mouseDown(float px, float py, int clicks, boolean shift) {
        group.select(this);
    }

    @Override
    public boolean key(Key k) {
        int dir = 0;
        if (k.code() == KeyEvent.VK_LEFT || k.code() == KeyEvent.VK_UP) {
            dir = -1;
        } else if (k.code() == KeyEvent.VK_RIGHT || k.code() == KeyEvent.VK_DOWN) {
            dir = 1;
        } else if (activateKey(k)) {
            group.select(this);
            return true;
        }
        if (dir == 0) {
            return false;
        }
        List<Radio> m = group.members;
        int n = m.size();
        int i = m.indexOf(this);
        for (int step = 1; step <= n; step++) {
            Radio r = m.get(((i + dir * step) % n + n) % n);
            if (r.enabled() && r.visible) {
                group.select(r);
                scene.setFocus(r);
                break;
            }
        }
        return true;
    }

    @Override
    public int cursor(float px, float py) {
        return 12;
    }

    @Override
    public void paint(Draw d) {
        Colors c = d.c;
        float s = 20f;
        float cx = x + s / 2f;
        float cy = y + h / 2f;
        float t = on.get();
        d.dot(cx, cy, s / 2f, c.background);
        d.ringDot(cx, cy, s / 2f - 0.8f, Colors.over(Colors.over(c.muted, c.violet, hover.get() * 0.7f), c.violet, t), 1.5f);
        if (t > 0.01f) {
            d.g.setPaint(new java.awt.GradientPaint(cx - 5, cy - 5, c.violet, cx + 5, cy + 5, c.blue));
            float r = 5.2f * t;
            d.g.fill(new java.awt.geom.Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2));
        }
        if (focusAnim.get() > 0.01f) {
            d.g.setColor(Colors.alpha(c.violet, focusAnim.get()));
            d.g.setStroke(new java.awt.BasicStroke(2f));
            d.g.draw(new java.awt.geom.Ellipse2D.Float(cx - s / 2f - 2, cy - s / 2f - 2, s + 4, s + 4));
        }
        d.textLeftMid(text, x + 32f, y, h, Type.body(13f, false), enabled() ? c.text : c.muted);
    }
}
