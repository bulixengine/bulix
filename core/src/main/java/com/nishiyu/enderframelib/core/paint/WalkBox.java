package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.scene.DynamicSceneState;
import com.nishiyu.enderframelib.core.paint.scene.SceneChildren;
import com.nishiyu.enderframelib.core.paint.scene.SceneChunk;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;

import java.util.ArrayList;
import java.util.List;

/**
 * 走査（{@link SceneTraversal}）が層をたどる間の、1 つの層の文脈（M3b-4.24b。計画書 §3.4。以前の一時アダプタの親つきの箱 {@code SceneAdapterBox}
 * と子の文脈を置き換えた）: 層・親・組む位置・子を描く範囲（カリング）・中身をスクロール 0 で組むか・子のクリップと親の錨・自分の錨。
 * 1 回の走査の間だけ作り、フレームをまたいで持たない。
 *
 * <p><b>座標</b>: 組む位置は絶対座標。中身を 1 つの節にまとめたスクロールコンテナ（{@link #unscrolled}）の中は、スクロール 0 の位置で組み、
 * 今のスクロール量は中身の節の移動として描くときに足す。コンテナが中身をまとめるかは、走査がそのコンテナに入るとき（{@link SceneTraversal}）に
 * 決め、決めが変われば作った子を捨てて組み直す（以前の、組んでから組み直す試行の輪を置き換えた）。</p>
 */
final class WalkBox implements SceneTraversal.AnchorSlot {
    final SceneLayer layer;
    final HtmlNode node;
    private final WalkBox parent;
    private final float x, y;
    private final DynamicSceneState dynamic;
    private final float stickyDy;
    /** 補間でカリングから外す範囲（走査ごとに 1 つ）と、前に描いたシーンで対にした層（無ければ null。{@link WalkMotion#pair}）。 */
    private final WalkMotion motion;
    private final SceneLayer prev;
    /** 親から受けた子を描く範囲（組む座標の矩形 {@code {x0, y0, x1, y1}} を 1 つ以上。null ならカリングしない。{@link #kidCull}）。 */
    private float[] cullBase;
    /** スクロールの窓の外の組んでいないチャンクを、その場で組んでたどるか（文書の全部を読む読み手。{@link SceneTraversal#readUnbuilt}。M3d-1）。 */
    private boolean readUnbuilt;
    /** 中身をスクロール 0 で組むか（中身を 1 つの節にまとめたスクロールコンテナ）。 */
    private boolean unscrolled;
    private List<WalkBox> kids;
    private List<WalkBox> allKids;
    private boolean culledAny;

    // ---- 走査が書く（1 回の走査の間だけ） ----
    /** 子の文脈（子のクリップ・子の親の錨の ID と錨。{@link SceneTraversal#enterChildren} で 1 度だけ作る）。 */
    SceneTraversal.Ctx childCtx;
    /** 中身を 1 つの節にまとめたときの中身（無ければ null）。 */
    SceneTraversal.Content content;
    /** 層の指定（効果・マスク）と、マスクの命令（{@link SceneTraversal#layerOf}。まだ求めていなければ {@link #specDone} が偽）。 */
    LayerSpec spec;
    OpList maskOps;
    boolean specDone;
    /** 自分の錨（まだ組んでいなければ null）と、描く前に先に組んだか（{@code ::backdrop} の親。描くときに使う）。 */
    private WalkAnchor anchor;
    private boolean anchorEarly;

    private WalkBox(SceneLayer layer, WalkBox parent, float x, float y, DynamicSceneState dynamic, float stickyDy, float[] cullBase,
                    WalkMotion motion, SceneLayer prev) {
        this.layer = layer;
        this.node = layer.node;
        this.parent = parent;
        this.x = x;
        this.y = y;
        this.dynamic = dynamic;
        this.stickyDy = stickyDy;
        this.cullBase = cullBase;
        this.motion = motion;
        this.prev = prev;
    }

    /**
     * 根の箱。{@code cull} は描く範囲（ビューポートの座標の矩形 {@code {x0, y0, x1, y1}} を 1 つ以上。どれかと交わる所を描く。null ならカリング
     * しない）。{@code motion} は補間でカリングから外す範囲。
     */
    static WalkBox root(SceneLayer root, DynamicSceneState dynamic, float[] cull, WalkMotion motion, boolean readUnbuilt) {
        DynamicSceneState dyn = dynamic != null ? dynamic : DynamicSceneState.of(null, root.w, root.h);
        WalkMotion m = motion != null ? motion : WalkMotion.ALL_DECLARED;
        WalkBox b = new WalkBox(root, null, 0f, 0f, dyn, 0f, cull, m, m.prevRoot);
        b.readUnbuilt = readUnbuilt;
        return b;
    }

    /** この層の下で補間が動いている・このフレームに始まりうるか（中身を保持層にしない。{@link WalkSupport#contentRetainable}）。 */
    boolean motionBelow() {
        return motion.below(layer, prev);
    }

    @Override
    public WalkAnchor anchor() { return anchor; }

    /** 自分の錨を組んだ（{@code early} なら描く前に先に組んだ）。 */
    void setAnchor(WalkAnchor a, boolean early) {
        this.anchor = a;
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
        allKids = null;
        culledAny = false;
    }

    /**
     * 子を描く範囲をビューポートへ戻す（保持層へ記録する中身は、後のフレームが重ねる画素を全部含む。描き直す範囲に絞った走査でも狭めない。M3e-7）。
     * 範囲が変われば作った子を捨てる（範囲は作るときに子へ渡す）。範囲の無い箱（カリングしない）はそのまま。
     */
    void cullToViewport() {
        if (cullBase == null) return;
        float w = Math.round(dynamic.viewportW), h = Math.round(dynamic.viewportH);
        if (cullBase.length == 4 && cullBase[0] <= 0f && cullBase[1] <= 0f && cullBase[2] >= w && cullBase[3] >= h) return;
        cullBase = new float[]{0f, 0f, w, h};
        kids = null;
        allKids = null;
        culledAny = false;
    }

    /** 子を組むときに引くスクロール量（スクロール 0 で組むなら 0）。 */
    float scrollUsedX() { return unscrolled ? 0f : dynamic.scrollX(layer); }

    float scrollUsedY() { return unscrolled ? 0f : dynamic.scrollY(layer); }

    float actualScrollX() { return dynamic.actualScrollX(layer); }

    float actualScrollY() { return dynamic.actualScrollY(layer); }

    /**
     * 子を描く範囲（子の組む座標）: 親から受けた範囲。中身をスクロール 0 で組むなら、描くときに今のスクロール量だけ戻すので、見える中身は組む座標で
     * （範囲 + 今のスクロール量）。範囲はポートで狭めずビューポートの大きさのまま（GPU の保持層が後のフレームで使う画素を全部含む）。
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
        if (c.transform != null || (c.effects != null && !c.effects.filters().isEmpty()) || c.animates()
                || c.sticky != null || c.follow != null) return null;
        return mine;
    }

    private WalkBox createChild(SceneLayer c, float chunkOx, float chunkOy, float[] mine, SceneLayer cPrev) {
        WalkBox k = placeChild(c, chunkOx, chunkOy, mine, cPrev);
        k.readUnbuilt = readUnbuilt;
        return k;
    }

    private WalkBox placeChild(SceneLayer c, float chunkOx, float chunkOy, float[] mine, SceneLayer cPrev) {
        WalkBox o = layer.isOrigin() ? this : originParent();
        float ox = o != null ? o.x : 0f, oy = o != null ? o.y : 0f;
        if (o != null && o.isScrollContainer()) {
            ox -= o.scrollUsedX();
            oy -= o.scrollUsedY();
        }
        float cx = ox + chunkOx + c.x;
        float cy = oy + chunkOy + c.y;
        float[] cc = cullFor(c, mine);
        if (c.follow == null && c.sticky == null) return new WalkBox(c, this, cx, cy, dynamic, 0f, cc, motion, cPrev);
        float[] d = dynamic.anchorShift(c);
        if (d != null) {
            cx += d[0];
            cy += d[1];
        }
        float[] stick = null;
        if (c.sticky != null) {
            WalkBox port = this;
            while (port != null && !port.isScrollContainer()) port = port.parent;
            float portX = port != null ? port.x + port.bL() : 0f;
            float portY = port != null ? port.y + port.bT() : 0f;
            float portW = port != null ? Math.max(0f, port.w() - port.bL() - port.bR()) : dynamic.viewportW;
            float portH = port != null ? Math.max(0f, port.h() - port.bT() - port.bB()) : dynamic.viewportH;
            stick = dynamic.stickyOffset(c, cx, cy, portX, portY, portW, portH,
                    x + bL() + layer.pL, y + bT() + layer.pT, x + w() - bR() - layer.pR, y + h() - bB() - layer.pB);
        }
        if (stick == null) return new WalkBox(c, this, cx, cy, dynamic, 0f, cc, motion, cPrev);
        return new WalkBox(c, this, cx + stick[0], cy + stick[1], dynamic, stick[1], cc, motion, cPrev);
    }

    /**
     * 描く子（描く順）。描く範囲があれば、原点の箱の子のうち包含矩形（塗る範囲）が範囲の外のチャンクを飛ばす。包含矩形が描く位置を表さない層
     * （{@code SceneChunk#hasDynamicBounds}）のチャンクと、補間が動いているチャンク（{@link WalkMotion#moving}）は飛ばさない。範囲の外で補間が
     * 始まりうるチャンク（{@link WalkMotion#mayStart}）は、始まりうる層（{@link WalkMotion#starts}）だけを組む。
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
            List<WalkBox> out = new ArrayList<>(r == null ? sc.size : Math.min(sc.size, 64));
            for (int k = 0; k < sc.chunks.length; k++) {
                SceneChunk c = sc.chunks[k];
                SceneChunk pc = prevChunk(k);
                float cx = sc.chunkX[k], cy = sc.chunkY[k];
                SceneLayer[] ls = c.layers;
                boolean read = readUnbuilt && c.isUnbuilt(); // 窓の外のチャンク: 描く範囲にかかるときだけ組む（M3d-1）
                if (r != null && !c.hasDynamicBounds && (ls.length > 0 || read) && !motion.moving(c)
                        && outside(r, bx + cx + c.minX, by + cy + c.minY, bx + cx + c.maxX, by + cy + c.maxY)) {
                    culledAny = true;
                    if (!motion.mayStart(c, pc)) continue;
                    // 範囲の外で前と違うチャンク: 補間が始まりうる層（宣言があり前と違う実体）だけを組む（M3b-4.27。前と同じ層は目標が変わらない）
                    for (int i = 0; i < ls.length; i++) {
                        SceneLayer p = motion.pair(pc, c, i, ls[i]);
                        if (motion.starts(ls[i], p)) out.add(createChild(ls[i], cx, cy, mine, p));
                    }
                    continue;
                }
                if (read) ls = c.readLayers(true);
                for (int i = 0; i < ls.length; i++) out.add(createChild(ls[i], cx, cy, mine, motion.pair(pc, c, i, ls[i])));
            }
            kids = out;
        }
        return kids;
    }

    /** 飛ばさずに並べた子（中身を 1 つの節にまとめられるかの判定。描く子を飛ばしていなければ {@link #paintChildren} と同じ列）。 */
    List<WalkBox> allChildren() {
        List<WalkBox> p = paintChildren();
        if (!culledAny) return p;
        if (allKids == null) {
            float[] mine = kidCull();
            SceneChildren sc = layer.children;
            List<WalkBox> out = new ArrayList<>(sc.size);
            for (int k = 0; k < sc.chunks.length; k++) {
                float cx = sc.chunkX[k], cy = sc.chunkY[k];
                SceneChunk c = sc.chunks[k], pc = prevChunk(k);
                SceneLayer[] ls = readUnbuilt ? c.readLayers(true) : c.layers;
                for (int i = 0; i < ls.length; i++) out.add(createChild(ls[i], cx, cy, mine, motion.pair(pc, c, i, ls[i])));
            }
            allKids = out;
        }
        return allKids;
    }

    /** 前に描いたシーンで対にした層の {@code k} 番目のチャンク（無ければ null）。 */
    private SceneChunk prevChunk(int k) {
        if (prev == null) return null;
        SceneChunk[] pcs = prev.children.chunks;
        return k < pcs.length ? pcs[k] : null;
    }

    WalkBox paintParent() { return parent; }

    WalkBox originParent() {
        WalkBox p = parent;
        while (p != null && !p.layer.isOrigin()) p = p.parent;
        return p;
    }

    ComputedStyle style() { return layer.style; }
    float x() { return x; }
    float y() { return y; }
    float w() { return layer.w; }
    float h() { return layer.h; }
    float bT() { return layer.bT; }
    float bR() { return layer.bR; }
    float bB() { return layer.bB; }
    float bL() { return layer.bL; }
    float stickyDy() { return stickyDy; }
    boolean isScrollContainer() { return layer.isScrollContainer(); }
    boolean isAbsolute() { return layer.isAbsolute(); }
    DynamicSceneState dynamic() { return dynamic; }

    /** 表示しない箱か（{@code display: none}）。 */
    boolean displayNone() { return layer.display != null && layer.display.isNone(); }

    /** 子のクリップ（子の文脈を作っていなければ null）。 */
    ClipRect childClip() { return childCtx != null ? childCtx.clip() : null; }

    @Override
    public String toString() {
        return "WalkBox[" + (layer.node != null ? layer.node.key() : "?") + " @" + x + "," + y + "]";
    }
}
