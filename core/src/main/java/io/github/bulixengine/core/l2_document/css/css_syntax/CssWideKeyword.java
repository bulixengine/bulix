package io.github.bulixengine.core.l2_document.css.css_syntax;

/**
 * どのプロパティにも書ける CSS 全域キーワード。
 *
 * {@code revert} / {@code revert-layer} はカスケードの中で（巻き戻し先のオリジン・レイヤーが分かる場所で）、
 * それ以外は算出値を決める段（{@code ValueComputer}）で解く。
 */
public enum CssWideKeyword {
    INHERIT, INITIAL, UNSET, REVERT, REVERT_LAYER;

    /** 値が CSS 全域キーワードならそれを、そうでなければ null を返す。 */
    public static CssWideKeyword of(String value) {
        if (value == null) return null;
        // 宣言ごと・算出のたびに全値へ呼ばれる。トリムの位置を 1 回だけ数え、長さで候補を絞ってから照合する（文字列は作らない）
        int s = 0, e = value.length();
        while (s < e && value.charAt(s) <= ' ') s++;
        while (e > s && value.charAt(e - 1) <= ' ') e--;
        return switch (e - s) {
            case 5 -> value.regionMatches(true, s, "unset", 0, 5) ? UNSET : null;
            case 6 -> value.regionMatches(true, s, "revert", 0, 6) ? REVERT : null;
            case 7 -> value.regionMatches(true, s, "inherit", 0, 7) ? INHERIT
                    : value.regionMatches(true, s, "initial", 0, 7) ? INITIAL : null;
            case 12 -> value.regionMatches(true, s, "revert-layer", 0, 12) ? REVERT_LAYER : null;
            default -> null;
        };
    }

}
