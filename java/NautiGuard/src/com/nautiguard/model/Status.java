package com.nautiguard.model;

/** Hazard level, ordered from least to most severe. */
public enum Status {
    SAFE, WARNING, HAZARD, EMERGENCY;

    public boolean isWorseThan(Status other) {
        return ordinal() > other.ordinal();
    }

    /** Parses a status sent by the device; unknown text is treated as WARNING. */
    public static Status parse(String s) {
        try {
            return valueOf(s);
        } catch (RuntimeException e) {
            return WARNING;
        }
    }
}
