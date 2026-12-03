package com.nautiguard.dashboard;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.util.List;

/** Small self-drawn line chart with labelled threshold lines (no external libraries). */
class TrendChart extends JPanel {

    record Threshold(double value, String label, Color color) {
    }

    private static final int LEFT = 52, RIGHT = 14, TOP = 30, BOTTOM = 26;

    private final String title;
    private final String unit;
    private final double minSpan;
    private List<Double> values = List.of();
    private List<Threshold> thresholds = List.of();
    private String footer = "";

    TrendChart(String title, String unit, double minSpan) {
        this.title = title;
        this.unit = unit;
        this.minSpan = minSpan;
        setBackground(Theme.CARD);
        setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        setPreferredSize(new Dimension(400, 220));
    }

    /** values may contain nulls (missing samples); footer is shown under the x axis. */
    void setData(List<Double> values, List<Threshold> thresholds, String footer) {
        this.values = values;
        this.thresholds = thresholds;
        this.footer = footer;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();
        int plotW = w - LEFT - RIGHT, plotH = h - TOP - BOTTOM;

        g.setFont(Theme.SMALL_BOLD);
        g.setColor(Theme.TEXT);
        g.drawString(title, 12, 19);

        // --- value range (include thresholds so the lines are always visible) ---
        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
        Double last = null;
        int count = 0;
        for (Double v : values) {
            if (v == null) continue;
            min = Math.min(min, v);
            max = Math.max(max, v);
            last = v;
            count++;
        }
        for (Threshold t : thresholds) {
            min = Math.min(min, t.value());
            max = Math.max(max, t.value());
        }
        if (min == Double.MAX_VALUE) {
            g.setFont(Theme.BODY);
            g.setColor(Theme.MUTED);
            g.drawString("Waiting for data...", LEFT + 10, TOP + plotH / 2);
            g.dispose();
            return;
        }
        if (max - min < minSpan) {
            double mid = (max + min) / 2;
            min = mid - minSpan / 2;
            max = mid + minSpan / 2;
        }
        double pad = (max - min) * 0.08;
        min -= pad;
        max += pad;
        final double lo = min, span = max - min;

        // --- grid + y labels ---
        g.setFont(Theme.SMALL);
        for (int i = 0; i <= 4; i++) {
            double v = lo + span * i / 4;
            int y = TOP + plotH - (int) Math.round(plotH * (double) i / 4);
            g.setColor(new Color(0xEEF0F3));
            g.drawLine(LEFT, y, LEFT + plotW, y);
            g.setColor(Theme.MUTED);
            String label = span >= 40 ? String.format("%.0f", v) : String.format("%.1f", v);
            g.drawString(label, LEFT - 6 - g.getFontMetrics().stringWidth(label), y + 4);
        }

        // --- threshold lines ---
        g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{6, 4}, 0));
        for (Threshold t : thresholds) {
            int y = TOP + plotH - (int) Math.round(plotH * (t.value() - lo) / span);
            g.setColor(t.color());
            g.drawLine(LEFT, y, LEFT + plotW, y);
            g.drawString(t.label(), LEFT + plotW - g.getFontMetrics().stringWidth(t.label()) - 4, y - 4);
        }

        // --- data line ---
        int n = values.size();
        if (count > 0) {
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(Theme.LINE);
            Path2D path = new Path2D.Double();
            boolean penDown = false;
            for (int i = 0; i < n; i++) {
                Double v = values.get(i);
                if (v == null) {
                    penDown = false;
                    continue;
                }
                double x = LEFT + (n == 1 ? plotW : plotW * (double) i / (n - 1));
                double y = TOP + plotH - plotH * (v - lo) / span;
                if (penDown) path.lineTo(x, y); else path.moveTo(x, y);
                penDown = true;
            }
            g.draw(path);
        }

        // --- latest value + footer ---
        g.setStroke(new BasicStroke(1f));
        if (last != null) {
            String txt = (span >= 40 ? String.format("%.0f", last) : String.format("%.1f", last)) + " " + unit;
            g.setFont(Theme.SMALL_BOLD);
            g.setColor(Theme.LINE);
            g.drawString(txt, w - RIGHT - g.getFontMetrics().stringWidth(txt), 19);
        }
        g.setFont(Theme.SMALL);
        g.setColor(Theme.MUTED);
        g.drawString(footer, LEFT, h - 8);
        g.setColor(Theme.BORDER);
        g.drawRect(LEFT, TOP, plotW, plotH);
        g.dispose();
    }
}
