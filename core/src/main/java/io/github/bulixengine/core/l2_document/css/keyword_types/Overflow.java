package io.github.bulixengine.core.l2_document.css.keyword_types;

public enum Overflow implements CssKeywords.Keyword {
    VISIBLE, HIDDEN, CLIP, SCROLL, AUTO;

    /** はみ出しを切る・スクロールさせる（スクロールコンテナまたはクリップ）か。 */
    public boolean clips() {
        return this != VISIBLE;
    }

    /** スクロールコンテナか。{@code hidden} もスクロールコンテナだが、動かせるのはスクリプトだけ（{@link #userScrolls}）。 */
    public boolean scrolls() {
        return this == SCROLL || this == AUTO || this == HIDDEN;
    }

    /** 利用者（ホイール・キー・スクロールバー）がこの軸をスクロールできるか。 */
    public boolean userScrolls() {
        return this == SCROLL || this == AUTO;
    }
}
