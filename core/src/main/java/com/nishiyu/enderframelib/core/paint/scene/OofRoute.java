package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.layout.fragment.OofPath;
import com.nishiyu.enderframelib.core.layout.fragment.PlacedFragment;
import com.nishiyu.enderframelib.core.layout.fragment.WritingModeConverter;

import java.util.Arrays;

/**
 * 通す列の 1 項（M9-2 ①。計画書 §3.5「M9-2 ① の設計」）: 包含ブロックが置いた流れの外の断片を、包含ブロックとの間の最も内側の重ねの文脈（主）の
 * 層の子に置くまで、道の上の層が順に受け渡す値。受けた層の座標で持つので、層の記憶の鍵の一部になる（§2.3。{@link #same}）。
 *
 * <p>シーンの木は描く順の木: 流れの外の層は主の子に置き（主の効果・z-index の局所性を受ける）、位置・スクロール・切り抜きは包含ブロックに従う
 * （位置は包含ブロックの子の座標から道の層の位置を引いた値、間のスクロールは置いた層が戻す {@link AnchorScroll#undone}、切り抜きは包含ブロックの
 * 子の切り抜き。道の層と主の {@code overflow} は掛からない: {@link SceneLayer#clipsDescendants}）。</p>
 */
final class OofRoute {
    static final OofRoute[] NONE = new OofRoute[0];

    /** 包含ブロックが置いた断片。 */
    final PlacedFragment placed;
    /** 次に入る子の道の段（主が受けた項では、主の流れの子のうち箱を含むもの。子の並びの文書の順に使う）。 */
    final OofPath next;
    /** 置く層の箱（レイアウトの箱）。 */
    final BoxNode host;
    /** 受けた層の border-box の左上からの、置く箱の border-box の左上（物理）。 */
    final float x, y;
    /** 包含ブロックとの間（主を含む）のスクロールコンテナ（置いた層はこれらのスクロールを戻す。無ければ null）。 */
    final HtmlNode[] undo;
    /** 主に置いたか（同じ項から写した項が共有する、1 回の組み立ての間の印）。 */
    private final boolean[] mark;

    OofRoute(PlacedFragment placed, OofPath next, BoxNode host, float x, float y, HtmlNode[] undo) {
        this(placed, next, host, x, y, undo, new boolean[1]);
    }

    private OofRoute(PlacedFragment placed, OofPath next, BoxNode host, float x, float y, HtmlNode[] undo, boolean[] mark) {
        this.placed = placed;
        this.next = next;
        this.host = host;
        this.x = x;
        this.y = y;
        this.undo = undo;
        this.mark = mark;
    }

    /** 道の次の子が位置 {@code (cx, cy)}（受けた層の border-box の座標）で受けた項。 */
    OofRoute enter(float cx, float cy) {
        return new OofRoute(placed, next.inner, host, x - cx, y - cy, undo, mark);
    }

    void markPlaced() { mark[0] = true; }

    boolean isPlaced() { return mark[0]; }

    /** 受けた項のうち主に置いたもの（層が持つ通す列。無ければ null）。 */
    static OofRoute[] kept(OofRoute[] in) {
        if (in == null) return null;
        int n = 0;
        for (OofRoute r : in) if (r.isPlaced()) n++;
        if (n == in.length) return in;
        if (n == 0) return null;
        OofRoute[] out = new OofRoute[n];
        n = 0;
        for (OofRoute r : in) if (r.isPlaced()) out[n++] = r;
        return out;
    }

    /** 通す列 {@code a}（前の層が持つ）と {@code b}（今受けた）が同じ値か（層の記憶の鍵。断片 {@code ==} と受けた層からの位置ほか）。 */
    static boolean same(OofRoute[] a, OofRoute[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            OofRoute p = a[i], q = b[i];
            if (p.placed.frag() != q.placed.frag() || p.host != q.host || p.next.box != q.next.box
                    || Float.floatToRawIntBits(p.x) != Float.floatToRawIntBits(q.x) || Float.floatToRawIntBits(p.y) != Float.floatToRawIntBits(q.y)
                    || !Arrays.equals(p.undo, q.undo) || !Arrays.equals(p.placed.margins(), q.placed.margins())
                    || p.placed.follow() != q.placed.follow()) return false;
        }
        return true;
    }

    /** 受けた項を全て主に置いた印をつける（通す列の同じ前の層を使い回した）。 */
    static void markAll(OofRoute[] in) {
        if (in != null) for (OofRoute r : in) r.markPlaced();
    }

    /** 層 {@code c} が層 {@code container} の置いた流れの外の層か（{@code container} が主の項の断片の層）。 */
    static boolean hosts(SceneLayer container, SceneLayer c) {
        OofRoute[] rs = container.routes;
        if (rs == null || container.frag == null) return false;
        for (OofRoute r : rs) {
            if (r.host == container.frag.box && WritingModeConverter.content(r.placed.frag()) == c.frag) return true;
        }
        return false;
    }
}
