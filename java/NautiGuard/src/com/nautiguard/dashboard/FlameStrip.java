package com.nautiguard.dashboard;

import com.nautiguard.model.Status;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.List;

/** Timeline strip of the flame sensor: one slot per reading, red where a flame was detected. */
class FlameStrip extends JPanel {

    private static final int LEFT = 52, RIGHT = 14, TOP = 30, BOTTOM = 24;
    private static final Color IDLE = new Color(0xE8EBEF);

    private List<Boolean> flags = List.of();
    private String footer = "";

    FlameStrip() {
        setBackground(Theme.CARD);
        setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        setPreferredSize(new Dimension(800, 92));
    }

    void setData(List<Boolean> flags, String footer) {
        this.flags = flags;
        this.footer = footer;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();
        int plotW = w - LEFT - RIGHT, plotH = h - TOP - BOTTOM;

        g.setFont(Theme.SMALL_BOLD);
        g.setColor(Theme.TEXT);
        g.drawString("Flame sensor activity", 12, 19);

        int n = flags.size();
        int hits = 0;
        for (Boolean f : flags) if (Boolean.TRUE.equals(f)) hits++;
        String summary = n == 0 ? "" : hits == 0 ? "no flame detected" : hits + (hits == 1 ? " reading" : " readings") + " with flame";
        Color flame = Theme.statusColor(Status.HAZARD);
        g.setColor(hits > 0 ? flame : Theme.GOOD);
        g.drawString(summary, w - RIGHT - g.getFontMetrics().stringWidth(summary), 19);

        g.setFont(Theme.SMALL);
        g.setColor(Theme.MUTED);
        g.drawString("YES", 12, TOP + plotH / 2 - 2);
        g.drawString("no", 12, TOP + plotH / 2 + 12);

        if (n == 0) {
            g.drawString("Waiting for data...", LEFT + 10, TOP + plotH / 2 + 4);
        } else {
            for (int i = 0; i < n; i++) {
                int x0 = LEFT + (int) Math.round(plotW * (double) i / n);
                int x1 = LEFT + (int) Math.round(plotW * (double) (i + 1) / n);
                boolean on = Boolean.TRUE.equals(flags.get(i));
                g.setColor(on ? flame : IDLE);
                // flame = full-height red bar, no flame = thin grey band at the bottom
                if (on) g.fillRect(x0, TOP, Math.max(1, x1 - x0), plotH);
                else g.fillRect(x0, TOP + plotH - 6, Math.max(1, x1 - x0), 6);
            }
        }
        g.setColor(Theme.BORDER);
        g.drawRect(LEFT, TOP, plotW, plotH);
        g.setColor(Theme.MUTED);
        g.drawString(footer, LEFT, h - 7);
        g.dispose();
    }
}
