package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.core.l1_base.primitives.Clock;

import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.css.stylesheet.InvalidationSets;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorQueryCache;
import io.github.bulixengine.core.l2_document.css.animation.StyleAnimator;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeSlot;


/**
 * ビュー単位の対話状態（疑似クラス状態）や算出スタイルキャッシュを管理するクラス。
 *
 * <p>ノードオブジェクト自身（{@link HtmlNode}）が唯一のキー。文字列 ID は、ネットワークと描画の境界で
 * ノードへ解決してから渡す（解決は {@link HtmlNode#getNodeById} の索引が担う）。
 * 状態の値は節に置き（{@link NodeSlot}。文書から外れた節は状態を失う。BX-386）、節ごとの状態は {@link StateFlags}、再スタイルの無効化（台帳へ書く）は
 * {@link StyleInvalidation}、節の鎖（hover・active・focus-within）と Top Layer・不活性は {@link InteractionChains} が持つ。擬似状態は {@link StateFlags#state} の 1 本の整数
 * （{@link ElementState} のビット）が唯一の記憶で、番号の表の列へ写し書きはしない
 * （写しは誰にも読まれず、書くだけの二重コストだった）。</p>
 */
public class InteractionState implements StyledDocumentState {

    /** 節に置く状態（文書の節にも、番号を持たない仮想の節にも同じに置く）。 */
    private NodeSlot<StateFlags> flags = new NodeSlot<>();
    /** 再スタイルの印と無効化。 */
    final StyleInvalidation invalidation = new StyleInvalidation(this);

    /**
     * 無効化セットの出所。結ばれていれば、変化の影響が及ぶ要素だけを台帳へ書く。結ばれていない間（最初の描画の前）は、
     * 変化した要素を理由を絞らずに書く（安全側の動き）。
     */
    StyleSheet sheet;

    /** 文書の {@code querySelector} ほかが解いたセレクタの記憶（BX-330 ③。最初に問われたときに作る。計画書 §2.3 の L1）。 */
    private SelectorQueryCache selectorQueries;

    /** 文書の {@code querySelector}・{@code matches} が解いたセレクタ（無効なら null）。記憶は文書ごと（{@link SelectorQueryCache}）。 */
    public java.util.List<io.github.bulixengine.core.l2_document.css.selector_matching.Selector> selectors(String selector) {
        SelectorQueryCache c = selectorQueries;
        if (c == null) selectorQueries = c = new SelectorQueryCache();
        return c.get(selector);
    }

    /** 無効化セットを引くシートを結ぶ。描画のたびに呼んでよい（同じシートなら何もしない）。 */
    public void bindStyleSheet(StyleSheet sheet) { this.sheet = sheet; }

    InvalidationSets invalidationSets() { return sheet != null ? sheet.invalidationSets() : null; }

    /** 節の鎖（hover・active・focus-within）と Top Layer の積み順・不活性。 */
    private final InteractionChains chains = new InteractionChains(this);

    /** ポインタの下の節。無ければ null。 */
    public HtmlNode hoveredNode() { return chains.hoveredNode; } // 押下中・フォーカス中の節も同じく読むだけ

    /** 押下中の節。無ければ null。 */
    public HtmlNode activeNode() { return chains.activeNode; }

    /** フォーカス中の節。無ければ null。 */
    public HtmlNode focusedNode() { return chains.focusedNode; }

    public final ChangeLedger ledger = new ChangeLedger(); // 変更台帳（BX-157A L0。各段が読む唯一の変更の入口へ置き換えていく。設計書 §3.6）
    @Override public ChangeLedger changeLedger() { return ledger; }

    /** {@code <canvas>} の文字の書体の出所（ビューの書体。BX-366B）。結ばれていなければシステムの書体。 */
    private volatile java.util.function.Supplier<io.github.bulixengine.core.l1_base.text.text_types.FontResolver> canvasFonts;

    /** ビューが自分の書体の出所を結ぶ（{@code <canvas>} の文字はレイアウトと同じ書体を引く）。 */
    public void canvasFonts(java.util.function.Supplier<io.github.bulixengine.core.l1_base.text.text_types.FontResolver> fonts) { this.canvasFonts = fonts; }

    /** {@code <canvas>} の文字の書体（結ばれていなければ null）。 */
    public io.github.bulixengine.core.l1_base.text.text_types.FontResolver canvasFonts() {
        var f = canvasFonts;
        return f != null ? f.get() : null;
    }

    public StateFlags getOrCreate(HtmlNode node) {
        return node == null ? new StateFlags() : flags.getOrCreate(node, StateFlags::new);
    }

    /** 節の状態（まだ無ければ null）。 */
    public StateFlags get(HtmlNode node) {
        return node == null ? null : flags.get(node);
    }

    /** 算出スタイルの問い合わせ先（ビューが箱の木を結ぶ）。 */
    private java.util.function.Function<HtmlNode, ComputedStyle> styleLookup;
    public void bindStyleLookup(java.util.function.Function<HtmlNode, ComputedStyle> lookup) { styleLookup = lookup; }

    /** 確定済みの算出スタイル。まだ再スタイルされていなければ null。 */
    public ComputedStyle computedStyleOf(HtmlNode node) {
        return styleLookup != null ? styleLookup.apply(node) : null;
    }

    /** 記録した問い合わせコンテナの内容ボックスの幅（{@code height} なら高さ）。{@link #setContainerSize}。測っていなければ NaN。 */
    public float containerSize(HtmlNode node, boolean height) { StateFlags f = get(node); return f == null ? Float.NaN : height ? f.containerHeight : f.containerWidth; }

    @Override
    public ElementState stateOf(HtmlNode node) { return ElementState.of(stateBitsOf(node)); }

    /**
     * {@link #stateOf} のビット集合そのもの（値オブジェクトを作らない）: 属性で決まるビット（{@code :checked}・{@code :disabled} ほか。毎回属性から読む）と、
     * 操作で決まるビット（{@link StateFlags#state}）を足したもの。
     */
    public int stateBitsOf(HtmlNode node) {
        if (node == null) return 0;
        int bits = ElementState.fromNodeAttributes(node).flags();
        StateFlags own = get(node);
        if (own != null) {
            bits |= own.state;
            if ((own.state & ElementState.FOCUS) != 0) bits |= ElementState.FOCUS_WITHIN;
        }
        return bits;
    }

    public boolean setHovered(HtmlNode node, boolean hovered) {
        if (node == null) return false;
        StateFlags flags = getOrCreate(node);
        if (!flags.setBit(ElementState.HOVER, hovered)) return false;
        invalidateState(node, ElementState.HOVER);
        return true;
    }

    /** ポインタの下の節を更新する。{@code target} とその祖先が {@code :hover}、それ以外は外れる。null で全解除。 */
    public boolean setHoveredNode(HtmlNode target) { return chains.setHoveredNode(target); }

    public boolean setActive(HtmlNode node, boolean active) {
        if (node == null) return false;
        StateFlags flags = getOrCreate(node);
        if (!flags.setBit(ElementState.ACTIVE, active)) return false;
        invalidateState(node, ElementState.ACTIVE);
        return true;
    }

    /** 押下中の節を更新する。{@code target} とその祖先が {@code :active}、それ以外は外れる。null で全解除。 */
    public boolean setActiveNode(HtmlNode target) { return chains.setActiveNode(target); }

    public boolean setFocused(HtmlNode node, boolean focused, boolean focusVisible) {
        if (node == null) return false;
        StateFlags flags = getOrCreate(node);
        boolean nextVisible = focused && focusVisible;
        boolean changed = flags.setBit(ElementState.FOCUS, focused);
        changed |= flags.setBit(ElementState.FOCUS_VISIBLE, nextVisible);
        // 旧実装は focused/visible が変わらなければ FOCUS_WITHIN も触らずに戻った。その挙動を保つ
        if (!changed) return false;
        flags.setBit(ElementState.FOCUS_WITHIN, focused);
        invalidateState(node, ElementState.FOCUS | ElementState.FOCUS_VISIBLE | ElementState.FOCUS_WITHIN);
        return true;
    }

    /**
     * フォーカス中の節を更新する。{@code target} が {@code :focus}、{@code target} とその祖先が
     * {@code :focus-within}、前にフォーカスされていた節は外れる。null でフォーカスを外す。
     */
    public boolean setFocusedNode(HtmlNode target, boolean focusVisible) { return chains.setFocusedNode(target, focusVisible); }

    /** {@code :modal}（{@code dialog.showModal()} 中）。Top Layer の所属と表示順を決める。 */
    public boolean setModal(HtmlNode node, boolean modal) {
        if (node == null) return false;
        StateFlags flags = getOrCreate(node);
        boolean was = (flags.state & InteractionChains.TOP_LAYER_BITS) != 0;
        if (!flags.setBit(ElementState.MODAL, modal)) return false;
        chains.topLayerChanged(node, was);
        invalidateState(node, ElementState.MODAL);
        return true;
    }

    /** {@code :popover-open}（{@code showPopover()} 中）。Top Layer の所属と表示順を決める。 */
    public boolean setPopoverOpen(HtmlNode node, boolean open) {
        if (node == null) return false;
        StateFlags flags = getOrCreate(node);
        boolean was = (flags.state & InteractionChains.TOP_LAYER_BITS) != 0;
        if (!flags.setBit(ElementState.POPOVER_OPEN, open)) return false;
        chains.topLayerChanged(node, was);
        invalidateState(node, ElementState.POPOVER_OPEN);
        return true;
    }

    /** 最前面で開いているモーダル {@code <dialog>}。無ければ null。 */
    public HtmlNode activeModalDialog() { return chains.activeModalDialog(); }

    @Override
    public int topLayerOrder(HtmlNode node) {
        StateFlags flags = node != null ? get(node) : null;
        return flags != null ? flags.topLayerOrder : 0;
    }

    /**
     * 外れた部分木 {@code subtree} の節を、鎖と Top Layer から外す（HTML の removing steps。§4.11.1 {@code dialog} と §6.12 {@code popover} は、モーダルで
     * なくし、イベントを出さずに閉じる。{@code open} 属性は残る）。戻しても、古いフォーカスや番号では現れない。
     */
    @Override
    public void removed(HtmlNode parent, HtmlNode subtree) {
        chains.removed(parent, subtree);
        for (HtmlNode n : chains.topLayerWithin(subtree)) {
            setModal(n, false);
            setPopoverOpen(n, false);
        }
        removal.accept(subtree);
    }

    /** 文書から外れた部分木を受け取る先（ビューが、途中の操作やスクロール量のために持つ節を外す）。 */
    private java.util.function.Consumer<HtmlNode> removal = n -> { };

    /** {@link #removed} の続きを結ぶ（BX-386）。 */
    public void bindRemoval(java.util.function.Consumer<HtmlNode> viewCleanup) { removal = java.util.Objects.requireNonNull(viewCleanup, "viewCleanup"); }

    /** モーダル {@code <dialog>} が 1 つ以上開いているか。 */
    public boolean hasActiveModal() { return activeModalDialog() != null; }

    /**
     * 節が不活性（{@code inert} 属性の配下、または最前面モーダル {@code <dialog>} の外側）か。
     * モーダルより後に Top Layer へ積まれた popover 配下は不活性にしない。
     */
    public boolean isInert(HtmlNode node) { return chains.isInert(node); }

    /** 不活性になった節からホバー／押下状態を外す（フォーカス解除は焦点イベントを伴うため呼び出し側で行う）。 */
    public void clearInertPointerStates() { chains.clearInertPointerStates(); }

    // ==========================================
    // 再スタイルの無効化（中身は StyleInvalidation。節に印は付けず、変更台帳へ書く。BX-284）
    // ==========================================

    /** 理由を絞らずに要素の再スタイルを台帳へ書く。 */
    @Override public void invalidateNode(HtmlNode node) { invalidation.invalidateNode(node); }

    /** 対話状態（{@code :hover} など）のビットが変わった要素の影響範囲を台帳へ書く。 */
    public void invalidateState(HtmlNode node, int stateBits) { invalidation.invalidateState(node, stateBits); }

    /** 属性の変化を台帳へ書く（要素自身と、規則がその属性・class・id を読んでいる範囲）。 */
    public void invalidateAttribute(HtmlNode node, String name, String oldValue, String newValue) {
        invalidation.invalidateAttribute(node, name, oldValue, newValue);
    }

    /** 子の増減を台帳へ書く（親の 1 件だけ。兄弟・位置の規則が及ぶ範囲は箱の木が解き直す。BX-265）。 */
    public void invalidateChildList(HtmlNode parent) { invalidation.invalidateChildList(parent); }

    /** 子 {@code child} の出入り（null なら並べ替え）で状態の替わる、離れた部品と form を台帳へ書く（BX-388）。 */
    @Override
    public void invalidateMoved(HtmlNode parent, HtmlNode child) { invalidation.invalidateMoved(parent, child); }

    /** 属性に依らずに欄 {@code field} の検証の状態が変わったことを台帳へ書く（{@code setCustomValidity}）。 */
    public void invalidateValidity(HtmlNode field) { invalidation.invalidateValidity(field); }

    /** 全ての節の再スタイルを台帳へ書く（節を絞れない 1 件）。 */
    public void invalidateAll() { invalidation.invalidateAll(); }

    /** 問い合わせコンテナの寸法を記録する。以前と違えば true（呼び手が解き直す）。 */
    public boolean setContainerSize(HtmlNode node, float width, float height) { return invalidation.setContainerSize(node, width, height); }

    // ==========================================
    // アニメーション（トランジションと @keyframes のうち、再スタイルで動かす分）
    // ==========================================

    private StyleAnimator animator;
    private double animationTimeMs = Double.NEGATIVE_INFINITY;
    /** 持ち主のビューの時計（ms）。ビューに付く前は実時計。 */
    private java.util.function.DoubleSupplier clock = Clock.SYSTEM::now;

    /** 持ち主のビューの時計を結ぶ（イベントの時刻と、フレームの前のアニメーションの時刻が読む）。 */
    public void bindClock(java.util.function.DoubleSupplier viewClock) { clock = java.util.Objects.requireNonNull(viewClock, "viewClock"); }

    @Override
    public double nowMs() { return clock.getAsDouble(); }

    /** この対話状態の要素が持つ、時間で動くスタイルの状態。最初に使うまで作らない。 */
    public StyleAnimator animator() {
        if (animator == null) animator = new StyleAnimator();
        return animator;
    }

    /**
     * 再スタイルがアニメーションの値を決め、補間を始める時刻（ms。{@link Double#NEGATIVE_INFINITY} なら決めていない）。フレームの先頭で決めると、同じ
     * フレームの値と始めた補間の時刻が揃う。
     */
    public void setAnimationTime(double ms) { this.animationTimeMs = ms; }

    /** 設定されていなければビューの時計の現在時刻。 */
    public double animationTimeMs() { return animationTimeMs != Double.NEGATIVE_INFINITY ? animationTimeMs : clock.getAsDouble(); }

    /** {@link #setAnimationTime} で決めた時刻（決めていなければ {@link Double#NEGATIVE_INFINITY}。1 回だけのフレームが借りた状態の時刻を戻すために読む）。 */
    public double animationTimeSetting() { return animationTimeMs; }

    /**
     * 時刻を進め、値が変わる要素を再スタイルの対象にする（要素自身だけ。子孫への波及は再スタイルが算出値の変化から決める）。
     *
     * @return まだ動いているものがあるか（あれば次のフレームも呼ぶ）
     */
    public boolean advanceAnimations(double now) {
        animationTimeMs = now; // このフレームに始める補間もこの時刻（補間が 1 本も無くても決める。BX-329 ⑦）
        if (animator == null) return false;
        for (HtmlNode node : animator.advance(now)) invalidation.record(node, false);
        return animator.isRunning(now);
    }

    /**
     * このフレームの補間の変更を不変の表にして公開する（BX-329 ③ の 1・⑦。論理のスレッドが組み立てを終えたとき・フレームを確定するときに呼ぶ）。
     * 公開した表は {@link #motionTable} がどのスレッドへも返す。
     */
    public void publishMotion() {
        if (animator != null) animator.commit();
    }

    /**
     * 直近に公開した補間の不変の表（{@link StyleAnimator#published}。再スタイルで動かすプロパティと描画の側のチャネルの曲線。補間が無ければ空の表。
     * どのスレッドから読んでもよい）。
     */
    public io.github.bulixengine.core.l2_document.css.animation.MotionTable motionTable() {
        StyleAnimator a = animator;
        return a != null ? a.published() : io.github.bulixengine.core.l2_document.css.animation.MotionTable.EMPTY;
    }



    /** 全ての状態を忘れる（節に置いた値は、置き場ごと手放す）。 */
    public void clear() {
        flags = new NodeSlot<>();
        if (animator != null) animator.clear();
        chains.clear();
    }
}
