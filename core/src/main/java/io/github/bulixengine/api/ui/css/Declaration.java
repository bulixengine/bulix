package io.github.bulixengine.api.ui.css;

import io.github.bulixengine.api.signal.Signal;
import io.github.bulixengine.api.signal.Signals;
import io.github.bulixengine.api.ui.Prop;
import io.github.bulixengine.api.ui.UI;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 1 つの宣言（プロパティと型付きの値）。{@link Css} のプロパティ関数と {@link CustomProperty#is} が作る。
 *
 * <p>値が {@link Signal} の宣言（動的な宣言）は要素ごとのインラインスタイル（{@link Css#inline}）にしか使えない。
 * {@link CssClass} に渡すと例外になる。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class Declaration {

    private final String property;
    private final @Nullable CssValue value;
    private final @Nullable Signal<? extends CssValue> dynamic;

    private Declaration(String property, @Nullable CssValue value, @Nullable Signal<? extends CssValue> dynamic) {
        this.property = property;
        this.value = value;
        this.dynamic = dynamic;
    }

    static Declaration of(String property, CssValue value) {
        return new Declaration(property, Objects.requireNonNull(value, property), null);
    }

    static Declaration of(String property, Signal<? extends CssValue> value) {
        return new Declaration(property, null, Objects.requireNonNull(value, property));
    }

    /** kebab-case のプロパティ名（カスタムプロパティは {@code --name}）。 */
    public String property() {
        return property;
    }

    /** 値が {@link Signal} に結ばれている（インラインでしか使えない）。 */
    public boolean isDynamic() {
        return dynamic != null;
    }

    /** 生の値（{@link Raw}）を含む（{@link CssCheck} が知らせる）。 */
    boolean isRaw() {
        return value != null && CssValues.isRaw(value);
    }

    /** 今の値を直列化したもの。 */
    String currentCss() {
        return value != null ? value.css() : dynamic.get().css();
    }

    /** 規則の宣言 1 つ（{@code prop:value}）。 */
    String toRule(String owner) {
        if (dynamic != null) {
            throw new IllegalArgumentException("'" + owner + "' の " + property
                    + " は Signal に結ばれている。値が変わる宣言は Css.inline(...) で要素に与える");
        }
        return property + ":" + value.css();
    }

    /** {@link Css#inline} の実体。 */
    static Prop inline(Declaration... declarations) {
        List<Declaration> all = List.of(declarations);
        List<Signal<?>> dynamic = new ArrayList<>();
        for (Declaration d : all) if (d.dynamic != null) dynamic.add(d.dynamic);
        if (dynamic.isEmpty()) return el -> all.forEach(d -> el.getStyle().setProperty(d.property, d.currentCss()));
        // 動的な宣言の今の値の並び（どれかが変わったら全体を書き直す。値は宣言の数だけで、文書の大きさに比例しない）
        Signal<List<String>> current = Signals.computed(() -> all.stream().map(Declaration::currentCss).toList(),
                dynamic.toArray(Signal<?>[]::new));
        return UI.bind(current, (el, css) -> {
            for (int i = 0; i < all.size(); i++) el.getStyle().setProperty(all.get(i).property, css.get(i));
        });
    }

    @Override
    public String toString() {
        return property + ": " + (value != null ? value.css() : "<" + dynamic.get().css() + ">");
    }
}
