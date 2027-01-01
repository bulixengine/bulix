package io.github.bulixengine.core.l2_document.dom.document_context;

import io.github.bulixengine.api.cssom.ScrollIntoViewOptions;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 文書のレイアウト結果を DOM（CSSOM View）から読むための窓口。レイアウトの型（{@code LayoutBox}）を
 * {@code core/l2_document/dom} に持ち込まないよう、値だけの {@link BoxMetrics} で返す。実装はレイアウトを持つ側
 * （セッションなど）が文書に差し込む。差し込まれていない文書では CSSOM View は全て 0 を返す。
 */
public interface LayoutQuery {

    /**
     * 1 つの要素の箱の寸法。座標はビューポート左上が原点で、祖先のスクロール量を含む。
     *
     * @param offsetParent 最も近い位置指定の祖先（無ければ null）
     * @param scrolls      {@code overflow} でスクロールコンテナになっている
     * @param clips        中身をクリップする（{@code overflow} が visible 以外）
     * @param usedEdges    使った縁（余白・枠線・パディング）を持つ。行に出なかったインラインの箱（{@code <br>}・中身がブロックか float だけの
     *                     インライン）は持たず、縁の値は 0
     * @param collapsedTable {@code border-collapse: collapse} の表。外周の枠線を client に数えず、スクロール範囲は箱の大きさで切らない
     */
    record BoxMetrics(float x, float y, float w, float h,
                      float bL, float bT, float bR, float bB,
                      float pL, float pT, float pR, float pB,
                      float mL, float mT, float mR, float mB,
                      float scrollWidth, float scrollHeight,
                      boolean borderBoxSizing, boolean scrolls, boolean clips, boolean usedEdges, boolean collapsedTable,
                      @Nullable HtmlNode offsetParent) {

        public float clientWidth() {
            return collapsedTable ? w : Math.max(0, w - bL - bR);
        }

        public float clientHeight() {
            return collapsedTable ? h : Math.max(0, h - bT - bB);
        }

        /** padding box 基準の全体の幅（クライアント幅を下回らない）。 */
        public float fullScrollWidth() {
            if (collapsedTable) return scrollWidth > 0 ? scrollWidth : w;
            return Math.max(clientWidth(), (scrollWidth > 0 ? scrollWidth : w) - bL - bR);
        }

        public float fullScrollHeight() {
            if (collapsedTable) return scrollHeight > 0 ? scrollHeight : h;
            return Math.max(clientHeight(), (scrollHeight > 0 ? scrollHeight : h) - bT - bB);
        }

        public float maxScrollX() {
            return Math.max(0, fullScrollWidth() - clientWidth());
        }

        public float maxScrollY() {
            return Math.max(0, fullScrollHeight() - clientHeight());
        }
    }

    /** まだ組んでいない変更（DOM・スタイル・対話状態）を組む。算出スタイルを読む前に呼ぶ（ほかの問いは自分で組む）。 */
    default void settle() { }

    /** レイアウトされていない（{@code display: none}・未接続・まだ描かれていない）なら null。 */
    @Nullable
    BoxMetrics metrics(HtmlNode node);

    /**
     * 境界の矩形 {@code {x, y, w, h}}（{@code getBoundingClientRect}。CSSOM View §6）: 枠の箱を自分と祖先の変形（補間の途中の姿勢を含む）に
     * 通した外接矩形。{@link #metrics} の矩形は変形を含めない（{@code offset*} 用）。レイアウトされていなければ null。
     */
    @Nullable
    default float[] boundingRect(HtmlNode node) {
        BoxMetrics m = metrics(node);
        return m == null ? null : new float[] {m.x(), m.y(), m.w(), m.h()};
    }

    /**
     * 補間の途中の値（描画の側で補間するプロパティ: 変形・不透明度・文字色・背景色）。{@code channels} は値が効いているチャネル
     * （{@code AnimationSpec.CH_*} の和）で、変形は姿勢（平行移動 px・拡大・回転と傾斜の度）、色は ARGB。
     */
    record Moving(int channels, float opacity, float tx, float ty, float sx, float sy, float rotateDeg, float skewDeg, int color, int bgColor) { }

    /** 節 {@code node} の今の補間の途中の値（{@code getComputedStyle} が算出値に重ねる）。動いていなければ null。 */
    @Nullable
    default Moving moving(HtmlNode node) {
        return null;
    }

    float scrollLeft(HtmlNode node);

    float scrollTop(HtmlNode node);

    /** スクロール位置を設定する（範囲に丸める）。位置の決め直しと描き直しを求める。 */
    void scrollTo(HtmlNode node, float x, float y);

    /** {@code node} を動かすスクロールの箱を内側から順に動かして、{@code options} のとおりに揃える。 */
    void scrollIntoView(HtmlNode node, ScrollIntoViewOptions options);

    /** {@code node} の矩形を、クリップする祖先と {@code root}（null ならビューポート）で切り取った矩形。 */
    @Nullable
    float[] visibleRect(HtmlNode node, @Nullable HtmlNode root);

    /** メディアクエリを、この文書のメディア環境（ビューポート・{@code prefers-*}）で評価する。 */
    boolean matchMedia(String query);

    int viewportWidth();

    int viewportHeight();

    /** 範囲の文字の矩形 {@code {x, y, w, h}}（{@code Range} の {@code getClientRects}。行ごと）。求める口が無ければ空。 */
    default List<float[]> rangeRects(HtmlNode start, int startOffset, HtmlNode end, int endOffset) {
        return List.of();
    }

    /** ビューポートの点に描かれた、いちばん手前の節（{@code elementFromPoint}）。求める口が無い・何も無ければ null。 */
    @Nullable
    default HtmlNode nodeAt(double x, double y) {
        return null;
    }

    /** 確定したフレームの解像度（メディア環境の {@code resolution}。{@code window.devicePixelRatio}）。 */
    float devicePixelRatio();
}
