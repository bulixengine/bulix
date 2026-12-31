package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipRect;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.OofBases;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.Transform2D;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollTree;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StackingKind;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.ViewportContent;

import java.util.ArrayList;
import java.util.List;

/**
 * 走査（{@link SceneTraversal}）が層をたどる間の、1 つの層の文脈（BX-206B。計画書 §3.4。以前の一時アダプタの親つきの箱 {@code SceneAdapterBox}
 * と子の文脈を置き換えた）: 層・親・組む位置・子を描く範囲（カリング）・中身をスクロール 0 で組むか・子のクリップと親の錨・自分の錨。
 * 1 回の走査の間だけ作り、フレームをまたいで持たない。
 *
 * <p><b>座標</b>: 組む位置は絶対座標。中身を 1 つの節にまとめたスクロールコンテナ（{@link #unscrolled}）の中は、スクロール 0 の位置で組み、
 * 今のスクロール量は中身の節の移動として描くときに足す。コンテナが中身をまとめるかは、走査がそのコンテナに入るとき（{@link SceneTraversal}）に
 * 決め、決めが変われば作った子を捨てて組み直す（以前の、組んでから組み直す試行の輪を置き換えた）。</p>
 */
final class WalkBox implements SceneTraversal.AnchorSlot {
    final SceneLayer layer;
    /** 層の DOM の節（生成した箱の層は null。{@link SceneLayer#node}）。 */
    final HtmlNode node;
    /** 層の要素の定義（{@link SceneLayer#def}。BX-323C）。 */
    final ElementDefinition def;
    private final WalkBox parent;
    private final float x, y;
    private final PropertyTrees dynamic;
    private final float stickyDy;
    /** 補間でカリングから外す範囲（走査ごとに 1 つ）。 */
    private final WalkMotion motion;
    /** 置く式（{@link ScrollTree#place}）の出力（1 回の走査で根から共有する。読んですぐ写す）。 */
    private final float[] out3;
    /** 親から受けた子を描く範囲（組む座標の矩形 {@code {x0, y0, x1, y1}} を 1 つ以上。null ならカリングしない。{@link #kidCull}）。 */
    private float[] cullBase;
    /**
     * 親から受けた描く範囲（{@link #cullTo} で替える前）。ビューポートに置いた fixed の根の子（{@link ViewportContent#pinned}）は、中身の層の
     * 範囲ではなく根の段の範囲で、スクロールに依らない位置で見る（BX-356 ④）。
     */
    private final float[] stageCull;
    /** スクロールの窓の外の組んでいないチャンクを、その場で組んでたどるか（文書の全部を読む読み手。{@link SceneTraversal#readUnbuilt}。BX-271）。 */
    private boolean readUnbuilt;
    /** 中身をスクロール 0 で組むか（中身を 1 つの節にまとめたスクロールコンテナ）。 */
    private boolean unscrolled;
    private List<WalkBox> kids;
    /** 自分を含む親のチャンクのずれ（{@link SceneChildren#chunkX}。根は 0。中身を続けて描くかの道。{@link WalkSupport#flowsAsOne}）。 */
    private float chunkX, chunkY;

    // ---- 走査が書く（1 回の走査の間だけ） ----
    /** 流れの段に分かれる中身を続けて描くか（0 はまだ求めていない、1 は描く、2 は描かない。{@link WalkSupport#flowsAsOne}。BX-313K）。 */
    byte flowsAsOne;
    /** 子の文脈（子のクリップ・子の親の錨の ID と錨。{@link SceneTraversal#enterChildren} で 1 度だけ作る）。 */
    SceneTraversal.Ctx childCtx;
    /** 中身を 1 つの節にまとめたときの中身（無ければ null）。 */
    SceneTraversal.Content content;
    /** 層の指定（効果・マスク。{@link SceneTraversal#layerOf}。まだ求めていなければ {@link #specDone} が偽）。 */
    LayerSpec spec;
    boolean specDone;
    /** マスクを持つのに、どの層も描かない（読めない画像・{@code <mask>} でない参照。何も通さないので箱と子孫を描かない。BX-323B ②）。 */
    boolean maskedOut;
    /** 自分の錨（まだ組んでいなければ null）と、描く前に先に組んだか（{@code ::backdrop} の親。描くときに使う）。 */
    private WalkAnchor anchor;
    private boolean anchorEarly;

    /** 層の補間の鍵（{@link SceneLayer#motionKey}）。 */
    int motionKey() {
        return layer.motionKey();
    }

    /** 層の鍵（{@link SceneLayer#key()}。生成した箱は持ち主の鍵と種類から決めた ID）。 */
    String key() {
        return layer.key();
    }

    /** 層の節の描く番号（{@link SceneLayer#paintHandle}。生成した箱は 0 で、鍵は {@link #key()} の文字列から導く）。 */
    int paintHandle() {
        return layer.paintHandle();
    }

    /** 中身を 1 つの節にまとめたスクロールコンテナの中身の節の ID（{@link #key()} に {@code _scrollc}。BX-323D: 以前は節が覚えた文字列を読んだ）。 */
    String scrollContentKey() {
        return key().concat(SceneWalker.SCROLL_CONTENT_SUFFIX);
    }

    private WalkBox(SceneLayer layer, WalkBox parent, float x, float y, PropertyTrees dynamic, float stickyDy, float[] cullBase,
                    WalkMotion motion, float[] out3) {
        this.layer = layer;
        this.node = layer.node();
        this.def = layer.def();
        this.parent = parent;
        this.x = x;
        this.y = y;
        this.dynamic = dynamic;
        this.stickyDy = stickyDy;
        this.cullBase = cullBase;
        this.stageCull = cullBase;
        this.motion = motion;
        this.out3 = out3;
    }

    /**
     * 根の箱。{@code cull} は描く範囲（ビューポートの座標の矩形 {@code {x0, y0, x1, y1}} を 1 つ以上。どれかと交わる所を描く。null ならカリング
     * しない）。{@code motion} は補間でカリングから外す範囲。
     */
    static WalkBox root(SceneLayer root, PropertyTrees dynamic, float[] cull, WalkMotion motion, boolean readUnbuilt) {
        PropertyTrees dyn = dynamic != null ? dynamic : PropertyTrees.of(null, root.w, root.h);
        WalkMotion m = motion != null ? motion : WalkMotion.NONE;
        WalkBox b = new WalkBox(root, null, 0f, 0f, dyn, 0f, cull, m, new float[3]);
        b.readUnbuilt = readUnbuilt;
        return b;
    }

    @Override
    public WalkAnchor anchor() { return anchor; }

    /** 自分の錨を組んだ（{@code early} なら描く前に先に組んだ）。 */
    void setAnchor(WalkAnchor a, boolean early) {
        this.anchor = a;
        a.many = layer.paintsMany();
        a.pastesBackdrop = layer.hasSelf();
        a.refW = Transform2D.refW(layer);
        a.refH = Transform2D.refH(layer);
        this.anchorEarly = early;
    }

    /** 先に組んだまま描いていない錨を受け取る（無ければ null）。 */
    WalkAnchor takeEarlyAnchor() {
        if (!anchorEarly) return null;
        anchorEarly = false;
        return anchor;
    }

    // ---- スクロール 0 で組むか ----

    boolean unscrolled() { return unscrolled; }

    /** 中身をスクロール 0 で組むかを決める。決めが変われば作った子を捨てる（子の位置はこの決めで変わる）。 */
    void setUnscrolled(boolean on) {
        if (on == unscrolled) return;
        unscrolled = on;
        kids = null;
    }

    /**
     * 子を描く範囲を {@code r}（ビューポートの座標の矩形の列）にする（保つ層の中身は、描き直す範囲に絞った走査でも層の窓の全部を描く。BX-313F。
     * 以前は GPU の保持層のために範囲をビューポートへ戻した）。範囲が変われば作った子を捨てる（範囲は作るときに子へ渡す）。範囲の無い箱
     * （カリングしない）はそのまま。範囲は箱の組む座標へ写す: 中身をスクロール 0 で組む祖先のコンテナの中では、組む座標はビューポートの座標より
     * その祖先の今のスクロール量だけずれている（BX-313K。以前はずらさず、スクロールした外のコンテナの中の中身の層が窓をずらした帯を飛ばした）。
     */
    void cullTo(float[] r) {
        if (cullBase == null) return;
        float dx = 0f, dy = 0f;
        for (WalkBox p = parent; p != null; p = p.parent) {
            if (!p.unscrolled) continue;
            dx += p.actualScrollX();
            dy += p.actualScrollY();
        }
        float[] s = r;
        if (dx != 0f || dy != 0f) {
            s = r.clone();
            for (int o = 0; o + 3 < s.length; o += 4) {
                s[o] += dx;
                s[o + 1] += dy;
                s[o + 2] += dx;
                s[o + 3] += dy;
            }
        }
        if (java.util.Arrays.equals(cullBase, s)) return;
        cullBase = s == r ? r.clone() : s; // 渡された配列は呼び手が使い回す（WalkPoses#viewOf）
        kids = null;
    }

    /** 子を組むときに引くスクロール量（スクロール 0 で組むなら 0）。 */
    float scrollUsedX() { return unscrolled ? 0f : actualScrollX(); }

    float scrollUsedY() { return unscrolled ? 0f : actualScrollY(); }

    /** スクロール 0 で組むかに依らない今のスクロール量（スクロールの木の節の値）。 */
    float actualScrollX() { return dynamic.scroll.scrollX(layer); }

    float actualScrollY() { return dynamic.scroll.scrollY(layer); }

    /**
     * 子を描く範囲（子の組む座標）: 親から受けた範囲。中身をスクロール 0 で組むなら、描くときに今のスクロール量だけ戻すので、見える中身は組む座標で
     * （範囲 + 今のスクロール量）。範囲はポートで狭めない（スクロールの中身の保つ層は窓の全部を描く。{@link #cullTo}）。
     */
    private float[] kidCull() {
        float[] r = cullBase;
        if (r == null || !unscrolled) return r;
        float sx = actualScrollX(), sy = actualScrollY();
        float[] out = new float[r.length];
        for (int o = 0; o + 3 < r.length; o += 4) {
            out[o] = r[o] + sx;
            out[o + 1] = r[o + 1] + sy;
            out[o + 2] = r[o + 2] + sx;
            out[o + 3] = r[o + 3] + sy;
        }
        return out;
    }

    /** 矩形 {@code [x0, x1] × [y0, y1]} が描く範囲 {@code r}（矩形の列）のどれとも交わらないか。 */
    private static boolean outside(float[] r, float x0, float y0, float x1, float y1) {
        for (int o = 0; o + 3 < r.length; o += 4) {
            if (!(x1 < r[o] || x0 > r[o + 2] || y1 < r[o + 1] || y0 > r[o + 3])) return false;
        }
        return true;
    }

    /** 子 {@code c} が親から受ける範囲（変形・フィルター・補間・sticky・アンカー追従の下は、組む座標が描く位置を表さないのでカリングしない）。 */
    private float[] cullFor(SceneLayer c, float[] mine) {
        if (mine == null) return null;
        if (c.transform() != null || (c.effects() != null && !c.effects().filters().isEmpty()) || c.animates()
                || c.sticky() != null || c.follow() != null) return null;
        return mine;
    }

    /**
     * 子の層 {@code c} を、描く範囲に依らず今の位置に置いた箱（無ければ null）。キャンバスの背景の画像の基準にする根の要素を、走査がその箱へ
     * 下りる前に引く（BX-323B ②。描く範囲で根の要素の箱を飛ばしても、キャンバスの画像は全面に描く）。
     */
    WalkBox placedChild(SceneLayer c) {
        if (c == null) return null;
        SceneChildren sc = layer.children;
        for (int k = 0; k < sc.chunks.length; k++) {
            for (SceneLayer l : sc.chunks[k].layers) {
                if (l == c) return createChild(c, sc.chunkX[k], sc.chunkY[k], null);
            }
        }
        return null;
    }

    private WalkBox createChild(SceneLayer c, float chunkOx, float chunkOy, float[] mine) {
        WalkBox k = placeChild(c, chunkOx, chunkOy, mine);
        k.readUnbuilt = readUnbuilt;
        k.chunkX = chunkOx;
        k.chunkY = chunkOy;
        return k;
    }

    /**
     * 子 {@code c} を置く（式は {@link ScrollTree#place}。原点はスクロール 0 で組むコンテナならスクロール量を引かない。ポートは sticky の子だけが読むので、
     * そのときだけ祖先をたどって求める）。
     */
    private WalkBox placeChild(SceneLayer c, float chunkOx, float chunkOy, float[] mine) {
        float ox = childOriginX(), oy = childOriginY();
        float portX = 0f, portY = 0f, portW = dynamic.viewportW(), portH = dynamic.viewportH();
        if (c.sticky() != null) {
            WalkBox port = this;
            while (port != null && !port.isScrollContainer()) port = port.parent;
            if (port != null) {
                portX = ScrollTree.childPortX(port.layer, port.x, portX);
                portY = ScrollTree.childPortY(port.layer, port.y, portY);
                portW = ScrollTree.childPortW(port.layer, portW);
                portH = ScrollTree.childPortH(port.layer, portH);
            }
        }
        OofBases kb = c.follow() != null && c.follow().basePlacer() != null ? baseFor(c.follow().basePlacer()) : null;
        dynamic.scroll.place(layer, x, y, ox, oy, portX, portY, portW, portH, chunkOx, chunkOy, c, kb, out3);
        return new WalkBox(c, this, out3[0], out3[1], dynamic, out3[2], cullFor(c, mine), motion, out3);
    }

    /** 自分の子を置く原点（スクロール 0 で組むコンテナならスクロール量を引かない）。 */
    private float childOriginX() {
        return layer.isOrigin() ? ScrollTree.childOrigin(layer, x, 0f, scrollUsedX()) : originX();
    }

    private float childOriginY() {
        return layer.isOrigin() ? ScrollTree.childOrigin(layer, y, 0f, scrollUsedY()) : originY();
    }

    /** 層の座標の原点（行の中の層の断片と命令の基準。{@link ScrollTree#childOriginX}）。 */
    float originX() { return parent != null ? parent.childOriginX() + chunkX : 0f; }

    float originY() { return parent != null ? parent.childOriginY() + chunkY : 0f; }

    /**
     * 位置の基準を置いた層 {@code placer} の子の原点（{@link OofBases}。BX-313C）: 祖先をたどって探す。基準を持つ層を置くときだけ呼ぶので、走査の箱は
     * 列を持たない（無ければ null）。
     */
    private OofBases baseFor(io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode placer) {
        for (WalkBox a = this; a != null; a = a.parent) {
            if (a.layer.placesOofAway() && a.layer.layoutBox() == placer) {
                return OofBases.enter(a.layer, a.childOriginX(), a.childOriginY(), null);
            }
        }
        return null;
    }

    /**
     * 描く子（描く順）。描く範囲があれば、原点の箱の子のうち包含矩形（塗る範囲）が範囲の外のチャンクを飛ばし、範囲にかかるチャンクの中でも
     * 包含矩形が範囲の外の層を 1 つずつ飛ばす（BX-322 ④。以前は 32 層のチャンクの単位で、範囲にかかるチャンクの層を全部開き、効果のグループの
     * 層を開いて閉じる仕事が残った）。包含矩形が描く位置を表さない層（{@code hasDynamicBounds}・アンカーに従う層）と、曲線を持つ節の層・その祖先
     * （{@link WalkMotion#moving}）は飛ばさない。
     */
    List<WalkBox> paintChildren() {
        if (kids == null) {
            float[] mine = kidCull();
            float[] r = layer.isOrigin() ? mine : null;
            float bx = x, by = y;
            if (r != null && isScrollContainer()) {
                bx -= scrollUsedX();
                by -= scrollUsedY();
            }
            SceneChildren sc = layer.children;
            // ビューポートに置いた fixed の子は、根の段の範囲で、スクロールを引かない位置で見る（BX-356 ④。根の子のチャンクは数が少ないので
            // チャンクの単位では飛ばさない）
            boolean pins = layer.stackingKind() == StackingKind.ROOT;
            List<WalkBox> out = new ArrayList<>(r == null ? sc.size : Math.min(sc.size, 64));
            for (int k = 0; k < sc.chunks.length; k++) {
                SceneChunk c = sc.chunks[k];
                float cx = sc.chunkX[k], cy = sc.chunkY[k];
                SceneLayer[] ls = c.layers;
                boolean read = readUnbuilt && c.isUnbuilt(); // 窓の外のチャンク: 描く範囲にかかるときだけ組む（BX-271）
                if (r != null && !pins && !c.hasDynamicBounds && (ls.length > 0 || read) && !motion.moving(c)
                        && outside(r, bx + cx + c.minX, by + cy + c.minY, bx + cx + c.maxX, by + cy + c.maxY)) {
                    continue;
                }
                if (read) ls = c.readLayers(true);
                for (int i = 0; i < ls.length; i++) {
                    SceneLayer l = ls[i];
                    boolean pinned = pins && ViewportContent.pinned(layer, layer, l);
                    float[] lr = pinned ? (layer.isOrigin() ? stageCull : null) : r;
                    float lx = pinned ? x : bx, ly = pinned ? y : by;
                    if (lr != null && !l.hasDynamicBounds() && l.follow() == null && !motion.moving(l)
                            && outside(lr, lx + cx + l.x + l.boundsMinX, ly + cy + l.y + l.boundsMinY,
                            lx + cx + l.x + l.boundsMaxX, ly + cy + l.y + l.boundsMaxY)) {
                        continue;
                    }
                    out.add(createChild(l, cx, cy, pinned ? stageCull : mine));
                }
            }
            kids = out;
        }
        return kids;
    }

    /**
     * 中身を 1 つの節にまとめられるかの判定が見る子（{@link WalkSupport#hasUnscrollableDescendant}）: 飛ばした子も含め、段の印 {@code mask} を
     * 持つ子・包含矩形が描く位置を表さない子・値の部品だけ（描く子は同じ実体を使い、飛ばした層の子のうちそれだけを作る。BX-322 ④。BX-313K で印の無い子を
     * 作らない: 以前は飛ばした子を全部作り、カードの格子のように子の多い箱では 1 フレームの費用が文書の大きさに比例した）。
     */
    List<WalkBox> childrenMarked(int mask) {
        List<WalkBox> p = paintChildren();
        float[] mine = null;
        boolean placed = false;
        SceneChildren sc = layer.children;
        List<WalkBox> out = new ArrayList<>();
        int j = 0;
        for (int k = 0; k < sc.chunks.length; k++) {
            float cx = sc.chunkX[k], cy = sc.chunkY[k];
            SceneChunk c = sc.chunks[k];
            SceneLayer[] ls = readUnbuilt ? c.readLayers(true) : c.layers;
            for (int i = 0; i < ls.length; i++) {
                SceneLayer l = ls[i];
                boolean painted = j < p.size() && p.get(j).layer == l;
                if ((l.propagatedLayers() & mask) == 0 && !l.hasDynamicBounds() && !l.def().paintsValue()) {
                    if (painted) j++;
                    continue;
                }
                if (painted) {
                    out.add(p.get(j++));
                    continue;
                }
                if (!placed) {
                    mine = kidCull();
                    placed = true;
                }
                out.add(createChild(l, cx, cy, mine));
            }
        }
        return out;
    }

    WalkBox paintParent() { return parent; }

    float chunkX() { return chunkX; }

    float chunkY() { return chunkY; }

    float x() { return x; }
    float y() { return y; }
    float w() { return layer.w; }
    float h() { return layer.h; }
    float bT() { return layer.bT(); }
    float bR() { return layer.bR(); }
    float bB() { return layer.bB(); }
    float bL() { return layer.bL(); }
    float stickyDy() { return stickyDy; }
    boolean isScrollContainer() { return layer.isScrollContainer(); }
    boolean isAbsolute() { return layer.isAbsolute(); }
    PropertyTrees properties() { return dynamic; }

    /** 表示しない箱か（{@code display: none}）。 */
    boolean displayNone() { return layer.displayNone(); }

    /** 子のクリップ（子の文脈を作っていなければ null）。 */
    ClipRect childClip() { return childCtx != null ? childCtx.clip() : null; }

    @Override
    public String toString() {
        return "WalkBox[" + layer.key() + " @" + x + "," + y + "]";
    }
}
