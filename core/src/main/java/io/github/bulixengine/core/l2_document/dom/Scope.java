package io.github.bulixengine.core.l2_document.dom;

import org.jetbrains.annotations.Nullable;

/** 束縛が読む値の表: 文書の全体の値と、その上に重ねる一覧の 1 行の値（{@link RowScope}）。 */
interface Scope {
    /** 名前 {@code key} の値（無ければ null）。 */
    @Nullable
    String get(String key);

    /** まだ値の無い名前 {@code key} の値を、それを写す欄（{@code data-model}）の書かれた値に決める。 */
    void decide(String key, String value);
}
