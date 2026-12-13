package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.box.BoxNode;

/**
 * たどる側が子の枠と一緒に渡す、祖先の基準の層の子の原点（M9-2C。{@link OofBase}）: 外側へ繋いだ不変の列で、{@link SceneLayer#placesOofAway} の層に
 * 入るときだけ 1 つ足す（ほかの層は親の列をそのまま渡す）。ポート（{@link ScrollTree#childPortX}）と同じく、親の枠から子の枠を作る値。
 */
public final class OofBases {
    private final BoxNode box;
    private final float ox, oy;
    private final OofBases outer;

    private OofBases(BoxNode box, float ox, float oy, OofBases outer) {
        this.box = box;
        this.ox = ox;
        this.oy = oy;
        this.outer = outer;
    }

    /** 層 {@code l}（子の原点 {@code (ox, oy)}）の子へ渡す列（親から受けた列 {@code in}）。 */
    public static OofBases enter(SceneLayer l, float ox, float oy, OofBases in) {
        return l.placesOofAway() && l.frag != null ? new OofBases(l.frag.box, ox, oy, in) : in;
    }

    /** 基準 {@code b} の層の子の原点（最も内側の同じ箱。無ければ null）。 */
    static OofBases find(OofBases list, OofBase b) {
        for (OofBases e = list; e != null; e = e.outer) if (e.box == b.placer()) return e;
        return null;
    }

    float ox() { return ox; }

    float oy() { return oy; }
}
