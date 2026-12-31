package io.github.bulixengine.core.l2_document.css.selector_matching;

/**
 * カスケードのオリジン。
 * 以前は {@code specificity += 10000} というマジック定数で表現されていたものを型にしたもの。
 * 宣言順が同じなら、オリジンの強い側が勝つ。
 */
public enum CascadeOrigin {
    /** UA スタイルシート（ライブラリ組み込みの既定値）。最弱。 */
    USER_AGENT(0, 0),
    /** ユーザースタイルシート（利用者が持ち込む上書き）。UA より強く、作者より弱い。 */
    USER(1, 1),
    /** 作者スタイルシート（HTML の {@code <style>} やテーマ）。 */
    AUTHOR(2, 2),
    /** 要素の {@code style="..."} 属性。作者のスタイルの中で最強。 */
    INLINE(3, 2);

    private final int rank;
    private final int tier;

    CascadeOrigin(int rank, int tier) {
        this.rank = rank;
        this.tier = tier;
    }

    /** 通常の宣言の強さの順。 */
    public int rank() {
        return rank;
    }

    /** {@code !important} の反転で数える段（UA / ユーザー / 作者。style 属性は作者と同じ段）。 */
    public int tier() {
        return tier;
    }

}
