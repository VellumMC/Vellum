package vellum.installer.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

public final class Draw {
    public final Graphics2D g;
    public final Colors c;

    public Draw(Graphics2D g, Colors c) {
        this.g = g;
        this.c = c;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }

    public static RoundRectangle2D round(float x, float y, float w, float h, float arc) {
        return new RoundRectangle2D.Float(x, y, w, h, arc * 2, arc * 2);
    }

    public void fill(float x, float y, float w, float h, float arc, Color col) {
        g.setColor(col);
        g.fill(round(x, y, w, h, arc));
    }

    public void stroke(float x, float y, float w, float h, float arc, Color col, float width) {
        g.setColor(col);
        g.setStroke(new BasicStroke(width));
        g.draw(round(x + width / 2f, y + width / 2f, w - width, h - width, arc));
    }

    public void gradient(float x, float y, float w, float h, float arc) {
        g.setPaint(new GradientPaint(x, y, c.violet, x + w, y + h * 0.4f, c.blue));
        g.fill(round(x, y, w, h, arc));
    }

    public void gradient(Shape s, float x, float w) {
        g.setPaint(new GradientPaint(x, 0, c.violet, x + Math.max(1f, w), 0, c.blue));
        g.fill(s);
    }

    public void shadow(float x, float y, float w, float h, float arc, float blur, float strength) {
        int steps = Math.max(3, Math.round(blur));
        for (int i = steps; i >= 1; i--) {
            float grow = blur * i / steps;
            float a = strength * (1f - (float) i / (steps + 1)) / steps * 2.2f;
            g.setColor(Colors.alpha(Color.BLACK, Math.min(1f, a)));
            g.fill(round(x - grow, y - grow + blur * 0.35f, w + grow * 2, h + grow * 2, arc + grow));
        }
    }

    public void glow(float x, float y, float w, float h, float arc, Color col, float blur, float strength) {
        int steps = Math.max(3, Math.round(blur));
        for (int i = steps; i >= 1; i--) {
            float grow = blur * i / steps;
            float a = strength * (1f - (float) i / (steps + 1)) / steps * 2.4f;
            g.setColor(Colors.alpha(col, Math.min(1f, a)));
            g.fill(round(x - grow, y - grow, w + grow * 2, h + grow * 2, arc + grow));
        }
    }

    public void ring(float x, float y, float w, float h, float arc, float amount) {
        if (amount <= 0.01f) {
            return;
        }
        g.setColor(Colors.alpha(c.violet, 0.28f * amount));
        g.setStroke(new BasicStroke(5f));
        g.draw(round(x - 1, y - 1, w + 2, h + 2, arc + 1));
        g.setColor(Colors.alpha(c.violet, amount));
        g.setStroke(new BasicStroke(2f));
        g.draw(round(x - 1, y - 1, w + 2, h + 2, arc + 1));
    }

    public void text(String s, float x, float baseline, Font f, Color col) {
        if (s.isEmpty()) {
            return;
        }
        g.setFont(f);
        g.setColor(col);
        g.drawString(s, x, baseline);
    }

    public void textMid(String s, float x, float y, float w, float h, Font f, Color col) {
        float tw = Type.width(f, s);
        float th = Type.height(f);
        text(s, x + (w - tw) / 2f, y + (h - th) / 2f + Type.ascent(f), f, col);
    }

    public void textLeftMid(String s, float x, float y, float h, Font f, Color col) {
        float th = Type.height(f);
        text(s, x, y + (h - th) / 2f + Type.ascent(f), f, col);
    }

    public void image(Image img, float x, float y, float w, float h) {
        if (img != null) {
            g.drawImage(img, Math.round(x), Math.round(y), Math.round(w), Math.round(h), null);
        }
    }

    public void line(float x1, float y1, float x2, float y2, Color col, float width) {
        g.setColor(col);
        g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new java.awt.geom.Line2D.Float(x1, y1, x2, y2));
    }

    public void chevron(float cx, float cy, float size, Color col, boolean up) {
        Path2D p = new Path2D.Float();
        float d = up ? -1 : 1;
        p.moveTo(cx - size, cy - size * 0.5f * d);
        p.lineTo(cx, cy + size * 0.5f * d);
        p.lineTo(cx + size, cy - size * 0.5f * d);
        g.setColor(col);
        g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(p);
    }

    public void check(float x, float y, float s, Color col) {
        Path2D p = new Path2D.Float();
        p.moveTo(x + s * 0.24f, y + s * 0.52f);
        p.lineTo(x + s * 0.43f, y + s * 0.71f);
        p.lineTo(x + s * 0.77f, y + s * 0.30f);
        g.setColor(col);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(p);
    }

    public void dot(float cx, float cy, float r, Color col) {
        g.setColor(col);
        g.fill(new Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2));
    }

    public void ringDot(float cx, float cy, float r, Color col, float width) {
        g.setColor(col);
        g.setStroke(new BasicStroke(width));
        g.draw(new Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2));
    }
}
