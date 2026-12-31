package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import io.github.bulixengine.core.l3_layout.scroll_and_viewport.ScrollOffsets;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.OofBase;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.OofBases;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StackingKind;
import org.jetbrains.annotations.Nullable;

/**
 * スクロールの木（{@link PropertyTrees} の 1 本。BX-279。計画書 §2.4・§3.5a）。
 *
 * <p><b>節と形</b>: 節は根（ビューポート）とスクロールコンテナの層（{@link SceneLayer#isScrollContainer}）。木の形はシーンの層の親子がそのまま表し、
 * 節の番号の表は持たない（層は前のシーンのものを {@code ==} で使い回すので、形を写した表は作らない）。{@code position: sticky}
 * （{@code StickyConstraint}）とスクロールに追従するアンカー（{@code AnchorScroll}）は、最も近いスクロールの節の値で決まる位置のずれとして、この木が解く。</p>
 *
 * <p><b>値</b>: フレームのスクロール量の写し（{@link ScrollOffsets}）とビューポートの大きさ（根の節のポート）。不変の値で、スクロールしたフレームは
 * シーンを作り直さずにこの値だけを替える。減速して動いている最中の箱があれば、その曲線（{@link ScrollMotion}）も持ち、描画の側は自分の時刻の量の木を
 * {@link #at} で引く（BX-371 ①）。</p>
 *
 * <p><b>層を置く式はここだけ</b>（{@link #place}）: 走査器・当たり判定・CSSOM の問い・描き直す範囲は、親から受けた「子の枠」（原点と最も近いポート。
 * {@link #childOriginX}・{@link #childPortX} ほか）と子の層から、この式で位置を求める。以前は同じ式を 5 か所が別々に持ち、子の一覧の問いだけが
 * sticky をビューポートで近似していた。</p>
 */
public final class ScrollTree {
    /** {@code content-visibility: auto} の箱を関連範囲とみなすビューポートの外の余白（CSS px）。 */
    public static final float CONTENT_VISIBILITY_MARGIN = 640f;

    private final ScrollOffsets offsets;
    /** 動いている最中のスクロール（無ければ null）。時刻を替えた木も、確定した木と同じ実体を持つ。 */
    @Nullable
    private final ScrollMotion motion;
    /** 根の節のポート（ビューポート）の大きさ。 */
    public final float viewportW, viewportH;

    ScrollTree(ScrollOffsets offsets, @Nullable ScrollMotion motion, float viewportW, float viewportH) {
        this.offsets = offsets != null ? offsets : ScrollOffsets.EMPTY;
        this.motion = motion;
        this.viewportW = viewportW;
        this.viewportH = viewportH;
    }

    /** 節の値（スクロール量の不変の写し）。 */
    public ScrollOffsets offsets() {
        return offsets;
    }

    /** 時刻 {@code ms} の量の木（動いている箱が無い・量が同じならこの木）。 */
    ScrollTree at(double ms) {
        if (motion == null) return this;
        ScrollOffsets now = motion.at(ms);
        return now == offsets ? this : new ScrollTree(now, motion, viewportW, viewportH);
    }

    /** 時刻 {@code ms} に、減速して動いている箱があるか。 */
    public boolean activeAt(double ms) {
        return motion != null && motion.activeAt(ms);
    }

    /** {@code committed} か、それの時刻を替えた木か。 */
    public boolean isOf(ScrollTree committed) {
        return this == committed || motion != null && motion == committed.motion;
    }

    /** 層 {@code scroller} の節のスクロール量（節でない層・節の無い層は 0）。 */
    public float scrollX(SceneLayer scroller) {
        return scroller != null && scroller.node() != null ? offsets.getScrollX(scroller.node()) : 0f;
    }

    public float scrollY(SceneLayer scroller) {
        return scroller != null && scroller.node() != null ? offsets.getScrollY(scroller.node()) : 0f;
    }

    // ---- 子の枠（原点と最も近いポート） ----

    /**
     * 層 {@code layer}（位置 {@code lx}）の子の並びの原点の x: 原点の層なら自分の位置から今のスクロール量を引いた所、そうでなければ（行の中の層は
     * 座標の原点でない）自分の座標の原点 {@code inherited}。子の座標の原点は、これに子を含むチャンクの位置を足した所（塊ごとに組んだ行の中の層も、
     * 塊の位置だけを替えて使い回せる。BX-369）。
     */
    public float childOriginX(SceneLayer layer, float lx, float inherited) {
        return childOrigin(layer, lx, inherited, scrollX(layer));
    }

    public float childOriginY(SceneLayer layer, float ly, float inherited) {
        return childOrigin(layer, ly, inherited, scrollY(layer));
    }

    /** {@link #childOriginX} の、引くスクロール量 {@code used} を渡す版（中身をスクロール 0 で組む走査器は 0 を渡す）。 */
    public static float childOrigin(SceneLayer layer, float l, float inherited, float used) {
        if (!layer.isOrigin()) return inherited;
        return layer.isScrollContainer() ? l - used : l;
    }

    /** 層 {@code layer}（位置 {@code lx}）の子が sticky を貼り付けるポートの左端: スクロールの節ならその内側、そうでなければ親から受けた値。 */
    public static float childPortX(SceneLayer layer, float lx, float inherited) {
        return layer.isScrollContainer() ? lx + layer.bL() : inherited;
    }

    public static float childPortY(SceneLayer layer, float ly, float inherited) {
        return layer.isScrollContainer() ? ly + layer.bT() : inherited;
    }

    public static float childPortW(SceneLayer layer, float inherited) {
        return layer.isScrollContainer() ? Math.max(0f, layer.w - layer.bL() - layer.bR()) : inherited;
    }

    public static float childPortH(SceneLayer layer, float inherited) {
        return layer.isScrollContainer() ? Math.max(0f, layer.h - layer.bT() - layer.bB()) : inherited;
    }

    // ---- 層を置く ----

    /**
     * 子 {@code child}（親 {@code parent} の位置 {@code (px, py)} の子のチャンクの 1 つ、チャンクの位置 {@code (chunkX, chunkY)}）の今のフレームの
     * 絶対位置を {@code out3 = {x, y, stickyDy}} へ書く。{@code (originX, originY)} は親から受けた原点（{@link #childOriginX}）、
     * {@code port*} は最も近いポート（{@link #childPortX} ほか）。アンカーの追従のずれと sticky の貼り付きのずれ（包含ブロックは親の内容の箱）を足す。
     * 位置の基準を持つ通した流れの外の層（{@link OofBase}。BX-313C）は、{@code bases}（親から受けた祖先の基準の層の子の原点）の置いた層の原点から置く
     * （間の層のスクロールと sticky は掛からない）。包含ブロックがビューポート（文書の根の箱。位置は常に原点）の {@code position: fixed} の層は、
     * ビューポートのスクロールに従わない（ビューポートに直に置いた層は親の位置から、基準を持つ層は原点から置く。BX-356）。
     */
    public void place(SceneLayer parent, float px, float py, float originX, float originY,
                      float portX, float portY, float portW, float portH,
                      float chunkX, float chunkY, SceneLayer child, OofBases bases, float[] out3) {
        boolean pinned = child.isFixed() && parent.stackingKind() == StackingKind.ROOT; // 原点は親の位置（引いたスクロール量を戻す）
        float cx = (pinned ? px : originX) + chunkX + child.x;
        float cy = (pinned ? py : originY) + chunkY + child.y;
        float sdy = 0f;
        OofBase base = child.follow() != null ? child.follow().base() : null;
        OofBases at = base != null ? OofBases.find(bases, base) : null;
        if (at != null) {
            boolean viewport = child.isFixed() && base.placer().role == io.github.bulixengine.core.l2_document.box_tree.box_node.BoxRole.DOCUMENT;
            cx = (viewport ? 0f : at.ox()) + base.x();
            cy = (viewport ? 0f : at.oy()) + base.y();
        }
        if (child.follow() != null) {
            float[] d = SceneAnchorFollow.shift(child.follow(), offsets);
            cx += d[0];
            cy += d[1];
        }
        if (child.sticky() != null) {
            float[] stick = child.sticky().offset(cx, cy, child.w, child.h, portX, portY, portW, portH,
                    px + parent.bL() + parent.pL(), py + parent.bT() + parent.pT(),
                    px + parent.w - parent.bR() - parent.pR(), py + parent.h - parent.bB() - parent.pB());
            if (stick != null) {
                cx += stick[0];
                cy += stick[1];
                sdy = stick[1];
            }
        }
        out3[0] = cx;
        out3[1] = cy;
        out3[2] = sdy;
    }

    /** {@code content-visibility: auto} の箱がビューポートの関連範囲にかかるか。 */
    public boolean nearViewport(float absX, float absY, float w, float h) {
        float m = CONTENT_VISIBILITY_MARGIN;
        return absX + Math.max(0f, w) >= -m && absX <= viewportW + m
                && absY + Math.max(0f, h) >= -m && absY <= viewportH + m;
    }
}
