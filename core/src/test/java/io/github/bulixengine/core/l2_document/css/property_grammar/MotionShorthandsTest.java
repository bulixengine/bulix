package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction;
import io.github.bulixengine.core.l2_document.css.animation.AnimationTiming;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.DeclaredMotion;
import io.github.bulixengine.core.l2_document.css.computed_style.VisualStyle;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-323B の 2: {@code transition} と {@code animation} は、ほかのショートハンドと同じくロングハンドへ展開し（{@link MotionShorthands}）、
 * ロングハンドの値は宣言を読むときに 1 回だけ型付きの列（{@code MotionList}）にする。再現: 一括指定とロングハンドを文字列のまま別々に持ち、
 * 読むたびに合わせていたので、後に書いた一括指定が先のロングハンドを初期値へ戻さなかった。
 */
class MotionShorthandsTest {

    @Test
    void aLaterShorthandResetsTheLonghands() {
        assertEquals("0s", computed("transition-duration: 2s; transition: none", "transition-duration"));
        assertFalse(DeclaredMotion.mayTransition(style("transition-duration: 2s; transition: none")), "先の長さで遷移を始めない");
        assertEquals("0s", computed("animation-delay: 3s; animation: spin 1s", "animation-delay"));
        assertEquals("1", computed("animation-iteration-count: infinite; animation: spin 1s", "animation-iteration-count"));
        assertEquals("5s", computed("animation: spin 1s; animation-duration: 5s", "animation-duration"), "後のロングハンドは勝つ");
    }

    @Test
    void wordsGoToTheirComponents() {
        String all = "anim paused both reverse 4 1s -3s cubic-bezier(0, -2, 1, 3)";
        assertEquals("1s", computed("animation: " + all, "animation-duration"));
        assertEquals("-3s", computed("animation: " + all, "animation-delay"), "2 つ目の時間は遅れ");
        assertEquals("cubic-bezier(0, -2, 1, 3)", computed("animation: " + all, "animation-timing-function"));
        assertEquals("anim", computed("animation: " + all, "animation-name"));
        assertEquals("0s, 1s", computed("animation: anim paused both reverse, 4 1s -3s", "animation-duration"), "書かない成分は組ごとに初期値");
        assertEquals("anim, none", computed("animation: anim paused both reverse, 4 1s -3s", "animation-name"));
        assertEquals("all, top", computed("transition: 1s -3s, ease-in top", "transition-property"));
    }

    @Test
    void theShorthandIsSerializedInItsShortestForm() {
        assertEquals("1s cubic-bezier(0, -2, 1, 3) -3s 4 reverse both paused anim",
                computed("animation: anim paused both reverse 4 1s -3s cubic-bezier(0, -2, 1, 3)", "animation"));
        assertEquals("none", computed("animation: none", "animation"));
        assertEquals("none, none", computed("animation: none, none", "animation"));
        assertEquals("0s 1s", computed("animation-delay: 1s", "animation"), "遅れだけでは長さと読める");
        assertEquals("all", computed("", "transition"));
        assertEquals("top 1s cubic-bezier(0, -2, 1, 3) -3s", computed("transition: 1s -3s cubic-bezier(0, -2, 1, 3) top", "transition"));
        assertEquals("", computed("transition: 1s, 2s; transition-property: top", "transition"), "組の数が揃わなければ 1 つでは書けない");
    }

    @Test
    void invalidGroupsAreRejected() {
        for (String v : List.of("1s 2s 3s", "-1s -2s", "steps(1) steps(2)", "none top", "none, top", "initial 1s")) {
            assertFalse(DeclarationCheck.accepts("transition", v), v);
        }
        for (String v : List.of("1s 2s 3s", "-1s -2s", "1 2", "paused running paused anim", "both backwards forwards anim")) {
            assertFalse(DeclarationCheck.accepts("animation", v), v);
        }
    }

    /** 長さを書かないアニメーションは 0 秒（以前は 1 秒動いた）。複数の名前は、在る @keyframes のうち最後の組が動く。 */
    @Test
    void theTimingComesFromTheLastKnownGroup() {
        assertEquals(1, timing("animation: spin", "spin").durationMs(), "0 秒（区間の計算のため 1 ms に丸める）");
        String two = "animation: spin 1s, fade 2s linear 3s infinite alternate forwards";
        assertEquals(new AnimationTiming("fade", 2000, 3000, Float.POSITIVE_INFINITY, AnimationSpec.Direction.ALTERNATE,
                AnimationSpec.FillMode.FORWARDS, EasingFunction.LINEAR, false), timing(two, "spin", "fade"));
        assertEquals("spin", timing(two, "spin").name(), "在らない名前の組は動かない");
        assertEquals(1000, timing(two, "spin").durationMs());
        assertNull(timing(two, "other"));
        assertEquals("none", timing("animation-name: \"none\"; animation-duration: 1s", "none").name(), "文字列の none は名前");
        assertNull(timing("animation-name: none; animation-duration: 1s", "none"));
        assertTrue(timing("animation-name: spin; animation-play-state: paused", "spin").paused());
    }

    /** 長さ 0 の回は何度重ねても 0 秒（Web Animations 1 §4.6.2）。無限に重ねても、すぐ終わって起床も求めない。 */
    @Test
    void anEndlessAnimationWithoutADurationIsOver() {
        AnimationTiming t = timing("animation: spin infinite", "spin");
        assertFalse(t.activeAt(2), "終わっている");
        assertTrue(Float.isNaN(t.progressPct(500)), "forwards が無ければ元の姿");
        assertEquals(100f, timing("animation: spin infinite forwards", "spin").progressPct(500), "forwards は終わりの姿");
        assertTrue(timing("animation: spin 1s infinite", "spin").activeAt(1e9));
    }

    private static AnimationTiming timing(String declarations, String... keyframes) {
        return AnimationTiming.of(style(declarations), Set.of(keyframes)::contains);
    }

    /** 宣言の列 {@code declarations} だけを持つ要素の群。 */
    private static VisualStyle style(String declarations) {
        java.util.Map<String, String> map = new java.util.LinkedHashMap<>();
        for (CssSyntax.Declaration d : CssSyntax.parseDeclarationList(declarations)) map.put(d.name(), CssSyntax.serialize(CssSyntax.trim(d.value())));
        return ComputedStyle.of(map, 16f, 16f).typed().visual;
    }

    private static String computed(String declarations, String property) {
        try (View view = BulixEngine.html("<div id=t style='" + declarations + "'></div>").size(200, 100).manualTime().build()) {
            view.frame(0, true);
            return view.window().getComputedStyle(view.window().getDocument().getElementById("t")).getPropertyValue(property);
        }
    }
}
