package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 登録したカスタムプロパティ（{@code @property}）の長さは、使う要素の実際の基準で px になる（BX-399B・不具合 45）。以前は値を解く前の見積もり
 * （{@code font-size} が {@code var()} なら親の字・行の高さは {@code normal}・書体なし・横書き）で解き、宣言を直に書いたときと幅が違った。
 */
class RegisteredPropertyUnitsTest {
    private static final String[] UNITS = {"em", "rem", "ex", "ch", "lh", "rlh", "vw", "vi", "vb", "cqw", "cqi", "cqb"};
    /** 字の大きさ・行の高さ・書体・書字方向の決まり方（{@code %s} に単位の付いた幅の宣言が入る）。 */
    private static final String[] ELEMENTS = {
            "font-size:var(--fs)", "font-size:2em", "font:italic 30px/2 monospace", "font:var(--font)", "line-height:3", "line-height:var(--lh)",
            "font-size:10cqw", "font-size:2rlh", "font-size:2lh", "writing-mode:vertical-rl", "writing-mode:var(--wm)", "font-family:var(--ff)", "font-size:larger"};

    @Test
    void lengthsResolveAgainstTheElementThatUsesThem() {
        StringBuilder wrong = new StringBuilder();
        for (String element : ELEMENTS) {
            for (String unit : UNITS) {
                double direct = width(element + ";width:3" + unit), through = width(element + ";--len:3" + unit + ";width:var(--len)");
                if (Math.abs(direct - through) > 0.02) wrong.append(element).append(" 3").append(unit).append(": ").append(through).append("（正しくは ").append(direct).append("）\n");
            }
        }
        assertEquals("", wrong.toString());
    }

    /** 字の大きさがその字に依る長さを引く循環は、{@code font-size} も変数も無効（CSS Properties and Values 1 §3.1）。 */
    @Test
    void aCycleThroughTheFontSizeIsInvalid() {
        assertEquals(20, width("--len:2em;font-size:var(--len);width:1em"), 0.02, "font-size は継いだ値");
        assertEquals(5, width("--len:2em;font-size:var(--len);width:calc(var(--len) + 5px)"), 0.02, "変数は初期値の 0px");
        assertEquals(40, width("--len:2rem;font-size:var(--len);width:1em"), 0.02, "根の字は循環しない");
        assertEquals(5, width("--len:2lh;line-height:var(--len);width:calc(var(--len) + 5px)"), 0.02, "行の高さの循環");
    }

    private static double width(String style) {
        String page = """
                <html style='line-height:1.5;font-size:20px'><head><style>
                @property --len { syntax: '<length>'; inherits: false; initial-value: 0px }
                body { margin: 0; --fs: 34px; --lh: 70px; --wm: vertical-lr; --ff: monospace; --font: 26px/3 monospace }
                #c { container-type: size; width: 300px; height: 120px }
                </style></head><body><div id=c><div id=t style='%s'></div></div></body></html>""".formatted(style);
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(400, 300, 1f); StandaloneHost host = new StandaloneHost(page, 400, 300, FontResolver.FALLBACK)) {
            host.clock(new Clock.Manual());
            host.frame(1000, sw, true);
            return host.document().getElementById("t").getBoundingClientRect().getWidth();
        }
    }
}
