package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.ScrollOffsets;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.SceneNodeSearch;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StackingKind;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.ViewportContent;
import java.util.ArrayList;
import java.util.List;

/**
 * スクロールの中身の保つ層（BX-313F。計画書 §3.5 の BX-313F）: スクロールしたコンテナの中身を層割り（{@link Layerization}）の 1 層にする候補。
 * 中身の層は中身の座標（スクロール量に依らない）の画素を窓の分だけ持ち、スクロールは層を重ねる位置を変えるだけ（固定されたクリップの中で中身が
 * 動く）。描画器は補間の層と同じ置き場・簿記（{@code RetainedLayers}・{@code LayerStore}）で持つ（以前は GPU の描画器だけが別の型で持った）。
 *
 * <p><b>候補</b>: 値で決める（シーンとスクロール量の写しだけ。描画器の覚えを読まない。一から描いた描画器も同じ層割りになる）。スクロール量が 0 で
 * ないコンテナのうち、中身を 1 つの節にまとめて描く順で続けて描けるもの（{@link #eligible}）。量が 0 のコンテナは層にしない（静止した絵は
 * 層を介さずに描く）。アンカーが追従するスクロールは対象外（描き直す範囲が全面）。</p>
 *
 * <p><b>ビューポート</b>（文書の根の箱。BX-356 ④）: 中身（根の子のうちビューポートに置いた {@code position: fixed} の層を除く全部）を内側の箱と
 * 同じ 1 層にする。鍵は予約の {@link #VIEWPORT_CONTENT_KEY}（根の補間の鍵は 0）。ビューポートに留まる fixed の層は中身の外（根の段）に描くので、
 * 描く順で中身の後に続けて描かれるときだけ層にする（{@link ViewportContent}）。保つ層は入れ子にしないので、層割りは他に保つ層が無いときだけビューポートの中身を
 * 採る（{@code Layerization}。他の層があれば以前と同じく見える帯の全面を描き直す）。</p>
 *
 * <p><b>別々に扱うもの</b>: コンテナの切り取りは中身の層を重ねるときに掛ける（中身の節の錨のクリップ）。スクロールバーはコンテナの錨の下で
 * 段に描く（中身と一緒に動かない）。sticky・アンカーに従う箱・最上位の層へ出る箱（{@code hasDynamicBounds}・{@code LAYER_HOIST}）を中身に持つ
 * コンテナ、包含ブロックが外にある流れの外の箱を通すコンテナ（{@code passesOof}）、背景を読む効果と混ぜる要素を中身に持つコンテナは層にしない
 * （中身と一緒に動かない・層の中で下の絵を読めない）。</p>
 */
public final class ScrollLayering {
    private ScrollLayering() {
    }

    /**
     * スクロール量の写し {@code offsets} のうち 0 でない量を持ち、中身を層にできるコンテナの層（節の鍵の昇順。流れの段に分かれる中身は、道を
     * 見る {@link #together(SceneLayer, List)} で絞る）。アンカーに合わせて置いた箱のある
     * シーンでは空（位置の基準だけの流れの外の層は数えない: 通すコンテナは {@link SceneLayer#passesOof} で外れる。{@link SceneAnchorFollow#anchored}）。費用は 0 でない量を持つ節の数に比例する。
     */
    public static List<SceneLayer> scrolled(DisplayScene scene, ScrollOffsets offsets) {
        if (scene == null || scene.root == null || offsets == null || offsets.size() == 0 || SceneAnchorFollow.anchored(scene)) return List.of();
        List<SceneLayer> out = null;
        for (int i = 0, n = offsets.size(); i < n; i++) {
            HtmlNode node = offsets.node(i);
            if (node == null || (offsets.getScrollX(node) == 0f && offsets.getScrollY(node) == 0f)) continue;
            SceneLayer l = scene.scrollerOf(offsets.number(i), node); // 写しの番号（BX-323D）。文書の根は節で引く（BX-356）
            if (!eligible(l)) continue;
            if (out == null) out = new ArrayList<>(2);
            if (!out.contains(l)) out.add(l);
        }
        if (out == null) return List.of();
        out.sort((a, b) -> Integer.compare(a.motionKey(), b.motionKey()));
        return out;
    }

    /**
     * コンテナ {@code c} の中身を層にできるか（値で決める）: 両方向を切るスクロールコンテナ（文書のスクロールでない・匿名でない・大きさがある・
     * 補間の鍵がある）で、中身が描く順で続けて描かれ（{@link #together}。流れの段に分かれる中身は道を見て {@link #flowsAsOne}）、中身と一緒に動かない子孫（sticky・アンカーに従う箱・最上位の層へ
     * 出る箱・包含ブロックが外にある流れの外の箱）と、層の中で下の絵を読む子孫（背景のフィルター・混ぜる要素）を持たない。
     */
    public static boolean eligible(SceneLayer c) {
        if (c == null || !c.isScrollContainer() || c.anonymous() || c.w <= 0f || c.h <= 0f || c.follow() != null) return false;
        if (!c.clipsDescendants() || c.passesOof()) return false;
        // ビューポートは留まる層と中身を分けて見る（BX-356 ④。html・body は伝えた後の使用値で他の箱と同じ）
        if (c.def().role() == ElementRole.DOCUMENT) return ViewportContent.eligible(c);
        if (c.motionKey() == 0) return false;
        SceneChildren k = c.children;
        if ((k.propagatedLayers & SceneLayer.LAYER_HOIST) != 0 || k.hasDynamicBounds || k.backdropBelow || k.propagatesBlend) return false;
        return together(c) || flowKids(c);
    }

    /** ビューポートの中身の層の鍵（根の補間の鍵は 0。節の鍵〈正〉とその符号を返した中身の層の鍵のどれとも重ならない）。 */
    public static final int VIEWPORT_CONTENT_KEY = Integer.MIN_VALUE;

    /**
     * コンテナ {@code c} の中身が、コンテナの子を描く段の中で続けて描かれるか（重ねの文脈なら最上位の層へ出る子が無い、位置指定・float・原子的
     * インラインなら重ねの文脈の段へ出る子が無い、ブロックなら子がブロックの段だけ）。走査器が中身を 1 つの節にまとめる判定と同じ値。
     */
    public static boolean together(SceneLayer c) {
        int kids = c.children.propagatedLayers;
        final int scMask = SceneLayer.LAYER_NEG | SceneLayer.LAYER_POS0 | SceneLayer.LAYER_POSZ | SceneLayer.LAYER_HOIST;
        return switch (c.stackingKind()) {
            case STACKING -> (kids & SceneLayer.LAYER_HOIST) == 0;
            case POSITIONED, FLOAT, ATOMIC -> (kids & scMask) == 0;
            case BLOCK -> (kids & ~SceneLayer.LAYER_BLOCK) == 0;
            default -> false;
        };
    }

    /** 流れの段（ブロック・float・インライン。重ねの文脈の段の中で、この順に描く）。 */
    private static final int FLOW = SceneLayer.LAYER_BLOCK | SceneLayer.LAYER_FLOAT | SceneLayer.LAYER_INLINE;
    /** 重なりを比べる矩形を内へ狭める幅（CSS px。辺が接するだけの隣の箱〈積んだブロック〉は重ならない。位置の float の誤差を吸う）。 */
    private static final float SLACK = 0.01f;

    /**
     * 重ねの文脈を作らないブロックのコンテナで、中身が流れの段と、重ねの文脈の z-index の無い位置指定の段（z-index が auto・0 の位置指定・重ねの
     * 文脈の子孫）に分かれて描かれる（ブロックの段だけではない）か（道を見る前の条件）。
     */
    public static boolean flowKids(SceneLayer c) {
        int kids = c.children.propagatedLayers;
        return c.stackingKind() == StackingKind.BLOCK && c.tableBorders() == null && c.clipsDescendants()
                && (kids & ~(FLOW | SceneLayer.LAYER_POS0)) == 0 && (kids & (SceneLayer.LAYER_FLOAT | SceneLayer.LAYER_INLINE | SceneLayer.LAYER_POS0)) != 0;
    }

    /**
     * {@link #scrolled} の候補 {@code scrolled}（根 {@code root} のシーンのもの）のうち、中身を続けて描けるもの（流れの段に分かれる中身は道を見る。
     * {@link #flowsAsOne}）。全部なら同じ列。描画器はシーンか候補が変わったときだけ求める（{@code ScrollLayerization}）。
     */
    public static List<SceneLayer> together(SceneLayer root, List<SceneLayer> scrolled) {
        List<SceneLayer> out = null;
        for (int i = 0, n = scrolled.size(); i < n; i++) {
            SceneLayer l = scrolled.get(i);
            boolean ok = l.def().role() == ElementRole.DOCUMENT || together(l) || flowsAsOne(root, l); // ビューポートは描く順を ViewportContent が見た
            if (ok && out != null) out.add(l);
            if (!ok && out == null) out = new ArrayList<>(scrolled.subList(0, i));
        }
        return out == null ? scrolled : out;
    }

    /** 根 {@code root} の下のコンテナの層 {@code c}（実体）の {@link #flowsAsOne}。道は根から下りて引く（費用はシーンの深さと道の兄弟に比例）。 */
    static boolean flowsAsOne(SceneLayer root, SceneLayer c) {
        if (!flowKids(c)) return false;
        boolean[] out = {false};
        new SceneNodeSearch.Path((layers, in, depth) -> {
            if (layers[depth] != c || out[0]) return;
            int n = depth + 1;
            float[] cx = new float[n], cy = new float[n];
            for (int k = 1; k < n; k++) {
                SceneChildren sc = layers[k - 1].children;
                for (int j = 0; j < sc.chunks.length; j++) {
                    if (sc.chunks[j] != in[k]) continue;
                    cx[k] = sc.chunkX[j];
                    cy[k] = sc.chunkY[j];
                    break;
                }
            }
            out[0] = flowsAsOne(layers, cx, cy, n);
        }).walk(root, c.nodeId());
        return out[0];
    }

    /**
     * 重ねの文脈を作らないブロックのコンテナ {@code path[n-1]}（道は根 {@code path[0]} から。{@code chunkX}・{@code chunkY} は各層を含む親の
     * チャンクのずれ）の中身が流れの段（ブロック・float・インライン）に分かれて描かれるとき、中身を続けて描いても絵が同じか（BX-313K）: コンテナから
     * 流れの段をまとめて描く箱（重ねの文脈・位置指定・float・原子的インライン）までの祖先がブロックで、中身の段の間に描かれる他の流れの箱が
     * コンテナの切り取りに塗らない（中身より前の箱の float とインライン、後の箱のブロックと float。{@link #paints}）。祖先のスクロールコンテナ
     * より外の箱は、中身がそのスクロールで動くので、そのコンテナの切り取りと比べる。位置はスクロール 0 の値（比べる両方に同じずれが掛かる）。
     * Chrome がスクロールの中身の塊を重ならない間の塊をまたいで 1 つの層にまとめるのと同じ判定。走査器（中身を続けて描く）と層割り（中身の層の候補）が同じ値を使う。
     * 費用は道の長さと、道の兄弟のうち切り取りにかかるチャンクの層の数に比例する。
     */
    public static boolean flowsAsOne(SceneLayer[] path, float[] chunkX, float[] chunkY, int n) {
        if (n < 2 || !flowKids(path[n - 1])) return false;
        int s = n - 2; // 流れの段をまとめて描く箱
        while (s >= 0 && path[s].stackingKind() == StackingKind.BLOCK) {
            if (path[s].tableBorders() != null) return false; // 重ねた枠線は子のブロックの段の後に描く
            s--;
        }
        if (s < 0 || path[s].stackingKind() == StackingKind.INLINE) return false;
        // 位置指定の段の子孫は、流れの段をまとめて描く箱が重ねの文脈か位置指定なら、その箱の流れの段の後に続けて描く（float と原子的インラインの
        // 中では、さらに外の重ねの文脈の段へ出る）
        boolean pos = (path[n - 1].children.propagatedLayers & SceneLayer.LAYER_POS0) != 0;
        StackingKind sk = path[s].stackingKind();
        if (pos && s > 0 && sk != StackingKind.STACKING && sk != StackingKind.POSITIONED) return false;
        int before = pos ? BEFORE | SceneLayer.LAYER_POS0 : BEFORE, after = pos ? AFTER | SceneLayer.LAYER_INLINE : AFTER;
        // 根からの位置と子の原点（WalkBox と同じ式。スクロール 0・sticky と追従は無し: 道の途中はブロックで、上のずれは両方に掛かる）
        float[] px = new float[n], py = new float[n], ox = new float[n], oy = new float[n];
        for (int k = 0; k < n; k++) {
            SceneLayer l = path[k];
            if (k > 0) {
                px[k] = ox[k - 1] + chunkX[k] + l.x;
                py[k] = oy[k - 1] + chunkY[k] + l.y;
            }
            boolean origin = l.isOrigin() || k == 0;
            ox[k] = origin ? px[k] : ox[k - 1] + chunkX[k];
            oy[k] = origin ? py[k] : oy[k - 1] + chunkY[k];
        }
        float[] r = new float[4];
        clipOf(path[n - 1], px[n - 1], py[n - 1], r);
        for (int k = n - 2; k >= s; k--) {
            if (k + 1 <= n - 2 && path[k + 1].isScrollContainer()) clipOf(path[k + 1], px[k + 1], py[k + 1], r);
            if (overlaps(path[k], path[k + 1], ox[k], oy[k], r, before, after, 0)) return false;
        }
        return true;
    }

    /** 層 {@code l}（位置 {@code x, y}）の子の切り取り（枠の内側）を {@link #SLACK} だけ狭めて {@code r} へ書く。 */
    private static void clipOf(SceneLayer l, float x, float y, float[] r) {
        r[0] = x + l.bL() + SLACK;
        r[1] = y + l.bT() + SLACK;
        r[2] = x + l.w - l.bR() - SLACK;
        r[3] = y + l.h - l.bB() - SLACK;
    }

    /**
     * 中身より前（木の順）の箱が中身の段の間に描く段: float と、中身の文字より前のインライン（ブロックの段は中身の箱より前）。中身が位置指定の段の
     * 子孫を持てば、その前の位置指定の段も。
     */
    private static final int BEFORE = SceneLayer.LAYER_FLOAT | SceneLayer.LAYER_INLINE;
    /**
     * 中身より後の箱が中身の段の間に描く段: ブロックと float（インラインの段は中身の文字より後）。中身が位置指定の段の子孫を持てば、インラインも
     * （位置指定の段は全ての流れの段の後。後の箱の位置指定の段は中身の位置指定の段より後）。
     */
    private static final int AFTER = SceneLayer.LAYER_BLOCK | SceneLayer.LAYER_FLOAT;

    /**
     * {@code a} の子（子の原点 {@code ox, oy}）のうち道の子 {@code on} を除く箱が、中身の段の間に {@code r} へ塗るか（{@link #paints}）。
     * {@code on} より前の子は {@code phases}、後の子は {@code later} の段を見る（{@code on} が null なら全部 {@code phases}）。
     * 包含矩形（余白込み）で足切りし、組んでいないチャンクは塗るとみなす。
     */
    private static boolean overlaps(SceneLayer a, SceneLayer on, float ox, float oy, float[] r, int phases, int later, int unit) {
        SceneChildren sc = a.children;
        int now = phases;
        boolean seen = on == null;
        for (int j = 0; j < sc.chunks.length; j++) {
            SceneChunk c = sc.chunks[j];
            float bx = ox + sc.chunkX[j], by = oy + sc.chunkY[j];
            boolean hasOn = !seen && contains(c, on);
            if (!hasOn && !c.hasDynamicBounds && !hits(bx + c.minX, by + c.minY, bx + c.maxX, by + c.maxY, r)) continue;
            if (c.isUnbuilt()) return true;
            for (SceneLayer x : c.layers) {
                if (x == on) {
                    now = later;
                    seen = true;
                    continue;
                }
                if (paints(x, bx + x.x, by + x.y, bx, by, r, now, unit)) return true;
            }
        }
        return false;
    }

    private static boolean contains(SceneChunk c, SceneLayer on) {
        for (SceneLayer x : c.layers) if (x == on) return true;
        return false;
    }

    /**
     * 流れの箱 {@code x}（位置 {@code lx, ly}。座標の原点 {@code ox, oy}）とその流れの子孫が、段 {@code phases} で {@code r} に塗るか:
     * 包含矩形（縁のなめらかさ・字形・影の余白込み）が掛かる箱だけ、自分を描く段が {@code phases} なら自分の命令の塗る範囲（文字・影の無い
     * 命令は矩形そのもの。{@code DrawOps#inkInto}）を、子を描く段が掛かれば子を見る。float と原子的インラインは中身ごと自分の段で描く
     * （{@code unit}）。位置指定・重ねの文脈の箱は位置指定の段で描くので見ない。包含矩形が描く位置を表さない箱と重ねた枠線は塗るとみなす。
     */
    private static boolean paints(SceneLayer x, float lx, float ly, float ox, float oy, float[] r, int phases, int unit) {
        StackingKind k = x.stackingKind();
        if (x.displayNone()) return false;
        boolean pos0 = (phases & SceneLayer.LAYER_POS0) != 0;
        if (k == StackingKind.POSITIONED || k == StackingKind.STACKING) {
            // z-index の無い位置指定の段で描く箱は、子孫ごとその段で描く（部分木の包含矩形で見る）。z-index のある箱は中身の段の外
            if (!pos0 || (k == StackingKind.STACKING && (x.zIndex() != 0 || x.isTopLayer()))) return false;
            return x.hasDynamicBounds() || x.passesOof() || hits(lx + x.boundsMinX, ly + x.boundsMinY, lx + x.boundsMaxX, ly + x.boundsMaxY, r);
        }
        if (pos0 && x.passesOof()) return true; // 包含ブロックが外にある位置指定の子孫は自分の切り取り・包含矩形の外へ描きうる
        int own = unit != 0 ? unit : k == StackingKind.FLOAT ? SceneLayer.LAYER_FLOAT
                : k == StackingKind.INLINE || k == StackingKind.ATOMIC ? SceneLayer.LAYER_INLINE : SceneLayer.LAYER_BLOCK;
        int sub = unit != 0 ? unit : k == StackingKind.FLOAT || k == StackingKind.ATOMIC ? own : 0;
        if (x.hasDynamicBounds()) return true;
        if (!hits(lx + x.boundsMinX, ly + x.boundsMinY, lx + x.boundsMaxX, ly + x.boundsMaxY, r)) return false;
        if (x.tableBorders() != null) return true;
        if ((own & phases) != 0) {
            float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
            x.ops().inkInto(null, b, x.runsFromSelf() ? 0f : -x.x, x.runsFromSelf() ? 0f : -x.y, 0f);
            if (b[0] < b[2] && hits(lx + b[0], ly + b[1], lx + b[2], ly + b[3], r)) return true;
        }
        boolean posKids = pos0 && (x.children.propagatedLayers & SceneLayer.LAYER_POS0) != 0;
        if (sub != 0 && (sub & phases) == 0 && !posKids) return false; // 中身ごと関わらない段で描く（位置指定の子孫は外の段へ出る）
        if (x.clipsDescendants() && !hits(lx, ly, lx + x.w, ly + x.h, r)) return false; // 子は自分の切り取りの中
        return overlaps(x, null, x.isOrigin() ? lx : ox, x.isOrigin() ? ly : oy, r, phases, phases, sub);
    }

    private static boolean hits(float x0, float y0, float x1, float y1, float[] r) {
        return x0 < r[2] && x1 > r[0] && y0 < r[3] && y1 > r[1];
    }

    /**
     * 中身の層の鍵（コンテナの補間の鍵 {@code containerKey} の符号を返したもの。補間の層の鍵は正なので重ならない）。鍵の無いコンテナは
     * ビューポート（中身の節を作る箱は、根のほかは鍵を持つ。{@code WalkSupport#mayScrollAsOneNode}）で、{@link #VIEWPORT_CONTENT_KEY}。
     */
    public static int contentKey(int containerKey) {
        return containerKey == 0 ? VIEWPORT_CONTENT_KEY : -containerKey;
    }
}
