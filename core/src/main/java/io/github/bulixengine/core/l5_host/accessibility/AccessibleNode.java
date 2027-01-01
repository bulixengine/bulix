package io.github.bulixengine.core.l5_host.accessibility;

import io.github.bulixengine.api.accessibility.AccessibilityNode;
import io.github.bulixengine.api.accessibility.AccessibilityRole;
import io.github.bulixengine.api.frame.ElementHandle;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/** 公開の {@link AccessibilityNode} の実装（変わらない値。{@code equals} は中身と子で決まる）。 */
record AccessibleNode(AccessibilityRole role, String name, String description, @Nullable String text, States states, ElementHandle element,
                      List<AccessibilityNode> children) implements AccessibilityNode {

    @Override public Optional<String> value() { return Optional.ofNullable(text); }

    @Override public OptionalDouble valueNow() { return number(states.range().now()); }

    @Override public OptionalDouble valueMin() { return number(states.range().min()); }

    @Override public OptionalDouble valueMax() { return number(states.range().max()); }

    private static OptionalDouble number(double v) { return Double.isNaN(v) ? OptionalDouble.empty() : OptionalDouble.of(v); }

    @Override public Optional<Toggle> checked() { return Optional.ofNullable(states.checked()); }

    @Override public Optional<Toggle> pressed() { return Optional.ofNullable(states.pressed()); }

    @Override public Optional<Boolean> selected() { return Optional.ofNullable(states.selected()); }

    @Override public Optional<Boolean> expanded() { return Optional.ofNullable(states.expanded()); }

    @Override public boolean disabled() { return states.has(States.DISABLED); }

    @Override public boolean required() { return states.has(States.REQUIRED); }

    @Override public boolean invalid() { return states.has(States.INVALID); }

    @Override public boolean readOnly() { return states.has(States.READ_ONLY); }

    @Override public boolean focusable() { return states.has(States.FOCUSABLE); }

    @Override public boolean focused() { return states.has(States.FOCUSED); }

    @Override public boolean multiline() { return states.has(States.MULTILINE); }
    @Override public boolean password() { return states.has(States.PASSWORD); }

    @Override public boolean multiselectable() { return states.has(States.MULTISELECTABLE); }

    @Override public boolean modal() { return states.has(States.MODAL); }

    @Override public boolean busy() { return states.has(States.BUSY); }

    @Override public OptionalInt level() { return states.level() == 0 ? OptionalInt.empty() : OptionalInt.of(states.level()); }

    @Override public Optional<AccessibilityRole> popup() { return Optional.ofNullable(states.popup()); }

    @Override public Optional<Live> live() { return Optional.ofNullable(states.live()); }

    @Override public String roleDescription() { return states.roleDescription(); }

    /** 読める形（1 行。子は含まない）。 */
    @Override
    public String toString() {
        return role + " \"" + name + "\"" + (text != null ? " = \"" + text + "\"" : "");
    }
}
