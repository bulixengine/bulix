package io.github.bulixengine.core.l2_document.css.property_values.length_and_calc;

/**
 * 長さの単位を px に換算する基準（BX-399A）。要素ごとに 1 つに決まり、算出の段（{@code ValueComputer}）が組んで {@link LengthUnits} へ渡す。
 * {@code %} の基準は箱の寸法で、スタイルの段では揃わないので、ここには無い。
 *
 * @param viewportW         ビューポートの幅（px）。{@code vw} の基準。分からなければ NaN（換算も NaN）
 * @param viewportH         ビューポートの高さ（px）
 * @param fontSize          要素の字の大きさ（px）。{@code em} の基準。SVG は倍精度の値を渡す（CSS の値は {@code float}）
 * @param rootFontSize      根の要素の字の大きさ（px）。{@code rem} の基準
 * @param lineHeight        要素の行の高さ（px）。{@code lh} の基準
 * @param rootLineHeight    根の要素の行の高さ（px）。{@code rlh} の基準
 * @param containerW        問い合わせコンテナの幅（px）。無ければ NaN（その軸の {@code cq*} は小ビューポートの単位に戻る）
 * @param containerH        問い合わせコンテナの高さ（px）。同上
 * @param glyphs            {@code ch}・{@code ex} を書体の指標から決める源。無ければ 0.5em
 * @param vertical          要素の書字方向が縦か（{@code vi}・{@code vb} の軸。BX-325 ①）
 * @param containerVertical 問い合わせコンテナの書字方向が縦か（{@code cqi}・{@code cqb} の軸。コンテナが無ければ要素の向き）
 */
public record UnitBasis(float viewportW, float viewportH, double fontSize, float rootFontSize, float lineHeight, float rootLineHeight,
                        float containerW, float containerH, Glyphs glyphs, boolean vertical, boolean containerVertical) {
    /** 初期値の {@code font-size}（{@code medium}）の px。 */
    public static final float DEFAULT_FONT_SIZE = 16.0f;

    /** {@code ch}・{@code ex} の源（書体の指標。{@code GlyphUnits} が要素の書体で測る）。 */
    public interface Glyphs {
        /** 「0」の送り幅（px）。 */
        float ch();

        /** x ハイト（px）。 */
        float ex();
    }

    /** 行の高さ・コンテナ・書体を知らない、横書きの基準（{@code lh} は {@code normal} の比、{@code cq*} はビューポート）。 */
    public static UnitBasis of(float viewportW, float viewportH, double fontSize, float rootFontSize) {
        return new UnitBasis(viewportW, viewportH, fontSize, rootFontSize, LengthUnits.normalLineHeight((float) fontSize),
                LengthUnits.normalLineHeight(rootFontSize), Float.NaN, Float.NaN, null, false, false);
    }

    /**
     * 要素の無い所（{@code @media}・{@code <img sizes>}・型だけを確かめる式）の基準: 字の大きさは初期値で、根の {@code font-size} には依らない
     * （Media Queries 4 §1.3）。
     */
    public static UnitBasis initial(float viewportW, float viewportH) {
        return of(viewportW, viewportH, DEFAULT_FONT_SIZE, DEFAULT_FONT_SIZE);
    }

    /** {@code lh} の基準を {@code px} に替えた基準（{@code line-height} 自身の {@code lh} は親の行の高さ。CSS Values 4 §6.1.1）。 */
    public UnitBasis withLineHeight(float px) {
        return new UnitBasis(viewportW, viewportH, fontSize, rootFontSize, px, rootLineHeight, containerW, containerH, glyphs, vertical,
                containerVertical);
    }
}
