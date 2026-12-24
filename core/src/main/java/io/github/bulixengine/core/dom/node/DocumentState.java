package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.CSSStyleDeclaration;

/**
 * 文書が持つ対話状態（フォーカス・不活性・Top Layer・無効化の通知）への、ノード側の狭い口。実装は上の層の
 * {@code core.dom.InteractionState}（算出スタイルを持つ）。ノードの型が算出スタイルやセレクタの型を知らずに済むよう（S5・S8:
 * {@code dom.node} を最下層にする）、{@link HtmlDocument} と {@link HtmlElement} が実際に呼ぶものだけを並べる。
 */
public interface DocumentState {
    /** フォーカスのあるノード（無ければ null）。 */
    HtmlNode focusedNode();

    /** フォーカスを移す。移れたら true。 */
    boolean setFocusedNode(HtmlNode target, boolean focusVisible);

    /** 不活性（{@code inert} の配下、またはモーダルの外）か。 */
    boolean isInert(HtmlNode node);

    /** 不活性になったノードのポインタ状態（hover・active）を捨てる。 */
    void clearInertPointerStates();

    /** モーダル（Top Layer）を切り替える。変わったら true。 */
    boolean setModal(HtmlNode node, boolean modal);

    /** ポップオーバーの表示を切り替える。変わったら true。 */
    boolean setPopoverOpen(HtmlNode node, boolean open);

    /** {@code :modal}。 */
    boolean isModal(HtmlNode node);

    /** Top Layer の表示順の番号（M9-2A。入っていなければ 0。大きいほど前面。閉じて開き直すと新しい番号）。 */
    default int topLayerOrder(HtmlNode node) {
        return 0;
    }

    /**
     * {@code parent} の下から部分木 {@code subtree} が外れた。その中の節を、対話の状態から外す（HTML の removing steps）: フォーカスは無くなり（イベントは
     * 出さない）、ホバーと押下は残った祖先までに縮み、Top Layer からは出る。ビューがその中の節のために持つものも、ここから外す（M6a-11）。
     */
    default void removed(HtmlNode parent, HtmlNode subtree) {
    }

    /** {@code :popover-open}。 */
    boolean isPopoverOpen(HtmlNode node);

    /** 節の再スタイルを理由を絞らずに台帳へ書く（節に印は付けない。M3f-1）。 */
    void invalidateNode(HtmlNode node);

    /** DOM の変更を追記する台帳（K5b。段が読む唯一の変更の入口）。 */
    ChangeLedger changeLedger();

    /** 属性が変わった（再スタイルの無効化）。 */
    void invalidateAttribute(HtmlNode node, String name, String oldValue, String newValue);

    /** 子の並びが変わった（再スタイルの無効化）。 */
    void invalidateChildList(HtmlNode parent);

    /**
     * {@code parent} の子の、部品か {@code legend} を含む部分木 {@code child} が加わったか外れた（null なら残る子の順が替わった）: 離れた部品の無効
     * （どの {@code legend} が最初か）と、離れた form の検証の状態（{@code form} 属性で持つ部品）が替わり得る（M6a-13）。
     */
    default void invalidateMoved(HtmlNode parent, HtmlNode child) {
    }

    /** 属性に依らずに欄 {@code field} の検証の状態（{@code :valid}・{@code :invalid}）が変わった。 */
    void invalidateValidity(HtmlNode field);

    /** {@code getComputedStyle} の結果（レイアウトの寸法 {@code box} は無くてよい）。 */
    CSSStyleDeclaration computedStyle(HtmlNode node, LayoutQuery.BoxMetrics box);

    /** {@link #computedStyle} に、補間の途中の値 {@code moving}（無ければ null）を重ねる形。 */
    default CSSStyleDeclaration computedStyle(HtmlNode node, LayoutQuery.BoxMetrics box, LayoutQuery.Moving moving) {
        return computedStyle(node, box);
    }

    /** 文書の時刻（ms。イベントの {@code timeStamp}）。ビューに付いた文書はビューの時計（注入した時計ならその時刻）を返す。 */
    default double nowMs() {
        return io.github.bulixengine.core.kernel.Clock.SYSTEM.now();
    }
}
