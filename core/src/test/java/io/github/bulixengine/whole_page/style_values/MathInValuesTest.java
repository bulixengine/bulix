package io.github.bulixengine.whole_page.style_values;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 数・割合・角度・整数を書ける所には、数式も書ける（CSS Values 4 §10.1。BX-399B・不具合 50。{@code NumericValues}）。{@code ~} で挟んだ値をそのまま書いた
 * 頁と {@code calc()} で包んだ頁は同じ絵になり、宣言の無い頁とは違う絵になる（見本が空回りしていない）。
 */
class MathInValuesTest {
    private static final String BOX = "<div style='width:60px;height:40px;background:#8cf;%s'>a b cc dd</div><p style='margin:0;background:#fc8'>x</p>";
    private static final String MOVING = "<style>@keyframes z{from{%1$s}to{%1$s}}</style><div style='width:60px;height:40px;background:#8cf;animation:z 1s -.6s paused linear'>a b</div>";

    @Test
    void declarations() {
        check(BOX, "opacity:~.5~", "opacity:~50%~", "scale:~2~", "scale:~150%~ ~2~", "rotate:~30deg~", "rotate:0 0 1 ~30deg~", "translate:~10px~ ~20%~", "transform:rotate(~30deg~)",
                "transform:scale(~2~,~1.5~)", "transform:skewX(~20deg~)", "transform:matrix(~1~,~.2~,~0~,~1.5~,~10~,~5~)", "transform:perspective(~100px~) rotateY(~40deg~)", "line-height:~2~", "font-weight:~800~", "aspect-ratio:~3~ / ~1~;height:auto",
                "filter:brightness(~.3~)", "filter:brightness(~30%~)", "filter:hue-rotate(~90deg~)", "filter:blur(~2px~)", "filter:opacity(~.4~)", "filter:invert(~1~)", "filter:drop-shadow(~5px~ ~5px~ ~0px~ red)",
                "background:linear-gradient(~45deg~,red,blue)", "background:linear-gradient(red ~20%~,blue ~30%~)", "background:conic-gradient(from ~90deg~,red,blue)", "background:linear-gradient(red,blue) ~10px~ ~5px~ / ~20px~ ~15px~ no-repeat",
                "border:5px solid;border-image:linear-gradient(red,blue) ~1~", "clip-path:polygon(~0px~ 0,~30px~ 0,0 ~30px~)", "clip-path:circle(~10px~ at ~50%~ 20px)", "clip-path:inset(~5px~ round ~4px~)", "clip-path:shape(from 0 0,arc to 40px 40px of 40px 20px rotate ~30deg~,line to 0 40px,close)", "mask:linear-gradient(~90deg~,#000,transparent)",
                "color:rgb(~200~ ~20~ ~90~)", "color:hsl(~200deg~ ~80%~ ~40%~)", "color:color-mix(in srgb, red ~30%~, blue)");
    }

    @Test
    void keyframes() {
        for (String page : new String[]{MOVING, MOVING.replace("from{%1$s}", "")}) check(page, "opacity:~.2~", "opacity:~20%~", "scale:~2~", "rotate:~45deg~", "translate:~20px~ 0", "transform:rotate(~45deg~) scale(~2~)", "width:~100px~", "line-height:~3~", "filter:brightness(~.3~)", "filter:hue-rotate(~90deg~)",
                "color:rgb(~200~ 0 0)", "color:color-mix(in srgb, red ~30%~, blue)", "font-weight:~900~",
                "letter-spacing:~6px~", "border-radius:~20px~", "transform:translateX(~40px~)", "translate:~50%~");
    }

    @Test
    void integersAndItems() {
        check("<style>i{display:block}i::before{content:counter(a)}</style><div style='%s'><i></i></div>", "counter-reset:a ~2~", "counter-set:a ~7~", "counter-increment:a ~3~ a ~4~");
        check("<div style='display:flex;width:200px'><i style='background:#8cf;%s'>a</i><i style='background:#fc8'>b</i><i>c</i></div>", "flex-grow:~1~", "flex:~1~ ~1~ ~10px~", "order:~2~");
        check("<style>@keyframes g{to{%s}}</style><div style='display:flex;width:200px'><i style='background:#8cf;animation:g 1s -.6s paused linear'>a</i><i style='background:#fc8;flex-grow:1'>b</i></div>", "flex-grow:~3~", "order:~3~");
        check("<div style='display:grid;grid-template-columns:30px 30px 30px 30px'><i style='background:#8cf;%s'>a</i><i style='background:#fc8'>b</i></div>", "grid-column:~2~", "grid-column:span ~2~");
        check("<div style='display:grid;%s'><i style='background:#8cf'>a</i><i style='background:#fc8'>b</i><i>c</i></div>", "grid-template-columns:repeat(~2~, 40px)");
    }

    /** 式の結果: 整数は最も近い値、範囲の外は端の値（宣言は捨てない）。 */
    @Test
    void resultsAreRoundedAndClamped() {
        for (String[] c : new String[][]{{"filter:brightness(0)", "filter:brightness(calc(0 - 1))"}, {"filter:opacity(1)", "filter:opacity(calc(4 / 2))"}, {"color:color-mix(in srgb, red 100%, blue)", "color:color-mix(in srgb, red calc(60% * 2), blue)"},
                {"scale:3", "--s:calc(1 + 2);scale:var(--s)"}}) {
            assertEquals(hash(BOX.formatted(c[0])), hash(BOX.formatted(c[1])), c[1]);
        }
        String counter = "<style>i{display:block}i::before{content:counter(a)}</style><div style='counter-reset:a %s'><i></i></div>";
        assertEquals(hash(counter.formatted("3")), hash(counter.formatted("calc(5 / 2)")));
    }

    private static void check(String page, String... declarations) {
        int none = hash(page.formatted("--unused:0"));
        List<String> bad = new ArrayList<>();
        for (String d : declarations) {
            String[] parts = d.split("~", -1);
            StringBuilder plain = new StringBuilder(), math = new StringBuilder();
            for (int i = 0; i < parts.length; i++) {
                plain.append(parts[i]);
                math.append(i % 2 == 1 ? "calc(" + parts[i] + ")" : parts[i]);
            }
            int expected = hash(page.formatted(plain));
            if (expected == none) bad.add("見本が見えない: " + d);
            else if (expected != hash(page.formatted(math))) bad.add("数式と違う: " + d);
        }
        assertEquals(List.of(), bad);
    }

    private static int hash(String body) {
        String page = "<html><body style='margin:0'>" + body + "</body></html>";
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(240, 120, 1f); StandaloneHost host = new StandaloneHost(page, 240, 120, FontResolver.FALLBACK)) {
            host.clock(new Clock.Manual());
            host.frame(1000, sw, true);
            int[] out = new int[240 * 120];
            for (int i = 0; i < out.length; i++) out[i] = sw.pixmap().get(i % 240, i / 240);
            return Arrays.hashCode(out);
        }
    }
}
