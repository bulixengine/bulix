package io.github.bulixengine.whole_page.motion;

import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.at_rule_types.KeyframeBlock;
import io.github.bulixengine.core.l2_document.css.animation.KeyframeTransforms;
import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.Easings;
import io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-329 ③: {@code @keyframes} の描画の側のチャネルの値と緩急は、規則・スタイルを読むときに 1 度だけ型付きで読む。描画は型付きの値を読み、字句を
 * 読み直さない（番人 {@code css-parse}・{@code css-helper} の描画は 0）。以前は描画の {@code BoxAnimation} が文書を組むたびに不透明度の数・色・
 * {@code background} の展開を字句から読み、{@code KeyframeTransforms} が要素ごとに変形の関数の列を読み直し、曲線が緩急の字句から制御点を読んだ。
 */
class TypedKeyframesTest {

    private static Keyframes keyframes(String css, String name) {
        return CssParser.parse(css, 800).keyframes.get(name);
    }

    /** 段の値は規則を読むときに型付きで読む: 割合の不透明度・色・{@code background} の展開・変形の関数の列。読めない値はチャネルを立てない。 */
    @Test
    void blocksCarryTypedChannelValues() {
        Keyframes k = keyframes("@keyframes a { from { opacity: 40%; color: rgb(10, 20, 30); background: rgb(1, 2, 3) url(x.png) }"
                + " to { opacity: 2; transform: translateX(10px) rotate(90deg); scale: 2 } }", "a");
        KeyframeBlock from = k.blocks().get(0), to = k.blocks().get(1);
        assertEquals(AnimationSpec.CH_OPACITY | AnimationSpec.CH_COLOR | AnimationSpec.CH_BG_COLOR, from.defined());
        assertEquals(0.4f, from.opacity(), 1e-6f);
        assertEquals(0xFF0A141E, from.color());
        assertEquals(0xFF010203, from.bgColor(), "background のショートハンドを展開した背景色");
        assertFalse(from.declaresTransform(KeyframeBlock.TRANSFORM));

        assertEquals(AnimationSpec.CH_OPACITY | AnimationSpec.CH_TRANSFORM, to.defined());
        assertEquals(1f, to.opacity(), 0f, "1 を超える不透明度は 1 に収める");
        assertTrue(to.declaresTransform(KeyframeBlock.TRANSFORM) && to.declaresTransform(KeyframeBlock.SCALE));
        assertFalse(to.declaresTransform(KeyframeBlock.TRANSLATE));
        assertEquals(2, to.transform(KeyframeBlock.TRANSFORM).size());

        KeyframeBlock bad = keyframes("@keyframes b { 50% { opacity: var(--o) } }", "b").blocks().getFirst();
        assertEquals(AnimationSpec.CH_OPACITY, bad.declared(), "宣言は重ねの文脈の判定に残す");
        assertEquals(0, bad.defined(), "読めない値はチャネルを立てない（要素の値のまま）");
    }

    /** 同じ宣言の複数のセレクタは読んだ値を共有し、変形の列は要素ごとに読み直さない（同じ実体を返す）。 */
    @Test
    void stopsShareOneReadingAndElementsDoNotReparse() {
        Keyframes k = keyframes("@keyframes s { 0%, 50% { transform: translateX(5px) } 100% { transform: none } }", "s");
        KeyframeBlock a = k.blocks().get(0), b = k.blocks().get(1);
        assertEquals(0f, a.percent());
        assertEquals(50f, b.percent());
        assertSame(a.transform(KeyframeBlock.TRANSFORM), b.transform(KeyframeBlock.TRANSFORM));
        assertSame(a.declarations(), b.declarations());

        Style base = Style.ofMap(Map.of());
        KeyframeTransforms t1 = KeyframeTransforms.of(k, base), t2 = KeyframeTransforms.of(k, base);
        assertSame(a.transform(KeyframeBlock.TRANSFORM), t1.value(KeyframeBlock.TRANSFORM, 0));
        assertSame(t1.value(KeyframeBlock.TRANSFORM, 0), t2.value(KeyframeBlock.TRANSFORM, 0), "要素ごとに列を読み直さない");
        assertTrue(io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransformList.isNone(t1.value(KeyframeBlock.TRANSFORM, 2)), "none は変形なし");
    }

    /** 緩急は型付きの値: キーワードは共有の値、等しさと CSSOM の綴りは算出値の書き方、出力の範囲は作るときに 1 度だけ求める。 */
    @Test
    void easingIsATypedValue() {
        assertSame(EasingFunction.EASE, Easings.of((String) null));
        assertSame(EasingFunction.LINEAR, Easings.of(" linear "));
        assertEquals(Easings.of("cubic-bezier(.5, 2, .5, 1)"), Easings.of("cubic-bezier(.5, 2, .5, 1)"));
        assertNotEquals(Easings.of("ease"), Easings.of("ease-in"));
        EasingFunction over = Easings.of("cubic-bezier(.5, 2, .5, 1)");
        assertSame(over.outputRange(), over.outputRange());
        assertTrue(over.outputRange()[1] > 1f);
        assertEquals("cubic-bezier(0.5, 2, 0.5, 1)", over.text(), "算出値の書き方（CSSOM §6.7.2）");
        assertEquals(EasingFunction.EASE.apply(0.3f), Easings.of("nonsense(1)").apply(0.3f), 0f, "読めない指定は ease の曲線");

        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(100, 60, 1f);
             StandaloneHost v = new StandaloneHost("<html><body><div id='b' style='transition: opacity 1s cubic-bezier(0.1, 0.7, 1, 0.1)'></div>"
                     + "</body></html>", 100, 60, FontResolver.FALLBACK)) {
            v.frame(0, backend, true);
            HtmlElement b = (HtmlElement) v.root().getNodeById("b");
            assertEquals("cubic-bezier(0.1, 0.7, 1, 0.1)", ((HtmlDocument) v.root()).computedStyle(b).getPropertyValue("transition-timing-function"),
                    "CSSOM は型付きの値が持つ字句を返す");
        }
    }

    /** 描画は型付きの段から項目の値を作る: 宣言しないチャネルは要素の値で埋め、0%・100% の欠けは要素の値。不透明度の割合も描く。 */
    @Test
    void paintReadsTypedBlocks() {
        try (MotionTestPage page = new MotionTestPage("@keyframes f { 50% { opacity: 20% } }"
                + "#b { width: 40px; height: 40px; background: rgb(0, 0, 255); opacity: .8; animation: f 1s linear }", "<div id='b'></div>", 1_000)) {
            page.frame(1_250);
            int quarter = page.rgb(20, 20);
            page.frame(1_500);
            int mid = page.rgb(20, 20);
            // 青を白の上に不透明度 a で描くと赤は 255·(1 − a)。50% は 20%、25% は .8 と .2 の間の .5
            assertEquals(0.2f, 1f - ((mid >>> 16) & 0xFF) / 255f, 0.02f, "50% の段の不透明度 20%");
            assertEquals(0.5f, 1f - ((quarter >>> 16) & 0xFF) / 255f, 0.02f, "0% の欠けは要素の不透明度 .8");
        }
    }
}
