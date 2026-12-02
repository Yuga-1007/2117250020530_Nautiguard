package com.nautiguard.model;

import java.io.Serializable;
import java.util.List;

/**
 * Result of classifying one reading on the Java side.
 * type is the main cause (null when SAFE); reasons are human-readable facts.
 */
public record Classification(Status status, AlertType type, List<String> reasons) implements Serializable {

    public Classification {
        reasons = List.copyOf(reasons);
    }

    public String reasonText() {
        return String.join("; ", reasons);
    }
}
