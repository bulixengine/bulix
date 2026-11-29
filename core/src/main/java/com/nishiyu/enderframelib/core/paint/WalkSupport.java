package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.LengthResolver;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.StyleFacts;
import com.nishiyu.enderframelib.core.css.VisualStyle;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.css.model.Overflow;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.ClipShape;
import com.nishiyu.enderframelib.core.paint.model.DisplayItem;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.FilterOp;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.RenderMeta;
import com.nishiyu.enderframelib.core.paint.model.StickyShift;
import com.nishiyu.enderframelib.core.paint.scene.DrawOps;
import com.nishiyu.enderframelib.core.paint.scene.LayerEffects;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.paint.scene.StackingKind;

import java.util.ArrayList;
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

    static boolean isPositioned(WalkBox box) {
        return box.layer.stackingKind == StackingKind.POSITIONED
                || box.style().typed().box.position != com.nishiyu.enderframelib.core.css.model.Position.STATIC;
    }

    static WalkBox containingBlock(WalkBox box) {
        boolean fixed = box.layer.isFixed();
        for (WalkBox cur = box.paintParent(); cur != null; cur = cur.paintParent()) {
            VisualStyle v = cur.style().typed().visual;
            boolean transformLike = !PaintFacts.isNone(v.transform) || !PaintFacts.isNone(v.filter)
                    || (cur.style().containment() & (ComputedStyle.CONTAIN_LAYOUT | ComputedStyle.CONTAIN_PAINT)) != 0;
            if (transformLike || (!fixed && isPositioned(cur))) return cur;
        }
        return null;
    }

    /**
     * 箱の命令の原点にする祖先の節（自分の錨を出さない祖先〔匿名・大きさ 0〕は飛ばす。子の親の錨と同じ規則）。親の錨が無ければ null（絶対座標）。
     */
    static WalkBox effectiveParentNodeBox(WalkBox box, String parentId) {
        if (parentId == null || box == null) return null;
        for (WalkBox a = box.paintParent(); a != null; a = a.paintParent()) {
            if (a.node != null && "root".equals(a.node.tag)) return null;
            if (boxHasOwnNode(a)) return a;
        }
        return null;
    }

    /**
     * スクロールコンテナ {@code box} の中身を 1 つの節にまとめられるか（まとめるなら中の sticky の移動、まとめられなければ null）。子はスクロール 0 で
     * 組んだ位置で見る（走査が先にスクロール 0 で組むと決めてから呼ぶ）。
     */
    static List<StickyShift> scrollsAsOneNode(WalkBox box, Set<HtmlNode> followedScrollers, int rootW, int rootH) {
        if (!mayScrollAsOneNode(box, followedScrollers)) return null;
        List<WalkBox> stickies = new ArrayList<>(0);
        if (hasUnscrollableDescendant(box, box, false, stickies, rootW, rootH)) return null;
        if (stickies.isEmpty()) return List.of();
        List<StickyShift> shifts = new ArrayList<>(stickies.size());
        for (WalkBox s : stickies) {
            float[] p = boxHasOwnNode(s) ? stickyScrollParams(s, box, rootW, rootH) : null;
            if (p == null) return null;
            StickyShift shift = new StickyShift(s.node.key(), p[0], p[1], p[2], p[3], p[4], p[5] != 0f, s.stickyDy());
            if (Float.floatToIntBits(shift.dyAt(0f)) != Float.floatToIntBits(s.stickyDy())) return null;
            shifts.add(shift);
        }
        return shifts;
    }

    /** 中身を 1 つの節にまとめる候補か（子孫を見ない前提の条件だけ。実際にスクロールするコンテナだけ。{@link #scrollsNow}）。 */
    static boolean mayScrollAsOneNode(WalkBox box, Set<HtmlNode> followedScrollers) {
        if (box.layer.anonymous() || box.w() <= 0 || box.h() <= 0 || !box.isScrollContainer()) return false;
        String tag = box.node.tag;
        if ("root".equals(tag) || "html".equals(tag) || "body".equals(tag)) return false;
        return scrollsNow(box) && !followedScrollers.contains(box.node);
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
                    && !ElementTraits.isValueControl(child.node.tag)) continue;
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
            if (!ElementTraits.isValueControl(child.node.tag) && !kidsRetainable(child, cursor)) return false;
        }
        return true;
    }

    static ClipRect computeChildClipRect(WalkBox box, ClipRect parentClip, int rootW, int rootH) {
        String tag = box.node.tag;
        if ("root".equals(tag) || "html".equals(tag) || "body".equals(tag) || "#text".equals(tag)) return parentClip;
        boolean clipX = box.layer.clipsX(), clipY = box.layer.clipsY();
        if (!clipX && !clipY) return parentClip;
        float minX = clipX ? box.x() + box.bL() : -PaintFacts.UNCLIPPED;
        float minY = clipY ? box.y() + box.bT() : -PaintFacts.UNCLIPPED;
        float maxX = clipX ? box.x() + box.w() - box.bR() : PaintFacts.UNCLIPPED;
        float maxY = clipY ? box.y() + box.h() - box.bB() : PaintFacts.UNCLIPPED;
        float rx0 = 0f, rx1 = 0f, rx2 = 0f, rx3 = 0f, ry0 = 0f, ry1 = 0f, ry2 = 0f, ry3 = 0f;
        boolean elliptical = false;
        if (clipX && clipY) {
            float[] r = LengthResolver.cornerRadiiXYShared(box.style(), box.w(), box.h(), rootW, rootH);
            for (int i = 0; i < 4; i++) elliptical |= Math.round(r[i]) != Math.round(r[4 + i]);
            if (!elliptical) {
                rx0 = Math.min(r[0], r[4]) - Math.max(box.bT(), box.bL());
                rx1 = Math.min(r[1], r[5]) - Math.max(box.bT(), box.bR());
                rx2 = Math.min(r[2], r[6]) - Math.max(box.bB(), box.bR());
                rx3 = Math.min(r[3], r[7]) - Math.max(box.bB(), box.bL());
            } else {
                rx0 = Math.max(0f, r[0] - box.bL()); ry0 = Math.max(0f, r[4] - box.bT());
                rx1 = Math.max(0f, r[1] - box.bR()); ry1 = Math.max(0f, r[5] - box.bT());
                rx2 = Math.max(0f, r[2] - box.bR()); ry2 = Math.max(0f, r[6] - box.bB());
                rx3 = Math.max(0f, r[3] - box.bL()); ry3 = Math.max(0f, r[7] - box.bB());
            }
        }
        int ox = boxHasOwnNode(box) && clipX ? Math.round(box.x()) : 0;
        int oy = boxHasOwnNode(box) && clipY ? Math.round(box.y()) : 0;
        float[] chainOwn = elliptical
                ? new float[]{minX - ox, minY - oy, maxX - ox, maxY - oy, rx0, rx1, rx2, rx3, ry0, ry1, ry2, ry3}
                : new float[]{minX - ox, minY - oy, maxX - ox, maxY - oy, rx0, rx1, rx2, rx3};
        return BoxDecorations.intersectClipRect(parentClip, minX, minY, maxX, maxY, rx0, rx1, rx2, rx3, ry0, ry1, ry2, ry3,
                elliptical, null, ClipRect.appendChain(parentClip, chainOwn, box.node.key(), ox, oy));
    }

    static LayerSpec layerSpecFor(WalkBox box, int rootW, int rootH) {
        LayerEffects fx = box.layer.effects;
        if (fx == null) return null;
        boolean rel = boxHasOwnNode(box);
        float lx = rel ? box.x() - Math.round(box.x()) : box.x();
        float ly = rel ? box.y() - Math.round(box.y()) : box.y();
        Style st = box.style().typed();
        float fontPx = st.inherited.fontSize, rootFontPx = st.inherited.rootFontSizePx;
        ClipShape clip = null;
        if (box.layer.clip != null) {
            float[] border = {lx, ly, box.w(), box.h()};
            float[] padding = {lx + box.bL(), ly + box.bT(), Math.max(0, box.w() - box.bL() - box.bR()), Math.max(0, box.h() - box.bT() - box.bB())};
            float[] content = {padding[0] + box.layer.pL, padding[1] + box.layer.pT,
                    Math.max(0, padding[2] - box.layer.pL - box.layer.pR), Math.max(0, padding[3] - box.layer.pT - box.layer.pB)};
            clip = ClipShape.parse(st.visual.clipPath, ClipShape.Context.of(border, padding, content, rootW, rootH, fontPx, rootFontPx));
        }
        ClipShape backdropShape = null;
        List<FilterOp> backdrop = fx.backdropFilters();
        if (!backdrop.isEmpty()) {
            float[] r = LengthResolver.cornerRadiiXYShared(box.style(), box.w(), box.h(), rootW, rootH);
            float[] d = new float[]{lx, ly, lx + box.w(), ly + box.h(), 0, 0, 0, 0, 0, 0, 0, 0};
            System.arraycopy(r, 0, d, 4, 8);
            backdropShape = new ClipShape(ClipShape.Kind.INSET, d, false);
        }
        return new LayerSpec(fx.opacity(), fx.filters(), fx.blendMode(), fx.isolate(), clip,
                fx.masked() ? LayerSpec.MASK_WANTED : LayerSpec.MASK_NONE, fx.luminanceMask(), backdrop, backdropShape);
    }

    static void addMovingNode(OpList elements, String id, WalkBox box, RenderMeta meta, RenderMeta movingNodeMeta) {
        ItemProps events = new ItemProps();
        int nodeHandle = box.node != null ? box.node.paintHandle() : 0;
        long nodeKey = nodeHandle > 0 ? DisplayItem.nodeKeyOf(nodeHandle) : 0L;
        events.parentId(box.node != null ? box.node.key() : id, nodeKey);
        events.pointerEventsNone();
        boolean isV = id.endsWith("_scrollv"), isH = !isV && id.endsWith("_scrollh");
        long movingKey = nodeHandle > 0 ? (isV ? DisplayItem.keyOf(nodeHandle, DisplayItem.PART_SCROLLBAR_NODE_V)
                : isH ? DisplayItem.keyOf(nodeHandle, DisplayItem.PART_SCROLLBAR_NODE_H)
                : id.endsWith(SceneWalker.SCROLL_CONTENT_SUFFIX) ? DisplayItem.keyOf(nodeHandle, DisplayItem.PART_SCROLL_CONTENT)
                : DisplayItem.nodeKeyOf(nodeHandle)) : 0L;
        RenderMeta baseMeta = (meta == null ? RenderMeta.EMPTY : movingNodeMeta).withHints(events.hints());
        addElement(elements, id, id, ElementType.NODE, box.x(), box.y(), box.w(), box.h(), "", 0, 0, events,
                0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, baseMeta, movingKey);
    }

    private static final RenderMeta MOVING_NODE_META = new RenderMeta(null, null, null, 12.0f, 0.5f, 0.5f, 1, false);
    private static final com.nishiyu.enderframelib.core.paint.model.Corners SCROLLBAR_CORNERS =
            new com.nishiyu.enderframelib.core.paint.model.Corners(2, 2, 2, 2);

    /** 中身の節の命令（{@code scratch} は原点からの座標で集める）。 */
    static void contentNodeOps(OpList scratch, WalkBox box, String contentId) {
        scratch.beginFinal();
        if (boxHasOwnNode(box)) scratch.setOrigin(Math.round(box.x()), Math.round(box.y()));
        addMovingNode(scratch, contentId, box, null, MOVING_NODE_META);
    }

    /**
     * スクロールバー（溝とつまみ）の命令を {@code scratch} へ集める（原点からの座標）。中身を 1 つの節にまとめたコンテナ（{@code content} が非 null）の
     * つまみは、つまみの節の下に置き、今のスクロール量での移動を中身に書く（{@link SceneTraversal.Content#thumbMove}）。描くものが無ければ偽。
     */
    static boolean scrollbarOps(OpList scratch, WalkBox box, ClipRect clipRect, SceneTraversal.Content content) {
        if (box.style().typed().box.scrollbarWidth == com.nishiyu.enderframelib.core.css.model.CssKeywords.ScrollbarWidth.NONE) return false;
        scratch.beginFinal();
        if (boxHasOwnNode(box)) scratch.setOrigin(Math.round(box.x()), Math.round(box.y()));
        float scrollW = box.layer.scrollWidth, scrollH = box.layer.scrollHeight;
        float curX = box.scrollUsedX(), curY = box.scrollUsedY();
        float[] track = new float[4];
        int nodeHandle = box.node != null ? box.node.paintHandle() : 0;
        String ownerId = box.node.key();
        ItemProps sbEvents = new ItemProps();
        sbEvents.parentId(ownerId, nodeHandle > 0 ? DisplayItem.nodeKeyOf(nodeHandle) : 0L);
        RenderMeta sbMeta = new RenderMeta(clipRect, SCROLLBAR_CORNERS, null, 12.0f, 0f, 0f, 0.5f, 0.5f, 1, false, null, sbEvents.hints());
        int bar = SCROLLBAR_BAR;
        if (verticalTrack(box.layer, box.x(), box.y(), track)) {
            float trackX = track[0], trackY = track[1];
            float trackH = track[3];
            float thumbH = Math.round(Math.max(12, trackH * (box.h() / scrollH)));
            float maxScrollY = Math.max(1f, scrollH - box.h());
            float thumbY = trackY + (trackH - thumbH) * Math.clamp(curY / maxScrollY, 0f, 1f);
            addElement(scratch, ownerId, box.node.partKey(12, "_sb_vt"), ElementType.RECT, trackX, trackY, bar, trackH, "", 0, 0x33000000,
                    sbEvents, 2, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, sbMeta,
                    nodeHandle > 0 ? DisplayItem.keyOf(nodeHandle, DisplayItem.PART_SCROLLBAR_TRACK_V) : 0L);
            ItemProps thumbEvents = sbEvents;
            RenderMeta thumbMeta = sbMeta;
            if (content != null) {
                content.thumbVId = box.node.partKey(13, "_scrollv");
                content.ky = (trackH - thumbH) / maxScrollY;
                content.fy0 = thumbY - Math.round(thumbY);
                addMovingNode(scratch, content.thumbVId, box, sbMeta, MOVING_NODE_META);
                thumbEvents = new ItemProps();
                thumbEvents.parentId(content.thumbVId, nodeHandle > 0 ? DisplayItem.keyOf(nodeHandle, DisplayItem.PART_SCROLLBAR_NODE_V) : 0L);
                thumbMeta = new RenderMeta(clipRect, SCROLLBAR_CORNERS, null, 12.0f, 0f, 0f, 0.5f, 0.5f, 1, false, null, thumbEvents.hints());
            }
            addElement(scratch, ownerId, box.node.partKey(14, "_sb_v"), ElementType.RECT, trackX, thumbY, bar, thumbH, "", 0, 0x88CCCCCC,
                    thumbEvents, 2, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, thumbMeta,
                    nodeHandle > 0 ? DisplayItem.keyOf(nodeHandle, DisplayItem.PART_SCROLLBAR_V) : 0L);
        }
        if (horizontalTrack(box.layer, box.x(), box.y(), track)) {
            float trackX = track[0], trackY = track[1];
            float trackW = track[2];
            float thumbW = Math.round(Math.max(12, trackW * (box.w() / scrollW)));
            float maxScrollX = Math.max(1f, scrollW - box.w());
            float thumbX = trackX + (trackW - thumbW) * Math.clamp(curX / maxScrollX, 0f, 1f);
            addElement(scratch, ownerId, box.node.partKey(15, "_sb_ht"), ElementType.RECT, trackX, trackY, trackW, bar, "", 0, 0x33000000,
                    sbEvents, 2, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, sbMeta,
                    nodeHandle > 0 ? DisplayItem.keyOf(nodeHandle, DisplayItem.PART_SCROLLBAR_TRACK_H) : 0L);
            ItemProps thumbEvents = sbEvents;
            RenderMeta thumbMeta = sbMeta;
            if (content != null) {
                content.thumbHId = box.node.partKey(16, "_scrollh");
                content.kx = (trackW - thumbW) / maxScrollX;
                content.fx0 = thumbX - Math.round(thumbX);
                addMovingNode(scratch, content.thumbHId, box, sbMeta, MOVING_NODE_META);
                thumbEvents = new ItemProps();
                thumbEvents.parentId(content.thumbHId, nodeHandle > 0 ? DisplayItem.keyOf(nodeHandle, DisplayItem.PART_SCROLLBAR_NODE_H) : 0L);
                thumbMeta = new RenderMeta(clipRect, SCROLLBAR_CORNERS, null, 12.0f, 0f, 0f, 0.5f, 0.5f, 1, false, null, thumbEvents.hints());
            }
            addElement(scratch, ownerId, box.node.partKey(17, "_sb_h"), ElementType.RECT, thumbX, trackY, thumbW, bar, "", 0, 0x88CCCCCC,
                    thumbEvents, 2, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, thumbMeta,
                    nodeHandle > 0 ? DisplayItem.keyOf(nodeHandle, DisplayItem.PART_SCROLLBAR_H) : 0L);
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

    /** 背景をキャンバスに譲る要素の箱（{@link PaintSupport#canvasBackgroundSource} の層の箱）。 */
    static WalkBox canvasBackgroundSource(WalkBox root) {
        SceneLayer source = PaintSupport.canvasBackgroundSource(root.layer);
        if (source == null) return null;
        for (WalkBox html : root.paintChildren()) {
            if (html.layer == source) return html;
            if (html.node != null && "html".equals(html.node.tag)) {
                for (WalkBox body : html.paintChildren()) if (body.layer == source) return body;
            }
        }
        return null;
    }
}
