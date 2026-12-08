package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.RememberedScroll;
import com.nishiyu.enderframelib.core.css.LengthResolver;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.PositionArea.Region;
import com.nishiyu.enderframelib.core.css.model.PropertyKeywords.PositionTryOrder;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.List;

/**
 * アンカー位置指定（Engine v3 M2b-5。旧 {@code AnchorPositioning.placeAbsolute} の移植。CSS Anchor Positioning 1）。{@code anchor()}・
 * {@code anchor-size()}・{@code position-area}・{@code position-try-fallbacks}（{@code @position-try}・反転・{@code position-try-order}）を
 * 使う流れの外の箱を、包含ブロックの中のアンカー（{@link Anchors}）に合わせて置く。
 *
 * <ul>
 *   <li>まず箱の自然な大きさ（指定・両側の inset の間・縮小して合わせた幅、内容の高さ）を測り、候補（{@link AnchorSpec}）ごとに大きさと
 *       位置を決める。</li>
 *   <li>候補は基本の位置と {@code position-try-fallbacks} の項。{@code normal} は基本の位置が包含ブロックに収まればそれ、収まらなければ
 *       収まる最初の候補（無ければ基本の位置）。{@code most-width} / {@code most-height} などは収まる候補のうち inset で縮めた包含ブロック
 *       が最も広いもの。</li>
 *   <li>アンカーが見つからない {@code anchor()} は代わりの値（無ければ 0）。</li>
 * </ul>
 *
 * <p>座標と寸法は包含ブロックの書字方向の論理の枠（x は行の左から、y はブロックの始めから。{@link AnchorLogical}）。スクロールの量は
 * レイアウトの入力にしない（仕様 §3.3）: アンカーはスクロールコンテナが初期位置にあるものとして探し、箱の覚えたスクロール量
 * （{@link BoxNode#anchorScroll}。物理の量）を論理の枠へ写してずらす。スクロールへの追従と候補の選び直しの入力は物理の枠の
 * {@link AnchorScroll} として出し、描画とビューが使う（G8）。</p>
 */
final class AnchorPlacement {
    private static final float OVERFLOW_EPS = 0.05f;
    private static final int TOP = LogicalBox.TOP, RIGHT = LogicalBox.RIGHT, BOTTOM = LogicalBox.BOTTOM, LEFT = LogicalBox.LEFT;

    private AnchorPlacement() { }

    /** この箱の配置にアンカーが関わるか。 */
    static boolean applies(Style st) {
        var area = st.rare.positionArea;
        var fb = st.rare.positionTryFallbacks;
        if (area != null && !area.isNone() || fb != null && !fb.isNone()) return true;
        return AnchorLogical.anyAnchorFunction(st);
    }

    /** 位置を決めた 1 つの候補。{@code imcbW} / {@code imcbH} は inset で縮めた包含ブロックの寸法。 */
    private record Result(float x, float y, float w, float h, float imcbW, float imcbH, boolean fits, AnchorSpec spec) { }

    /** 1 回の配置の文脈（箱・包含ブロック・アンカー・基本の候補）。 */
    private record Ctx(BoxNode box, Style st, BoxGeometry g, Anchors anchors, OutOfFlow.Pending p, AnchorSpec base,
                       float cbX, float cbY, float cbW, float cbH, AnchorLogical.Frame f, LayoutSession s, java.util.Set<BoxNode> seen) { }

    /**
     * 流れの外の箱 {@code p} を、包含ブロック（border-box 基準の {@code (cbX, cbY)} から {@code cbW} × {@code cbH}）に置く。座標と寸法は
     * 包含ブロックの書字方向の論理の枠（M8-2b。物理の名前の入力は {@link AnchorLogical} が写す）。
     */
    static PlacedFragment place(OutOfFlow.Pending p, float cbX, float cbY, float cbW, float cbH, LayoutFragment prior, Anchors anchors,
                                LayoutSession s) {
        BoxNode box = p.box();
        Style st = box.style;
        BoxGeometry g = new BoxGeometry(st, cbW, s);
        int wm = s.writingMode();
        AnchorLogical.Frame f = AnchorLogical.Frame.of(st, wm, anchors != null && anchors.rtl());
        AnchorSpec base = AnchorTry.base(st, g, f);
        Ctx c = new Ctx(box, st, g, anchors, p, base, cbX, cbY, cbW, cbH, f, s, new java.util.LinkedHashSet<>());
        float mw = naturalWidth(c);
        float mh = naturalHeight(c, mw, prior);
        Result win = evaluate(c, base, mw, mh, prior);
        var fb = st.rare.positionTryFallbacks;
        boolean retries = fb != null && !fb.isNone();
        if (retries) {
            List<AnchorSpec> cands = AnchorTry.fallbacks(fb, base, s.positionTryRules(), st, cbW, f, s);
            PositionTryOrder order = st.rare.positionTryOrder;
            if (order == null || order == PositionTryOrder.NORMAL) {
                if (!win.fits) {
                    for (AnchorSpec spec : cands) {
                        Result r = evaluate(c, spec, mw, mh, prior);
                        if (r.fits) {
                            win = r;
                            break;
                        }
                    }
                }
            } else {
                boolean horizontal = order == PositionTryOrder.MOST_WIDTH || order == PositionTryOrder.MOST_INLINE_SIZE;
                Result best = win.fits ? win : null;
                for (AnchorSpec spec : cands) {
                    Result r = evaluate(c, spec, mw, mh, prior);
                    if (!r.fits) continue;
                    if (best == null || (horizontal ? r.imcbW > best.imcbW : r.imcbH > best.imcbH)) best = r;
                }
                if (best != null) win = best;
            }
        }
        float w = LayoutUnit.snap(Math.max(0, win.w)), h = LayoutUnit.snap(Math.max(0, win.h));
        LayoutFragment frag = s.cache().layout(box, s.space(cbW, w, h, cbH, ConstraintSpace.FORMATTING_ROOT), OutOfFlow.priorOf(prior, box), s);
        AnchorSpec sp = win.spec;
        float[] m = sp.margins();
        boolean flipped = m[TOP] != g.mT || m[RIGHT] != g.mR || m[BOTTOM] != g.mB || m[LEFT] != g.mL;
        float x = LayoutUnit.snap(win.x), y = LayoutUnit.snap(win.y);
        // 余白は描画の出口へ物理の辺で渡す
        return new PlacedFragment(frag, x, y, flipped ? WritingModeConverter.physicalEdges(wm, m[TOP], m[RIGHT], m[BOTTOM], m[LEFT]) : null,
                follow(c, sp, x, y, frag.width, frag.height, retries));
    }

    /**
     * スクロールへの追従の入力（G8。参照したアンカーがどれもスクロールコンテナの中に無ければ null）。{@code x}, {@code y}, {@code w},
     * {@code h} は置いた border-box（論理の枠）。描画とビューは物理のスクロール量で読むので、ずらす軸と矩形は物理の枠へ写して出す。
     */
    private static AnchorScroll follow(Ctx c, AnchorSpec sp, float x, float y, float w, float h, boolean retries) {
        if (c.seen.isEmpty()) return null;
        Anchors.Hit dh = hit(c, null, sp.anchorName());
        BoxNode[] chain = dh != null ? dh.scrollers() : new BoxNode[0];
        AnchorSpec.Value[] in = sp.insets();
        boolean fx = chain.length > 0 && (sp.area() != null || in[LEFT] instanceof AnchorSpec.AnchorEdge || in[RIGHT] instanceof AnchorSpec.AnchorEdge);
        boolean fy = chain.length > 0 && (sp.area() != null || in[TOP] instanceof AnchorSpec.AnchorEdge || in[BOTTOM] instanceof AnchorSpec.AnchorEdge);
        float[] used = {0, 0};
        RememberedScroll mem = c.box.anchorScroll();
        if (mem != null) for (BoxNode b : chain) mem.addTo(b.node, used);
        com.nishiyu.enderframelib.core.dom.node.HtmlNode[] all = new com.nishiyu.enderframelib.core.dom.node.HtmlNode[c.seen.size()];
        int i = 0;
        for (BoxNode b : c.seen) all[i++] = b.node;
        com.nishiyu.enderframelib.core.dom.node.HtmlNode[] followed = new com.nishiyu.enderframelib.core.dom.node.HtmlNode[chain.length];
        for (int k = 0; k < chain.length; k++) followed[k] = chain[k].node;
        int wm = c.f.wm();
        boolean swap = com.nishiyu.enderframelib.core.css.WritingModes.isVertical(wm); // 縦書きの枠は x がインライン（物理の縦）
        float[] m = sp.margins();
        // 写しの枠の大きさは両方の矩形に共通なら何でもよい（はみ出しの判定は同じ写しの中の比べ合い）
        float frameIn = c.cbX + c.cbW, frameBl = c.cbY + c.cbH;
        float[] box = WritingModeConverter.rect(wm, x - m[LEFT], y - m[TOP], w + m[LEFT] + m[RIGHT], h + m[TOP] + m[BOTTOM], frameIn, frameBl);
        float[] cb = WritingModeConverter.rect(wm, c.cbX, c.cbY, c.cbW, c.cbH, frameIn, frameBl);
        return new AnchorScroll(all, followed, swap ? fy : fx, swap ? fx : fy, used[0], used[1],
                new float[]{box[0], box[1], box[0] + box[2], box[1] + box[3]}, new float[]{cb[0], cb[1], cb[0] + cb[2], cb[1] + cb[3]}, retries);
    }

    // ---- 自然な大きさ（border-box）

    private static float naturalWidth(Ctx c) {
        Style st = c.st;
        BoxGeometry g = c.g;
        float l = numericInset(c, LEFT), r = numericInset(c, RIGHT);
        float avail = c.cbW - (Float.isNaN(l) ? 0 : l) - (Float.isNaN(r) ? 0 : r) - g.mL - g.mR;
        MinMaxContext ctx = MinMaxContext.of(c.cbH);
        float w = c.base.sizes()[AnchorSpec.W] instanceof AnchorSpec.AnchorSize ? Float.NaN : g.specifiedWidth(c.box, c.cbW, avail, ctx, c.s);
        if (Float.isNaN(w)) {
            w = !Float.isNaN(l) && !Float.isNaN(r) ? avail : BoxSizing.shrinkToFit(c.s.cache().minMax(c.box, ctx, c.s), avail);
        }
        return LayoutUnit.snap(g.clampWidth(st, Math.max(0, w), c.cbW, c.s));
    }

    private static float naturalHeight(Ctx c, float w, LayoutFragment prior) {
        Style st = c.st;
        BoxGeometry g = c.g;
        float h = c.base.sizes()[AnchorSpec.H] instanceof AnchorSpec.AnchorSize ? Float.NaN : g.specifiedHeight(st, c.cbH, c.s);
        if (Float.isNaN(h)) {
            float t = numericInset(c, TOP), b = numericInset(c, BOTTOM);
            if (!Float.isNaN(t) && !Float.isNaN(b)) {
                h = c.cbH - t - b - g.mT - g.mB;
            } else {
                h = c.s.cache().layout(c.box, c.s.space(c.cbW, w, Float.NaN, c.cbH, ConstraintSpace.FORMATTING_ROOT),
                        OutOfFlow.priorOf(prior, c.box), c.s).height;
            }
        }
        return LayoutUnit.snap(g.clampHeight(st, Math.max(0, h), c.cbH, c.s));
    }

    /** 基本の候補の、{@code anchor()} でない inset の px（auto・{@code anchor()} は NaN）。 */
    private static float numericInset(Ctx c, int side) {
        AnchorSpec.Value v = c.base.insets()[side];
        if (!(v instanceof AnchorSpec.StyleLength)) return Float.NaN;
        return px(c, v, side == LEFT || side == RIGHT ? c.cbW : c.cbH);
    }

    // ---- 候補の評価（旧 AnchorPositioning.evaluate）

    private static Result evaluate(Ctx c, AnchorSpec spec, float measuredW, float measuredH, LayoutFragment prior) {
        Style st = c.st;
        BoxGeometry g = c.g;
        boolean borderBox = st.facts.borderBox;
        float refX = c.cbX, refY = c.cbY, refW = c.cbW, refH = c.cbH;
        float hDeco = g.hdec(), vDeco = g.vdec();
        float[] m = spec.margins();
        boolean[] am = spec.autoMargins();
        AnchorSpec.Value[] in = spec.insets(), sz = spec.sizes();
        float ml = m[LEFT], mr = m[RIGHT], mt = m[TOP], mb = m[BOTTOM];
        boolean leftAuto = in[LEFT] == AnchorSpec.Keyword.AUTO, rightAuto = in[RIGHT] == AnchorSpec.Keyword.AUTO;
        boolean topAuto = in[TOP] == AnchorSpec.Keyword.AUTO, bottomAuto = in[BOTTOM] == AnchorSpec.Keyword.AUTO;
        boolean widthIsAuto = sz[AnchorSpec.W] == AnchorSpec.Keyword.AUTO, heightIsAuto = sz[AnchorSpec.H] == AnchorSpec.Keyword.AUTO;

        float w = size(c, spec, true, measuredW, leftAuto, rightAuto, prior);
        float h = size(c, spec, false, measuredH, topAuto, bottomAuto, prior);
        w = minMax(c, w, true, sz[AnchorSpec.MIN_W], sz[AnchorSpec.MAX_W], refW, borderBox);
        h = minMax(c, h, false, sz[AnchorSpec.MIN_H], sz[AnchorSpec.MAX_H], refH, borderBox);

        float x, imcbW;
        if (!leftAuto) {
            float left = insetPx(c, LEFT, in[LEFT], refX, refW, spec.anchorName());
            if (!rightAuto) {
                float right = insetPx(c, RIGHT, in[RIGHT], refX, refW, spec.anchorName());
                if (widthIsAuto && (spec.widthOverridden() || spec.insetsOverridden() || in[LEFT] instanceof AnchorSpec.AnchorEdge
                        || in[RIGHT] instanceof AnchorSpec.AnchorEdge)) {
                    w = minMax(c, Math.max(hDeco, refW - left - right - ml - mr), true, sz[AnchorSpec.MIN_W], sz[AnchorSpec.MAX_W], refW, borderBox);
                }
                imcbW = Math.max(0, refW - left - right);
                float eml = ml;
                if ((am[LEFT] || am[RIGHT]) && !widthIsAuto) {
                    float free = refW - left - right - w - (am[LEFT] ? 0 : ml) - (am[RIGHT] ? 0 : mr);
                    if (am[LEFT] && am[RIGHT]) eml = Math.max(0, free / 2);
                    else if (am[LEFT]) eml = Math.max(0, free);
                }
                x = refX + left + eml;
            } else {
                imcbW = Math.max(0, refW - left);
                x = refX + left + ml;
            }
        } else if (!rightAuto) {
            float right = insetPx(c, RIGHT, in[RIGHT], refX, refW, spec.anchorName());
            imcbW = Math.max(0, refW - right);
            x = refX + refW - w - right - mr;
        } else {
            imcbW = refW;
            x = c.p.x() + ml + c.p.dx(w + ml + mr);
        }

        float y, imcbH;
        if (!topAuto) {
            float top = insetPx(c, TOP, in[TOP], refY, refH, spec.anchorName());
            if (!bottomAuto) {
                float bottom = insetPx(c, BOTTOM, in[BOTTOM], refY, refH, spec.anchorName());
                if (heightIsAuto && (spec.heightOverridden() || spec.insetsOverridden() || in[TOP] instanceof AnchorSpec.AnchorEdge
                        || in[BOTTOM] instanceof AnchorSpec.AnchorEdge)) {
                    h = minMax(c, Math.max(vDeco, refH - top - bottom - mt - mb), false, sz[AnchorSpec.MIN_H], sz[AnchorSpec.MAX_H], refH, borderBox);
                }
                imcbH = Math.max(0, refH - top - bottom);
                float emt = mt;
                if ((am[TOP] || am[BOTTOM]) && !heightIsAuto) {
                    float free = refH - top - bottom - h - (am[TOP] ? 0 : mt) - (am[BOTTOM] ? 0 : mb);
                    if (am[TOP] && am[BOTTOM]) emt = Math.max(0, free / 2);
                    else if (am[TOP]) emt = Math.max(0, free);
                }
                y = refY + top + emt;
            } else {
                imcbH = Math.max(0, refH - top);
                y = refY + top + mt;
            }
        } else if (!bottomAuto) {
            float bottom = insetPx(c, BOTTOM, in[BOTTOM], refY, refH, spec.anchorName());
            imcbH = Math.max(0, refH - bottom);
            y = refY + refH - h - bottom - mb;
        } else {
            imcbH = refH;
            y = c.p.y() + mt + c.p.dy(h + mt + mb);
        }

        AnchorSpec.Area area = spec.area();
        if (area != null) {
            float[] a = anchor(c, null, spec.anchorName());
            if (a != null) {
                if (leftAuto && rightAuto) {
                    x = areaPos(area.x(), a[0], a[2], w, ml, mr);
                    imcbW = areaAvailable(area.x(), a[0], a[2], refX, refW);
                }
                if (topAuto && bottomAuto) {
                    y = areaPos(area.y(), a[1], a[3], h, mt, mb);
                    imcbH = areaAvailable(area.y(), a[1], a[3], refY, refH);
                }
            }
        }
        boolean fits = x - ml >= refX - OVERFLOW_EPS && x + w + mr <= refX + refW + OVERFLOW_EPS
                && y - mt >= refY - OVERFLOW_EPS && y + h + mb <= refY + refH + OVERFLOW_EPS;
        return new Result(x, y, w, h, imcbW, imcbH, fits, spec);
    }

    /** 候補の幅（高さ）: {@code anchor-size()}・長さ・auto（基本が固定なら内容から測り直す）、書き換えていなければ自然な大きさ。 */
    private static float size(Ctx c, AnchorSpec spec, boolean horizontal, float measured, boolean startAuto, boolean endAuto,
                              LayoutFragment prior) {
        float deco = horizontal ? c.g.hdec() : c.g.vdec();
        boolean borderBox = c.st.facts.borderBox;
        AnchorSpec.Value decl = spec.sizes()[horizontal ? AnchorSpec.W : AnchorSpec.H];
        if (decl instanceof AnchorSpec.AnchorSize a) {
            float v = anchorSize(c, a, horizontal, spec.anchorName());
            return v >= 0 ? toBorderBox(v, deco, borderBox) : measured;
        }
        boolean overridden = horizontal ? spec.widthOverridden() : spec.heightOverridden();
        if (!overridden || decl == AnchorSpec.Keyword.INTRINSIC || decl == AnchorSpec.Keyword.NONE) return measured;
        if (decl == AnchorSpec.Keyword.AUTO) {
            AnchorSpec.Value baseDecl = c.base.sizes()[horizontal ? AnchorSpec.W : AnchorSpec.H];
            if (baseDecl == AnchorSpec.Keyword.AUTO || (!startAuto && !endAuto)) return measured;
            float[] m = spec.margins();
            if (horizontal) { // 基本は固定の幅で、候補が auto: 内容から縮小して合わせた幅
                return BoxSizing.shrinkToFit(c.s.cache().minMax(c.box, MinMaxContext.of(c.cbH), c.s), c.cbW - m[LEFT] - m[RIGHT]);
            }
            return c.s.cache().layout(c.box, c.s.space(c.cbW, naturalWidth(c), Float.NaN, c.cbH, ConstraintSpace.FORMATTING_ROOT),
                    OutOfFlow.priorOf(prior, c.box), c.s).height;
        }
        return toBorderBox(px(c, decl, horizontal ? c.cbW : c.cbH), deco, borderBox);
    }

    private static float minMax(Ctx c, float v, boolean horizontal, AnchorSpec.Value min, AnchorSpec.Value max, float ref, boolean borderBox) {
        float deco = horizontal ? c.g.hdec() : c.g.vdec();
        float mx = limit(c, max, ref);
        if (!Float.isNaN(mx)) {
            float m = toBorderBox(mx, deco, borderBox);
            if (m > 0) v = Math.min(v, m);
        }
        float mn = limit(c, min, ref);
        if (!Float.isNaN(mn)) v = Math.max(v, toBorderBox(mn, deco, borderBox));
        return v;
    }

    /** 最小・最大の寸法の px（語は効かせない NaN）。 */
    private static float limit(Ctx c, AnchorSpec.Value v, float ref) {
        if (v instanceof AnchorSpec.Keyword || v instanceof AnchorSpec.AnchorEdge) return Float.NaN;
        if (v instanceof AnchorSpec.AnchorSize a) {
            float s = anchorSize(c, a, ref == c.cbW, null);
            return s >= 0 ? s : Float.NaN;
        }
        return px(c, v, ref);
    }

    // ---- anchor() / anchor-size() / position-area

    private static float insetPx(Ctx c, int side, AnchorSpec.Value v, float cbOrigin, float cbLen, String positionAnchor) {
        if (v instanceof AnchorSpec.AnchorEdge e) return anchorInset(c, e, side, cbOrigin, cbLen, positionAnchor);
        return px(c, v, cbLen);
    }

    /** {@code anchor()}: アンカーの辺の座標から、包含ブロックのその側の端までの距離。アンカーが無ければ代わりの値（無ければ 0）。 */
    private static float anchorInset(Ctx c, AnchorSpec.AnchorEdge e, int side, float cbOrigin, float cbLen, String positionAnchor) {
        float[] a = anchor(c, e.name(), positionAnchor);
        if (a == null) return e.fallback() != null ? resolve(c, e.fallback(), cbLen) : 0;
        boolean horizontal = side == LEFT || side == RIGHT;
        float coord = horizontal ? a[0] + a[2] * e.frac() : a[1] + a[3] * e.frac();
        boolean fromStart = side == LEFT || side == TOP;
        return fromStart ? coord - cbOrigin : cbOrigin + cbLen - coord;
    }

    /** {@code anchor-size()}（論理の枠の寸法。アンカーが無ければ代わりの値、それも無ければ -1）。 */
    private static float anchorSize(Ctx c, AnchorSpec.AnchorSize s, boolean horizontal, String positionAnchor) {
        float[] a = anchor(c, s.name(), positionAnchor);
        if (a == null) return s.fallback() != null ? resolve(c, s.fallback(), horizontal ? c.cbW : c.cbH) : -1;
        int axis = s.axis() < 0 ? (horizontal ? 0 : 1) : s.axis();
        return axis == 0 ? a[2] : a[3];
    }

    /**
     * アンカーの矩形（包含ブロックの border-box 基準の論理の枠）。名前が無ければ {@code position-anchor}、それも auto ならポップオーバーの
     * 呼び出し元（暗黙のアンカー）。
     */
    private static float[] anchor(Ctx c, String name, String positionAnchor) {
        Anchors.Hit h = hit(c, name, positionAnchor);
        if (h == null) return null;
        float[] r = h.rect();
        if (h.scrollers().length == 0) return r;
        java.util.Collections.addAll(c.seen, h.scrollers());
        RememberedScroll mem = c.box.anchorScroll();
        if (mem == null) return r;
        float[] off = {0, 0}; // 覚えたスクロール量（物理）だけ中身を戻す（仕様 §3.3。G8）。論理の枠のずれへ写す
        for (BoxNode b : h.scrollers()) mem.addTo(b.node, off);
        if (off[0] == 0 && off[1] == 0) return r;
        int wm = c.f.wm();
        float dx = WritingModeConverter.logicalX(wm, -off[0], -off[1], 0, 0, 0, 0) - WritingModeConverter.logicalX(wm, 0, 0, 0, 0, 0, 0);
        float dy = WritingModeConverter.logicalY(wm, -off[0], -off[1], 0, 0, 0, 0) - WritingModeConverter.logicalY(wm, 0, 0, 0, 0, 0, 0);
        return new float[]{r[0] + dx, r[1] + dy, r[2], r[3]};
    }

    /** アンカー（名前が無ければ {@code position-anchor}、それも auto なら暗黙のアンカー。無ければ null）。 */
    private static Anchors.Hit hit(Ctx c, String name, String positionAnchor) {
        if (c.anchors == null) return null;
        if (name == null) name = positionAnchor;
        if (name != null) return c.anchors.named(name);
        String id = c.box.popover() != null ? c.box.popover().id() : null;
        return id == null ? null : c.anchors.invoker(id);
    }

    /** 領域 {@code r} に置いた大きさ {@code size} の箱の始めの位置（領域の中でアンカーへ寄せる。全てをまたぐ・中央はアンカーの中央）。 */
    private static float areaPos(Region r, float a0, float aLen, float size, float mStart, float mEnd) {
        return switch (r) {
            case START -> a0 - size - mEnd;
            case END -> a0 + aLen + mStart;
            case SPAN_START -> a0 + aLen - size - mEnd;
            case SPAN_END -> a0 + mStart;
            case CENTER, SPAN_ALL -> a0 + (aLen - size) / 2f;
        };
    }

    private static float areaAvailable(Region r, float aStart, float aLen, float cbStart, float cbLen) {
        float cbEnd = cbStart + cbLen, aEnd = aStart + aLen;
        return switch (r) {
            case START -> Math.max(0, Math.min(aStart, cbEnd) - cbStart);
            case END -> Math.max(0, cbEnd - Math.max(aEnd, cbStart));
            case SPAN_START -> Math.max(0, Math.min(aEnd, cbEnd) - cbStart);
            case SPAN_END -> Math.max(0, cbEnd - Math.max(aStart, cbStart));
            case CENTER -> Math.max(0, Math.min(aEnd, cbEnd) - Math.max(aStart, cbStart));
            case SPAN_ALL -> cbLen;
        };
    }

    // ---- 補助

    /** 長さの値の px（{@code ref} は % の基準）。 */
    private static float px(Ctx c, AnchorSpec.Value v, float ref) {
        if (v instanceof AnchorSpec.StyleLength l) return c.st.boxPx(l.len(), ref, c.s.viewportW(), c.s.viewportH());
        if (v instanceof AnchorSpec.RuleLength l) return resolve(c, l.len(), ref);
        return 0;
    }

    private static float resolve(Ctx c, LengthResolver.CompiledLength len, float ref) {
        return len.resolve(ref, c.s.viewportW(), c.s.viewportH(), c.st.inherited.fontSize, c.st.inherited.rootFontSizePx);
    }

    private static float toBorderBox(float v, float deco, boolean borderBox) {
        return borderBox ? Math.max(v, deco) : v + deco;
    }
}
