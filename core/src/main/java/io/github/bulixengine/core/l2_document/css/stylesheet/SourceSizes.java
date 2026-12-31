package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l1_base.media.image_request.ImageChoice;
import io.github.bulixengine.core.l1_base.media.image_request.ImageSources;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthUnits;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import java.util.List;

/**
 * {@code <img sizes>} の描画幅（HTML §4.8.4.3.? の source size list）と、{@code srcset}・{@code sizes}・{@code src} の属性からの候補の選択。
 * 条件は文書の {@code @media} と同じ評価器（{@link AtRuleProcessor#evaluateMediaQuery}）、長さは {@code CssUnits}・{@code CssMath} で読む
 * （BX-330 ④。決定 DB）。字の単位（{@code em}・{@code rem}）は媒体の条件と同じく {@code font-size} の初期値が基準（Media Queries 4 §1.3）。
 *
 * <p>何が壊れていたか: 以前は {@code ImageSources}（第 2 層の {@code core.l1_base.media}。CSS の数式を参照できない）が、{@code px}・{@code vw}・
 * {@code vh}・{@code em}・{@code rem} だけの写しの単位の表と、空白で切って足し引きするだけの {@code calc()} と、幅と高さの範囲だけの
 * 媒体の条件を持っていた（§1.5 ⑦）。{@code calc(50vw - 2em)}（空白の無い {@code *}・{@code /}）・{@code min()}・{@code pt}・
 * {@code (orientation: landscape)} は読めず、次の候補か {@code 100vw} になった。{@code ImageSources} は描画幅を受け取って候補を選ぶだけにした。</p>
 */
public final class SourceSizes {
    private SourceSizes() {}

    /** {@code sizes} の描画幅（CSS px）。条件に合う最初の大きさ。無い・読めなければ {@code 100vw}。 */
    public static double evaluate(String sizes, double vw, double vh) {
        if (sizes == null || sizes.isBlank()) return vw;
        CssParser.MediaEnvironment env = CssParser.MediaEnvironment.of((int) Math.round(vw), (int) Math.round(vh));
        for (List<CssSyntax.ComponentValue> part : CssSyntax.split(CssSyntax.parseComponentValues(sizes), CssSyntax.Type.COMMA)) {
            List<CssSyntax.ComponentValue> p = CssSyntax.trim(part);
            if (p.isEmpty()) continue;
            List<CssSyntax.ComponentValue> cond = CssSyntax.trim(p.subList(0, p.size() - 1));
            if (!cond.isEmpty() && !AtRuleProcessor.evaluateMediaQuery(CssSyntax.serialize(cond), env)) continue;
            double v = size(p.getLast(), vw, vh);
            if (v >= 0) return v;
        }
        return vw;
    }

    /** 1 つの大きさ（{@code <length>}。割合は取らない）。負・読めない値は -1。式の結果の負は 0 に丸める。 */
    private static double size(CssSyntax.ComponentValue value, double vw, double vh) {
        UnitBasis basis = UnitBasis.initial((float) vw, (float) vh);
        if (value instanceof CssSyntax.Function f) {
            LengthResolver.Quantity q = CssMath.evaluate(f, CssMath.Env.of(basis));
            return q == null || q.dimension() != LengthResolver.Dimension.LENGTH ? -1 : Math.max(0, q.value());
        }
        CssSyntax.Token t = CssSyntax.tokenOf(value);
        float px = t == null ? Float.NaN : switch (t.type()) {
            case NUMBER -> t.number() == 0 ? 0 : Float.NaN; // 単位の無い数は 0 だけ
            case DIMENSION -> (float) LengthUnits.px(t.number(), t.unit(), basis);
            default -> Float.NaN;
        };
        return px >= 0 ? px : -1;
    }

    /**
     * {@code <img>} の {@code src} / {@code srcset} / {@code sizes} の値（無ければ null）から選ぶ。何も無ければ null。選ぶのは箱の組み立て
     * （{@code ReplacedInput}）の 1 か所だけで、寸法・描画・透過の当たり判定はその値を読む（BX-323B ②）。
     */
    public static ImageChoice forImg(String src, String srcset, String sizes, double vw, double vh, double dppx) {
        if (srcset == null || srcset.isBlank()) {
            return src == null || src.isBlank() ? null : new ImageChoice(src.trim(), 1);
        }
        return ImageSources.selectSrcset(srcset, () -> evaluate(sizes, vw, vh), src, dppx);
    }
}
