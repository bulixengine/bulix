package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.api.EnderEngine;
import com.nishiyu.enderframelib.api.WebViewSurface;
import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.scene.MotionCurve;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code @starting-style}（CSS Transitions 2 §3.2）の基盤と、補間のチャネルの表の一本化（M7-3b）を、時刻を注入した描画
 * （{@code manualTime}・{@code frame(nowMs)}）と {@code getComputedStyle} で確かめる。
 */
class StartingStyleAndMotionChannelTest {

    private static final String PAGE = "<html><head><style>"
            + "body{margin:0}"
            // 描画の側のチャネル（不透明度）と、論理の側（幅）。前のスタイルの無い要素だけが @starting-style から始まる
            + "#f{width:10px;height:10px;opacity:1;transition:opacity 1000ms linear}"
            + "#g{height:10px;width:100px;transition:width 1000ms linear}"
            + ".hide{display:none}"
            + "@starting-style{#f{opacity:0}}"
            + "#g{@starting-style{width:0px}}"
            + "#h{width:10px;height:10px;opacity:1}"
            + "@starting-style{#h{opacity:0}}"
            + "@keyframes fade{from{opacity:0%}to{opacity:100%}}"
            + "#k{width:10px;height:10px} #k.go{animation:fade 1000ms linear}"
            + "</style></head><body><div id=f class=hide></div><div id=g class=hide></div><div id=h></div><div id=k></div></body></html>";

    private static String computed(WebViewSurface s, String id, String property) {
        return s.dom().getComputedStyle(s.dom().getElementById(id)).getPropertyValue(property);
    }

    /** 再現: 以前は {@code @starting-style} を知らないアットルールとして捨て、現れた要素は遷移せずに目標の値だった。 */
    @Test
    void anElementThatAppearsTransitionsFromItsStartingStyle() {
        try (WebViewSurface s = EnderEngine.html(PAGE).size(400, 300).manualTime().build()) {
            s.frame(0, true);
            Element f = s.dom().getElementById("f");
            Element g = s.dom().getElementById("g");
            f.setAttribute("class", "");
            g.setAttribute("class", "");
            s.frame(100, false);
            assertEquals("0", computed(s, "f", "opacity"), "始まった時刻は @starting-style の値");
            assertEquals("0px", computed(s, "g", "width"), "入れ子の @starting-style も同じ");
            s.frame(600, false);
            assertEquals("0.5", computed(s, "f", "opacity"));
            assertEquals("50px", computed(s, "g", "width"));
            s.frame(1200, false);
            assertEquals("1", computed(s, "f", "opacity"));
            assertEquals("100px", computed(s, "g", "width"));
            // 箱を作っている間の変化は前のスタイルから始まる（@starting-style は効かない）
            g.setAttribute("style", "width: 60px");
            s.frame(1300, false);
            assertEquals("100px", computed(s, "g", "width"), "前のスタイルがある要素は前の値から");
            s.frame(1800, false);
            assertEquals("80px", computed(s, "g", "width"));
        }
    }

    @Test
    void startingStyleRulesDoNotApplyOutsideTheStartOfATransition() {
        try (WebViewSurface s = EnderEngine.html(PAGE).size(400, 300).manualTime().build()) {
            s.frame(0, true);
            assertEquals("1", computed(s, "h", "opacity"), "遷移を宣言しない要素には掛からない");
            s.frame(500, false);
            assertEquals("1", computed(s, "h", "opacity"));
        }
    }

    /** 再現: 以前はキーフレームの {@code opacity} を数としてしか読まず、割合（{@code 0%}）の宣言は捨てていた。 */
    @Test
    void keyframesReadOpacityPercentagesThroughTheChannelTable() {
        try (WebViewSurface s = EnderEngine.html(PAGE).size(400, 300).manualTime().build()) {
            s.frame(0, true);
            s.dom().getElementById("k").setAttribute("class", "go");
            s.frame(100, false);
            assertEquals("0", computed(s, "k", "opacity"));
            s.frame(600, false);
            assertEquals("0.5", computed(s, "k", "opacity"));
        }
    }

    /** 遷移の対象・キーフレームの読み分け・二重に動かさない線引きが引く 1 つの表（宣言の表の {@code .channel}）。 */
    @Test
    void oneChannelTableDrivesTransitionsKeyframesAndTheStyleAnimator() {
        assertEquals(AnimationSpec.CH_BG_COLOR, PropertyRegistry.motionChannel("background"), "ショートハンドはロングハンドの和");
        assertEquals(AnimationSpec.CH_TRANSFORM, PropertyRegistry.motionChannel("TRANSLATE"), "大文字小文字を区別しない");
        assertEquals(0, PropertyRegistry.motionChannel("border-top-color"), "枠線の色は論理の側");
        // 遷移の組はプロパティごと（論理の側と描画の側の 1 か所。M9-4 ①）: ショートハンドはロングハンドを挙げ、none は何も始めない
        java.util.List<TransitionTiming> specs = java.util.List.of(new TransitionTiming("opacity", 100, 0, com.nishiyu.enderframelib.core.css.model.EasingFunction.of("linear")),
                new TransitionTiming("background", 200, 0, com.nishiyu.enderframelib.core.css.model.EasingFunction.of("linear")));
        assertEquals(100, TransitionStarts.starting(specs, "opacity").durationMs());
        assertEquals(200, TransitionStarts.starting(specs, "background-color").durationMs());
        assertNull(TransitionStarts.starting(specs, "color"));
        assertNull(TransitionStarts.starting(java.util.List.of(new TransitionTiming("none", 0, 0, com.nishiyu.enderframelib.core.css.model.EasingFunction.of("ease"))), "opacity"));
        assertEquals(300, TransitionStarts.starting(java.util.List.of(new TransitionTiming("width", 100, 0, com.nishiyu.enderframelib.core.css.model.EasingFunction.of("ease")),
                new TransitionTiming("all", 300, 0, com.nishiyu.enderframelib.core.css.model.EasingFunction.of("ease"))), "opacity").durationMs(), "後の組が勝つ");
        int union = 0;
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            int ch = PropertyRegistry.motionChannel(p.name());
            union |= ch;
            if (ch != 0 && !p.isShorthand()) assertTrue(p.animatable(), p.name() + ": チャネルを持つロングハンドは補間する");
        }
        assertEquals(MotionCurve.ALL_CHANNELS, union, "MotionCurve の全チャネルが表に載る");
    }
}
