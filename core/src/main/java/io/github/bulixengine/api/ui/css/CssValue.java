package io.github.bulixengine.api.ui.css;

import org.jetbrains.annotations.ApiStatus;

/**
 * 型付きの CSS の値（{@link Length}・{@link Color}・{@link Time}・{@link Keyword} の列挙・{@link CustomProperty}・{@link Raw}）。
 *
 * <p>書く側は文字列を組み立てず、この型の値を {@link Css} のプロパティ関数へ渡す。値は直列化した CSS の文字列（{@link #css}）として
 * エンジンへ渡り、文字列で書いた CSS と同じパーサーを通る。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface CssValue {

    /** CSS の値として直列化したもの（文字列で書くときと同じ書き方。例 {@code 12px}・{@code #38bdf8}・{@code var(--accent)}）。 */
    String css();
}
