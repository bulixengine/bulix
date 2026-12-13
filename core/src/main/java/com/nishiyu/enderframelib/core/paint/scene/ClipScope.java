package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.Position;

/**
 * 子が受ける {@code overflow} の切り抜きの出どころ（M9-2D。描画 {@code SceneTraversal}・当たり判定・ホイールの的の列挙 {@link SceneHitTest} が
 * 同じ規則で決める）: 流れの中の子は親の子の切り抜き、絶対・固定配置の子は包含ブロックの層の子の切り抜き（CSS 2.2 §11.1.1。包含ブロックが
 * 祖先でない {@code overflow} は掛からない）、Top Layer の子はどの祖先の切り抜きも受けない（CSS Position 4 §3.1。包含ブロックは初期包含ブロック）。
 *
 * <p>当たり判定は点が切り抜きの中かの真偽を、包含ブロックになれる層だけ外側へ繋いだ不変の列（この型の値）で持つ（以前は通す列を受けた層の
 * 切り抜きの外で「通した層だけを探す」走査の例外 {@code routesOnly} と {@code OofRoute.hosts} で表していた）。描画は同じ {@link #of} と
 * {@link #containsOof} で包含ブロックの箱を探し、その子の切り抜きの矩形を使う。</p>
 */
public final class ClipScope {
    /** 子の切り抜きの出どころ。 */
    public enum Source { FLOW, CONTAINING_BLOCK, VIEWPORT }

    private final boolean fixedCb;
    private final boolean inside;
    private final ClipScope outer;

    private ClipScope(boolean fixedCb, boolean inside, ClipScope outer) {
        this.fixedCb = fixedCb;
        this.inside = inside;
        this.outer = outer;
    }

    /** 層 {@code c} の切り抜きの出どころ。 */
    public static Source of(SceneLayer c) {
        if (c.isTopLayer()) return Source.VIEWPORT;
        return c.isAbsolute() ? Source.CONTAINING_BLOCK : Source.FLOW;
    }

    /**
     * 層 {@code a} が絶対配置（{@code fixed} なら固定配置）の子孫の包含ブロックか（CSS Position 3 §2.1。固定配置を含む値はスタイルの事実
     * {@code StyleFacts#containsFixed}、絶対配置はそれに位置指定と {@code will-change} の分を足す）。
     */
    public static boolean containsOof(SceneLayer a, boolean fixed) {
        Style st = a.style != null ? a.style.typed() : null;
        if (st == null) return false;
        if (st.facts.containsFixed) return true;
        return !fixed && (st.facts.containsAbsolute || a.stackingKind == StackingKind.POSITIONED || st.box.position != Position.STATIC);
    }

    /**
     * 層 {@code l} の子へ渡す列（子の点が {@code l} の子の切り抜きの中なら {@code inside}）: {@code l} が包含ブロックになれる層で、外側の列から引く値と
     * 違うときだけ足す（引く値が同じなら足さなくても答えは変わらない。点がどの切り抜きの中にもある、ふつうの問いは確保しない）。
     */
    static ClipScope enter(SceneLayer l, boolean inside, ClipScope outer) {
        if (!containsOof(l, false)) return outer;
        boolean fixedCb = containsOof(l, true);
        if (inside == lookup(outer, false) && (!fixedCb || inside == lookup(outer, true))) return outer;
        return new ClipScope(fixedCb, inside, outer);
    }

    /** 列 {@code scope} の最も内側の包含ブロック（{@code fixed} なら固定配置の）の子の切り抜きの中か（無ければ真: 初期包含ブロック）。 */
    private static boolean lookup(ClipScope scope, boolean fixed) {
        for (ClipScope e = scope; e != null; e = e.outer) if (!fixed || e.fixedCb) return e.inside;
        return true;
    }

    /** 子 {@code c} の点が、受ける切り抜きの中か（{@code flowInside} は親の子の切り抜きの中か、{@code scope} は親の子へ渡された列）。 */
    static boolean insideFor(SceneLayer c, boolean flowInside, ClipScope scope) {
        return switch (of(c)) {
            case FLOW -> flowInside;
            case VIEWPORT -> true;
            case CONTAINING_BLOCK -> lookup(scope, c.isFixed());
        };
    }
}
