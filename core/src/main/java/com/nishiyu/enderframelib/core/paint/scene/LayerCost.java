package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.ImageLayers;
import com.nishiyu.enderframelib.core.css.VisualStyle;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.FilterOp;

/**
 * 保つ層の候補の静的な費用の見積もり（M3g-5 ④。計画書 §1.20 決定 CN）: 層を保たずに毎フレーム描く費用 {@link #raster}（部分木の箱の背景・枠・影・
 * 文字・画像・フィルターを画素の数 × 種類の重みで足したもの）と、層を保って毎フレーム重ねる費用 {@link #composite}（包含矩形の画素の数 × 双一次で
 * 写す重み）。層割りは {@code raster > 2 × composite} の重い層だけを保ち（{@link Layerization#promoted}）、安価な小さい層は段に描く（Chrome は
 * 補間で動く要素を大きさに依らず層にする）。シーンの値だけで決まる純な関数。
 *
 * <p><b>重み</b>（1 CSS px の画素あたりの ns。2026-12-07 に CPU の描画器で測った値〈900×600・24 コア・10° 回した 200×200 の箱 6 つを全面で
 * 描く・層を保たない〉を丸めた）: 単色の塗り・角丸・枠 1.3、線形の勾配 3.7、放射 4.3、円錐 7.4、画像 2.0、文字で埋めた箱 5.9、影 3.3（箱の
 * 塗りに足す）、{@code blur} の層 84・色のフィルター 2。重ね: 双一次で写す 4.0（16.16 の固定小数点で行の範囲を切って写す合成の後。
 * {@code LayerComposite}）。費用の比だけを使うので、機械の速さは打ち消し合う。</p>
 */
public final class LayerCost {
    static final float SOLID = 1.3f, LINEAR = 3.7f, RADIAL = 4.3f, CONIC = 7.4f, IMAGE = 2.0f, TEXT = 5.9f, SHADOW = 3.3f;
    static final float FILTER_BLUR = 84f, FILTER_COLOR = 2f;
    /** 保った層の画素を双一次で写して重ねる重み。 */
    static final float COMPOSITE = 4.0f;
    /** ページの描く密度を見積もるときにたどる層の数の上限（越えた分は数えない。密度は少なめになる）。 */
    static final int DENSITY_BUDGET = 1024;
    /** 層を保つ費用の比（{@code raster > PROMOTE × composite} なら保つ。決定 CN）。 */
    public static final float PROMOTE = 2f;
    /** 部分木をたどる層の数の上限（越えたら重いとみなす。層割りを作る費用の上限）。 */
    static final int BUDGET = 256;

    private LayerCost() {
    }

    /** 見積もりの間に使い回す読み口とたどる層の残り（1 つの層割りを作る間だけ。{@link Layerization} が 1 つ作って渡す）。 */
    static final class Meter {
        final DrawOps.Cursor cur = new DrawOps.Cursor();
        final int[] budget = new int[1];
    }

    /**
     * 層 {@code l} を保たずに倍率 {@code scale} で描く 1 フレームの費用（ns の見積もり）: 部分木を描く費用と、動いて描き直す範囲（包含矩形を
     * タイルの境界まで広げた範囲）の下を、ページの描く密度 {@code under}（{@link #density}。1 画素の ns）で描き直す費用。たどる層が
     * {@link #BUDGET} を越えたら無限大。
     */
    static float raster(Meter m, SceneLayer l, float scale, float under) {
        int[] budget = m.budget;
        budget[0] = BUDGET;
        float c = subtree(l, budget, m.cur) * scale * scale;
        if (budget[0] < 0) return Float.POSITIVE_INFINITY;
        float w = Math.max(0f, l.boundsMaxX - l.boundsMinX) * scale, h = Math.max(0f, l.boundsMaxY - l.boundsMinY) * scale;
        return c + (w + 64f) * (h + 64f) * under;
    }

    /**
     * ページの止まった中身の描く密度（1 画素の ns。少なくとも単色の塗り {@link #SOLID}）: 根の部分木から動く層 {@code moving}（層割りの候補）の
     * 部分木を除いて描く費用（{@link #DENSITY_BUDGET} 層まで）を、描く範囲（根の箱と根の部分木の包含矩形の広い方）の面積で割った値。保たずに動く層は、その下にあるページの中身を毎フレーム
     * 描き直させる（描き直す範囲はタイルの境界まで広がり、動く層が何枚もあれば外接矩形へ合わさる）ので、その費用を下の中身の平均で見積もる。
     * 動く層は、重ければそれ自身が保たれ、下を描き直させないので数えない。場所は見ない（平均）。描く範囲は画面に切られるが、費用は画面の外の
     * 中身も数えるので多めに出る: 塗りの 1 画素で最も重い円錐の勾配 {@link #CONIC} で抑える（多めに見積もって層を保ちすぎても、保つ画素は
     * 上限の中で時間は変わらない。少なめに見積もって保たないと、動く層の下を毎フレーム描き直して時間が倍になった〈2026-12-07 の計測〉）。
     */
    static float density(Meter m, DisplayScene scene, java.util.Set<SceneLayer> moving) {
        SceneLayer root = scene.root;
        // 描く範囲（根の部分木の包含矩形。絶対配置だけのページは根の箱の高さが 0）
        float area = Math.max(Math.max(0f, root.w) * Math.max(0f, root.h),
                Math.max(0f, root.boundsMaxX - root.boundsMinX) * Math.max(0f, root.boundsMaxY - root.boundsMinY));
        if (area <= 0f) return SOLID;
        m.budget[0] = DENSITY_BUDGET;
        return Math.clamp(still(root, moving, m.budget, m.cur) / area, SOLID, CONIC);
    }

    private static float still(SceneLayer l, java.util.Set<SceneLayer> moving, int[] budget, DrawOps.Cursor cur) {
        if (moving.contains(l) || --budget[0] < 0) return 0f;
        float c = self(l, cur);
        for (SceneChunk k : l.children.chunks) {
            for (SceneLayer x : k.layers) {
                c += still(x, moving, budget, cur);
                if (budget[0] < 0) return c;
            }
        }
        return c;
    }

    /** 層 {@code l} を保って倍率 {@code scale} で重ねる 1 フレームの費用（包含矩形〈影と字形の余白を含む〉の画素 × {@link #COMPOSITE}）。 */
    public static float composite(SceneLayer l, float scale) {
        float w = Math.max(0f, l.boundsMaxX - l.boundsMinX), h = Math.max(0f, l.boundsMaxY - l.boundsMinY);
        return w * h * scale * scale * COMPOSITE;
    }

    /** 保つ値打ちがあるか（{@code raster > PROMOTE × composite}）。 */
    public static boolean worth(float raster, float composite) {
        return raster > PROMOTE * composite;
    }

    private static float subtree(SceneLayer l, int[] budget, DrawOps.Cursor cur) {
        if (--budget[0] < 0) return 0f;
        float c = self(l, cur);
        for (SceneChunk k : l.children.chunks) {
            for (SceneLayer x : k.layers) {
                c += subtree(x, budget, cur);
                if (budget[0] < 0) return c;
            }
        }
        return c;
    }

    /** 層自身の箱の背景・枠・影と、命令の文字・画像と、層のフィルター。 */
    private static float self(SceneLayer l, DrawOps.Cursor cur) {
        float area = Math.max(0f, l.w) * Math.max(0f, l.h);
        float c = 0f;
        if (l.style != null) {
            VisualStyle v = l.style.typed().visual;
            c += area * background(v.backgroundImage, l.style.typed().backgroundColor());
            if (!SceneLayerProps.isNone(v.boxShadow)) { // 影はぼかしの余白（包含矩形）の全部に描く
                float ink = Math.max(0f, l.boundsMaxX - l.boundsMinX) * Math.max(0f, l.boundsMaxY - l.boundsMinY);
                c += Math.max(area, l.children.size == 0 ? ink : area * 2f) * SHADOW;
            }
        }
        float border = (l.bT + l.bB) * Math.max(0f, l.w) + (l.bL + l.bR) * Math.max(0f, l.h);
        c += border * SOLID;
        DrawOps ops = l.ops();
        if (!ops.isEmpty()) {
            cur.reset(ops);
            while (cur.next()) {
                ElementType t = cur.type();
                float a = Math.max(0f, cur.w()) * Math.max(0f, cur.h());
                if (t == ElementType.IMAGE || t == ElementType.VIDEO || t == ElementType.CANVAS || t == ElementType.SCENE) c += a * IMAGE;
                else if (cur.hasLine() || (cur.text() != null && !cur.text().isEmpty())) c += a * TEXT;
            }
        }
        if (l.effects != null) {
            for (FilterOp f : l.effects.filters()) {
                c += area * (f.kind() == FilterOp.Kind.BLUR || f.kind() == FilterOp.Kind.DROP_SHADOW ? FILTER_BLUR : FILTER_COLOR);
            }
        }
        return c;
    }

    /**
     * 背景の 1 画素の重み（層の画像の種類ごとに足す。無ければ単色か透明）。種類は算出値を組むときに字句の木から分けてある（M9-3A。以前は
     * 書き方の部分文字列を大文字・小文字を区別して数え、{@code LINEAR-GRADIENT(}・{@code image-set()} を単色と見積もった）。
     */
    static float background(ImageLayers image, int color) {
        float c = 0f;
        for (int i = 0, n = image != null ? image.size() : 0; i < n; i++) {
            c += switch (image.kind(i)) {
                case NONE -> 0f;
                case CONIC_GRADIENT -> CONIC;
                case RADIAL_GRADIENT -> RADIAL;
                case LINEAR_GRADIENT -> LINEAR;
                case URL, IMAGE_SET, OTHER -> IMAGE;
            };
        }
        if (c == 0f && (color >>> 24) != 0) c = SOLID;
        return c;
    }
}
