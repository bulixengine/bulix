package io.github.bulixengine.core.l2_document.css.animation;

import io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction;

import io.github.bulixengine.core.l2_document.css.at_rule_types.KeyframeBlock;
import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.VisualStyle;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransformList;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code @keyframes} の変形の 4 つのプロパティ（{@code translate}・{@code rotate}・{@code scale}・{@code transform}）の、プロパティごとの
 * キーフレームの列（BX-329 ⑤）。値は算出値の関数の列（{@link TransformList}。長さは px か {@code %}。{@code NamedRules}）のまま持ち、補間は描画の側が
 * 関数ごとに行う（{@code TransformMix}）。
 *
 * <p>プロパティごとに、そのプロパティを宣言したキーフレームだけを並べる（CSS Animations 1 §4.2。宣言しないキーフレームは間に入らない）。
 * 0% か 100% に宣言が無ければ、要素自身の値がその端になる。どのキーフレームも宣言しないプロパティは要素自身の値のまま動かない。</p>
 *
 * <p>何が壊れていたか: 以前は描画の側がキーフレームの字句を移動・回転・拡大の数へ潰し、ビューポートを 0・字の大きさを 16px に固定して解き
 * （{@code translateX(10vw)} が動かず、{@code 2em} が 32px）、変形を宣言しないキーフレームを恒等の変形として間に入れた。</p>
 */
public final class KeyframeTransforms {
    private final float[][] pcts;
    private final TransformList[][] values;
    /** 段の緩急（次の段までの区間に使う。null は要素の緩急）。 */
    private final EasingFunction[][] easings;

    private KeyframeTransforms(float[][] pcts, TransformList[][] values, EasingFunction[][] easings) {
        this.pcts = pcts;
        this.values = values;
        this.easings = easings;
    }

    /**
     * キーフレーム {@code source} を、要素のスタイル {@code base}（暗黙の端の値）で読む。どのキーフレームも変形のプロパティを宣言しなければ null。
     */
    public static KeyframeTransforms of(Keyframes source, Style base) {
        if (source == null) return null;
        VisualStyle v = base.visual;
        TransformList[] own = {v.translate, v.rotate, v.scale, v.transform};
        float[][] pcts = new float[4][];
        TransformList[][] values = new TransformList[4][];
        EasingFunction[][] easings = new EasingFunction[4][];
        boolean any = false;
        List<KeyframeBlock> blocks = new ArrayList<>(source.blocks());
        blocks.sort((a, b) -> Float.compare(a.percent(), b.percent())); // 同じ進行度は出現の順のまま（後の宣言が勝つ）
        for (int p = 0; p < 4; p++) {
            List<Float> ps = new ArrayList<>();
            List<TransformList> vs = new ArrayList<>();
            List<EasingFunction> es = new ArrayList<>();
            for (KeyframeBlock block : blocks) {
                if (!block.declaresTransform(p)) continue;
                TransformList value = block.transform(p); // 規則を読むときに 1 度だけ読んだ関数の列（BX-329 ③）
                float pct = block.percent();
                if (!ps.isEmpty() && ps.getLast() == pct) {
                    vs.set(vs.size() - 1, value);
                    es.set(es.size() - 1, block.easing());
                } else {
                    ps.add(pct);
                    vs.add(value);
                    es.add(block.easing());
                }
            }
            if (ps.isEmpty()) {
                pcts[p] = new float[]{0f};
                values[p] = new TransformList[]{own[p]};
                easings[p] = new EasingFunction[1];
                continue;
            }
            any = true;
            if (ps.getFirst() > 0f) {
                ps.addFirst(0f);
                vs.addFirst(own[p]);
                es.addFirst(null);
            }
            if (ps.getLast() < 100f) {
                ps.add(100f);
                vs.add(own[p]);
                es.add(null);
            }
            float[] pa = new float[ps.size()];
            for (int i = 0; i < pa.length; i++) pa[i] = ps.get(i);
            pcts[p] = pa;
            values[p] = vs.toArray(TransformList[]::new);
            easings[p] = es.toArray(EasingFunction[]::new);
        }
        if (!any) return null;
        return new KeyframeTransforms(pcts, values, easings);
    }

    /** プロパティ {@code property} のキーフレームの数（宣言が無ければ要素自身の値の 1 つ）。 */
    public int size(int property) {
        return pcts[property].length;
    }

    /** プロパティ {@code property} の {@code i} 番目のキーフレームの進行度（0〜100。昇順）。 */
    public float pct(int property, int i) {
        return pcts[property][i];
    }

    /** プロパティ {@code property} の {@code i} 番目のキーフレームの値（null・{@code none} は変形なし）。 */
    public TransformList value(int property, int i) {
        return values[property][i];
    }

    /** プロパティ {@code property} の {@code i} 番目のキーフレームから次までの緩急（null は要素の緩急）。 */
    public EasingFunction easing(int property, int i) {
        return easings[property][i];
    }
}
