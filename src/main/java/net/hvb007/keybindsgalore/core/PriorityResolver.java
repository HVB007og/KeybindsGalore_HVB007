package net.hvb007.keybindsgalore.core;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

public final class PriorityResolver {
    public OptionalInt resolve(
            List<PriorityCandidate> candidates,
            String physicalKeyName,
            Collection<String> directPriorities,
            Collection<String> priorityCategories) {
        Optional<Resolution> resolution = resolveDetailed(candidates, physicalKeyName, directPriorities, priorityCategories);
        return resolution.map(r -> OptionalInt.of(r.index())).orElseGet(OptionalInt::empty);
    }

    /**
     * Like {@link #resolve}, but also reports why the winner won. A direct priority always beats a
     * category priority, so the loop short-circuits on the first direct match and only falls back to
     * the first category match otherwise.
     */
    public Optional<Resolution> resolveDetailed(
            List<PriorityCandidate> candidates,
            String physicalKeyName,
            Collection<String> directPriorities,
            Collection<String> priorityCategories) {
        if (candidates == null || candidates.isEmpty()) {
            return Optional.empty();
        }

        Integer categoryIndex = null;
        for (int index = 0; index < candidates.size(); index++) {
            PriorityCandidate candidate = candidates.get(index);
            String directPair = candidate.actionId() + ":" + physicalKeyName;
            if (containsIgnoreCase(directPriorities, directPair)) {
                return Optional.of(new Resolution(index, ResolutionReason.DIRECT_PRIORITY));
            }

            if (categoryIndex == null && matchesCategory(priorityCategories, candidate)) {
                categoryIndex = index;
            }
        }

        return categoryIndex == null
                ? Optional.empty()
                : Optional.of(new Resolution(categoryIndex, ResolutionReason.CATEGORY_PRIORITY));
    }

    private boolean matchesCategory(Collection<String> values, PriorityCandidate candidate) {
        return containsIgnoreCase(values, candidate.categoryId())
                || containsIgnoreCase(values, candidate.categoryLabel());
    }

    private boolean containsIgnoreCase(Collection<String> values, String target) {
        if (values == null || target == null) {
            return false;
        }
        for (String value : values) {
            if (target.equalsIgnoreCase(value)) {
                return true;
            }
        }
        return false;
    }
}
