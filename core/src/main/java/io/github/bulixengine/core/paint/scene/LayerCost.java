package io.github.bulixengine.core.paint.scene;

import io.github.bulixengine.core.css.ImageLayers;
import io.github.bulixengine.core.css.VisualStyle;
import io.github.bulixengine.core.paint.model.ElementType;
import io.github.bulixengine.core.paint.model.FilterOp;

/**
 * 保つ層の候補の静的な費用の見積もり（M3g-5 ④。計画書 §1.20 決定 CN）: 層を保たずに毎フレーム描く費用（部分木の箱の背景・枠・影・文字・画像・
 * フィルターの画素の数と描く項目の数）と、層を保って毎フレーム重ねる費用（包含矩形の画素の数）。層割りは {@code 描く > 2 × 重ねる} の重い層だけを
 * 保ち（{@link Layerization#promoted}）、安価な層は段に描く（Chrome は補間で動く要素を大きさに依らず層にする）。
 *
 * <p><b>型つきの入力と描画器ごとの重み</b>（M9-2G）: シーンから読むのは種類ごとの量（{@link #INPUTS} 個。画素の数と項目の数）だけで、描画器に
 * 依らない（{@link LayerWorth} が層割りを作るときに 1 度だけ読む）。費用は描画器ごとの重み {@link Weights} との積で、CPU と GPU で別に決まる
 * （以前は CPU で測った重みを GPU の描画器も使い、GPU では重ねる方が安い項目の多い層を保たず、描く方が安い単色の箱の判定も CPU と同じだった）。</p>
 *
 * <p><b>重み</b>（2026-12-14 に測った。900×600・10° 回した 200×200 の箱 6 つが毎フレーム動き、層を保たない中央値の時間から何も塗らない箱の時間を
 * 引いて画素の数で割る〈1 CSS px あたりの ns〉。項目は 12×12 の箱 150 個を持つ箱 6 つを、保つ・保たないで比べた 1 項目あたりの差。重ねるは
 * 全ての層を保ったときの差で、20・60・140 px の層 12 枚で測り分けた: CPU は画素に比例し、GL は層 1 枚ごとの一定の費用〈大きさに依らず約 11.5 µs〉）。
 * GL は描画のスレッドの時間（GPU は非同期で、画素ごとの費用は読み戻しで同期しても雑音の ±0.6 ns の中）。比だけを使うので機械の速さは打ち消し合う。
 * 画像と色のフィルターは M9-2K P2 で CPU の描き方を直した後に同じ手順で測り直した（画像 43 → 10・色のフィルター 21 → 2.6。色のフィルターは単色の
 * 箱の上で、雑音の画像の上では約 10）。</p>
 */
public final class LayerCost {
    /** 入力の種類（{@link Weights} の位置）: 画素の数。 */
    static final int SOLID = 0, LINEAR = 1, RADIAL = 2, CONIC = 3, IMAGE = 4, TEXT = 5, SHADOW = 6, FILTER_BLUR = 7, FILTER_COLOR = 8;
    /** 入力の種類: 描く項目の数（自分の描画命令の数）。 */
    static final int ITEM = 9;
    static final int INPUTS = 10;
    /** ページの描く密度を見積もるときにたどる層の数の上限（越えた分は数えない。密度は少なめになる）。 */
    static final int DENSITY_BUDGET = 1024;
    /** 層を保つ費用の比（{@code 描く > PROMOTE × 重ねる} なら保つ。決定 CN）。 */
    public static final float PROMOTE = 2f;
    /** 部分木をたどる層の数の上限（越えたら重いとみなす。層割りを作る費用の上限）。 */
    static final int BUDGET = 256;

    /**
     * 描画器ごとの重み（入力の種類ごとの ns と、保った層を重ねる 1 画素の ns・1 枚の ns）。値は不変。描画器は自分の重みを置き場から渡す
     * （{@code LayerStore#costWeights}）。
     */
    public static final class Weights {
        /**
         * CPU の描画器: 単色 0.5・線形 2.9・放射 3.8・円錐 5.5・画像 10・文字 2.3・影 3.8・ぼかし 36・色のフィルター 2.6（画素あたり）、項目 500、
         * 重ねる 1.3（双一次で写す。1 枚ごとの費用は無い）。
         */
        public static final Weights CPU = new Weights(new float[]{0.5f, 2.9f, 3.8f, 5.5f, 10f, 2.3f, 3.8f, 36f, 2.6f, 500f}, 1.3f, 0f);
        /**
         * GPU の描画器（GL で測った。Vulkan も同じ命令の形）: 塗りと勾配と画像と影は 0.04〜0.14、文字 2（字形を並べる）・ぼかし 1・色のフィルター
         * 0.5（作業用の層の往復）、項目 250、重ねるのは 1 枚 11,500（画素に依らない）。画素ではほぼ差が付かず、項目の数で決まる: 項目の少ない
         * 小さな層（ホバーで動くボタン）は保たない。
         */
        public static final Weights GPU = new Weights(new float[]{0.04f, 0.08f, 0.08f, 0.13f, 0.14f, 2f, 0.12f, 1f, 0.5f, 250f}, 0f, 11_500f);

        private final float[] per;
        private final float composite, layer;

        private Weights(float[] per, float composite, float layer) {
            if (per.length != INPUTS) throw new IllegalArgumentException("重みの数");
            this.per = per;
            this.composite = composite;
            this.layer = layer;
        }

        /** 入力 {@code in} の {@code off} から {@link #INPUTS} 個の、描く費用（ns）。 */
        float cost(float[] in, int off) {
            float c = 0f;
            for (int k = 0; k < INPUTS; k++) c += in[off + k] * per[k];
            return c;
        }

        /** 種類 {@code kind} の重み。 */
        float of(int kind) {
            return per[kind];
        }

        /** 画素 {@code area} の層 1 枚を重ねる費用（ns）。 */
        float composite(float area) {
            return area * composite + layer;
        }

        /** 止まった中身の入力 {@code under}（面積 {@code area} の上）の 1 画素の描く密度（少なくとも単色、多くとも円錐の勾配）。 */
        float density(float[] under, float area) {
            if (area <= 0f) return per[SOLID];
            return Math.clamp(cost(under, 0) / area, per[SOLID], per[CONIC]);
        }
    }

    private LayerCost() {
    }

    /** 見積もりの間に使い回す読み口とたどる層の残り（1 つの層割りを作る間だけ。{@link LayerWorth} が 1 つ作って使う）。 */
    static final class Meter {
        final DrawOps.Cursor cur = new DrawOps.Cursor();
        final int[] budget = new int[1];
    }

    /**
     * 層 {@code l} の部分木を描く入力を {@code out} の {@code off} から足す（倍率は掛けない）。たどる層が {@link #BUDGET} を越えたら偽
     * （重いとみなす）。
     */
    static boolean subtree(Meter m, SceneLayer l, float[] out, int off) {
        m.budget[0] = BUDGET;
        subtree(l, m.budget, m.cur, out, off);
        return m.budget[0] >= 0;
    }

    private static void subtree(SceneLayer l, int[] budget, DrawOps.Cursor cur, float[] out, int off) {
        if (--budget[0] < 0) return;
        self(l, cur, out, off);
        for (SceneChunk k : l.children.chunks) {
            for (SceneLayer x : k.layers) {
                subtree(x, budget, cur, out, off);
                if (budget[0] < 0) return;
            }
        }
    }

    /**
     * ページの止まった中身（根の部分木から動く層 {@code moving} の部分木を除く。{@link #DENSITY_BUDGET} 層まで）を描く入力を {@code out} へ足し、
     * 描く範囲（根の箱と根の部分木の包含矩形の広い方）の面積を返す。保たずに動く層は、その下にあるページの中身を毎フレーム描き直させる（描き直す
     * 範囲はタイルの境界まで広がる）ので、その費用を下の中身の平均の密度（{@link Weights#density}）で見積もる。場所は見ない（平均）。費用は画面の
     * 外の中身も数えるので多めに出る: 密度は円錐の勾配で抑える（少なめに見積もって保たないと、動く層の下を毎フレーム描き直して時間が倍になった
     * 〈2026-12-07 の計測〉）。
     */
    static float still(Meter m, DisplayScene scene, java.util.Set<SceneLayer> moving, float[] out) {
        SceneLayer root = scene.root;
        float area = Math.max(Math.max(0f, root.w) * Math.max(0f, root.h),
                Math.max(0f, root.boundsMaxX - root.boundsMinX) * Math.max(0f, root.boundsMaxY - root.boundsMinY));
        if (area <= 0f) return 0f;
        m.budget[0] = DENSITY_BUDGET;
        still(root, moving, m.budget, m.cur, out);
        return area;
    }

    private static void still(SceneLayer l, java.util.Set<SceneLayer> moving, int[] budget, DrawOps.Cursor cur, float[] out) {
        if (moving.contains(l) || --budget[0] < 0) return;
        self(l, cur, out, 0);
        for (SceneChunk k : l.children.chunks) {
            for (SceneLayer x : k.layers) {
                still(x, moving, budget, cur, out);
                if (budget[0] < 0) return;
            }
        }
    }

    /** 層 {@code l} を保って重ねる画素の数（包含矩形〈影と字形の余白を含む〉。倍率は掛けない）。 */
    static float compositeArea(SceneLayer l) {
        return Math.max(0f, l.boundsMaxX - l.boundsMinX) * Math.max(0f, l.boundsMaxY - l.boundsMinY);
    }

    /** 保つ値打ちがあるか（{@code raster > PROMOTE × composite}）。 */
    static boolean worth(float raster, float composite) {
        return raster > PROMOTE * composite;
    }

    /** 層自身の箱の背景・枠・影と、命令の文字・画像と、層のフィルターと、自分の描く項目の数。 */
    private static void self(SceneLayer l, DrawOps.Cursor cur, float[] out, int off) {
        float area = Math.max(0f, l.w) * Math.max(0f, l.h);
        if (l.style != null) {
            VisualStyle v = l.style.typed().visual;
            background(v.backgroundImage, l.style.typed().backgroundColor(), area, out, off);
            if (!io.github.bulixengine.core.css.ShadowList.isNone(v.boxShadow)) { // 影はぼかしの余白（包含矩形）の全部に描く
                out[off + SHADOW] += Math.max(area, l.children.size == 0 ? compositeArea(l) : area * 2f);
            }
        }
        out[off + SOLID] += (l.bT() + l.bB()) * Math.max(0f, l.w) + (l.bL() + l.bR()) * Math.max(0f, l.h);
        DrawOps ops = l.ops();
        if (!ops.isEmpty()) {
            out[off + ITEM] += ops.count();
            cur.reset(ops);
            while (cur.next()) {
                ElementType t = cur.type();
                float a = Math.max(0f, cur.w()) * Math.max(0f, cur.h());
                if (t == ElementType.IMAGE || t == ElementType.VIDEO || t == ElementType.CANVAS || t == ElementType.SCENE) out[off + IMAGE] += a;
                else if (cur.hasLine() || (cur.text() != null && !cur.text().isEmpty())) out[off + TEXT] += a;
            }
        }
        if (l.effects != null) {
            for (FilterOp f : l.effects.filters()) {
                out[off + (f.kind() == FilterOp.Kind.BLUR || f.kind() == FilterOp.Kind.DROP_SHADOW ? FILTER_BLUR : FILTER_COLOR)] += area;
            }
        }
    }

    /**
     * 背景の面積 {@code area} を種類ごとの入力へ足す（層の画像の種類ごと。無ければ単色か透明）。種類は算出値を組むときに字句の木から分けてある
     * （M9-3A。以前は書き方の部分文字列を大文字・小文字を区別して数え、{@code LINEAR-GRADIENT(}・{@code image-set()} を単色と見積もった）。
     */
    static void background(ImageLayers image, int color, float area, float[] out, int off) {
        boolean any = false;
        for (int i = 0, n = image != null ? image.size() : 0; i < n; i++) {
            int kind = switch (image.kind(i)) {
                case NONE -> -1;
                case CONIC_GRADIENT -> CONIC;
                case RADIAL_GRADIENT -> RADIAL;
                case LINEAR_GRADIENT -> LINEAR;
                case COLOR -> SOLID;
                case URL, IMAGE_SET, OTHER -> IMAGE;
            };
            if (kind < 0) continue;
            out[off + kind] += area;
            any = true;
        }
        if (!any && (color >>> 24) != 0) out[off + SOLID] += area;
    }

    /** 背景の 1 画素の描く費用（重み {@code w}。{@link #background(ImageLayers, int, float, float[], int)} の 1 画素）。 */
    static float background(ImageLayers image, int color, Weights w) {
        float[] in = new float[INPUTS];
        background(image, color, 1f, in, 0);
        return w.cost(in, 0);
    }
}
