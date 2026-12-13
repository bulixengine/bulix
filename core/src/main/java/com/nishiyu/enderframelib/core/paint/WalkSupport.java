package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.StyleFacts;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.css.model.Overflow;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.ClipShape;
import com.nishiyu.enderframelib.core.paint.model.PaintKeys;
import com.nishiyu.enderframelib.core.paint.model.PaintParts;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.FilterOp;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.RenderMeta;
import com.nishiyu.enderframelib.core.paint.scene.DrawOps;
import com.nishiyu.enderframelib.core.paint.scene.InnerCorners;
import com.nishiyu.enderframelib.core.paint.scene.LayerEffects;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.paint.scene.StackingKind;
import com.nishiyu.enderframelib.core.paint.scene.StickyConstraint;

import java.util.List;
import java.util.Set;

import static com.nishiyu.enderframelib.core.paint.PaintSupport.addElement;

/**
 * 走査（{@link SceneTraversal}）の静的な補助（M3b-4.24b。以前の一時アダプタの補助 {@code SceneAdapterSupport} を引き継いだ）: 包含ブロック・
 * 子のクリップ・層の指定・中身を 1 つの節にまとめるか・保持層にできるか・スクロールバーの命令。
 */
final class WalkSupport {
    private WalkSupport() { }

    static boolean boxHasOwnNode(WalkBox b) {
        return b != null && PaintSupport.hasOwnNode(b.layer);
    }

    /** 切らない軸のクリップの端（描画とヒットテストの座標に十分遠い値）。 */
    static final float UNCLIPPED = 1.0e6f;

    static boolean isPositioned(WalkBox box) {
        return box.layer.stackingKind == StackingKind.POSITIONED
                || box.style().typed().box.position != com.nishiyu.enderframelib.core.css.model.Position.STATIC;
    }

    static WalkBox containingBlock(WalkBox box) {
        boolean fixed = box.layer.isFixed();
        for (WalkBox cur = box.paintParent(); cur != null; cur = cur.paintParent()) {
            // 包含ブロックを作る値はスタイルの事実（StyleFacts#containsFixed。M8-4 ④。以前はここに transform・filter・containment だけの写し）
            com.nishiyu.enderframelib.core.css.StyleFacts f = cur.style().typed().facts;
            if (f.containsFixed || (!fixed && (f.containsAbsolute || isPositioned(cur)))) return cur;
        }
        return null;
    }

    /**
     * 箱の命令の原点にする祖先の節: 親の錨の持ち主（箱の錨ならその箱、中身の節ならスクロールするコンテナ）。親の錨が無ければ null（絶対座標）。
     * 親の錨は自分の錨を出す最も近い祖先だが、インラインの箱は中のブロック・float・負の z-index の子孫より後に描くので、その段ではインラインを
     * 飛ばした外側の錨になる（{@link SceneTraversal}。以前は塗る祖先を上へたどって錨を出す最初の箱を原点にしていて、まだ描いていない
     * インラインの箱を親に指し、中のブロックを画面の原点から描いた。M8-7 ⑥）。
     */
    static WalkBox originNodeBox(SceneTraversal.AnchorSlot pref) {
        if (pref instanceof WalkBox b) return b;
        if (pref instanceof SceneTraversal.Content c) return c.box;
        return null;
    }

    /** {@link #scrollsAsOneNode} の 1 つの sticky の語の数（上の限界・包含ブロックの下端・貼り付く前の y・高さ・下の余白・親が動くか・組んだときのずれ）。 */
    static final int STICKY_WORDS = 7;
    private static final float[] NO_STICKIES = new float[0];

    /**
     * スクロールコンテナ {@code box} の中身を 1 つの節にまとめられるか。まとめるなら中の sticky の箱（上の inset だけ）を描く順に {@code stickies} へ足し、
     * スクロールに伴う貼り付きの式の値（{@link #STICKY_WORDS} 語ずつ。{@link #stickyDyAt}）を返す。まとめられなければ null。子はスクロール 0 で
     * 組んだ位置で見る（走査が先にスクロール 0 で組むと決めてから呼ぶ）。
     */
    static float[] scrollsAsOneNode(WalkBox box, Set<HtmlNode> followedScrollers, int rootW, int rootH, List<WalkBox> stickies) {
        if (!mayScrollAsOneNode(box, followedScrollers)) return null;
        if (hasUnscrollableDescendant(box, box, false, stickies, rootW, rootH)) return null;
        if (stickies.isEmpty()) return NO_STICKIES;
        float[] out = new float[stickies.size() * STICKY_WORDS];
        for (int i = 0, n = stickies.size(); i < n; i++) {
            WalkBox s = stickies.get(i);
            float[] p = boxHasOwnNode(s) ? stickyScrollParams(s, box, rootW, rootH) : null;
            if (p == null) return null;
            System.arraycopy(p, 0, out, i * STICKY_WORDS, 6);
            out[i * STICKY_WORDS + 6] = s.stickyDy();
            if (Float.floatToIntBits(stickyDyAt(out, i, 0f)) != Float.floatToIntBits(s.stickyDy())) return null;
        }
        return out;
    }

    /**
     * まとめたコンテナの中の {@code i} 番目の sticky の、スクロールが組んだときから {@code delta}（下へ正）進んだときの貼り付きのずれ（式は
     * レイアウトと同じ {@link StickyConstraint#topDy}。中身と一緒に貼り付く前の y が {@code delta} 上へ動き、親が中身の中なら包含ブロックの
     * 下端も動く。上の限界は動かない）。
     */
    static float stickyDyAt(float[] p, int i, float delta) {
        int o = i * STICKY_WORDS;
        float cbBottom = p[o + 5] != 0f ? p[o + 1] - delta : p[o + 1];
        return StickyConstraint.topDy(p[o + 2] - delta, p[o], cbBottom, p[o + 3], p[o + 4]);
    }

    /** 中身を 1 つの節にまとめる候補か（子孫を見ない前提の条件だけ。実際にスクロールするコンテナだけ。{@link #scrollsNow}）。 */
    static boolean mayScrollAsOneNode(WalkBox box, Set<HtmlNode> followedScrollers) {
        if (box.layer.anonymous() || box.w() <= 0 || box.h() <= 0 || !box.isScrollContainer()) return false;
        String tag = box.tag;
        if ("root".equals(tag) || "html".equals(tag) || "body".equals(tag)) return false;
        return scrollsNow(box) && !followedScrollers.contains(box.node) && !box.layer.passesOof();
    }

    /**
     * 実際にスクロールするコンテナか（M3b-4.25b。計画書 §1.4 の 13・決定 Y）: どちらかの軸にスクロールの範囲（中身の到達範囲が箱より大きい）があり、
     * その軸を利用者がスクロールできる（{@code overflow: scroll / auto}）か、今その軸にスクロールしている（スクリプトで動かした
     * {@code overflow: hidden}）。切り抜くだけのコンテナ（範囲が無い・{@code hidden} / {@code clip} で動いていない）は、保持層の候補にも、中身を
     * 1 つの節にまとめる対象にもしない（今のスクロール量で組むので、どちらでも描く画素は同じ）。
     */
    static boolean scrollsNow(WalkBox box) {
        SceneLayer l = box.layer;
        if (l.style == null) return false;
        StyleFacts f = l.style.facts();
        boolean y = l.scrollHeight > l.h && (userScrolls(f.overflowY) || box.actualScrollY() != 0f);
        return y || (l.scrollWidth > l.w && (userScrolls(f.overflowX) || box.actualScrollX() != 0f));
    }

    private static boolean userScrolls(Overflow o) {
        return o == Overflow.SCROLL || o == Overflow.AUTO;
    }

    static float[] stickyScrollParams(WalkBox box, WalkBox port, int rootW, int rootH) {
        WalkBox parent = box.paintParent();
        if (box.layer.sticky == null || parent == null) return null;
        WalkBox near = parent;
        while (near != null && !near.isScrollContainer()) near = near.paintParent();
        if (near != port) return null;
        if (!box.layer.sticky.isTopOnly()) return null;
        float portY = port.y() + port.bT();
        float portH = Math.max(0f, port.h() - port.bT() - port.bB());
        float limit = portY + box.layer.sticky.topPx(portH, rootW, rootH);
        float cbBottom = parent.y() + parent.h() - parent.bB() - parent.layer.pB;
        return new float[]{limit, cbBottom, box.y() - box.stickyDy(), box.h(), box.layer.mB, parent != port ? 1f : 0f};
    }

    /** 配置された子孫を持つ部分木の印（スタッキングコンテキスト・配置の段）。 */
    private static final int UNSCROLLABLE_HINT = SceneLayer.LAYER_NEG | SceneLayer.LAYER_POS0 | SceneLayer.LAYER_POSZ | SceneLayer.LAYER_HOIST;

    static boolean hasUnscrollableDescendant(WalkBox container, WalkBox box, boolean underSticky, List<WalkBox> stickies, int rootW, int rootH) {
        for (WalkBox child : box.allChildren()) {
            if (child.displayNone()) continue;
            // 配置された子孫・sticky・content-visibility: auto（どちらも包含矩形が動く層の印）を持たない部分木には、まとめられない子孫が無い
            if ((child.layer.propagatedLayers & UNSCROLLABLE_HINT) == 0 && !child.layer.hasDynamicBounds()
                    && !ElementTraits.isValueControl(child.tag)) continue;
            if (child.layer.isFixed() || child.layer.contentVisibilityAuto()) return true;
            if (child.layer.sticky != null) {
                if (underSticky || stickyScrollParams(child, container, rootW, rootH) == null) return true;
                stickies.add(child);
                if (hasUnscrollableDescendant(container, child, true, stickies, rootW, rootH)) return true;
                continue;
            }
            if (child.isAbsolute()) {
                WalkBox cb = containingBlock(child);
                if (cb == null) return true;
                boolean inside = false;
                for (WalkBox a = cb; a != null; a = a.paintParent()) {
                    if (a == container) { inside = true; break; }
                }
                if (!inside) return true;
            }
            if (hasUnscrollableDescendant(container, child, underSticky, stickies, rootW, rootH)) return true;
        }
        return false;
    }

    /**
     * 中身を 1 つの節にまとめたコンテナ {@code box}（重なりの種類 {@code kind}）の中身が、コンテナの子を描く段の中で描画順に続けて描かれるか
     * （保持層の候補。M3b-4.24b。以前は組んだ列で中身の子孫が連続するかを後から数えていた）: 子孫が祖先の段へ出る印（子の並びの伝える段）が無いこと。
     * スタッキングコンテキストは Top Layer だけ、配置・浮動・原子インラインは配置の段とスタッキングの段、ふつうのブロックはブロックの段の外の全部が外へ出る。
     */
    static boolean paintsContentTogether(WalkBox box) {
        int kids = box.layer.children.propagatedLayers;
        final int scMask = SceneLayer.LAYER_NEG | SceneLayer.LAYER_POS0 | SceneLayer.LAYER_POSZ | SceneLayer.LAYER_HOIST;
        return switch (box.layer.stackingKind) {
            case STACKING -> (kids & SceneLayer.LAYER_HOIST) == 0;
            case POSITIONED, FLOAT, ATOMIC -> (kids & scMask) == 0;
            case BLOCK -> (kids & ~SceneLayer.LAYER_BLOCK) == 0;
            default -> false;
        };
    }

    /**
     * 中身が保持した層に向くか（{@code LayerContext.Content#retainable}）: 中身の見える層の命令に、時間・外の事情で見た目が変わるもの
     * （外の事情で描く・部品の状態）と動いている補間（{@link WalkBox#motionBelow}）が無く、文字の色を継ぐ祖先（コンテナとその祖先）に色のアニメーションが無い（M3b-4.24b。以前は
     * 組んだ列の範囲の項目を読んでいた）。
     */
    static boolean contentRetainable(WalkBox container, DrawOps.Cursor cursor) {
        // 補間が動いている・このフレームに始まりうる中身は層にしない（M3b-4.26。以前は中身の命令に補間の宣言があれば層にしなかった。
        // 宣言だけの中身は保持し、補間が始まるフレームはシーンが変わって中身の印〔コンテナの子の並び〕も変わる）
        if (container.motionBelow()) return false;
        for (WalkBox a = container; a != null; a = a.paintParent()) {
            ComputedStyle s = a.style();
            if (s != null && (s.typed().visual.animation != null || s.typed().visual.animationName != null)) return false;
        }
        return kidsRetainable(container, cursor);
    }

    private static boolean kidsRetainable(WalkBox box, DrawOps.Cursor cursor) {
        for (WalkBox child : box.paintChildren()) {
            if (child.displayNone()) continue;
            DrawOps ops = child.layer.ops();
            if (!ops.isEmpty()) {
                DrawOps.Cursor c = cursor.reset(ops);
                while (c.next()) {
                    ElementType t = c.type();
                    if (t.isExternallyDriven() || t.hasLiveWidgetState()) return false;
                }
            }
            if (!ElementTraits.isValueControl(child.tag) && !kidsRetainable(child, cursor)) return false;
        }
        return true;
    }

    static ClipRect computeChildClipRect(WalkBox box, ClipRect parentClip) {
        String tag = box.tag;
        if ("root".equals(tag) || "html".equals(tag) || "body".equals(tag) || "#text".equals(tag)) return parentClip;
        boolean clipX = box.layer.clipsX(), clipY = box.layer.clipsY();
        if (!clipX && !clipY) return parentClip;
        float minX = clipX ? box.x() + box.bL() : -UNCLIPPED;
        float minY = clipY ? box.y() + box.bT() : -UNCLIPPED;
        float maxX = clipX ? box.x() + box.w() - box.bR() : UNCLIPPED;
        float maxY = clipY ? box.y() + box.h() - box.bB() : UNCLIPPED;
        float rx0 = 0f, rx1 = 0f, rx2 = 0f, rx3 = 0f, ry0 = 0f, ry1 = 0f, ry2 = 0f, ry3 = 0f;
        boolean elliptical = false;
        if (clipX && clipY && box.layer.corners != null) { // 内側の角丸はシーンが読んだ角丸から（当たり判定と同じ式。M9-1 ⑥）
            float[] r = new float[8];
            elliptical = InnerCorners.of(box.layer, r);
            rx0 = r[0];
            rx1 = r[1];
            rx2 = r[2];
            rx3 = r[3];
            if (elliptical) {
                ry0 = r[4];
                ry1 = r[5];
                ry2 = r[6];
                ry3 = r[7];
            }
        }
        int ox = boxHasOwnNode(box) && clipX ? Math.round(box.x()) : 0;
        int oy = boxHasOwnNode(box) && clipY ? Math.round(box.y()) : 0;
        float[] chainOwn = elliptical
                ? new float[]{minX - ox, minY - oy, maxX - ox, maxY - oy, rx0, rx1, rx2, rx3, ry0, ry1, ry2, ry3}
                : new float[]{minX - ox, minY - oy, maxX - ox, maxY - oy, rx0, rx1, rx2, rx3};
        return BoxDecorations.intersectClipRect(parentClip, minX, minY, maxX, maxY, rx0, rx1, rx2, rx3, ry0, ry1, ry2, ry3,
                elliptical, null, ClipRect.appendChain(parentClip, chainOwn, box.key(), ox, oy));
    }

    static LayerSpec layerSpecFor(WalkBox box) {
        LayerEffects fx = box.layer.effects;
        if (fx == null) return null;
        boolean rel = boxHasOwnNode(box);
        float lx = rel ? box.x() - Math.round(box.x()) : box.x();
        float ly = rel ? box.y() - Math.round(box.y()) : box.y();
        // 切り抜きの図形と背景のフィルターの形は、シーンが箱の左上を原点に 1 度だけ読んだもの（SceneLayerProps）を描く位置へずらす（M9-1 ④。
        // 以前は毎フレーム clip-path の値の文字列を読み直した）
        ClipShape clip = box.layer.clip != null ? translated(box.layer.clip, lx, ly) : null;
        List<FilterOp> backdrop = fx.backdropFilters();
        ClipShape backdropShape = !backdrop.isEmpty() && fx.backdropShape() != null ? translated(fx.backdropShape(), lx, ly) : null;
        return new LayerSpec(fx.opacity(), fx.filters(), fx.blendMode(), fx.isolate(), clip,
                fx.masked() ? LayerSpec.MASK_WANTED : LayerSpec.MASK_NONE, fx.luminanceMask(), backdrop, backdropShape);
    }

    /** 図形 {@code c} を {@code (dx, dy)} だけずらす（矩形は角の 2 点・円と楕円は中心・多角形は辺の端点。ずれが 0 なら同じ実体）。 */
    private static ClipShape translated(ClipShape c, float dx, float dy) {
        if (dx == 0f && dy == 0f) return c;
        float[] d = c.data().clone();
        int n = switch (c.kind()) {
            case INSET -> 4;
            case CIRCLE, ELLIPSE -> 2;
            case POLYGON -> d.length;
        };
        for (int i = 0; i + 1 < n; i += 2) {
            d[i] += dx;
            d[i + 1] += dy;
        }
        return new ClipShape(c.kind(), d, c.evenOdd());
    }

    /** 動く節（スクロールの中身・つまみ）の錨の命令。{@code part} は節の部品（{@code PART_SCROLL_CONTENT}・{@code PART_SCROLLBAR_NODE_V}/{@code _H}）。 */
    static void addMovingNode(OpList elements, int part, WalkBox box, RenderMeta meta, RenderMeta movingNodeMeta) {
        ItemProps events = new ItemProps();
        int nodeHandle = box.paintHandle();
        String owner = box.key().isEmpty() ? null : box.key();
        events.parentId(owner, nodeHandle > 0 ? PaintKeys.nodeKeyOf(nodeHandle) : 0L);
        events.pointerEventsNone();
        RenderMeta baseMeta = meta == null ? RenderMeta.EMPTY : movingNodeMeta;
        addElement(elements, ElementType.NODE, box.x(), box.y(), box.w(), box.h(), "", 0, 0, events,
                0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, baseMeta, PaintParts.keyOf(nodeHandle, owner, part));
    }

    private static final RenderMeta MOVING_NODE_META = new RenderMeta(null, null, null, 12.0f, 0.5f, 0.5f, 1, false);
    private static final com.nishiyu.enderframelib.core.paint.model.Corners SCROLLBAR_CORNERS =
            new com.nishiyu.enderframelib.core.paint.model.Corners(2, 2, 2, 2);

    /** 中身の節の命令（{@code scratch} は原点からの座標で集める）。 */
    static void contentNodeOps(OpList scratch, WalkBox box) {
        scratch.beginFinal();
        if (boxHasOwnNode(box)) scratch.setOrigin(Math.round(box.x()), Math.round(box.y()));
        addMovingNode(scratch, PaintKeys.PART_SCROLL_CONTENT, box, null, MOVING_NODE_META);
    }

    /**
     * スクロールバー（溝とつまみ）の命令を {@code scratch} へ集める（原点からの座標）。中身を 1 つの節にまとめたコンテナ（{@code content} が非 null）の
     * つまみは、つまみの節の下に置き、今のスクロール量での移動を中身に書く（{@link SceneTraversal.Content#thumbMove}）。描くものが無ければ偽。
     */
    /**
     * 枠線を重ねる表の辺の片（{@link SceneLayer#tableBorders}。M8-9 ④）を {@code scratch} へ出す。{@code near} のビューポートの近くの帯だけを描く。
     * 片の鍵は表の節の枠線の片の番号（通し番号。領域を越えると折り返す）。出したら true。
     */
    static boolean tableBorderOps(OpList scratch, WalkBox box, ClipRect clipRect, com.nishiyu.enderframelib.core.paint.scene.ScrollTree near) {
        com.nishiyu.enderframelib.core.paint.scene.CollapsedBorders tb = box.layer.tableBorders;
        if (tb == null) return false;
        scratch.beginFinal();
        if (boxHasOwnNode(box)) scratch.setOrigin(Math.round(box.x()), Math.round(box.y()));
        float ox = box.x(), oy = box.y();
        int nodeHandle = box.paintHandle();
        String ownerId = box.key();
        ItemProps events = new ItemProps();
        events.parentId(ownerId, nodeHandle > 0 ? PaintKeys.nodeKeyOf(nodeHandle) : 0L);
        RenderMeta meta = new RenderMeta(clipRect, null, null, 12.0f, 0f, 0f, 0.5f, 0.5f, 1, false, null);
        BoxDecorations.Side[] sides = BoxDecorations.Side.values();
        float[] band = new float[4];
        int piece = 0;
        boolean any = false;
        for (int b = 0, nb = tb.bandCount(); b < nb; b++) {
            int from = tb.bandStart(b), to = tb.bandStart(b + 1);
            if (from == to) continue;
            for (int i = 0; i < 4; i++) band[i] = tb.band(b, i);
            band[0] += ox;
            band[1] += oy;
            if (!near.nearViewport(band[0], band[1], band[2], band[3])) continue;
            for (int k = from; k < to; k++) {
                List<BoxDecorations.Segment> segs = BoxDecorations.sideSegments(tb.style(k).cssName(), sides[tb.side(k)],
                        ox + tb.rect(k, 0), oy + tb.rect(k, 1), tb.rect(k, 2), tb.rect(k, 3), 0, 0);
                for (BoxDecorations.Segment seg : segs) {
                    int radius = seg.round() ? Math.round(Math.min(seg.w(), seg.h()) / 2f) : 0;
                    RenderMeta m = radius > 0 ? new RenderMeta(clipRect, new com.nishiyu.enderframelib.core.paint.model.Corners(radius, radius,
                            radius, radius), null, 12.0f, 0f, 0f, 0.5f, 0.5f, 1, false, null) : meta;
                    addElement(scratch, ElementType.RECT, seg.x(), seg.y(), seg.w(), seg.h(), "", 0,
                            BoxDecorations.shade(tb.color(k), seg.shade()), events, radius, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, m,
                            PaintParts.keyOf(nodeHandle, ownerId, PaintParts.borderSide(piece & 3, piece >> 2)));
                    piece++;
                    any = true;
                }
            }
        }
        return any;
    }

    static boolean scrollbarOps(OpList scratch, WalkBox box, ClipRect clipRect, SceneTraversal.Content content) {
        if (box.style().typed().box.scrollbarWidth == com.nishiyu.enderframelib.core.css.model.CssKeywords.ScrollbarWidth.NONE) return false;
        scratch.beginFinal();
        if (boxHasOwnNode(box)) scratch.setOrigin(Math.round(box.x()), Math.round(box.y()));
        float scrollW = box.layer.scrollWidth, scrollH = box.layer.scrollHeight;
        float curX = box.scrollUsedX(), curY = box.scrollUsedY();
        float[] track = new float[4];
        int nodeHandle = box.paintHandle();
        String ownerId = box.key();
        ItemProps sbEvents = new ItemProps();
        sbEvents.parentId(ownerId, nodeHandle > 0 ? PaintKeys.nodeKeyOf(nodeHandle) : 0L);
        RenderMeta sbMeta = new RenderMeta(clipRect, SCROLLBAR_CORNERS, null, 12.0f, 0f, 0f, 0.5f, 0.5f, 1, false, null);
        int bar = SCROLLBAR_BAR;
        if (verticalTrack(box.layer, box.x(), box.y(), track)) {
            float trackX = track[0], trackY = track[1];
            float trackH = track[3];
            float thumbH = Math.round(Math.max(12, trackH * (box.h() / scrollH)));
            float maxScrollY = Math.max(1f, scrollH - box.h());
            float thumbY = trackY + (trackH - thumbH) * Math.clamp(curY / maxScrollY, 0f, 1f);
            addElement(scratch, ElementType.RECT, trackX, trackY, bar, trackH, "", 0, 0x33000000,
                    sbEvents, 2, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, sbMeta,
                    PaintParts.keyOf(nodeHandle, ownerId, PaintKeys.PART_SCROLLBAR_TRACK_V));
            ItemProps thumbEvents = sbEvents;
            RenderMeta thumbMeta = sbMeta;
            if (content != null) {
                content.thumbVId = PaintParts.idOf(ownerId, PaintKeys.PART_SCROLLBAR_NODE_V);
                content.ky = (trackH - thumbH) / maxScrollY;
                content.fy0 = thumbY - Math.round(thumbY);
                addMovingNode(scratch, PaintKeys.PART_SCROLLBAR_NODE_V, box, sbMeta, MOVING_NODE_META);
                thumbEvents = new ItemProps();
                thumbEvents.parentId(content.thumbVId, PaintParts.keyOf(nodeHandle, ownerId, PaintKeys.PART_SCROLLBAR_NODE_V));
                thumbMeta = new RenderMeta(clipRect, SCROLLBAR_CORNERS, null, 12.0f, 0f, 0f, 0.5f, 0.5f, 1, false, null);
            }
            addElement(scratch, ElementType.RECT, trackX, thumbY, bar, thumbH, "", 0, 0x88CCCCCC,
                    thumbEvents, 2, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, thumbMeta,
                    PaintParts.keyOf(nodeHandle, ownerId, PaintKeys.PART_SCROLLBAR_V));
        }
        if (horizontalTrack(box.layer, box.x(), box.y(), track)) {
            float trackX = track[0], trackY = track[1];
            float trackW = track[2];
            float thumbW = Math.round(Math.max(12, trackW * (box.w() / scrollW)));
            float maxScrollX = Math.max(1f, scrollW - box.w());
            float thumbX = trackX + (trackW - thumbW) * Math.clamp(curX / maxScrollX, 0f, 1f);
            addElement(scratch, ElementType.RECT, trackX, trackY, trackW, bar, "", 0, 0x33000000,
                    sbEvents, 2, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, sbMeta,
                    PaintParts.keyOf(nodeHandle, ownerId, PaintKeys.PART_SCROLLBAR_TRACK_H));
            ItemProps thumbEvents = sbEvents;
            RenderMeta thumbMeta = sbMeta;
            if (content != null) {
                content.thumbHId = PaintParts.idOf(ownerId, PaintKeys.PART_SCROLLBAR_NODE_H);
                content.kx = (trackW - thumbW) / maxScrollX;
                content.fx0 = thumbX - Math.round(thumbX);
                addMovingNode(scratch, PaintKeys.PART_SCROLLBAR_NODE_H, box, sbMeta, MOVING_NODE_META);
                thumbEvents = new ItemProps();
                thumbEvents.parentId(content.thumbHId, PaintParts.keyOf(nodeHandle, ownerId, PaintKeys.PART_SCROLLBAR_NODE_H));
                thumbMeta = new RenderMeta(clipRect, SCROLLBAR_CORNERS, null, 12.0f, 0f, 0f, 0.5f, 0.5f, 1, false, null);
            }
            addElement(scratch, ElementType.RECT, thumbX, trackY, thumbW, bar, "", 0, 0x88CCCCCC,
                    thumbEvents, 2, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, thumbMeta,
                    PaintParts.keyOf(nodeHandle, ownerId, PaintKeys.PART_SCROLLBAR_H));
        }
        return true;
    }

    /** スクロールバーの太さ（CSS px）。 */
    static final int SCROLLBAR_BAR = 4;

    /**
     * 層 {@code l}（左上 {@code (x, y)}）の縦のスクロールバーの溝（つまみはこの中を動く）を {@code out}（x・y・幅・高さ）に入れる。縦に
     * スクロールする範囲が無ければ偽（描かない）。描く側（{@link #scrollbarOps}）と描き直す範囲（{@link SceneDamage}。M3b-4.29）が同じ規則で求める。
     */
    static boolean verticalTrack(SceneLayer l, float x, float y, float[] out) {
        if (!(l.scrollHeight > l.h + 2 && l.h > 12)) return false;
        out[0] = x + l.w - l.bR - SCROLLBAR_BAR - 2;
        out[1] = y + l.bT + 2;
        out[2] = SCROLLBAR_BAR;
        out[3] = l.h - l.bT - l.bB - 4;
        return true;
    }

    /** {@link #verticalTrack} の横（下の辺に沿う溝）。 */
    static boolean horizontalTrack(SceneLayer l, float x, float y, float[] out) {
        if (!(l.scrollWidth > l.w + 2 && l.w > 12)) return false;
        out[0] = x + l.bL + 2;
        out[1] = y + l.h - l.bB - SCROLLBAR_BAR - 2;
        out[2] = l.w - l.bL - l.bR - 4;
        out[3] = SCROLLBAR_BAR;
        return true;
    }

    /** マスクの文字にする子孫の文字の層（描く順。表示しない子は飛ばす）と、その原点の節の左上。 */
    static List<BoxItemPainter.MaskText> maskTexts(WalkBox box, List<BoxItemPainter.MaskText> out) {
        for (WalkBox child : box.paintChildren()) {
            if (child.displayNone()) continue;
            if ("#text".equals(child.tag)) {
                WalkBox op = child.layer.runsFromSelf() ? child : child.originParent(); // 断片の座標の基準（M3b-5b）
                out.add(new BoxItemPainter.MaskText(child.layer, op != null ? op.x() : 0f, op != null ? op.y() : 0f));
            } else {
                maskTexts(child, out);
            }
        }
        return out;
    }

    /** 子 {@code child} のクリップ: 流れの子は流れのクリップ、絶対配置の子は包含ブロックの子のクリップ（包含ブロックが無ければ null）。 */
    static ClipRect clipForChild(WalkBox child, ClipRect flowClip) {
        if (!child.isAbsolute()) return flowClip;
        WalkBox cb = containingBlock(child);
        if (cb == null) return null;
        return cb.childCtx != null ? cb.childCtx.clip() : flowClip;
    }
}
