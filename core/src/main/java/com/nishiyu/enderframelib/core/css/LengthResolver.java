package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.kernel.style.CssUnits;


import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 長さの解決と、{@code calc()} などの数式（CSS Values 4 §10）の評価。
 *
 * 何が壊れていたか: 以前は長さを正規表現（{@code NUMBER_WITH_UNIT}）で読み、数式は文字を 1 つずつ読む
 * 自前の再帰下降だった。{@code round()} / {@code mod()} / 三角関数のような Level 4 の関数は読めず、
 * 引数の型（長さ・数・角度）も区別しないので、{@code calc(10px * 2px)} のような不正な式も値になっていた。
 * ここでは値を {@link CssSyntax} のコンポーネント値として読み、式は型（数・長さ・角度・時間・解像度）を
 * 持った量として評価する。型が合わない式は無効（0）になる。
 */
public class LengthResolver {

    /**
     * 数式の結果が無限大になったときに丸める先（CSS Values 4 §10.9 は「表せる最大の値」に丸めるとする）。
     * Chromium の LayoutUnit の上限に合わせた。
     */
    static final float LARGEST_LENGTH = 33554428f;

    /** 字形を測れないときの {@code ch} / {@code ex} の em に対する比（CSS Values 4 §6.1.1 の 0.5em）。 */
    static final float GLYPH_FALLBACK_EM = 0.5f;

    /** ビットマップフォントの大文字の高さ（em 比）。{@code cap} の値。 */
    static final float CAP_HEIGHT_EM = com.nishiyu.enderframelib.core.text.model.BitmapFontFace.DEFAULT_ASCENT
            / com.nishiyu.enderframelib.core.text.model.BitmapFontFace.DEFAULT_UNITS_PER_EM;

    /** {@code line-height: normal} の行の高さ（em 比）。{@code lh} の既定値。 */
    static final float NORMAL_LINE_HEIGHT_EM = (com.nishiyu.enderframelib.core.text.model.BitmapFontFace.DEFAULT_ASCENT
            + com.nishiyu.enderframelib.core.text.model.BitmapFontFace.DEFAULT_DESCENT) / com.nishiyu.enderframelib.core.text.model.BitmapFontFace.DEFAULT_UNITS_PER_EM
            + com.nishiyu.enderframelib.core.text.model.BitmapFontFace.DEFAULT_LINE_GAP_RATIO;

    /**
     * 単位を px に直すときの文脈。
     *
     * @param percentBase   {@code %} の基準（px）。NaN なら {@code %} は長さにせず割合として扱う
     * @param fontSize      要素のフォントサイズ（px）。{@code em} の基準
     * @param rootFontSize  ルート要素のフォントサイズ（px）。{@code rem} の基準
     * @param lineHeight    要素の行の高さ（px）。{@code lh} の基準
     * @param rootLineHeight ルート要素の行の高さ（px）。{@code rlh} の基準
     * @param containerW    問い合わせコンテナの幅（px）。コンテナが無ければ NaN（{@code cq*} はビューポートに戻る）
     * @param containerH    問い合わせコンテナの高さ（px）。同上
     * @param glyphs        {@code ch} / {@code ex} を書体の指標から決める源。無ければ 0.5em
     * @param vertical      要素の書字方向が縦か（{@code vi}・{@code vb} の軸。M8-4 ①）
     * @param containerVertical 問い合わせコンテナの書字方向が縦か（{@code cqi}・{@code cqb} の軸。コンテナが無ければ要素の向き）
     */
    public record Metrics(float percentBase, float rootW, float rootH, float fontSize, float rootFontSize,
                          float lineHeight, float rootLineHeight, float containerW, float containerH,
                          GlyphUnits glyphs, boolean vertical, boolean containerVertical) {

        public Metrics(float percentBase, float rootW, float rootH, float fontSize, float rootFontSize,
                       float lineHeight, float rootLineHeight, float containerW, float containerH, GlyphUnits glyphs) {
            this(percentBase, rootW, rootH, fontSize, rootFontSize, lineHeight, rootLineHeight, containerW, containerH, glyphs,
                    false, false);
        }

        public Metrics(float percentBase, float rootW, float rootH, float fontSize, float rootFontSize,
                       float lineHeight, float rootLineHeight, float containerW, float containerH) {
            this(percentBase, rootW, rootH, fontSize, rootFontSize, lineHeight, rootLineHeight, containerW, containerH, null);
        }

        /** 行の高さとコンテナを知らない文脈（{@code lh} は {@code normal} の比、{@code cq*} はビューポート）。 */
        public static Metrics of(float percentBase, float rootW, float rootH, float fontSize, float rootFontSize) {
            return new Metrics(percentBase, rootW, rootH, fontSize, rootFontSize,
                    fontSize * NORMAL_LINE_HEIGHT_EM, rootFontSize * NORMAL_LINE_HEIGHT_EM, Float.NaN, Float.NaN);
        }

        Metrics withPercentBase(float base) {
            return new Metrics(base, rootW, rootH, fontSize, rootFontSize, lineHeight, rootLineHeight,
                    containerW, containerH, glyphs, vertical, containerVertical);
        }

        /** {@code lh} の基準を替えた文脈。 */
        Metrics withLineHeight(float lh) {
            return new Metrics(percentBase, rootW, rootH, fontSize, rootFontSize, lh, rootLineHeight,
                    containerW, containerH, glyphs, vertical, containerVertical);
        }
    }

    // ==========================================
    // 長さの文字列 → px
    // ==========================================

    /**
     * 長さの文字列をピクセルに解く。結果は丸めない。
     *
     * 何が壊れていたか: 以前は各単位の結果を int に切り捨てていたため、{@code 33.33%} や
     * {@code 1.5em} が端数を落とし、親子で積み重なるほどずれた（軸 3）。丸めは描画の 1 箇所だけ。
     */
    public static float parseDim(String val, float maxPixels, float rootW, float rootH, float elementFontSize, float rootFontSize) {
        return parseDim(val, Metrics.of(maxPixels, rootW, rootH, elementFontSize, rootFontSize));
    }

    // 後方互換用（elementFontSize, rootFontSize が不明な場合は 16.0f を仮定）
    public static float parseDim(String val, float maxPixels, float rootW, float rootH) {
        return parseDim(val, maxPixels, rootW, rootH, 16.0f, 16.0f);
    }

    public static float parseDim(String val, Metrics metrics) {
        if (val == null) return 0;
        List<ComponentValue> values = CssSyntax.trim(CssSyntax.parseComponentValues(val));
        return parseDim(values, metrics);
    }

    /** 失敗・{@code auto}・長さでない値は 0（意図的なフォールバック）。 */
    static float parseDim(List<ComponentValue> values, Metrics metrics) {
        if (values.size() != 1) return 0;
        ComponentValue only = values.getFirst();
        if (only instanceof CssSyntax.Function f) {
            Quantity q = CssMath.evaluate(f, metrics);
            return q == null ? 0 : sanitize(q.toLengthPixels());
        }
        Token t = CssSyntax.tokenOf(only);
        if (t == null) return 0;
        float px = tokenToPixels(t, metrics);
        return Float.isNaN(px) ? 0 : px;
    }

    /**
     * 数値・寸法・割合のトークンを px にする。長さにならないトークンは NaN。単位の無い数は 0 だけが長さ
     * （CSS Values 4 §6.1。以前は単位の無い数を px とみなしていた。M7-2a で廃止）。
     */
    private static float tokenToPixels(Token t, Metrics m) {
        return switch (t.type()) {
            case NUMBER -> t.number() == 0 ? 0f : Float.NaN;
            case PERCENTAGE -> m.percentBase() * (float) t.number() / 100f;
            case DIMENSION -> toPixels((float) t.number(), t.unit(), m);
            default -> Float.NaN;
        };
    }

    /**
     * 数値 1 つを単位に従って px に換算する。知らない単位なら NaN。
     *
     * 何が壊れていたか: 以前は px / % / vw / vh / em / rem しか知らず、{@code 50vmin} は通常の長さでは 0、
     * {@code calc()} の中では単位を落として 50px になっていた（{@code vmin} は末尾の判定で {@code in} にも化けうる）。
     */
    static float toPixels(float n, String unit, float percentBase, float rootW, float rootH,
                          float elementFontSize, float rootFontSize) {
        return toPixels(n, unit, Metrics.of(percentBase, rootW, rootH, elementFontSize, rootFontSize));
    }

    static float toPixels(float n, String unit, Metrics m) {
        if (unit.isEmpty()) return n;
        if ("%".equals(unit)) return m.percentBase() * n / 100f;
        CssUnits.Unit u = CssUnits.of(unit);
        if (u == null || u.category != CssUnits.Category.LENGTH) return Float.NaN;
        return n * lengthUnitInPixels(u, m);
    }

    /** 長さの単位 1 つぶんの px（単位の名前で引く）。長さの単位でなければ NaN。 */
    static float lengthUnitInPixels(String unit, Metrics m) {
        CssUnits.Unit u = CssUnits.of(unit);
        return u == null || u.category != CssUnits.Category.LENGTH ? Float.NaN : lengthUnitInPixels(u, m);
    }

    /**
     * 長さの単位 1 つぶんの px。
     *
     * ビューポートは動的なツールバーを持たないので、{@code sv*} / {@code lv*} / {@code dv*} は {@code v*} と同じ。{@code vi}・{@code vb} は
     * 要素の書字方向、{@code cqi}・{@code cqb} はコンテナの書字方向で幅・高さに決まる（M8-4 ①。以前は横書きに決め打ち）。{@code cq*} は
     * コンテナの寸法（{@code %} ではなく 1% = 1 単位）で、コンテナが無ければ小ビューポート単位に戻る。{@code ch} / {@code ex} は書体の
     * 指標（「0」の送り幅・x ハイト。{@link GlyphUnits}）で決める。書体を解決する手段が渡されていない文脈（ヘッドレスの単体テストなど）
     * だけ 0.5em で近似する。根の字の単位（{@code rex}・{@code rch}・{@code rcap}・{@code ric}）は根の字の大きさの比。
     */
    static float lengthUnitInPixels(CssUnits.Unit u, Metrics m) {
        return switch (u.basis) {
            case ABSOLUTE -> (float) u.factor;
            case FONT -> switch (u.metric) {
                case EM, IC -> m.fontSize();
                case EX -> m.glyphs() != null ? m.glyphs().ex() : m.fontSize() * GLYPH_FALLBACK_EM;
                case CH -> m.glyphs() != null ? m.glyphs().ch() : m.fontSize() * GLYPH_FALLBACK_EM;
                case CAP -> m.fontSize() * CAP_HEIGHT_EM;
                case LH -> m.lineHeight();
            };
            case ROOT_FONT -> switch (u.metric) {
                case EM, IC -> m.rootFontSize();
                case EX, CH -> m.rootFontSize() * GLYPH_FALLBACK_EM;
                case CAP -> m.rootFontSize() * CAP_HEIGHT_EM;
                case LH -> m.rootLineHeight();
            };
            case VIEWPORT -> axisPercent(CssUnits.physical(u.axis, m.vertical()), m.rootW(), m.rootH());
            case CONTAINER -> axisPercent(CssUnits.physical(u.axis, m.containerVertical()),
                    orElse(m.containerW(), m.rootW()), orElse(m.containerH(), m.rootH()));
        };
    }

    private static float axisPercent(CssUnits.Axis axis, float w, float h) {
        return switch (axis) {
            case WIDTH -> w / 100f;
            case HEIGHT -> h / 100f;
            case MIN -> Math.min(w, h) / 100f;
            default -> Math.max(w, h) / 100f;
        };
    }

    private static float orElse(float value, float fallback) {
        return Float.isNaN(value) ? fallback : value;
    }

    /** NaN は 0、無限大は表せる最大の長さに丸める（CSS Values 4 §10.9）。 */
    private static float sanitize(double v) {
        if (Double.isNaN(v)) return 0;
        if (v > LARGEST_LENGTH) return LARGEST_LENGTH;
        if (v < -LARGEST_LENGTH) return -LARGEST_LENGTH;
        return (float) v;
    }

    // ==========================================
    // 1 回だけ分解しておく長さ表現
    // ==========================================

    /** 長さの単位。 */
    public enum Unit {
        /** px、絶対長さ（pt / in など。分解の時点で px に直す）、または単位の無い 0 */
        PIXELS,
        /** % （親の対応する寸法が基準） */
        PERCENT,
        VW,
        VH,
        VMIN,
        VMAX,
        /** em（ch / ex / lh / cap は分解の時点で em に直す） */
        EM,
        REM,
        /** auto / 不正値（0 として扱う） */
        NONE,
        /** calc() / clamp() など、解決時に式を評価する必要があるもの */
        EXPRESSION
    }

    /**
     * 「単位と数値への分解」を済ませた長さ。
     * ComputedStyle がプロパティごとに 1 つ保持し、参照のたびに文字列を再パースしないようにする。
     * EXPRESSION だけは式の評価が必要なので、読み終えた式（コンポーネント値）を保持して解決時に評価する。
     */
    public record CompiledLength(Unit unit, float value, String raw, ComponentValue expression) {

        public static final CompiledLength ZERO = new CompiledLength(Unit.NONE, 0f, null, null);

        public CompiledLength(Unit unit, float value, String raw) {
            this(unit, value, raw, null);
        }

        public float resolve(float maxPixels, float rootW, float rootH, float elementFontSize, float rootFontSize) {
            return switch (unit) {
                case PIXELS -> value;
                case PERCENT -> maxPixels * value / 100f;
                case VW -> rootW * value / 100f;
                case VH -> rootH * value / 100f;
                case VMIN -> Math.min(rootW, rootH) * value / 100f;
                case VMAX -> Math.max(rootW, rootH) * value / 100f;
                case EM -> LayoutUnit.snap(elementFontSize * value);
                case REM -> LayoutUnit.snap(rootFontSize * value);
                case EXPRESSION -> parseDim(List.of(expression),
                        Metrics.of(maxPixels, rootW, rootH, elementFontSize, rootFontSize));
                case NONE -> 0;
            };
        }

        /**
         * 描画だけが使う長さの px（変形・フィルター・切り抜き。M9-3A）: 字の単位をレイアウトの単位へ丸めない（以前の描画の読み直し
         * {@code parseDim} と同じ値）。
         */
        public float paintPx(float maxPixels, float rootW, float rootH, float elementFontSize, float rootFontSize) {
            return switch (unit) {
                case EM -> elementFontSize * value;
                case REM -> rootFontSize * value;
                default -> resolve(maxPixels, rootW, rootH, elementFontSize, rootFontSize);
            };
        }
    }

    /** 長さの文字列を単位と数値に分解する。失敗や auto は {@link CompiledLength#ZERO}。 */
    public static CompiledLength compile(String val) {
        if (val == null) return CompiledLength.ZERO;
        return compile(val, CssSyntax.trim(CssSyntax.parseComponentValues(val)));
    }

    /** {@link #compile(String)} の、読んだ値 {@code values}（前後の空白を除いた）の版（宣言の解析の経路。字句を読み直さない）。 */
    static CompiledLength compile(String val, List<ComponentValue> values) {
        if (values.size() != 1) return CompiledLength.ZERO;

        // calc() / clamp() / min() / max() などは式の評価が必要
        if (values.getFirst() instanceof CssSyntax.Function f) {
            return new CompiledLength(Unit.EXPRESSION, 0f, val.trim(), f);
        }
        Token t = CssSyntax.tokenOf(values.getFirst());
        if (t == null) return CompiledLength.ZERO;
        String raw = val.trim();
        float n = (float) t.number();
        return switch (t.type()) {
            case NUMBER -> n == 0 ? new CompiledLength(Unit.PIXELS, 0f, raw) : CompiledLength.ZERO; // 単位の無い数は 0 だけ（M7-2a）
            case PERCENTAGE -> new CompiledLength(Unit.PERCENT, n, raw);
            case DIMENSION -> compileDimension(n, t.unit().toLowerCase(Locale.ROOT), raw);
            default -> CompiledLength.ZERO;
        };
    }

    /** 寸法を 1 つの長さに分解する。行とブロックの軸の単位は横書きの軸（算出で要素の向きの vw・vh に直してあるはず）。 */
    private static CompiledLength compileDimension(float n, String unit, String raw) {
        CssUnits.Unit u = CssUnits.of(unit);
        if (u == null || u.category != CssUnits.Category.LENGTH) return CompiledLength.ZERO;
        return switch (u.basis) {
            case ABSOLUTE -> new CompiledLength(Unit.PIXELS, (float) (n * u.factor), raw);
            case FONT -> switch (u.metric) {
                case EM, IC -> new CompiledLength(Unit.EM, n, raw);
                case EX, CH -> new CompiledLength(Unit.EM, n * GLYPH_FALLBACK_EM, raw);
                case CAP -> new CompiledLength(Unit.EM, n * CAP_HEIGHT_EM, raw);
                case LH -> new CompiledLength(Unit.EM, n * NORMAL_LINE_HEIGHT_EM, raw);
            };
            case ROOT_FONT -> switch (u.metric) {
                case EM, IC -> new CompiledLength(Unit.REM, n, raw);
                case EX, CH -> new CompiledLength(Unit.REM, n * GLYPH_FALLBACK_EM, raw);
                case CAP -> new CompiledLength(Unit.REM, n * CAP_HEIGHT_EM, raw);
                case LH -> new CompiledLength(Unit.REM, n * NORMAL_LINE_HEIGHT_EM, raw);
            };
            // cq* はコンテナを知らない文脈ではビューポート単位に戻る（算出値の段で px になっていれば、ここには来ない）
            case VIEWPORT, CONTAINER -> switch (CssUnits.physical(u.axis, false)) {
                case WIDTH -> new CompiledLength(Unit.VW, n, raw);
                case HEIGHT -> new CompiledLength(Unit.VH, n, raw);
                case MIN -> new CompiledLength(Unit.VMIN, n, raw);
                default -> new CompiledLength(Unit.VMAX, n, raw);
            };
        };
    }

    private static final String[] CORNER_PROPERTIES = {
            CssProperty.BORDER_TOP_LEFT_RADIUS, CssProperty.BORDER_TOP_RIGHT_RADIUS,
            CssProperty.BORDER_BOTTOM_RIGHT_RADIUS, CssProperty.BORDER_BOTTOM_LEFT_RADIUS};

    private static String cornerRadiusField(VisualStyle v, int i) {
        return switch (i) {
            case 0 -> v.borderTopLeftRadius;
            case 1 -> v.borderTopRightRadius;
            case 2 -> v.borderBottomRightRadius;
            default -> v.borderBottomLeftRadius;
        };
    }

    /**
     * 四隅の半径（左上・右上・右下・左下の順）を角ごとのロングハンドから解く。
     * 横の半径の % は箱の幅、縦の半径の % は箱の高さが基準。
     *
     * 何が壊れていたか: 以前は描画が {@code border-radius} の文字列だけを読んでいたので、
     * {@code border-top-left-radius} が無視され、{@code border-radius} の後に 1 角だけ上書きすることもできなかった。
     *
     * この版は楕円の角を横と縦の半径の小さい方の円で近似する（オーバーフローのクリップなど円しか持たない所用）。
     * 楕円のまま使うなら {@link #cornerRadiiXY}。
     */
/** 1 つの角の横と縦の半径（読んだ値。1 値の角は同じ列）。 */
    private record CornerRadius(List<ComponentValue> x, List<ComponentValue> y) {
        /** 角のロングハンドの値の語 {@code words}（1〜2 語）。空なら null。 */
        static CornerRadius of(List<List<ComponentValue>> words) {
            if (words.isEmpty()) return null;
            return new CornerRadius(words.getFirst(), words.size() > 1 ? words.get(1) : words.getFirst());
        }
    }

    /**
     * 角ごとのロングハンドの字句 {@code values}（左上・右上・右下・左下）を読んだ半径。スタイルごとに 1 度（{@link CornerShape}）だけ読む
     * （M8-4 ①: 以前は字句 → 展開・字句 → 語の 2 つのプロセスで共有する表を掛け、描くたびに引いていた）。
     */
    private static CornerRadius[] readCorners(String[] values) {
        CornerRadius[] out = new CornerRadius[4];
        for (int i = 0; i < 4; i++) {
            out[i] = CornerRadius.of(CssSyntax.splitOnWhitespace(CssSyntax.trim(CssSyntax.parseComponentValues(values[i]))));
        }
        return out;
    }

    /**
     * 四隅の楕円の半径。{@code {rx0..rx3, ry0..ry3}}（左上・右上・右下・左下の順）で、横は箱の幅、縦は箱の高さの % を解く。
     * 隣り合う角の半径の和が辺を越えるときは、全部の半径に同じ倍率を掛けて収める（CSS Backgrounds 3 §5.5）。
     * どちらかが 0 の角は直角（両方 0）。
     */
    private static final float[] ZERO_RADII_XY = new float[8];

    public static boolean hasNonZeroCornerRadius(ComputedStyle style) {
        VisualStyle v = style.typed().visual;
        return v.borderTopLeftRadius != null || v.borderTopRightRadius != null
                || v.borderBottomRightRadius != null || v.borderBottomLeftRadius != null;
    }

    private static final Object CORNER_RADII_KEY = new Object();

    /**
     * スタイルだけで決まる四隅の半径の形（M3f-3。{@link ComputedStyle#paintMemoSelf} に 1 度だけ置く不変の値）。半径が全部
     * 絶対の長さ（{@code %}・ビューポートの単位を含まない）なら、縮めない半径 {@code unscaled} と、縮めずに収まる箱の大きさの下限
     * {@code needW}・{@code needH} を持ち、読んだ角 {@code corners} は持たない（null）。それ以外は角を持ち、箱の寸法で解く。以前はスタイルに
     * 書き換える 1 枠の記憶を掛け、前に解いた箱の寸法と後から照らしていた。
     */
    private record CornerShape(CornerRadius[] corners, float[] unscaled, float needW, float needH) {
        static CornerShape of(ComputedStyle style) {
            String[] values = cornerRadiusValues(style);
            if (!isFixedRadiusValues(values)) return new CornerShape(readCorners(values), null, 0f, 0f);
            float[] r = scanFixedRadii(values, style.fontSizePx(), style.rootFontSizePx());
            if (r == null) {
                r = cornerRadiiXY(readCorners(values), Float.MAX_VALUE, Float.MAX_VALUE, 0f, 0f, style.fontSizePx(), style.rootFontSizePx());
            }
            // 絶対の長さの半径は縮めない値だけを持つ（読んだ字句の列はスタイルごとに持たない。保持ヒープ。M8-4 ①）
            return new CornerShape(null, r, Math.max(r[0] + r[1], r[3] + r[2]), Math.max(r[4] + r[7], r[5] + r[6]));
        }
    }

    /**
     * 絶対の長さの角の値（{@code 8px}・{@code 1em 4px}。数と英字の単位の 1〜2 語）を、字句の木も部分の文字列も作らずに縮めない半径
     * {@code {rx0..rx3, ry0..ry3}} へ（スタイルが変わるたびに読むので割り当てない。M8-4 ①: 以前はプロセスで共有する表に語を覚えていた）。
     * 数式・逃がし文字などを含めば null（呼び手が字句解析で読む）。
     */
    private static float[] scanFixedRadii(String[] values, float fontSize, float rootFontSize) {
        float[] out = new float[8];
        Metrics m = null;
        for (int i = 0; i < 4; i++) {
            String v = values[i];
            int n = v.length(), s = 0, e = n;
            while (s < e && v.charAt(s) == ' ') s++;
            while (e > s && v.charAt(e - 1) == ' ') e--;
            int space = v.indexOf(' ', s);
            int xEnd = space >= 0 && space < e ? space : e, yStart = xEnd;
            while (yStart < e && v.charAt(yStart) == ' ') yStart++;
            if (yStart == e) yStart = s; // 1 語の角は横と縦が同じ
            int yEnd = yStart == s ? xEnd : e;
            if (m == null) m = Metrics.of(Float.MAX_VALUE, 0f, 0f, fontSize, rootFontSize);
            float rx = scanLength(v, s, xEnd, m), ry = scanLength(v, yStart, yEnd, m);
            if (Float.isNaN(rx) || Float.isNaN(ry)) return null;
            if (rx <= 0 || ry <= 0) rx = ry = 0;
            out[i] = rx;
            out[4 + i] = ry;
        }
        return out;
    }

    /** {@code v} の {@code [from, to)} の長さ（px）。単位の無い数は 0（{@link #parseDim} と同じ）、読めない字句は NaN。 */
    private static float scanLength(String v, int from, int to, Metrics m) {
        if (from >= to) return Float.NaN;
        int unitAt = NumberScan.unitStart(v, from, to);
        if (unitAt < 0) return Float.NaN;
        if (unitAt == to) return 0f;
        CssUnits.Unit u = CssUnits.of(v, unitAt, to);
        if (u == null || u.category != CssUnits.Category.LENGTH) return Float.NaN;
        return (float) NumberScan.value(v, from, unitAt) * lengthUnitInPixels(u, m);
    }

    private static CornerShape cornerShape(ComputedStyle style) {
        return style.paintMemoSelf(CORNER_RADII_KEY, CornerShape::of);
    }

    /**
     * 半径が全部絶対の長さのとき、縮めない四隅の半径（スタイルごとに 1 つの実体。呼び出し側は書き換えないこと）。{@code %}・ビューポートの
     * 単位を含むか、角丸が無ければ null。{@link #cornerRadiiXYShared} がこの実体を返したら、箱の寸法で縮めていない。
     */
    public static float[] unscaledCornerRadii(ComputedStyle style) {
        return hasNonZeroCornerRadius(style) ? cornerShape(style).unscaled : null;
    }

    /**
     * 読み取り専用の四隅の楕円半径（呼び出し側は配列を書き換えないこと）。スタイルと箱の寸法・ビューポートだけで決まる純な関数で、
     * 縮めずに収まる絶対の長さの半径はスタイルごとの 1 つの実体（{@link #unscaledCornerRadii}）を返す。
     */
    public static float[] cornerRadiiXYShared(ComputedStyle style, float w, float h, float rootW, float rootH) {
        if (!hasNonZeroCornerRadius(style)) return ZERO_RADII_XY;
        CornerShape shape = cornerShape(style);
        float[] r = shape.unscaled;
        if (r == null) return cornerRadiiXY(shape.corners, w, h, rootW, rootH, style.fontSizePx(), style.rootFontSizePx());
        if (w >= shape.needW && h >= shape.needH) return r;
        // 絶対の長さは箱の寸法に依らないので、縮める倍率だけを掛ける（CSS Backgrounds 3 §5.5）
        float f = 1f;
        if (r[0] + r[1] > w) f = Math.min(f, w / (r[0] + r[1]));
        if (r[3] + r[2] > w) f = Math.min(f, w / (r[3] + r[2]));
        if (r[4] + r[7] > h) f = Math.min(f, h / (r[4] + r[7]));
        if (r[5] + r[6] > h) f = Math.min(f, h / (r[5] + r[6]));
        float[] out = new float[8];
        for (int i = 0; i < 8; i++) out[i] = r[i] * f;
        return out;
    }

    public static float[] cornerRadiiXY(ComputedStyle style, float w, float h, float rootW, float rootH) {
        // スタイルと箱の大きさだけで決まる。呼び出し側が書き換えても壊れないよう、写しを返す
        return cornerRadiiXYShared(style, w, h, rootW, rootH).clone();
    }

    private static String[] cornerRadiusValues(ComputedStyle style) {
        VisualStyle v = style.typed().visual;
        String[] values = new String[4];
        for (int i = 0; i < 4; i++) {
            String value = cornerRadiusField(v, i);
            values[i] = value != null ? value : "0";
        }
        return values;
    }

    private static boolean isFixedRadiusValues(String[] values) {
        for (int i = 0; i < values.length; i++) {
            String v = values[i];
            // 単位は CssUnits の表で引く（M8-4 ①。以前は vw・vh・vmin・vmax の部分文字列で、svh・cqw などを固定と読んだ）
            if (v != null && UnitText.hasPercentOrViewportUnit(v)) return false;
        }
        return true;
    }

    /**
     * {@code border-radius} のショートハンドの形（{@code 10px 20px / 5px} など）を 1 回だけ角ごとに読んだ半径。{@code clip-path:
     * inset(... round ...)} の算出値が持ち（{@code ClipPath}。M9-3A）、箱の寸法が分かったときに {@link #resolve} で解く。読めない値は全部 0。
     */
    static final class Radii {
        private final CornerRadius[] corners;

        Radii(List<ComponentValue> borderRadius) {
            Map<String, ParsedValue> expanded = ShorthandExpanders.borderRadius(ParsedValue.of(borderRadius));
            corners = new CornerRadius[4];
            for (int i = 0; i < 4; i++) {
                ParsedValue v = expanded.get(CORNER_PROPERTIES[i]);
                if (v != null) corners[i] = CornerRadius.of(CssSyntax.splitOnWhitespace(v.values()));
            }
        }

        /** 箱 {@code w × h} の四隅の楕円の半径 {@code {rx0..rx3, ry0..ry3}}（辺に収まるよう縮める）。 */
        float[] resolve(float w, float h, float rootW, float rootH, float fontSize, float rootFontSize) {
            return cornerRadiiXY(corners, w, h, rootW, rootH, fontSize, rootFontSize);
        }
    }

    private static float[] cornerRadiiXY(CornerRadius[] corners, float w, float h, float rootW, float rootH,
                                         float fontSize, float rootFontSize) {
        float[] out = new float[8];
        for (int i = 0; i < 4; i++) {
            CornerRadius c = corners[i];
            if (c == null) continue;
            float rx = parseDim(c.x, Metrics.of(w, rootW, rootH, fontSize, rootFontSize));
            float ry = parseDim(c.y, Metrics.of(h, rootW, rootH, fontSize, rootFontSize));
            if (rx <= 0 || ry <= 0) rx = ry = 0;
            out[i] = rx;
            out[4 + i] = ry;
        }
        float f = 1f;
        if (out[0] + out[1] > w) f = Math.min(f, w / (out[0] + out[1]));
        if (out[3] + out[2] > w) f = Math.min(f, w / (out[3] + out[2]));
        if (out[4] + out[7] > h) f = Math.min(f, h / (out[4] + out[7]));
        if (out[5] + out[6] > h) f = Math.min(f, h / (out[5] + out[6]));
        if (f < 1f) for (int i = 0; i < 8; i++) out[i] *= f;
        return out;
    }

    // ==========================================
    // 数式（CSS Values 4 §10。木は {@link CssMath}）
    // ==========================================

    /** 量の次元。{@code PERCENT} は割合のまま扱う文脈（{@code %} を長さにしない）でだけ現れる。 */
    public enum Dimension { NUMBER, LENGTH, PERCENT, ANGLE, TIME, RESOLUTION }

    /**
     * 数式の値。{@code value} の単位は、長さが px、角度が度、時間が秒、解像度が dppx、数と割合はそのまま。
     */
    public record Quantity(double value, Dimension dimension) {

        /** 長さの文脈で使う px。数（{@code calc(10)}）は長さにならない（CSS Values 4 §10.9。M7-2a で px 扱いを廃止）。 */
        double toLengthPixels() {
            return dimension == Dimension.LENGTH ? value : Double.NaN;
        }
    }

    /** 数式の文字列を評価する。式でない、型が合わない、読めないときは null。 */
    public static Quantity evaluateMath(String text, Metrics metrics) {
        return CssMath.evaluate(CssMath.parse(text), metrics, Map.of());
    }

    /**
     * 名前（{@code r} / {@code h} など）を数として読める数式を評価する。{@code %} は長さにせず割合（{@code PERCENT}）のまま返す。
     * 色の相対構文の成分に使う。式でない・型が合わないときは null。
     */
    static Quantity evaluateMath(CssSyntax.Function function, Map<String, Double> keywords) {
        Metrics typed = new Metrics(Float.NaN, 0, 0, 16, 16, 0, 0, Float.NaN, Float.NaN);
        return CssMath.evaluate(CssMath.parse(function), typed, keywords);
    }

    /** 長さの単位か（{@code px}・{@code em}・{@code vw}・{@code cqw}・{@code mm} など）。 */
    public static boolean isLengthUnit(String unit) {
        return CssUnits.isLength(unit);
    }

    /** {@code calc()} などの数式の関数名か。 */
    public static boolean isMathFunction(String name) {
        return CssMath.isMathFunction(name);
    }
}