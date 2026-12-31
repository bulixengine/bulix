package io.github.bulixengine.core.l4_paint.scene_building.draw_ops;

import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.CircleBorderSpec;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipRect;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.Corners;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ItemFigure;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.paint_item.RenderMeta;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.RoundedBorderSpec;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ShadowShape;
import io.github.bulixengine.core.l4_paint.paint_item.TextProps;

/**
 * 命令のメタ（生成器の入力 {@link RenderMeta}）と部品の付帯情報（{@link DrawOpsBuilder.Hints}）を {@link DrawOps} の語に詰める・読む
 * （BX-204。計画書 §1.6 決定 S。BX-209D で付帯情報のオブジェクト {@code RenderHints} を消し、付帯情報も語に直接書く）。
 *
 * <p>メタは箱ごとに作られ、層の中の命令が共有する。層の列の末尾に、層の中で別のメタを 1 つずつ並べる: 印の語・固定の 4 語（書体の高さ・
 * ベースライン・変形の原点 2 つ）と、有る欄だけの語（クリップ・角丸・円・角丸の枠の参照、親の錨の ID の参照と鍵の 2 語、
 * 影のぼかし・影の形・グラデーション・遷移の遅れ・緩急・プロパティ・せん断・書体・層の指定）。真偽の欄は印の語のビットだけ。
 * 欄の語は印のビットの順に並び、層の指定がいちばん後ろ（{@link #withLayer} が足す）。</p>
 *
 * <p>鍵は ID から求め直さない（文字列の鍵はプロセス共有の {@code AtomTable} の番号で、求めると表に文字列を足して以後の番号がずれる）。
 * 読む側は値のオブジェクトに戻さず、描く項目の欄へ写す（{@link #load}）か欄を 1 つだけ読む。</p>
 */
final class MetaWords {
    private MetaWords() { }

    // ---- 語を持つ欄（ビットの順に語が並ぶ。PARENT は 3 語、ほかは 1 語） ----
    static final int CLIP = 1;
    static final int RADII = 1 << 1;
    static final int CIRCLE = 1 << 2;
    static final int ROUNDED = 1 << 3;
    /** 親の錨の ID の参照と鍵（上位・下位）の 3 語。 */
    static final int PARENT = 1 << 4;
    // 1 << 5 は空き（以前の title。ツールチップはホストが要素の写し {@code SceneLayer#values} から読む。BX-323B ②）
    static final int BLUR = 1 << 6;
    static final int SHAPE = 1 << 7;
    static final int GRADIENT = 1 << 8;
    // 1 << 9〜11 は空き（以前の遷移の遅れ・緩急・プロパティの名前。補間の時間は曲線がスタイルの組から持つ。BX-329 ③）
    static final int SKEW = 1 << 12;
    static final int FONT = 1 << 13;
    /** 文字の型付きの指定 {@code TextProps} の参照。 */
    static final int TEXT = 1 << 14;
    /** 項目の箱に相対の部品の図形 {@code ItemFigure} の参照（BX-323C ②）。 */
    static final int FIGURE = 1 << 15;
    /** 画像を敷き詰める格子 {@code Tiling} の参照（BX-323B ②）。 */
    static final int TILING = 1 << 16;
    /** 中身の置き場所 {@code ObjectPosition} の参照（BX-323B ②）。 */
    static final int POSITION = 1 << 17;
    /** 層の指定（いちばん後ろの語。{@link #withLayer}）。 */
    static final int LAYER = 1 << 18;
    private static final int WORD_FIELDS = (LAYER << 1) - 1;

    // ---- 語を持たない真偽の欄 ----
    // 1 << 20・21 は空き（以前の操作できる箱かと pointer-events。描画は読まず、当たり判定は層から答える。BX-399E）
    /** 節の錨が自分の位置に原点を移す（{@code relativeOrigin}）。 */
    static final int RELATIVE_ORIGIN = 1 << 22;
    /** 画像の画素を混ぜない（{@code image-rendering}。BX-397）。 */
    static final int PIXELATED = 1 << 23;

    /** 印の語と固定の 4 語（誰も読まない語は持たない。BX-323B ② で項目の数〈{@code data-count}〉、BX-399A で行の高さを消した）。 */
    static final int FIXED = 5;
    /** メタ 1 つの語の数の上限（固定 5 語＋参照 4＋親の錨 3＋付帯情報 12〈BLUR〜POSITION〉＋層 1）。 */
    static final int MAX_WORDS = FIXED + 4 + 3 + 12 + 1;

    /**
     * メタ {@code m}（null なら {@link RenderMeta#EMPTY}）と付帯情報 {@code h}（null か空なら無し）を {@code a[p..]} に書き、書いた語の数を返す。
     * 参照は {@code b} の参照の表の番号にする。float の欄は既定値と同じビット（+0）なら語を持たない（-0 は持つ）。
     */
    static int write(RenderMeta m, DrawOpsBuilder.Hints h, DrawOpsBuilder b, int[] a, int p) {
        if (m == null) m = RenderMeta.EMPTY;
        int start = p;
        int fl = 0;
        a[p + 1] = Float.floatToRawIntBits(m.fontHeight());
        a[p + 2] = Float.floatToRawIntBits(m.baseline());
        a[p + 3] = Float.floatToRawIntBits(m.originX());
        a[p + 4] = Float.floatToRawIntBits(m.originY());
        p += FIXED;
        if (m.clipRect() != null) { fl |= CLIP; a[p++] = b.ref(m.clipRect()); }
        if (m.borderRadii() != null) { fl |= RADII; a[p++] = b.ref(m.borderRadii()); }
        if (m.circleBorder() != null) { fl |= CIRCLE; a[p++] = b.ref(m.circleBorder()); }
        if (m.roundedBorder() != null) { fl |= ROUNDED; a[p++] = b.ref(m.roundedBorder()); }
        if (h != null && !h.isEmpty()) {
            if (h.parentId() != null || h.parentKey() != 0L) {
                fl |= PARENT;
                a[p++] = b.ref(h.parentId());
                a[p++] = (int) (h.parentKey() >>> 32);
                a[p++] = (int) h.parentKey();
            }
            int bits;
            if ((bits = Float.floatToRawIntBits(h.shadowBlur())) != 0) { fl |= BLUR; a[p++] = bits; }
            if (h.shadowShape() != null) { fl |= SHAPE; a[p++] = b.ref(h.shadowShape()); }
            if (h.shaderGradient() != null) { fl |= GRADIENT; a[p++] = b.ref(h.shaderGradient()); }
            if ((bits = Float.floatToRawIntBits(h.skew())) != 0) { fl |= SKEW; a[p++] = bits; }
            if (h.fontFamily() != null) { fl |= FONT; a[p++] = b.ref(h.fontFamily()); }
            if (h.text() != null) { fl |= TEXT; a[p++] = b.ref(h.text()); }
            if (h.figure() != null) { fl |= FIGURE; a[p++] = b.ref(h.figure()); }
            if (h.imageTiling() != null) { fl |= TILING; a[p++] = b.ref(h.imageTiling()); }
            if (h.objectPosition() != null) { fl |= POSITION; a[p++] = b.ref(h.objectPosition()); }
            if (h.relativeOrigin()) fl |= RELATIVE_ORIGIN;
            if (h.pixelated()) fl |= PIXELATED;
        }
        a[start] = fl;
        return p - start;
    }

    /** {@code a[p..]} に書いたメタの語の数。 */
    static int length(int[] a, int p) {
        int fl = a[p];
        return FIXED + Integer.bitCount(fl & WORD_FIELDS) + ((fl & PARENT) != 0 ? 2 : 0);
    }

    /**
     * {@code src[p..]} のメタに層の指定の参照 {@code layerRef} を足した（有れば置き換えた）メタを {@code dst[q..]} に書き、語の数を返す
     * （錨に後から層の指定を載せるとき）。{@code q} は {@code p} と同じか、{@code p} のメタの語より後ろ。
     */
    static int withLayer(int[] src, int p, int layerRef, int[] dst, int q) {
        int n = length(src, p);
        if (src != dst || p != q) System.arraycopy(src, p, dst, q, n);
        if ((dst[q] & LAYER) != 0) {
            dst[q + n - 1] = layerRef;
            return n;
        }
        dst[q] |= LAYER;
        dst[q + n] = layerRef;
        return n + 1;
    }

    /** 欄 {@code bit} の語の位置（{@code bit} は語を持つ欄で、印の語にあるとき）。 */
    private static int at(int fl, int p, int bit) {
        int n = Integer.bitCount(fl & (bit - 1) & WORD_FIELDS);
        if ((fl & PARENT) != 0 && bit > PARENT) n += 2;
        return p + FIXED + n;
    }

    /**
     * {@code a[p..]} に書いたメタと付帯情報を、オブジェクトに戻さずに項目 {@code o} の欄へ写す（BX-208。描く項目は語から読む）。
     * 印の語を写し、語を持つ欄は有るものだけを写す（無い欄は項目の読む口が印で既定値にする。描く項目ごとに書く語を増やさない）。
     */
    static void load(int[] a, int p, Object[] r, OpItem o) {
        int fl = a[p];
        o.hasMeta = true;
        o.mf = fl;
        o.fontHeight = Float.intBitsToFloat(a[p + 1]);
        o.baseline = Float.intBitsToFloat(a[p + 2]);
        o.originX = Float.intBitsToFloat(a[p + 3]);
        o.originY = Float.intBitsToFloat(a[p + 4]);
        if ((fl & WORD_FIELDS) == 0) return;
        p += FIXED;
        if ((fl & CLIP) != 0) o.metaClip = (ClipRect) r[a[p++]];
        if ((fl & RADII) != 0) o.radii = (Corners) r[a[p++]];
        if ((fl & CIRCLE) != 0) o.circle = (CircleBorderSpec) r[a[p++]];
        if ((fl & ROUNDED) != 0) o.rounded = (RoundedBorderSpec) r[a[p++]];
        if ((fl & PARENT) != 0) {
            o.parentId = (String) r[a[p]];
            o.parentKey = ((long) a[p + 1] << 32) | (a[p + 2] & 0xFFFFFFFFL);
            p += 3;
        }
        if ((fl & BLUR) != 0) o.shadowBlur = Float.intBitsToFloat(a[p++]);
        if ((fl & SHAPE) != 0) o.shape = (ShadowShape) r[a[p++]];
        if ((fl & GRADIENT) != 0) o.gradient = (ShaderGradient) r[a[p++]];
        if ((fl & SKEW) != 0) o.skew = Float.intBitsToFloat(a[p++]);
        if ((fl & FONT) != 0) o.font = (String) r[a[p++]];
        if ((fl & TEXT) != 0) o.textProps = (TextProps) r[a[p++]];
        if ((fl & FIGURE) != 0) o.figure = (ItemFigure) r[a[p++]];
        if ((fl & TILING) != 0) o.imageTiling = (io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling) r[a[p++]];
        if ((fl & POSITION) != 0) o.objectPosition = (io.github.bulixengine.core.l4_paint.paint_item.item_content.ObjectPosition) r[a[p++]];
        if ((fl & LAYER) != 0) o.layerSpec = (LayerSpec) r[a[p]];
    }

    /** {@code a[p..]} に書いたメタの書体の高さ。 */
    static float fontHeight(int[] a, int p) {
        return Float.intBitsToFloat(a[p + 1]);
    }

    /** {@code a[p..]} に書いた付帯情報のグラデーション（無ければ null。参照の表は {@code r}）。 */
    static ShaderGradient gradient(int[] a, int p, Object[] r) {
        int fl = a[p];
        return (fl & GRADIENT) != 0 ? (ShaderGradient) r[a[at(fl, p, GRADIENT)]] : null;
    }

    /** {@code a[p..]} に書いた付帯情報が影の形を持つか。 */
    static boolean hasShadow(int[] a, int p) { return (a[p] & SHAPE) != 0; }

    /** {@code a[p..]} に書いた付帯情報の影のぼかし（無ければ 0）。 */
    static float shadowBlur(int[] a, int p) {
        int fl = a[p];
        return (fl & BLUR) != 0 ? Float.intBitsToFloat(a[at(fl, p, BLUR)]) : 0f;
    }
}
