package io.github.bulixengine.api.ui.css;

import io.github.bulixengine.api.signal.Signal;
import org.jetbrains.annotations.ApiStatus;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * カスタムプロパティ（{@code --name}）。値として使うと {@code var(--name)} になる。値はクラスの宣言（{@link #is}）で祖先に配るか、
 * インライン（{@code Css.inline(ACCENT.is(signal))}）で要素に与え、子孫へ継承される。テーマはカスタムプロパティを宣言するクラスで書く。
 *
 * <pre>{@code
 * static final CustomProperty<Color> SURFACE = CustomProperty.of("surface");
 * static final CssClass DARK = CssClass.of("theme-dark", SURFACE.is(hex(0x1e293b)));
 * static final CssClass CARD = CssClass.of("card", background(SURFACE));
 * }</pre>
 *
 * @param <T> 取る値の型（{@link Color}・{@link Length} など）
 */
@ApiStatus.AvailableSince("2.0")
public final class CustomProperty<T extends CssValue> implements Value<T> {

    private static final Pattern NAME = Pattern.compile("[a-zA-Z][a-zA-Z0-9-]*");

    private final String name;

    private CustomProperty(String name) {
        this.name = name;
    }

    /** @param name 名前（{@code --} を除く。英字で始まり英数字とハイフン） */
    public static <T extends CssValue> CustomProperty<T> of(String name) {
        if (name == null || !NAME.matcher(name).matches()) throw new IllegalArgumentException("カスタムプロパティの名前が不正: " + name);
        return new CustomProperty<>(name);
    }

    /** プロパティ名 {@code --name}（{@code style.setProperty} にそのまま渡せる）。 */
    public String name() {
        return "--" + name;
    }

    /** このカスタムプロパティに値を与える宣言（クラスかインラインに渡す）。 */
    public Declaration is(T value) {
        return Declaration.of(name(), Objects.requireNonNull(value, "value"));
    }

    /** 値を {@link Signal} に結ぶ宣言（{@link Css#inline} でだけ使える）。 */
    public Declaration is(Signal<? extends T> value) {
        return Declaration.of(name(), Objects.requireNonNull(value, "value"));
    }

    @Override
    public String css() {
        return "var(" + name() + ")";
    }

    @Override
    public String toString() {
        return css();
    }
}
