package io.github.bulixengine.whole_page.motion;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 補間の 2 つの部（再スタイルで動かす、描画の側のチャネルを持たないプロパティと、不透明度・変形・文字色・背景色の曲線。BX-329 ⑦ で書き手
 * {@code StyleAnimator} の 1 つにまとめる前は、曲線は描画の側の {@code StyleMotion} が持った）が同じ規則で動く（BX-329 ②。計画書 §3.5 の「7 つの差」）。読み手は CSSOM の算出値（描画の側のチャネルは曲線を、論理の側は
 * 再スタイルの値を読む）。
 *
 * <p>直す前: 描画の側はカンマ列の最初の組の時間を全てのチャネルに使い、4 つのチャネルで 1 つの時計を持ち（別のチャネルの変化が走っている遷移を
 * 始め直した）、色をアルファを掛けずに混ぜ、負の遅れを 0 に丸めた。論理の側は遷移をキーフレームの上に重ねた。</p>
 */
class MotionParityTest {
    private static final long T0 = 5_000L;
    private static final int W = 200, H = 120;

    private static String doc(String css) {
        return "<html><body style='margin:0'><style>.b{width:50px;height:30px;border-top:4px solid}" + css
                + "</style><div id='b' class='b'></div></body></html>";
    }

    /** 時刻 {@code T0} に {@code classes} を付けた（{@code T0 - 100} に初めて描いた）ビュー。 */
    private static StandaloneHost start(String css, String classes, SoftwareRenderBackend backend) {
        StandaloneHost v = new StandaloneHost(doc(css), W, H, FontResolver.FALLBACK);
        v.frame(T0 - 100, backend, true);
        el(v).setAttribute("class", "b " + classes);
        v.frame(T0, backend, true);
        return v;
    }

    private static HtmlElement el(StandaloneHost v) {
        return (HtmlElement) v.root().getNodeById("b");
    }

    private static String computed(StandaloneHost v, String property) {
        return ((HtmlDocument) v.root()).computedStyle(el(v)).getPropertyValue(property);
    }

    private static float number(StandaloneHost v, String property) {
        return Float.parseFloat(computed(v, property).replace("px", ""));
    }

    /** ① カンマ列: 組ごとの長さで動く（描画の側も、変形・背景色を最初の組の 1 秒で動かさない）。論理の側の同じ組と同じ値。 */
    @Test
    void commaSeparatedTransitionsTimeEachPropertySeparately() {
        String css = ".b{opacity:0;background-color:rgb(0,0,0);border-top-color:rgb(0,0,0);"
                + "transition:opacity 1s linear,background-color 4s linear,border-top-color 4s linear}"
                + ".go{opacity:1;background-color:rgb(200,0,0);border-top-color:rgb(200,0,0)}";
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = start(css, "go", backend)) {
            v.frame(T0 + 1_000, backend, true);
            assertEquals(1f, number(v, "opacity"), 1e-3f, "opacity は 1 秒の組");
            assertEquals("rgb(50, 0, 0)", computed(v, "background-color"), "背景色は 4 秒の組（1/4）");
            assertEquals(computed(v, "border-top-color"), computed(v, "background-color"), "論理の側の同じ組と同じ値");
        }
    }

    /** ② 色はアルファを掛けて混ぜる: 透明から赤の 50% は rgba(255, 0, 0, 0.5)（暗くならない）。両方の持ち手で同じ。 */
    @Test
    void colorsInterpolateInPremultipliedSrgbOnBothSides() {
        String css = ".b{background-color:transparent;border-top-color:transparent;"
                + "transition:background-color 1s linear,border-top-color 1s linear}"
                + ".go{background-color:rgb(255,0,0);border-top-color:rgb(255,0,0)}";
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = start(css, "go", backend)) {
            v.frame(T0 + 500, backend, true);
            assertEquals("rgba(255, 0, 0, 0.5)", computed(v, "background-color"));
            assertEquals("rgba(255, 0, 0, 0.5)", computed(v, "border-top-color"));
        }
    }

    /** ③ チャネルごとの時計: 走っている不透明度の遷移は、背景色が後から変わっても始め直さない。 */
    @Test
    void anotherChannelChangingDoesNotRestartARunningTransition() {
        String css = ".b{opacity:0;background-color:rgb(0,0,0);transition:opacity 1s linear,background-color 1s linear}"
                + ".go{opacity:1}.go.bg{background-color:rgb(200,0,0)}";
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = start(css, "go", backend)) {
            v.frame(T0 + 500, backend, true);
            el(v).setAttribute("class", "b go bg");
            v.frame(T0 + 500, backend, true);
            v.frame(T0 + 750, backend, true);
            assertEquals(0.75f, number(v, "opacity"), 1e-3f, "T0 に始めた 1 秒の遷移の 3/4（始め直せば 0.625）");
            assertEquals("rgb(50, 0, 0)", computed(v, "background-color"), "背景色は T0+500 に始めた遷移の 1/4");
            v.frame(T0 + 1_000, backend, true);
            assertEquals(1f, number(v, "opacity"), 1e-3f, "不透明度は T0 から 1 秒で着く");
        }
    }

    /** ④ 負の遅れは途中から始める（−500ms の 1 秒の遷移は始めた時刻に 50%）。論理の側と同じ値。 */
    @Test
    void negativeDelayStartsPartWayOnBothSides() {
        String css = ".b{opacity:0;width:0;transition:opacity 1s linear -500ms,width 1s linear -500ms}.go{opacity:1;width:100px}";
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = start(css, "go", backend)) {
            assertEquals(0.5f, number(v, "opacity"), 1e-3f);
            assertEquals(50f, number(v, "width"), 0.01f);
            v.frame(T0 + 250, backend, true);
            assertEquals(0.75f, number(v, "opacity"), 1e-3f);
            assertEquals(75f, number(v, "width"), 0.01f);
        }
    }

    /**
     * ⑤ キーフレームが値を出しているプロパティには遷移の値を重ねない（CSS Transitions 1 §3）: 論理の側の {@code width} も描画の側の
     * {@code opacity} と同じく、走っている遷移よりキーフレームの値が勝つ。
     */
    @Test
    void keyframesWinOverTransitionsOnBothSides() {
        String css = "@keyframes k{from{width:100px;opacity:.2}to{width:200px;opacity:.4}}"
                + ".b{width:10px;opacity:1;transition:width 1s linear,opacity 1s linear}.a{animation:k 1s linear}"
                + ".go{width:20px;opacity:.5}";
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = start(css, "a", backend)) {
            v.frame(T0 + 200, backend, true);
            assertEquals(120f, number(v, "width"), 0.01f, "キーフレームが動いている");
            el(v).setAttribute("class", "b a go");
            v.frame(T0 + 200, backend, true);
            v.frame(T0 + 500, backend, true);
            assertEquals(150f, number(v, "width"), 0.01f, "論理の側: キーフレームの 50%");
            assertEquals(0.3f, number(v, "opacity"), 1e-3f, "描画の側: キーフレームの 50%");
        }
    }

    /** 行 {@code y0}〜{@code y1} の、色の成分のうち 2 つが 0 の（文字の中の塗りつぶした）画素の色を左から順に（重複なし）。 */
    private static java.util.List<Integer> solidColors(SoftwareRenderBackend b, int y0, int y1) {
        java.util.Map<Integer, Integer> firstX = new java.util.HashMap<>();
        int[] px = b.pixmap().pixels();
        for (int y = y0; y < y1; y++) {
            for (int x = 0; x < W; x++) {
                int c = px[y * W + x], r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, bl = c & 0xFF;
                int zeros = (r == 0 ? 1 : 0) + (g == 0 ? 1 : 0) + (bl == 0 ? 1 : 0);
                if (zeros == 2 && (c >>> 24) == 0xFF) firstX.merge(c & 0xFFFFFF, x, Math::min);
            }
        }
        return firstX.entrySet().stream().sorted(java.util.Map.Entry.comparingByValue()).map(java.util.Map.Entry::getKey).toList();
    }

    /**
     * ⑥ 文字は色を継いだ箱の遷移で動く（文字は自分の箱・曲線を持たない）: 要素の自分の文字、遷移を宣言しない子の要素の文字（{@code getComputedStyle}
     * も親の途中の値を継ぐ）、自分の遷移を宣言した {@code ::before} の文字（継いだ色の変化で自分の遷移を始める）。遷移を宣言しない要素は目標へ飛ぶ。
     * 直す前は文字が始めから目標の色で描かれた（CSSOM の要素の値だけが動いていた）。
     */
    @Test
    void textFollowsTheColorTransitionOfTheBoxItInheritsFrom() {
        String html = "<html><body style='margin:0;background:#fff'><style>div{font-size:40px;line-height:40px;height:40px}"
                + "#p{color:rgb(0,0,0);transition:color 1s linear}#p.go{color:rgb(200,0,0)}"
                + "#q{color:rgb(0,0,0)}#q.go{color:rgb(0,0,200)}#q::before{content:'B';transition:color 1s linear}</style>"
                + "<div id=p>XX<span id=s>YY</span></div><div id=q>ZZ</div></body></html>";
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(T0 - 100, backend, true);
            ((HtmlElement) v.root().getNodeById("p")).setAttribute("class", "go");
            ((HtmlElement) v.root().getNodeById("q")).setAttribute("class", "go");
            v.frame(T0, backend, true);
            v.frame(T0 + 500, backend, true);
            HtmlDocument d = (HtmlDocument) v.root();
            assertEquals("rgb(100, 0, 0)", d.getDefaultView().getComputedStyle((HtmlElement) v.root().getNodeById("p")).getPropertyValue("color"));
            assertEquals("rgb(100, 0, 0)", d.getDefaultView().getComputedStyle((HtmlElement) v.root().getNodeById("s")).getPropertyValue("color"),
                    "子の要素は親の途中の値を継ぐ");
            assertEquals(java.util.List.of(0x640000), solidColors(backend, 0, 40), "要素と子の要素の文字は 50% の色");
            assertEquals(java.util.List.of(0x000064, 0x0000C8), solidColors(backend, 40, 80),
                    "::before は自分の遷移の 50%、遷移を宣言しない要素の文字は目標");
        }
    }

    /**
     * ⑦ 疑似要素の遷移も論理の側が動かす: {@code ::before} の {@code width}（論理の側）は描画の側の {@code opacity} と同じく 50% の値（直す前は
     * 論理の側が要素だけを見て、疑似要素の {@code width} は終点へ飛んだ）。
     */
    @Test
    void pseudoElementsTransitionOnTheLogicSideToo() {
        String html = "<html><body style='margin:0;background:#fff'><style>#q::before{content:'';display:block;height:20px;width:0;"
                + "background:rgb(255,0,0);transition:width 1s linear}#q.go::before{width:100px}</style><div id=q></div></body></html>";
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(T0 - 100, backend, true);
            ((HtmlElement) v.root().getNodeById("q")).setAttribute("class", "go");
            v.frame(T0, backend, true);
            v.frame(T0 + 500, backend, true);
            int red = 0;
            for (int x = 0; x < W; x++) if (backend.pixmap().pixels()[10 * W + x] == 0xFFFF0000) red++;
            assertEquals(50, red, "::before の幅は 50%");
            v.frame(T0 + 1_000, backend, true);
            red = 0;
            for (int x = 0; x < W; x++) if (backend.pixmap().pixels()[10 * W + x] == 0xFFFF0000) red++;
            assertEquals(100, red, "終わった後は目標");
        }
    }
}
