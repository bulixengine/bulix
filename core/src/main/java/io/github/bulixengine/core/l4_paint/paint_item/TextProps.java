package io.github.bulixengine.core.l4_paint.paint_item;

import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import java.util.Objects;

/**
 * 文字を描く項目に載る型付きの指定（BX-323 ② の前倒し）。以前は項目の属性の文字列の辞書
 * （{@code font-weight}・{@code font-style}・{@code letter-spacing}・{@code font-features}・{@code font-stretch}・{@code text-decoration}・
 * {@code text-shadow}・{@code text-stroke}）で運び、描く側が文字列を読み直していた。ここでは 1 つの不変の値にして命令のメタの語（参照 1 つ）で持ち、
 * 描く側は欄を読むだけにする（文字列の往復・数値の再解釈をしない）。
 *
 * <p>全ての欄が既定値の指定は {@link #DEFAULT}。付帯情報の組み立て器は既定値を語として持たない（{@link #isDefault}）。</p>
 *
 * @param weight        {@code font-weight}（1〜1000。既定 400）
 * @param italic        {@code font-style} が normal 以外か
 * @param letterSpacing 字の後ろへ足す px（既定 0）
 * @param features      成形の機能の指定（{@code font-feature-settings} と {@code font-kerning} などの合成。無ければ null）
 * @param stretch       {@code font-stretch} の百分率（既定 {@link FontStyle#NORMAL_STRETCH}）
 * @param decoration    {@link #UNDERLINE}・{@link #LINE_THROUGH} のビットの和
 * @param shadow        {@code text-shadow} が指定されているのに影の描画命令にならなかった文字か（ビットマップ書体の簡易の影）
 * @param strokeWidth   {@code -webkit-text-stroke} の幅（px。縁取りが無ければ 0）
 * @param strokeArgb    縁取りの色（非乗算 ARGB）
 * @param block         並べ方（{@link TextBlock}。文書の文字は {@link TextBlock#FLOW}、1 行の欄は {@link TextBlock#FIELD}）
 * @param language      要素の言語（BCP 47。未指定は null、不明の明示は {@code ""}。書体解決の鍵に使う。BX-361H）
 * @param overflow      1 行の欄に入らない文字の代わりに末に描く文字列（{@code text-overflow}。切るだけなら null。文書の文字は行の片が切り方を持つので
 *                      null。BX-345 ㉒）
 */
public record TextProps(int weight, boolean italic, float letterSpacing, String features, float stretch,
                        int decoration, boolean shadow, float strokeWidth, int strokeArgb, TextBlock block,
                        String language, String overflow) {

    public TextProps {
        java.util.Objects.requireNonNull(block, "block");
    }

    /** 言語の指定の無い互換の構築子（{@code language = null}）。 */
    public TextProps(int weight, boolean italic, float letterSpacing, String features, float stretch,
                     int decoration, boolean shadow, float strokeWidth, int strokeArgb, TextBlock block) {
        this(weight, italic, letterSpacing, features, stretch, decoration, shadow, strokeWidth, strokeArgb, block, null, null);
    }

    public static final int UNDERLINE = 1;
    public static final int LINE_THROUGH = 2;

    /** 全ての欄が既定値の指定。 */
    public static final TextProps DEFAULT = new TextProps(400, false, 0f, null, FontStyle.NORMAL_STRETCH, 0, false, 0f, 0, TextBlock.FLOW, null, null);

    /** 書体の照合と字の送りに効く欄だけを持つ指定（飾り・影・縁取り・言語は無し）。 */
    public static TextProps font(int weight, boolean italic, float letterSpacing, String features, float stretch) {
        return font(weight, italic, letterSpacing, features, stretch, null);
    }

    /** 書体の照合・字の送り・言語（BX-361H）を持つ指定（飾り・影・縁取りは無し）。 */
    public static TextProps font(int weight, boolean italic, float letterSpacing, String features, float stretch, String language) {
        return new TextProps(weight, italic, letterSpacing, features, stretch, 0, false, 0f, 0, TextBlock.FLOW, language, null);
    }

    /** 飾りの線・影・縁取りを足した写し（書体の欄と言語はそのまま）。 */
    public TextProps withRun(int decoration, boolean shadow, float strokeWidth, int strokeArgb) {
        if (decoration == this.decoration && shadow == this.shadow && strokeWidth == this.strokeWidth && strokeArgb == this.strokeArgb) return this;
        return new TextProps(weight, italic, letterSpacing, features, stretch, decoration, shadow, strokeWidth, strokeArgb, block, language, overflow);
    }

    /** 成形の機能の指定だけ違う写し（縦書きの正立の字を {@code vert} で描くとき）。 */
    public TextProps withFeatures(String newFeatures) {
        if (java.util.Objects.equals(features, newFeatures)) return this;
        return new TextProps(weight, italic, letterSpacing, newFeatures, stretch, decoration, shadow, strokeWidth, strokeArgb, block, language, overflow);
    }

    /** 並べ方だけ違う写し（部品の欄の文字）。 */
    public TextProps withBlock(TextBlock newBlock) {
        if (newBlock == block) return this;
        return new TextProps(weight, italic, letterSpacing, features, stretch, decoration, shadow, strokeWidth, strokeArgb, newBlock, language, overflow);
    }

    /** 欄に入らない文字の代わりに描く文字列だけ違う写し。 */
    public TextProps withOverflow(String mark) {
        if (java.util.Objects.equals(mark, overflow)) return this;
        return new TextProps(weight, italic, letterSpacing, features, stretch, decoration, shadow, strokeWidth, strokeArgb, block, language, mark);
    }

    /** {@code p}（null は {@link #DEFAULT}）の並べ方。 */
    public static TextBlock blockOf(TextProps p) {
        return p == null ? TextBlock.FLOW : p.block;
    }

    public boolean isDefault() {
        return equals(DEFAULT);
    }

    /** 太字で描くか（600 以上）。 */
    public boolean bold() {
        return weight >= 600;
    }

    public boolean underline() {
        return (decoration & UNDERLINE) != 0;
    }

    public boolean lineThrough() {
        return (decoration & LINE_THROUGH) != 0;
    }

    /** 縁取りを描くか。 */
    public boolean hasStroke() {
        return strokeWidth > 0f;
    }

    /** 飾りの線のビット（下線・取り消し線）。 */
    public static int decorationBits(boolean underline, boolean lineThrough) {
        return (underline ? UNDERLINE : 0) | (lineThrough ? LINE_THROUGH : 0);
    }

    /** 測定と同じ {@link FontStyle}（書体の高さ {@code fontSizePx} を足して作る）。 */
    public FontStyle fontStyle(float fontSizePx) {
        return new FontStyle(fontSizePx, bold(), italic, letterSpacing, weight, true, stretch, features);
    }

    /** 最初のフレームで呼ばれるので手で書く（record の自動の比較は、初めて呼ぶと JVM が比べるためのクラスを作り、起動が遅くなる）。 */
    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof TextProps t && weight == t.weight && italic == t.italic && Float.compare(letterSpacing, t.letterSpacing) == 0
                && Objects.equals(features, t.features) && Float.compare(stretch, t.stretch) == 0 && decoration == t.decoration && shadow == t.shadow
                && Float.compare(strokeWidth, t.strokeWidth) == 0 && strokeArgb == t.strokeArgb && block == t.block
                && Objects.equals(language, t.language) && Objects.equals(overflow, t.overflow);
    }

    @Override
    public int hashCode() {
        int h = weight;
        h = 31 * h + Boolean.hashCode(italic);
        h = 31 * h + Float.hashCode(letterSpacing);
        h = 31 * h + Objects.hashCode(features);
        h = 31 * h + Float.hashCode(stretch);
        h = 31 * h + decoration;
        h = 31 * h + Boolean.hashCode(shadow);
        h = 31 * h + Float.hashCode(strokeWidth);
        h = 31 * h + strokeArgb;
        h = 31 * h + Objects.hashCode(block);
        h = 31 * h + Objects.hashCode(language);
        h = 31 * h + Objects.hashCode(overflow);
        return h;
    }
}
