package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l1_base.kernel.style.CssUnits;

import io.github.bulixengine.core.l2_document.css.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.CssSyntax.Token;

import java.util.List;
import java.util.Map;

/**
 * 算出後の長さ（px・{@code %}・その 2 つの式）を px に解く。{@code %} の基準（箱の寸法）は使う段で決まるので、解くのはそこ。ほかの単位は、
 * スタイルの段が {@link LengthUnits} で px にしてあり、ここへは届かない（BX-399A）。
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

    /** 算出後の長さの種類。 */
    public enum Unit {
        /** px（と単位の無い 0） */
        PIXELS,
        /** % （親の対応する寸法が基準） */
        PERCENT,
        /** auto / 不正値（0 として扱う）。算出で px にしていない単位も表せないので、ここになる */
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

        /** px。{@code percentBase} は {@code %} の基準（px）。結果は丸めない（丸めは配置と描画がする）。 */
        public float resolve(float percentBase) {
            return switch (unit) {
                case PIXELS -> value;
                case PERCENT -> percentBase * value / 100f;
                case EXPRESSION -> {
                    Quantity q = expression instanceof CssSyntax.Function f ? CssMath.evaluate(f, CssMath.Env.computed(percentBase)) : null;
                    yield q == null ? 0 : sanitize(q.toLengthPixels());
                }
                case NONE -> 0;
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
            case NUMBER -> n == 0 ? new CompiledLength(Unit.PIXELS, 0f, raw) : CompiledLength.ZERO; // 単位の無い数は 0 だけ（BX-317A）
            case PERCENTAGE -> new CompiledLength(Unit.PERCENT, n, raw);
            case DIMENSION -> {
                float px = (float) LengthUnits.px(t.number(), t.unit(), null); // 基準の要る単位は算出で px になっているはず
                yield Float.isNaN(px) ? CompiledLength.ZERO : new CompiledLength(Unit.PIXELS, px, raw);
            }
            default -> CompiledLength.ZERO;
        };
    }

    private static final String[] CORNER_PROPERTIES = {
            CssProperty.BORDER_TOP_LEFT_RADIUS, CssProperty.BORDER_TOP_RIGHT_RADIUS,
            CssProperty.BORDER_BOTTOM_RIGHT_RADIUS, CssProperty.BORDER_BOTTOM_LEFT_RADIUS};

    private static CornerRadius cornerRadiusField(VisualStyle v, int i) {
        return switch (i) {
            case 0 -> v.borderTopLeftRadius;
            case 1 -> v.borderTopRightRadius;
            case 2 -> v.borderBottomRightRadius;
            default -> v.borderBottomLeftRadius;
        };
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
     * スタイルだけで決まる四隅の半径の形（BX-286。{@link ComputedStyle#paintMemoSelf} に 1 度だけ置く不変の値）。半径が全部
     * 絶対の長さ（{@code %} を含まない）なら、縮めない半径 {@code unscaled} と、縮めずに収まる箱の大きさの下限
     * {@code needW}・{@code needH} を持ち、読んだ角 {@code corners} は持たない（null）。それ以外は角を持ち、箱の寸法で解く。以前はスタイルに
     * 書き換える 1 枠の記憶を掛け、前に解いた箱の寸法と後から照らしていた。
     */
    private record CornerShape(CornerRadius[] corners, float[] unscaled, float needW, float needH) {
        static CornerShape of(ComputedStyle style) {
            CornerRadius[] corners = new CornerRadius[4];
            boolean fixed = true;
            for (int i = 0; i < 4; i++) {
                corners[i] = cornerRadiusField(style.typed().visual, i);
                if (corners[i] != null && !corners[i].fixed()) fixed = false;
            }
            if (!fixed) return new CornerShape(corners, null, 0f, 0f);
            float[] r = cornerRadiiXY(corners, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE);
            // 絶対の長さの半径は縮めない値だけを持つ（読んだ角はスタイルごとに持たない。保持ヒープ。BX-325 ①）
            return new CornerShape(null, r, Math.max(r[0] + r[1], r[3] + r[2]), Math.max(r[4] + r[7], r[5] + r[6]));
        }
    }

    private static CornerShape cornerShape(ComputedStyle style) {
        return style.paintMemoSelf(CORNER_RADII_KEY, CornerShape::of);
    }

    /**
     * 半径が全部絶対の長さのとき、縮めない四隅の半径（スタイルごとに 1 つの実体。呼び出し側は書き換えないこと）。{@code %} を
     * 含むか、角丸が無ければ null。{@link #cornerRadiiXYShared} がこの実体を返したら、箱の寸法で縮めていない。
     */
    public static float[] unscaledCornerRadii(ComputedStyle style) {
        return hasNonZeroCornerRadius(style) ? cornerShape(style).unscaled : null;
    }

    /**
     * 読み取り専用の四隅の楕円半径（呼び出し側は配列を書き換えないこと）。スタイルと箱の寸法だけで決まる純な関数で、
     * 縮めずに収まる絶対の長さの半径はスタイルごとの 1 つの実体（{@link #unscaledCornerRadii}）を返す。
     */
    public static float[] cornerRadiiXYShared(ComputedStyle style, float w, float h) {
        if (!hasNonZeroCornerRadius(style)) return ZERO_RADII_XY;
        CornerShape shape = cornerShape(style);
        float[] r = shape.unscaled;
        if (r == null) return cornerRadiiXY(shape.corners, w, h, w, h);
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

    public static float[] cornerRadiiXY(ComputedStyle style, float w, float h) {
        // スタイルと箱の大きさだけで決まる。呼び出し側が書き換えても壊れないよう、写しを返す
        return cornerRadiiXYShared(style, w, h).clone();
    }

    /**
     * {@code border-radius} のショートハンドの形（{@code 10px 20px / 5px} など）を 1 回だけ角ごとに読んだ半径。{@code clip-path:
     * inset(... round ...)} の算出値が持ち（{@code ClipPath}。BX-323A）、箱の寸法が分かったときに {@link #resolve} で解く。読めない値は全部 0。
     */
    static final class Radii {
        private final CornerRadius[] corners;

        Radii(List<ComponentValue> borderRadius) {
            Map<String, ParsedValue> expanded = ShorthandExpanders.borderRadius(ParsedValue.of(borderRadius));
            corners = new CornerRadius[4];
            for (int i = 0; i < 4; i++) {
                ParsedValue v = expanded.get(CORNER_PROPERTIES[i]);
                if (v != null) corners[i] = CornerRadius.of(v.text(), CssSyntax.trim(v.values()));
            }
        }

        /**
         * 矩形 {@code w × h} の四隅の楕円の半径 {@code {rx0..rx3, ry0..ry3}}（辺に収まるよう縮める）。割合は基準の箱 {@code baseW × baseH} に対して。
         */
        float[] resolve(float w, float h, float baseW, float baseH) {
            return cornerRadiiXY(corners, w, h, baseW, baseH);
        }
    }

    private static float[] cornerRadiiXY(CornerRadius[] corners, float w, float h, float baseW, float baseH) {
        float[] out = new float[8];
        for (int i = 0; i < 4; i++) {
            CornerRadius c = corners[i];
            if (c == null) continue;
            float rx = c.x(baseW);
            float ry = c.y(baseH);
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
    public enum Dimension {
        NUMBER(""), LENGTH(CssUnits.Category.LENGTH), PERCENT("%"), ANGLE(CssUnits.Category.ANGLE), TIME(CssUnits.Category.TIME),
        RESOLUTION(CssUnits.Category.RESOLUTION);

        /** 値（{@link Quantity}）を書き出すときの単位（{@code px}・{@code %}・{@code deg}・{@code s}・{@code dppx}。数は空）。 */
        final String unit;

        Dimension(String unit) {
            this.unit = unit;
        }

        Dimension(CssUnits.Category category) {
            this(CssUnits.canonical(category).text);
        }
    }

    /**
     * 数式の値。{@code value} の単位は、長さが px、角度が度、時間が秒、解像度が dppx、数と割合はそのまま。
     */
    public record Quantity(double value, Dimension dimension) {

        /** 長さの文脈で使う px。数（{@code calc(10)}）は長さにならない（CSS Values 4 §10.9。BX-317A で px 扱いを廃止）。 */
        double toLengthPixels() {
            return dimension == Dimension.LENGTH ? value : Double.NaN;
        }
    }

    /** 数式の文字列を評価する。式でない、型が合わない、読めないときは null。 */
    public static Quantity evaluateMath(String text, CssMath.Env env) {
        return CssMath.evaluate(CssMath.parse(text), env);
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