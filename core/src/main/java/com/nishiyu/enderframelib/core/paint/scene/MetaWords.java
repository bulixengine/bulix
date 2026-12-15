package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.paint.model.CircleBorderSpec;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.Corners;
import com.nishiyu.enderframelib.core.paint.model.ItemFigure;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.RenderMeta;
import com.nishiyu.enderframelib.core.paint.model.RoundedBorderSpec;
import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.model.ShadowShape;
import com.nishiyu.enderframelib.core.paint.model.TextProps;

/**
 * 命令のメタ（生成器の入力 {@link RenderMeta}）と部品の付帯情報（{@link DrawOpsBuilder.Hints}）を {@link DrawOps} の語に詰める・読む
 * （M3b-4c-1c。計画書 §1.6 決定 S。M3b-4.30d で付帯情報のオブジェクト {@code RenderHints} を消し、付帯情報も語に直接書く）。
 *
 * <p>メタは箱ごとに作られ、層の中の命令が共有する。層の列の末尾に、層の中で別のメタを 1 つずつ並べる: 印の語・固定の 6 語（書体の高さ・
 * ベースライン・行の高さ・変形の原点 2 つ・項目の数）と、有る欄だけの語（クリップ・角丸・円・角丸の枠の参照、親の錨の ID の参照と鍵の 2 語、
 * {@code title}・影のぼかし・影の形・グラデーション・遷移の遅れ・緩急・プロパティ・せん断・書体・層の指定）。真偽の欄は印の語のビットだけ。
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
    static final int TITLE = 1 << 5;
    static final int BLUR = 1 << 6;
    static final int SHAPE = 1 << 7;
    static final int GRADIENT = 1 << 8;
    static final int DELAY = 1 << 9;
    static final int EASING = 1 << 10;
    static final int PROPERTY = 1 << 11;
    static final int SKEW = 1 << 12;
    static final int FONT = 1 << 13;
    /** 文字の型付きの指定 {@code TextProps} の参照。 */
    static final int TEXT = 1 << 14;
    /** 項目の箱に相対の部品の図形 {@code ItemFigure} の参照（M9-3C ②）。 */
    static final int FIGURE = 1 << 15;
    /** 画像を格子に並べた 1 枚として描く {@code ImageRepeat} の参照（M9-3B）。 */
    static final int REPEAT = 1 << 16;
    /** 中身の置き場所 {@code ObjectPosition} の参照（M9-3B ②）。 */
    static final int POSITION = 1 << 17;
    /** 層の指定（いちばん後ろの語。{@link #withLayer}）。 */
    static final int LAYER = 1 << 18;
    private static final int WORD_FIELDS = (LAYER << 1) - 1;

    // ---- 語を持たない真偽の欄 ----
    static final int INTERACTIVE = 1 << 20;
    static final int POINTER_NONE = 1 << 21;
    /** 節の錨が自分の位置に原点を移す（{@code relativeOrigin}）。 */
    static final int RELATIVE_ORIGIN = 1 << 22;

    /** 印の語と固定の 6 語。 */
    static final int FIXED = 7;
    /** メタ 1 つの語の数の上限（固定 7 語＋参照 4＋親の錨 3＋付帯情報 13〈TITLE〜POSITION〉＋層 1）。 */
    static final int MAX_WORDS = FIXED + 4 + 3 + 13 + 1;

    /**
     * メタ {@code m}（null なら {@link RenderMeta#EMPTY}）と付帯情報 {@code h}（null か空なら無し）を {@code a[p..]} に書き、書いた語の数を返す。
     * 参照は {@code b} の参照の表の番号にする。float の欄は既定値と同じビット（+0）なら語を持たない（-0 は持つ）。
     */
    static int write(RenderMeta m, DrawOpsBuilder.Hints h, DrawOpsBuilder b, int[] a, int p) {
        if (m == null) m = RenderMeta.EMPTY;
        int start = p;
        int fl = m.interactiveState() ? INTERACTIVE : 0;
        a[p + 1] = Float.floatToRawIntBits(m.fontHeight());
        a[p + 2] = Float.floatToRawIntBits(m.baseline());
        a[p + 3] = Float.floatToRawIntBits(m.lineHeight());
        a[p + 4] = Float.floatToRawIntBits(m.originX());
        a[p + 5] = Float.floatToRawIntBits(m.originY());
        a[p + 6] = m.itemCount();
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
            if (h.title() != null) { fl |= TITLE; a[p++] = b.ref(h.title()); }
            int bits;
            if ((bits = Float.floatToRawIntBits(h.shadowBlur())) != 0) { fl |= BLUR; a[p++] = bits; }
            if (h.shadowShape() != null) { fl |= SHAPE; a[p++] = b.ref(h.shadowShape()); }
            if (h.shaderGradient() != null) { fl |= GRADIENT; a[p++] = b.ref(h.shaderGradient()); }
            if (h.transitionDelayMs() != 0) { fl |= DELAY; a[p++] = h.transitionDelayMs(); }
            if (h.transitionEasing() != null) { fl |= EASING; a[p++] = b.ref(h.transitionEasing()); }
            if (h.transitionProperty() != null) { fl |= PROPERTY; a[p++] = b.ref(h.transitionProperty()); }
            if ((bits = Float.floatToRawIntBits(h.skew())) != 0) { fl |= SKEW; a[p++] = bits; }
            if (h.fontFamily() != null) { fl |= FONT; a[p++] = b.ref(h.fontFamily()); }
            if (h.text() != null) { fl |= TEXT; a[p++] = b.ref(h.text()); }
            if (h.figure() != null) { fl |= FIGURE; a[p++] = b.ref(h.figure()); }
            if (h.imageRepeat() != null) { fl |= REPEAT; a[p++] = b.ref(h.imageRepeat()); }
            if (h.objectPosition() != null) { fl |= POSITION; a[p++] = b.ref(h.objectPosition()); }
            if (h.pointerEventsNone()) fl |= POINTER_NONE;
            if (h.relativeOrigin()) fl |= RELATIVE_ORIGIN;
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
     * {@code a[p..]} に書いたメタと付帯情報を、オブジェクトに戻さずに項目 {@code o} の欄へ写す（M3b-4.29。描く項目は語から読む）。
     * 印の語を写し、語を持つ欄は有るものだけを写す（無い欄は項目の読む口が印で既定値にする。描く項目ごとに書く語を増やさない）。
     */
    static void load(int[] a, int p, Object[] r, OpItem o) {
        int fl = a[p];
        o.hasMeta = true;
        o.mf = fl;
        o.fontHeight = Float.intBitsToFloat(a[p + 1]);
        o.baseline = Float.intBitsToFloat(a[p + 2]);
        o.lineHeight = Float.intBitsToFloat(a[p + 3]);
        o.originX = Float.intBitsToFloat(a[p + 4]);
        o.originY = Float.intBitsToFloat(a[p + 5]);
        o.itemCount = a[p + 6];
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
        if ((fl & TITLE) != 0) p++; // 描く項目は title を読まない（ツールチップはカーソルの {@link #title}）
        if ((fl & BLUR) != 0) o.shadowBlur = Float.intBitsToFloat(a[p++]);
        if ((fl & SHAPE) != 0) o.shape = (ShadowShape) r[a[p++]];
        if ((fl & GRADIENT) != 0) o.gradient = (ShaderGradient) r[a[p++]];
        if ((fl & DELAY) != 0) o.delayMs = a[p++];
        if ((fl & EASING) != 0) o.easing = (String) r[a[p++]];
        if ((fl & PROPERTY) != 0) o.property = (String) r[a[p++]];
        if ((fl & SKEW) != 0) o.skew = Float.intBitsToFloat(a[p++]);
        if ((fl & FONT) != 0) o.font = (String) r[a[p++]];
        if ((fl & TEXT) != 0) o.textProps = (TextProps) r[a[p++]];
        if ((fl & FIGURE) != 0) o.figure = (ItemFigure) r[a[p++]];
        if ((fl & REPEAT) != 0) o.imageRepeat = (com.nishiyu.enderframelib.core.paint.model.ImageRepeat) r[a[p++]];
        if ((fl & POSITION) != 0) o.objectPosition = (com.nishiyu.enderframelib.core.paint.model.ObjectPosition) r[a[p++]];
        if ((fl & LAYER) != 0) o.layerSpec = (LayerSpec) r[a[p]];
    }

    /** {@code a[p..]} に書いたメタの書体の高さ。 */
    static float fontHeight(int[] a, int p) {
        return Float.intBitsToFloat(a[p + 1]);
    }

    /** {@code a[p..]} に書いた付帯情報の影のぼかし（無ければ 0）。 */
    static float shadowBlur(int[] a, int p) {
        int fl = a[p];
        return (fl & BLUR) != 0 ? Float.intBitsToFloat(a[at(fl, p, BLUR)]) : 0f;
    }

    /** {@code a[p..]} に書いた付帯情報の {@code title}（ツールチップ。無ければ null）。 */
    static String title(int[] a, int p, Object[] r) {
        int fl = a[p];
        return (fl & TITLE) != 0 ? (String) r[a[at(fl, p, TITLE)]] : null;
    }
}
