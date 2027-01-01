package io.github.bulixengine.api.ui.css;

import org.jetbrains.annotations.ApiStatus;

import java.util.List;
import java.util.Objects;

/**
 * {@link CssClass} の中の入れ子の規則（CSS Nesting の {@code &}）。{@link Css#nested} で作る。セレクタの {@code &} はクラスのセレクタ
 * {@code .name} に置き換わり、複合セレクタ（{@code &.active}・{@code &:hover}・{@code &[aria-pressed="true"]}）や子孫（{@code & > li}）を書ける。
 * 状態は普通のクラスで表し、{@code UI.toggleClass("active", signal)} で付け外しする。
 *
 * <pre>{@code
 * static final CssClass CHIP = CssClass.of("chip", padding(px(7), px(14)),
 *         nested("&.active", background(ACCENT)), nested("&:hover", "opacity: 0.9"));
 * }</pre>
 */
@ApiStatus.AvailableSince("2.0")
public final class NestedRule {

    private final String selector;
    private final List<Object> parts;

    NestedRule(String selector, Object... parts) {
        Objects.requireNonNull(selector, "selector");
        if (selector.indexOf('&') < 0) throw new IllegalArgumentException("入れ子の規則のセレクタには & が要る: " + selector);
        if (selector.indexOf('{') >= 0 || selector.indexOf('}') >= 0 || selector.indexOf(';') >= 0) {
            throw new IllegalArgumentException("セレクタだけを渡す（{ } ; は不可）: " + selector);
        }
        this.selector = selector.strip();
        for (Object p : parts) {
            if (!(p instanceof Declaration) && !(p instanceof String)) {
                throw new IllegalArgumentException("入れ子の規則に渡せるのは宣言と宣言の文字列だけ: " + (p == null ? null : p.getClass().getName()));
            }
        }
        this.parts = List.of(parts);
    }

    /** クラス {@code className} の中で展開したセレクタ。 */
    String selector(String className) {
        return selector.replace("&", "." + className);
    }

    List<Object> parts() {
        return parts;
    }

    @Override
    public String toString() {
        return "NestedRule(" + selector + ")";
    }
}
