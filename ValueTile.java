package com.nautiguard.dashboard;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;

/** A card showing one live value: small title, big value, small detail line. */
class ValueTile extends JPanel {

    private final JLabel value = new JLabel("--");
    private final JLabel detail = new JLabel(" ");

    ValueTile(String title) {
        super(new BorderLayout(0, 2));
        setBackground(Theme.CARD);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER),
                BorderFactory.createEmptyBorder(10, 14, 10, 14)));

        JLabel t = new JLabel(title.toUpperCase());
        t.setFont(Theme.SMALL_BOLD);
        t.setForeground(Theme.MUTED);
        value.setFont(Theme.VALUE);
        value.setForeground(Theme.TEXT);
        detail.setFont(Theme.SMALL);
        detail.setForeground(Theme.MUTED);

        add(t, BorderLayout.NORTH);
        add(value, BorderLayout.CENTER);
        add(detail, BorderLayout.SOUTH);
    }

    void set(String v, String d, Color valueColor) {
        value.setText(v);
        value.setForeground(valueColor);
        detail.setText(d == null || d.isEmpty() ? " " : d);
    }

    void clear() {
        set("--", " ", Theme.MUTED);
    }
}
