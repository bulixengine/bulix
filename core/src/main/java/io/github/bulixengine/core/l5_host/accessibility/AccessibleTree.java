package io.github.bulixengine.core.l5_host.accessibility;

import io.github.bulixengine.api.accessibility.AccessibilityNode;
import io.github.bulixengine.api.accessibility.AccessibilityRole;
import io.github.bulixengine.api.accessibility.AccessibilityTree;
import io.github.bulixengine.api.frame.ElementHandle;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;

/**
 * 公開の {@link AccessibilityTree} の実装（変わらない値）。{@code size} は節の数、{@code current} は今読むべき要素（フォーカスのある要素か、その
 * {@code aria-activedescendant}。無ければ null）。
 */
public record AccessibleTree(AccessibilityNode root, int size, @Nullable ElementHandle current, long documentGeneration) implements AccessibilityTree {

    @Override
    public Optional<AccessibilityNode> focused() {
        return current == null ? Optional.empty() : node(current);
    }

    @Override
    public Optional<AccessibilityNode> node(ElementHandle element) {
        Objects.requireNonNull(element, "element");
        return element.documentGeneration() != documentGeneration ? Optional.empty() : Optional.ofNullable(find(root, element));
    }

    @Nullable
    private static AccessibilityNode find(AccessibilityNode at, ElementHandle element) {
        if (at.role() != AccessibilityRole.TEXT && at.element().equals(element)) return at;
        for (AccessibilityNode c : at.children()) {
            AccessibilityNode found = find(c, element);
            if (found != null) return found;
        }
        return null;
    }
}
