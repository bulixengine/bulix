package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BoxDecorations;
import io.github.bulixengine.core.l4_paint.box_painting.ItemProps;
import io.github.bulixengine.core.l4_paint.box_painting.OpList;
import io.github.bulixengine.core.l4_paint.box_painting.PaintSupport;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipRect;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipShape;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.paint_item.PaintParts;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.FilterOp;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.paint_item.RenderMeta;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.ClipScope;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.InnerCorners;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.LayerEffects;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.ScrollBar;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollLayering;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StickyConstraint;

import java.util.List;
import java.util.Set;

import static io.github.bulixengine.core.l4_paint.box_painting.PaintSupport.addElement;

/**
 * 走査（{@link SceneTraversal}）の静的な補助（BX-206B。以前の一時アダプタの補助 {@code SceneAdapterSupport} を引き継いだ）: 包含ブロック・
 * 子のクリップ・層の指定・中身を 1 つの節にまとめるか・保持層にできるか・スクロールバーの命令。
 */
final class WalkSupport {
    private WalkSupport() { }

    static boolean boxHasOwnNode(WalkBox b) {
        return b != null && PaintSupport.hasOwnNode(b.layer);
    }

    /** 切らない軸のクリップの端（描画とヒットテストの座標に十分遠い値）。 */
    static final float UNCLIPPED = 1.0e6f;

    static WalkBox containingBlock(WalkBox box) {
        boolean fixed = box.layer.isFixed();
        for (WalkBox cur = box.paintParent(); cur != null; cur = cur.paintParent()) {
            // 包含ブロックを作るかは当たり判定と同じ規則（ClipScope#containsOof。BX-313D。値はスタイルの事実 StyleFacts#containsFixed。BX-325 ④）
            if (ClipScope.containsOof(cur.layer, fixed)) return cur;
        }
        return null;
    }

    /**
     * 箱の命令の原点にする祖先の節: 親の錨の持ち主（箱の錨ならその箱、中身の節ならスクロールするコンテナ）。親の錨が無ければ null（絶対座標）。
     * 親の錨は自分の錨を出す最も近い祖先だが、インラインの箱は中のブロック・float・負の z-index の子孫より後に描くので、その段ではインラインを
     * 飛ばした外側の錨になる（{@link SceneTraversal}。以前は塗る祖先を上へたどって錨を出す最初の箱を原点にしていて、まだ描いていない
     * インラインの箱を親に指し、中のブロックを画面の原点から描いた。BX-309 ⑥）。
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
    static float[] scrollsAsOneNode(WalkBox box, Set<HtmlNode> followedScrollers, List<WalkBox> stickies) {
        if (!mayScrollAsOneNode(box, followedScrollers)) return null;
        if (hasUnscrollableDescendant(box, box, false, stickies)) return null;
        if (stickies.isEmpty()) return NO_STICKIES;
        float[] out = new float[stickies.size() * STICKY_WORDS];
        for (int i = 0, n = stickies.size(); i < n; i++) {
            WalkBox s = stickies.get(i);
            float[] p = boxHasOwnNode(s) ? stickyScrollParams(s, box) : null;
            if (p == null) return null;
            System.arraycopy(p, 0, out, i * STICKY_WORDS, 6);
            out[i * STICKY_WORDS + 6] = s.stickyDy();
            if (Float.compare(stickyDyAt(out, i, 0f), s.stickyDy()) != 0) return null;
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

    /**
     * 中身を 1 つの節にまとめたブロックのコンテナ {@code box} の、流れの段（ブロック・float・インライン）に分かれる中身を、ブロックの段でまとめて
     * 描くか（BX-313K。値は層割りの中身の層の候補と同じ {@link ScrollLayering#flowsAsOne}。間に描かれる流れの箱がコンテナの切り取りに重ならない
     * ので、まとめても絵は同じ）。1 度の走査で 1 度だけ求める。
     */
    static boolean flowsAsOne(WalkBox box) {
        if (box.flowsAsOne == 0) {
            boolean yes = false;
            if (box.content != null && ScrollLayering.flowKids(box.layer)) {
                int n = 0;
                for (WalkBox b = box; b != null; b = b.paintParent()) n++;
                SceneLayer[] path = new SceneLayer[n];
                float[] cx = new float[n], cy = new float[n];
                int k = n;
                for (WalkBox b = box; b != null; b = b.paintParent()) {
                    path[--k] = b.layer;
                    cx[k] = b.chunkX();
                    cy[k] = b.chunkY();
                }
                yes = ScrollLayering.flowsAsOne(path, cx, cy, n);
            }
            box.flowsAsOne = (byte) (yes ? 1 : 2);
        }
        return box.flowsAsOne == 1;
    }

    /**
     * 中身を 1 つの節にまとめる候補か（子孫を見ない前提の条件だけ。実際にスクロールするコンテナだけ。{@link #scrollsNow}）。節の鍵の無い箱は
     * まとめない（中身の節の鍵の無い錨はビューポートの中身。{@link ScrollLayering#contentKey}）。DOM の節の無い箱（疑似要素）は、スクロール量を
     * 持てないので候補にしない（BX-399B・不具合 39）。ビューポート（文書の根の箱。BX-356 ④）は中身を
     * 層にできるときだけ（{@link ScrollLayering#eligible}。値で決まり、子孫を見る判定も含む: {@link SceneTraversal} は子孫をたどらない）。
     */
    static boolean mayScrollAsOneNode(WalkBox box, Set<HtmlNode> followedScrollers) {
        if (box.node == null || box.layer.anonymous() || box.w() <= 0 || box.h() <= 0 || !box.isScrollContainer()) return false;
        if (!scrollsNow(box) || followedScrollers.contains(box.node) || box.layer.passesOof()) return false;
        if (box.def.role() == ElementRole.DOCUMENT) return ScrollLayering.eligible(box.layer); // html・body は他の箱と同じ
        return box.motionKey() != 0;
    }

    /**
     * 実際にスクロールするコンテナか（BX-235B。計画書 §1.4 の 13・決定 Y）: どちらかの軸にスクロールの範囲（中身の到達範囲が箱より大きい）があり、
     * その軸を利用者がスクロールできる（{@code overflow: scroll / auto}）か、今その軸にスクロールしている（スクリプトで動かした
     * {@code overflow: hidden}）。切り抜くだけのコンテナ（範囲が無い・{@code hidden} / {@code clip} で動いていない）は、保持層の候補にも、中身を
     * 1 つの節にまとめる対象にもしない（今のスクロール量で組むので、どちらでも描く画素は同じ）。
     */
    static boolean scrollsNow(WalkBox box) {
        SceneLayer l = box.layer;
        boolean y = l.scrollHeight() > l.h && ((l.flags & SceneLayer.FLAG_USER_SCROLLS_Y) != 0 || box.actualScrollY() != 0f);
        return y || (l.scrollWidth() > l.w && ((l.flags & SceneLayer.FLAG_USER_SCROLLS_X) != 0 || box.actualScrollX() != 0f));
    }

    static float[] stickyScrollParams(WalkBox box, WalkBox port) {
        WalkBox parent = box.paintParent();
        if (box.layer.sticky() == null || parent == null) return null;
        WalkBox near = parent;
        while (near != null && !near.isScrollContainer()) near = near.paintParent();
        if (near != port) return null;
        if (!box.layer.sticky().isTopOnly()) return null;
        float portY = port.y() + port.bT();
        float portH = Math.max(0f, port.h() - port.bT() - port.bB());
        float limit = portY + box.layer.sticky().topPx(portH);
        float cbBottom = parent.y() + parent.h() - parent.bB() - parent.layer.pB();
        return new float[]{limit, cbBottom, box.y() - box.stickyDy(), box.h(), box.layer.mB(), parent != port ? 1f : 0f};
    }

    /** 配置された子孫を持つ部分木の印（スタッキングコンテキスト・配置の段）。 */
    private static final int UNSCROLLABLE_HINT = SceneLayer.LAYER_NEG | SceneLayer.LAYER_POS0 | SceneLayer.LAYER_POSZ | SceneLayer.LAYER_HOIST;

    static boolean hasUnscrollableDescendant(WalkBox container, WalkBox box, boolean underSticky, List<WalkBox> stickies) {
        for (WalkBox child : box.childrenMarked(UNSCROLLABLE_HINT)) {
            if (child.displayNone()) continue;
            // 配置された子孫・sticky・content-visibility: auto（どちらも包含矩形が動く層の印）を持たない部分木には、まとめられない子孫が無い
            if ((child.layer.propagatedLayers() & UNSCROLLABLE_HINT) == 0 && !child.layer.hasDynamicBounds()
                    && !child.def.paintsValue()) continue;
            if (child.layer.isFixed() || child.layer.contentVisibilityAuto()) return true;
            if (child.layer.sticky() != null) {
                if (underSticky || stickyScrollParams(child, container) == null) return true;
                stickies.add(child);
                if (hasUnscrollableDescendant(container, child, true, stickies)) return true;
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
            if (hasUnscrollableDescendant(container, child, underSticky, stickies)) return true;
        }
        return false;
    }

    static ClipRect computeChildClipRect(WalkBox box, ClipRect parentClip) {
        ElementRole role = box.def.role();
        // ビューポート（文書の根の箱）の切り抜きは描画先の縁と同じなので作らない。html・body は他の箱と同じ（伝えた要素の使用値は visible。BX-356）
        if (role == ElementRole.DOCUMENT || role == ElementRole.TEXT) return parentClip;
        boolean clipX = box.layer.clipsX(), clipY = box.layer.clipsY();
        if (!clipX && !clipY) return parentClip;
        float minX = clipX ? box.x() + box.bL() : -UNCLIPPED;
        float minY = clipY ? box.y() + box.bT() : -UNCLIPPED;
        float maxX = clipX ? box.x() + box.w() - box.bR() : UNCLIPPED;
        float maxY = clipY ? box.y() + box.h() - box.bB() : UNCLIPPED;
        float rx0 = 0f, rx1 = 0f, rx2 = 0f, rx3 = 0f, ry0 = 0f, ry1 = 0f, ry2 = 0f, ry3 = 0f;
        boolean elliptical = false;
        if (clipX && clipY && box.layer.corners() != null) { // 内側の角丸はシーンが読んだ角丸から（当たり判定と同じ式。BX-322 ⑥）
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
        return narrowed(box, parentClip, clipX, clipY, minX, minY, maxX, maxY, rx0, rx1, rx2, rx3, ry0, ry1, ry2, ry3, elliptical);
    }

    /** 切り抜きの列 {@code outer}（null 可）に、箱 {@code box} の節が持つ矩形（{@code clipX}・{@code clipY} は切る軸）を足す。 */
    private static ClipRect narrowed(WalkBox box, ClipRect outer, boolean clipX, boolean clipY, float minX, float minY, float maxX, float maxY,
                                     float rx0, float rx1, float rx2, float rx3, float ry0, float ry1, float ry2, float ry3, boolean elliptical) {
        int ox = boxHasOwnNode(box) && clipX ? Math.round(box.x()) : 0;
        int oy = boxHasOwnNode(box) && clipY ? Math.round(box.y()) : 0;
        float[] chainOwn = elliptical
                ? new float[]{minX - ox, minY - oy, maxX - ox, maxY - oy, rx0, rx1, rx2, rx3, ry0, ry1, ry2, ry3}
                : new float[]{minX - ox, minY - oy, maxX - ox, maxY - oy, rx0, rx1, rx2, rx3};
        return BoxDecorations.intersectClipRect(outer, minX, minY, maxX, maxY, rx0, rx1, rx2, rx3, ry0, ry1, ry2, ry3,
                elliptical, 0L, ClipRect.appendChain(outer, chainOwn, PaintSupport.partKey(box.paintHandle(), box.key(), PaintKeys.PART_NODE)));
    }

    static LayerSpec layerSpecFor(WalkBox box) {
        LayerEffects fx = box.layer.effects();
        if (fx == null) return null;
        boolean rel = boxHasOwnNode(box);
        float lx = rel ? box.x() - Math.round(box.x()) : box.x();
        float ly = rel ? box.y() - Math.round(box.y()) : box.y();
        // 切り抜きの図形と背景のフィルターの形は、シーンが箱の左上を原点に 1 度だけ読んだもの（SceneLayerProps）を描く位置へずらす（BX-322 ④。
        // 以前は毎フレーム clip-path の値の文字列を読み直した）
        ClipShape clip = box.layer.clip() != null && !box.layer.cutsRect() ? translated(box.layer.clip(), lx, ly) : null;
        List<FilterOp> backdrop = fx.backdropFilters();
        ClipShape backdropShape = !backdrop.isEmpty() && fx.backdropShape() != null ? translated(fx.backdropShape(), lx, ly) : null;
        return new LayerSpec(fx.opacity(), fx.filters(), fx.blendMode(), fx.isolate(), clip,
                fx.masked() ? LayerSpec.MASK_WANTED : LayerSpec.MASK_NONE, fx.luminanceMask(), fx.maskComposites(), null, backdrop, backdropShape);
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
        addMovingNode(elements, part, box, meta == null ? RenderMeta.EMPTY : movingNodeMeta);
    }

    private static void addMovingNode(OpList elements, int part, WalkBox box, RenderMeta baseMeta) {
        ItemProps events = new ItemProps();
        int nodeHandle = box.paintHandle();
        String owner = box.key().isEmpty() ? null : box.key();
        events.parentId(owner, nodeHandle > 0 ? PaintKeys.nodeKeyOf(nodeHandle) : 0L);
        addElement(elements, ElementType.NODE, box.x(), box.y(), box.w(), box.h(), "", 0, 0, events,
                0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, baseMeta, PaintParts.keyOf(nodeHandle, owner, part));
    }

    private static final RenderMeta MOVING_NODE_META = new RenderMeta(null, null, null, 12.0f, 0.5f, 0.5f);
    private static final io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.Corners SCROLLBAR_CORNERS =
            new io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.Corners(2, 2, 2, 2);

    /**
     * 中身の節の命令（{@code scratch} は原点からの座標で集める）。節のクリップはコンテナの子のクリップ {@code clip}（中身の保つ層を重ねるときに
     * 掛ける切り取り。BX-313F。節は描かないので、ほかには効かない）。
     */
    static void contentNodeOps(OpList scratch, WalkBox box, ClipRect clip) {
        scratch.beginFinal();
        if (boxHasOwnNode(box)) scratch.setOrigin(Math.round(box.x()), Math.round(box.y()));
        addMovingNode(scratch, PaintKeys.PART_SCROLL_CONTENT, box, clip == null ? MOVING_NODE_META : new RenderMeta(clip, null, null, 12.0f, 0.5f, 0.5f));
    }

    /**
     * 枠線を重ねる表の辺の片（{@link SceneLayer#tableBorders}。BX-310 ④）を {@code scratch} へ出す。{@code near} のビューポートの近くの帯だけを描く。
     * 片の鍵は表の節の枠線の片の番号（通し番号。領域を越えると折り返す）。出したら true。
     */
    static boolean tableBorderOps(OpList scratch, WalkBox box, ClipRect clipRect, io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollTree near) {
        io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.CollapsedBorders tb = box.layer.tableBorders();
        if (tb == null) return false;
        scratch.beginFinal();
        if (boxHasOwnNode(box)) scratch.setOrigin(Math.round(box.x()), Math.round(box.y()));
        float ox = box.x(), oy = box.y();
        int nodeHandle = box.paintHandle();
        String ownerId = box.key();
        ItemProps events = new ItemProps();
        events.parentId(ownerId, nodeHandle > 0 ? PaintKeys.nodeKeyOf(nodeHandle) : 0L);
        RenderMeta meta = new RenderMeta(clipRect, null, null, 12.0f, 0.5f, 0.5f);
        BoxDecorations.Side[] sides = BoxDecorations.Side.values();
        int[] piece = {0};
        for (int b = 0, nb = tb.bandCount(); b < nb; b++) {
            if (tb.bound(b, 2) <= 0 || !near.nearViewport(ox + tb.bound(b, 0), oy + tb.bound(b, 1), tb.bound(b, 2), tb.bound(b, 3))) continue;
            tb.forEachPiece(b, (x, y, w, h, style, color, side) -> {
                for (BoxDecorations.Segment seg : BoxDecorations.sideSegments(style, sides[side], ox + x, oy + y, w, h, 0, 0)) {
                    int radius = seg.round() ? Math.round(Math.min(seg.w(), seg.h()) / 2f) : 0;
                    RenderMeta m = radius > 0 ? new RenderMeta(clipRect, new io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.Corners(radius, radius,
                            radius, radius), null, 12.0f, 0.5f, 0.5f) : meta;
                    addElement(scratch, ElementType.RECT, seg.x(), seg.y(), seg.w(), seg.h(), "", 0,
                            BoxDecorations.shade(color, seg.shade()), events, radius, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, m,
                            PaintParts.keyOf(nodeHandle, ownerId, PaintParts.borderSide(piece[0] & 3, piece[0] >> 2)));
                    piece[0]++;
                }
            });
        }
        return piece[0] > 0;
    }

    /**
     * スクロールバー（溝とつまみ）の命令を {@code scratch} へ集める（原点からの座標）。中身を 1 つの節にまとめたコンテナ（{@code content} が非 null）の
     * つまみは、つまみの節の下に置き、今のスクロール量での移動を中身に書く（{@link SceneTraversal.Content#thumbMove}）。描くものが無ければ偽。
     */
    static boolean scrollbarOps(OpList scratch, WalkBox box, ClipRect clipRect, SceneTraversal.Content content) {
        if (box.layer.hidesScrollbars()) return false;
        scratch.beginFinal();
        if (boxHasOwnNode(box)) scratch.setOrigin(Math.round(box.x()), Math.round(box.y()));
        int nodeHandle = box.paintHandle();
        String ownerId = box.key();
        ItemProps sbEvents = new ItemProps();
        sbEvents.parentId(ownerId, nodeHandle > 0 ? PaintKeys.nodeKeyOf(nodeHandle) : 0L);
        RenderMeta sbMeta = new RenderMeta(clipRect, SCROLLBAR_CORNERS, null, 12.0f, 0.5f, 0.5f);
        ScrollBar v = ScrollBar.vertical(box.layer, box.x(), box.y(), box.scrollUsedY());
        if (v != null) {
            addElement(scratch, ElementType.RECT, v.x(), v.y(), v.w(), v.h(), "", 0, 0x33000000,
                    sbEvents, 2, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, sbMeta,
                    PaintParts.keyOf(nodeHandle, ownerId, PaintKeys.PART_SCROLLBAR_TRACK_V));
            ItemProps thumbEvents = sbEvents;
            RenderMeta thumbMeta = sbMeta;
            if (content != null) {
                content.thumbVId = PaintParts.idOf(ownerId, PaintKeys.PART_SCROLLBAR_NODE_V);
                content.ky = v.perScroll();
                content.travelY = Math.max(0f, v.h() - v.size());
                content.fy0 = v.thumb() - Math.round(v.thumb());
                addMovingNode(scratch, PaintKeys.PART_SCROLLBAR_NODE_V, box, sbMeta, MOVING_NODE_META);
                thumbEvents = new ItemProps();
                thumbEvents.parentId(content.thumbVId, PaintParts.keyOf(nodeHandle, ownerId, PaintKeys.PART_SCROLLBAR_NODE_V));
                thumbMeta = new RenderMeta(clipRect, SCROLLBAR_CORNERS, null, 12.0f, 0.5f, 0.5f);
            }
            addElement(scratch, ElementType.RECT, v.x(), v.thumb(), v.w(), v.size(), "", 0, 0x88CCCCCC,
                    thumbEvents, 2, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, thumbMeta,
                    PaintParts.keyOf(nodeHandle, ownerId, PaintKeys.PART_SCROLLBAR_V));
        }
        ScrollBar h = ScrollBar.horizontal(box.layer, box.x(), box.y(), box.scrollUsedX());
        if (h != null) {
            addElement(scratch, ElementType.RECT, h.x(), h.y(), h.w(), h.h(), "", 0, 0x33000000,
                    sbEvents, 2, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, sbMeta,
                    PaintParts.keyOf(nodeHandle, ownerId, PaintKeys.PART_SCROLLBAR_TRACK_H));
            ItemProps thumbEvents = sbEvents;
            RenderMeta thumbMeta = sbMeta;
            if (content != null) {
                content.thumbHId = PaintParts.idOf(ownerId, PaintKeys.PART_SCROLLBAR_NODE_H);
                content.kx = h.perScroll();
                content.travelX = Math.max(0f, h.w() - h.size());
                content.fx0 = h.thumb() - Math.round(h.thumb());
                addMovingNode(scratch, PaintKeys.PART_SCROLLBAR_NODE_H, box, sbMeta, MOVING_NODE_META);
                thumbEvents = new ItemProps();
                thumbEvents.parentId(content.thumbHId, PaintParts.keyOf(nodeHandle, ownerId, PaintKeys.PART_SCROLLBAR_NODE_H));
                thumbMeta = new RenderMeta(clipRect, SCROLLBAR_CORNERS, null, 12.0f, 0.5f, 0.5f);
            }
            addElement(scratch, ElementType.RECT, h.thumb(), h.y(), h.size(), h.h(), "", 0, 0x88CCCCCC,
                    thumbEvents, 2, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, thumbMeta,
                    PaintParts.keyOf(nodeHandle, ownerId, PaintKeys.PART_SCROLLBAR_H));
        }
        return true;
    }

    /**
     * 子 {@code child} のクリップ（{@link ClipScope#of}）: 流れの子は流れのクリップ、絶対配置の子は包含ブロックの子のクリップ（包含ブロックが無ければ
     * null）、Top Layer の子は null（祖先の切り抜きを受けない）。古い {@code clip} を持つ子は、自分と子孫を切る矩形を足す（BX-323B の 5）。
     */
    static ClipRect clipForChild(WalkBox child, ClipRect flowClip) {
        ClipRect given = inheritedClip(child, flowClip);
        if (!child.layer.cutsRect()) return given;
        float[] d = child.layer.clip().data(); // 箱の左上からの辺（ClipPath#parseClip）
        float x = child.x(), y = child.y();
        return narrowed(child, given, true, true, x + d[0], y + d[1], x + d[2], y + d[3], 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, false);
    }

    private static ClipRect inheritedClip(WalkBox child, ClipRect flowClip) {
        ClipScope.Source from = ClipScope.of(child.layer); // 出どころは当たり判定と同じ規則（BX-313D）
        if (from == ClipScope.Source.FLOW) return flowClip;
        if (from == ClipScope.Source.VIEWPORT) return null;
        WalkBox cb = containingBlock(child);
        if (cb == null) return null;
        return cb.childCtx != null ? cb.childCtx.clip() : flowClip;
    }
}
