package io.github.bulixengine.core.l2_document.css.property_values.length_and_calc;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;

import java.util.List;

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
    public static CompiledLength compile(String val, List<ComponentValue> values) {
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

    // ==========================================
    // 数式（CSS Values 4 §10。木は {@link CssMath}）
    // ==========================================

    /** 量の次元。{@code PERCENT} は割合のまま扱う文脈（{@code %} を長さにしない）でだけ現れる。 */
    public enum Dimension {
        NUMBER(""), LENGTH(CssUnits.Category.LENGTH), PERCENT("%"), ANGLE(CssUnits.Category.ANGLE), TIME(CssUnits.Category.TIME),
        RESOLUTION(CssUnits.Category.RESOLUTION);

        /** 値（{@link Quantity}）を書き出すときの単位（{@code px}・{@code %}・{@code deg}・{@code s}・{@code dppx}。数は空）。 */
        public final String unit;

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