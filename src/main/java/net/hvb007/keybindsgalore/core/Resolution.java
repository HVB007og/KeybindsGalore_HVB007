package net.hvb007.keybindsgalore.core;

import java.util.Objects;

/**
 * The index of the winning candidate and why it won. A {@link #reason} of {@link ResolutionReason#NONE}
 * is never produced; an unresolved key simply returns empty rather than a {@code Resolution}.
 */
public record Resolution(int index, ResolutionReason reason) {
    public Resolution {
        Objects.requireNonNull(reason, "reason");
        if (index < 0) {
            throw new IllegalArgumentException("index must not be negative");
        }
    }
}
