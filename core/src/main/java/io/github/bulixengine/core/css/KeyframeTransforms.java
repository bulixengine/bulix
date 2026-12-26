package io.github.bulixengine.core.css;

import io.github.bulixengine.core.css.model.EasingFunction;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code @keyframes} の変形の 4 つのプロパティ（{@code translate}・{@code rotate}・{@code scale}・{@code transform}）の、プロパティごとの
 * キーフレームの列（M9-4 ⑤）。値は算出値の関数の列（{@link TransformList}）のまま持ち、長さを絶対にする文脈（要素の字の大きさ・根の字の大きさ・
 * ビューポート）を添える。補間は描画の側が関数ごとに行う（{@code TransformMix}）。
 *
 * <p>プロパティごとに、そのプロパティを宣言したキーフレームだけを並べる（CSS Animations 1 §4.2。宣言しないキーフレームは間に入らない）。
 * 0% か 100% に宣言が無ければ、要素自身の値がその端になる。どのキーフレームも宣言しないプロパティは要素自身の値のまま動かない。</p>
 *
 * <p>何が壊れていたか: 以前は描画の側がキーフレームの字句を移動・回転・拡大の数へ潰し、ビューポートを 0・字の大きさを 16px に固定して解き
 * （{@code translateX(10vw)} が動かず、{@code 2em} が 32px）、変形を宣言しないキーフレームを恒等の変形として間に入れた。</p>
 */
public final class KeyframeTransforms {
    /** プロパティの位置（合成の順。CSS Transforms 2 §6）。 */
    public static final int TRANSLATE = 0, ROTATE = 1, SCALE = 2, TRANSFORM = 3;

    private final float[][] pcts;
    private final TransformList[][] values;
    /** 段の緩急（次の段までの区間に使う。null は要素の緩急）。 */
    private final EasingFunction[][] easings;
    /** 長さを絶対にする文脈（要素の字の大きさ・根の字の大きさ・ビューポート）。 */
    public final float fontSize, rootFontSize, rootW, rootH;

    private KeyframeTransforms(float[][] pcts, TransformList[][] values, EasingFunction[][] easings, float fontSize, float rootFontSize,
                               float rootW, float rootH) {
        this.pcts = pcts;
        this.values = values;
        this.easings = easings;
        this.fontSize = fontSize;
        this.rootFontSize = rootFontSize;
        this.rootW = rootW;
        this.rootH = rootH;
    }

    /**
     * キーフレーム {@code source} を、要素のスタイル {@code base}（暗黙の端の値と字の大きさ）とビューポート {@code rootW × rootH} で読む。
     * どのキーフレームも変形のプロパティを宣言しなければ null。
     */
    public static KeyframeTransforms of(Keyframes source, Style base, float rootW, float rootH) {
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
                TransformList value = block.transform(p); // 規則を読むときに 1 度だけ読んだ関数の列（M9-4 ③）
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
        return new KeyframeTransforms(pcts, values, easings, base.inherited.fontSize, base.inherited.rootFontSizePx, rootW, rootH);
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
