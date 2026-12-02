package com.nautiguard.dashboard;

import com.nautiguard.model.Status;

import java.awt.Color;
import java.awt.Font;

/** Colours and fonts used across the dashboard. */
final class Theme {

    static final Color BG = new Color(0xF4F6F8);
    static final Color CARD = Color.WHITE;
    static final Color BORDER = new Color(0xDDE1E6);
    static final Color TEXT = new Color(0x1F2933);
    static final Color MUTED = new Color(0x6B7785);
    static final Color OFFLINE = new Color(0x5F6B7A);
    static final Color GOOD = new Color(0x2E7D32);
    static final Color BAD = new Color(0xC62828);
    static final Color LINE = new Color(0x1565C0);

    static final String FONT = "Segoe UI";
    static final Font SMALL = new Font(FONT, Font.PLAIN, 12);
    static final Font SMALL_BOLD = new Font(FONT, Font.BOLD, 12);
    static final Font BODY = new Font(FONT, Font.PLAIN, 14);
    static final Font VALUE = new Font(FONT, Font.BOLD, 30);
    static final Font BANNER = new Font(FONT, Font.BOLD, 40);

    private Theme() {
    }

    static Color statusColor(Status s) {
        return switch (s) {
            case SAFE -> new Color(0x2E7D32);
            case WARNING -> new Color(0xF9A825);
            case HAZARD -> new Color(0xE65100);
            case EMERGENCY -> new Color(0xC62828);
        };
    }

    /** Light tint for table rows. */
    static Color statusTint(Status s) {
        return switch (s) {
            case SAFE -> Color.WHITE;
            case WARNING -> new Color(0xFFF8E1);
            case HAZARD -> new Color(0xFFE0CC);
            case EMERGENCY -> new Color(0xFFD6D6);
        };
    }

    /** Text colour that stays readable on statusColor(s). */
    static Color onStatus(Status s) {
        return s == Status.WARNING ? new Color(0x3E2C00) : Color.WHITE;
    }
}
