package net.hvb007.keybindsgalore.core;

/**
 * Why a physical key resolves the way it does. This is the "who won and why" answer that the
 * conflict inspector shows per key, kept pure so it can be asserted in a unit test.
 */
public enum ResolutionReason {
    NONE,
    DIRECT_PRIORITY,
    CATEGORY_PRIORITY
}
