package io.github.bulixengine.core.dom;

import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.dom.node.*;

import io.github.bulixengine.core.css.ComputedStyle;
import io.github.bulixengine.core.css.model.ElementState;
import io.github.bulixengine.core.css.model.StateLookup;
import io.github.bulixengine.core.css.model.ContainerBox;
import io.github.bulixengine.core.css.InvalidationSets;
import io.github.bulixengine.core.css.SelectorQueryCache;
import io.github.bulixengine.core.css.StyleAnimator;
import io.github.bulixengine.core.css.StyleSheet;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * ビュー単位の対話状態（疑似クラス状態）や算出スタイルキャッシュを管理するクラス。
 *
 * <p>ノードオブジェクト自身（{@link HtmlNode}）が唯一のキー。文字列 ID は、ネットワークと描画の境界で
 * ノードへ解決してから渡す（解決は {@link HtmlNode#getNodeById} の索引が担う）。
 * 状態の実体は各ビューの表に保持し（文書上の節は {@link NodeIds.NodeSlots}、仮想の節は
 * {@link VirtualNodeSlots}）、{@link HtmlNode} 自体は書き換えない。節ごとの状態は {@link StateFlags}、再スタイルの無効化（台帳へ書く）は
 * {@link StyleInvalidation}、節の鎖（hover・active・focus-within）と Top Layer・不活性は {@link InteractionChains} が持つ。擬似状態は {@link StateFlags#state} の 1 本の整数
 * （{@link ElementState} のビット）が唯一の記憶で、番号の表の列へ写し書きはしない
 * （写しは誰にも読まれず、書くだけの二重コストだった）。</p>
 */
public class InteractionState implements StyledDocumentState {

    /** 番号の空間ごとの列挙用の表。節が文書から外れて番号の世代が進めば、その項は自然に無効になる。 */
    private record Tab(NodeIds ids, NodeIds.NodeSlots<StateFlags> slots) {}

    private final List<Tab> tabs = new ArrayList<>(2);
    private volatile Tab lastTab;
    private static final int MAX_TABS = 8;
    /** 直近の {@code restyleBoxRecursive} が根の子孫へ降りたか（ルート専用再レイアウトの印付け省略判定用）。 */
    public boolean restyleDescended;
    /** 再スタイルの印と無効化。 */
    final StyleInvalidation invalidation = new StyleInvalidation(this);

    private Tab findTab(NodeIds ids) {
        Tab t = lastTab;
        if (t != null && t.ids == ids) return t;
        synchronized (this) {
            for (Tab other : tabs) {
                if (other.ids == ids) return lastTab = other;
            }
            if (ids.hasSlots(this)) return tabFor(ids);
            return null;
        }
    }

    private synchronized Tab tabFor(NodeIds ids) {
        Tab t = lastTab;
        if (t != null && t.ids == ids) return t;
        for (Tab other : tabs) {
            if (other.ids == ids) return lastTab = other;
        }
        if (tabs.size() >= MAX_TABS) {
            int evict = (tabs.get(0) == lastTab && tabs.size() > 1) ? 1 : 0;
            Tab dropped = tabs.remove(evict);
            dropped.ids.dropSlots(this);
        }
        t = new Tab(ids, ids.slots(this));
        tabs.add(t);
        return lastTab = t;
    }

    /** 番号を持たない節（仮想の節）の表。節が回収されれば項は消える。 */
    private volatile VirtualNodeSlots<StateFlags> loose;

    /**
     * 無効化セットの出所。結ばれていれば、変化の影響が及ぶ要素だけを台帳へ書く。結ばれていない間（最初の描画の前）は、
     * 変化した要素を理由を絞らずに書く（安全側の動き）。
     */
    StyleSheet sheet;

    /** 文書の {@code querySelector} ほかが解いたセレクタの記憶（M8-8 ③。最初に問われたときに作る。計画書 §2.3 の L1）。 */
    private SelectorQueryCache selectorQueries;

    /** 文書の {@code querySelector}・{@code matches} が解いたセレクタ（無効なら null）。記憶は文書ごと（{@link SelectorQueryCache}）。 */
    public java.util.List<io.github.bulixengine.core.css.Selector> selectors(String selector) {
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

    public final ChangeLedger ledger = new ChangeLedger(); // 変更台帳（K5b L0。各段が読む唯一の変更の入口へ置き換えていく。設計書 §3.6）
    @Override public ChangeLedger changeLedger() { return ledger; }

    /** {@code <canvas>} の文字の書体の出所（ビューの書体。M6f-7G-2）。結ばれていなければシステムの書体。 */
    private volatile java.util.function.Supplier<io.github.bulixengine.core.text.model.FontResolver> canvasFonts;

    /** ビューが自分の書体の出所を結ぶ（{@code <canvas>} の文字はレイアウトと同じ書体を引く）。 */
    public void canvasFonts(java.util.function.Supplier<io.github.bulixengine.core.text.model.FontResolver> fonts) { this.canvasFonts = fonts; }

    /** {@code <canvas>} の文字の書体（結ばれていなければ null）。 */
    public io.github.bulixengine.core.text.model.FontResolver canvasFonts() {
        var f = canvasFonts;
        return f != null ? f.get() : null;
    }

    public StateFlags getOrCreate(HtmlNode node) {
        if (node == null) return new StateFlags();
        if (node.hasNodeId()) {
            Tab t = findTab(node.nodeIds());
            if (t != null) {
                StateFlags found = t.slots.get(node.nodeId());
                if (found != null) return found;
            }
        } else if (node.isVirtualNode()) {
            synchronized (this) {
                if (loose == null) loose = new VirtualNodeSlots<>();
                StateFlags found = loose.get(node);
                if (found != null) return found;
                StateFlags created = new StateFlags();
                loose.put(node, created);
                return created;
            }
        }
        synchronized (this) {
            NodeIds a = node.nodeIds();
            int id = node.nodeId();
            Tab t = tabFor(a);
            StateFlags found = t.slots.get(id);
            if (found != null) return found;
            StateFlags created = new StateFlags();
            t.slots.put(id, created);
            return created;
        }
    }


    /** 算出スタイルの問い合わせ先（新経路のビューが箱の木を結ぶ。null なら旧経路の印の値）。 */
    private java.util.function.Function<HtmlNode, ComputedStyle> styleLookup;
    public void bindStyleLookup(java.util.function.Function<HtmlNode, ComputedStyle> lookup) { styleLookup = lookup; }

    /** 確定済みの算出スタイル。まだ再スタイルされていなければ null。 */
    public ComputedStyle computedStyleOf(HtmlNode node) {
        if (styleLookup != null) return styleLookup.apply(node);
        StateFlags flags = get(node);
        return flags != null ? flags.computedStyle : null;
    }

    /** 記録した問い合わせコンテナの内容ボックスの幅（{@code height} なら高さ）。{@link #setContainerSize}。測っていなければ NaN。 */
    public float containerSize(HtmlNode node, boolean height) { StateFlags f = get(node); return f == null ? Float.NaN : height ? f.containerHeight : f.containerWidth; }

    public StateFlags get(HtmlNode node) {
        if (node == null) return null;
        if (node.hasNodeId()) {
            Tab t = findTab(node.nodeIds());
            return t != null ? t.slots.get(node.nodeId()) : null;
        }
        if (node.isVirtualNode()) {
            VirtualNodeSlots<StateFlags> v = loose;
            return v != null ? v.get(node) : null;
        }
        return null;
    }

    @Override
    public ElementState stateOf(HtmlNode node) { return ElementState.of(stateBitsOf(node)); }

    /** {@link #stateOf} のビット集合そのもの（値オブジェクトを作らない）。 */
    private static final int TRI_MASK = ElementState.CHECKED | ElementState.DISABLED
            | ElementState.INDETERMINATE | ElementState.OPEN;

    public int stateBitsOf(HtmlNode node) {
        if (node == null) return 0;
        int bits = ElementState.fromNodeAttributes(node).flags();
        StateFlags flags = get(node);
        if (flags != null) {
            int explicit = flags.state;
            int over = flags.overridden;
            // 2 値のビットは足し、3 値のビットは指定があれば属性から決まる値を上書きする
            bits |= explicit & ~TRI_MASK;
            if ((explicit & ElementState.FOCUS) != 0) bits |= ElementState.FOCUS_WITHIN;
            bits = (bits & ~over) | (explicit & over);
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

    public boolean setChecked(HtmlNode node, Boolean checked) {
        if (node == null) return false;
        StateFlags flags = getOrCreate(node);
        if (!flags.setTri(ElementState.CHECKED, checked)) return false;
        invalidateState(node, ElementState.CHECKED);
        return true;
    }

    public boolean setDisabled(HtmlNode node, Boolean disabled) {
        if (node == null) return false;
        StateFlags flags = getOrCreate(node);
        if (!flags.setTri(ElementState.DISABLED, disabled)) return false;
        invalidateState(node, ElementState.DISABLED);
        return true;
    }

    public boolean setIndeterminate(HtmlNode node, Boolean indeterminate) {
        if (node == null) return false;
        StateFlags flags = getOrCreate(node);
        if (!flags.setTri(ElementState.INDETERMINATE, indeterminate)) return false;
        invalidateState(node, ElementState.INDETERMINATE);
        return true;
    }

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
    }

    /** モーダル {@code <dialog>} が 1 つ以上開いているか。 */
    public boolean hasActiveModal() { return activeModalDialog() != null; }

    /**
     * 節が不活性（{@code inert} 属性の配下、または最前面モーダル {@code <dialog>} の外側）か。
     * モーダルより後に Top Layer へ積まれた popover 配下は不活性にしない。
     */
    public boolean isInert(HtmlNode node) { return chains.isInert(node); }

    /** 不活性になった節からホバー／押下状態を外す（フォーカス解除は焦点イベントを伴うため呼び出し側で行う）。 */
    public void clearInertPointerStates() { chains.clearInertPointerStates(); }

    public boolean setOpen(HtmlNode node, Boolean open) {
        if (node == null) return false;
        StateFlags flags = getOrCreate(node);
        if (!flags.setTri(ElementState.OPEN, open)) return false;
        invalidateState(node, ElementState.OPEN);
        return true;
    }

    // ==========================================
    // 再スタイルの無効化（中身は StyleInvalidation。節に印は付けず、変更台帳へ書く。M3f-1）
    // ==========================================

    /** 理由を絞らずに要素の再スタイルを台帳へ書く。 */
    @Override public void invalidateNode(HtmlNode node) { invalidation.invalidateNode(node); }

    /** 対話状態（{@code :hover} など）のビットが変わった要素の影響範囲を台帳へ書く。 */
    public void invalidateState(HtmlNode node, int stateBits) { invalidation.invalidateState(node, stateBits); }

    /** 属性の変化を台帳へ書く（要素自身と、規則がその属性・class・id を読んでいる範囲）。 */
    public void invalidateAttribute(HtmlNode node, String name, String oldValue, String newValue) {
        invalidation.invalidateAttribute(node, name, oldValue, newValue);
    }

    /** 子の増減を台帳へ書く（親の 1 件だけ。兄弟・位置の規則が及ぶ範囲は箱の木が解き直す。M5-11）。 */
    public void invalidateChildList(HtmlNode parent) { invalidation.invalidateChildList(parent); }

    /** 属性に依らずに欄 {@code field} の検証の状態が変わったことを台帳へ書く（{@code setCustomValidity}）。 */
    public void invalidateValidity(HtmlNode field) { invalidation.invalidateValidity(field); }

    /** 全ての節の再スタイルを台帳へ書く（節を絞れない 1 件）。 */
    public void invalidateAll() { invalidation.invalidateAll(); }

    /** 問い合わせコンテナの寸法を記録する。以前と違えば true（呼び手が解き直す）。 */
    public boolean setContainerSize(HtmlNode node, float width, float height) { return invalidation.setContainerSize(node, width, height); }

    @Override
    public ContainerBox containerOf(HtmlNode node) {
        StateFlags flags = get(node);
        return flags == null ? null : flags.containerBox();
    }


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
        animationTimeMs = now; // このフレームに始める補間もこの時刻（補間が 1 本も無くても決める。M9-4 ⑦）
        if (animator == null) return false;
        for (HtmlNode node : animator.advance(now)) invalidation.record(node, false);
        return animator.isRunning(now);
    }

    /**
     * このフレームの補間の変更を不変の表にして公開する（M9-4 ③ の 1・⑦。論理のスレッドが組み立てを終えたとき・フレームを確定するときに呼ぶ）。
     * 公開した表は {@link #motionTable} がどのスレッドへも返す。
     */
    public void publishMotion() {
        if (animator != null) animator.commit();
    }

    /**
     * 直近に公開した補間の不変の表（{@link StyleAnimator#published}。再スタイルで動かすプロパティと描画の側のチャネルの曲線。補間が無ければ空の表。
     * どのスレッドから読んでもよい）。
     */
    public io.github.bulixengine.core.css.MotionTable motionTable() {
        StyleAnimator a = animator;
        return a != null ? a.published() : io.github.bulixengine.core.css.MotionTable.EMPTY;
    }



    public synchronized void clear() {
        if (loose != null) loose.clear();
        for (Tab tab : tabs) tab.ids.dropSlots(this);
        tabs.clear();
        lastTab = null;
        if (animator != null) animator.clear();
        chains.clear();
    }
}
