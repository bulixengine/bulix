package io.github.bulixengine.api.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.View;
import io.github.bulixengine.benchmark.paper_experiments.PupilScenario;
import io.github.bulixengine.benchmark.paper_experiments.ReplayScenario;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** {@link UiDiff}（BX-384B）: 前後の版を同じ台本で流し、層ごとに最初の差を報告する。 */
class UiDiffTest {

    /** 通知はクリックの 250 ms 後（ReplayScenario の頁と同じ配線）。 */
    private static final Consumer<View> WIRE = s -> {
        var toast = s.window().getDocument().getElementById("toast");
        s.window().getDocument().getElementById("btn").addEventListener("click", e -> s.window().setTimeout(() -> toast.setAttribute("class", "show"), 250));
    };

    private static final InputScript SCRIPT = InputScript.empty()
            .move(200, 140, 100)
            .click(700, 100, 240)
            .move(1500, 500, 560)
            .wheel(1600, 190, 400, -5);

    private static UiCase scenario(String transition) {
        return UiCase.of(ReplayScenario.page(transition, "1s")).setup(WIRE);
    }

    /**
     * {@code @keyframes} の中だけを変えた版（瞳孔が縮む区間 150 → 400 ms）: 規則の層が時刻 0 から
     * 変わったキーフレームを名指しし、位置と画素は反射が始まった（押した 200 ms ＋ 遅れ 200 ms）後の標本で初めて違う。
     */
    @Test
    void aKeyframesChangeIsNamedByTheRulesLayer() {
        UiDiff d = UiDiff.between(PupilScenario.uiCase("base"), PupilScenario.uiCase("motion"), PupilScenario.centralScript(), Sampling.every(50, 1500));
        UiDiff.Finding rules = d.finding(UiDiff.Layer.RULES).orElseThrow();
        assertEquals(0, rules.firstAtMs());
        assertEquals(List.of("@keyframes reflex { 15% { transform: scale(.5) } → 40% { transform: scale(.5) } }"), rules.details());
        UiDiff.Finding style = d.finding(UiDiff.Layer.STYLE).orElseThrow(); // 止まった値は同じで、補間の途中の transform だけが違う
        assertEquals(450, style.firstAtMs());
        assertTrue(style.details().stream().allMatch(l -> l.startsWith("#pupil transform: matrix(")), String.join("\n", style.details()));
        UiDiff.Finding geo = d.finding(UiDiff.Layer.GEOMETRY).orElseThrow();
        assertEquals(450, geo.firstAtMs());
        assertEquals("200 ms click(120,270)", geo.lastInput());
        assertTrue(d.report().contains("スタイルシートの規則: 31 標本で違う。最初は 0 ms"), d::report);
    }

    /** 同じ版どうしは、遷移・タイマー・スクロールが動いていても、どの層も違わない（揺れない）。 */
    @Test
    void theSameCaseNeverDiffers() {
        UiDiff d = UiDiff.between(scenario("300ms ease"), scenario("300ms ease"), SCRIPT, Sampling.every(50, 2000));
        assertTrue(d.isEmpty(), d::report);
        d.assertNone();
    }

    /**
     * 遷移の長さだけを変えた版: 計算済みスタイルは時刻 0 から {@code #card} の transition で違い、画素は hover（200 ms）の後の
     * 250 ms の標本で初めて違う。報告はその順と直前の入力を示す。
     */
    @Test
    void aTransitionChangeIsExplainedByStyleBeforePixels() {
        UiDiff d = UiDiff.between(scenario("300ms ease"), scenario("800ms linear"), SCRIPT, Sampling.every(50, 1000));
        UiDiff.Finding style = d.finding(UiDiff.Layer.STYLE).orElseThrow();
        assertEquals(0, style.firstAtMs());
        assertTrue(style.details().stream().anyMatch(l -> l.equals("#card transition-duration: 0.3s, 0.3s → 0.8s, 0.8s")), String.join("\n", style.details()));
        UiDiff.Finding px = d.finding(UiDiff.Layer.PIXELS).orElseThrow();
        assertEquals(250, px.firstAtMs());
        UiDiff.Finding geo = d.finding(UiDiff.Layer.GEOMETRY).orElseThrow(); // 遷移の途中の transform を含む境界の矩形
        assertEquals(250, geo.firstAtMs());
        assertTrue(geo.details().stream().anyMatch(l -> l.startsWith("#card ")), String.join("\n", geo.details()));
        assertEquals("200 ms move(140,100)", px.lastInput());
        assertFalse(d.finding(UiDiff.Layer.DOM).isPresent(), "要素の並びは同じ");
        AssertionError e = assertThrows(AssertionError.class, d::assertNone);
        assertTrue(e.getMessage().contains("計算済みスタイル: ") && e.getMessage().contains("最初は 250 ms（直前の入力: 200 ms move(140,100)）"), e.getMessage());
    }

    /** 見た目を変えないリファクタリング（子の margin を親の padding へ移す）は画素が全標本で同じ。スタイルと位置の差は報告される。 */
    @Test
    void aRefactoringThatKeepsThePixelsPassesThePixelCheck() {
        String before = "<html><body style=\"margin:0\"><div id=\"p\" style=\"background:#fff\"><div id=\"c\" style=\"margin-top:20px;"
                + "height:30px;background:#36c\"></div></div></body></html>";
        String after = "<html><body style=\"margin:0\"><div id=\"p\" style=\"background:#fff;padding-top:20px\"><div id=\"c\" style=\""
                + "height:30px;background:#36c\"></div></div></body></html>";
        UiDiff d = UiDiff.between(UiCase.of(before).size(100, 80), UiCase.of(after).size(100, 80), InputScript.empty(), Sampling.every(50, 100));
        d.assertPixelsUnchanged();
        assertThrows(AssertionError.class, d::assertNone);
        List<String> style = d.finding(UiDiff.Layer.STYLE).orElseThrow().details();
        assertTrue(style.contains("#c margin-top: 20px → 0px") && style.contains("#p padding-top: 0px → 20px"), String.join("\n", style));
    }

    /** 文字だけの変更は、画素だけでなく DOM の層に「どの要素の文字が何から何へ」として出る。 */
    @Test
    void aTextChangeIsNamedInTheDomLayer() {
        UiDiff d = UiDiff.between(UiCase.of("<button id=\"b\">Save</button>").size(80, 40), UiCase.of("<button id=\"b\">Store</button>").size(80, 40),
                InputScript.empty(), Sampling.every(50, 0));
        assertEquals(List.of("#b の文字: \"Save\" → \"Store\""), d.finding(UiDiff.Layer.DOM).orElseThrow().details());
        assertTrue(d.finding(UiDiff.Layer.PIXELS).isPresent());
    }

    /**
     * {@link UiCase#font} で渡した書体が配置と描画に使われる: 渡さない版とは画素が違い、同じ書体を渡した版どうしは差が無い
     * （OS をまたいで同じ画素にするための使い方。書体ファイルは OS の書体のフォルダから 1 つ借り、無ければ飛ばす）。
     */
    @Test
    void aSuppliedFontIsUsedForLayoutAndPaint() throws Exception {
        java.nio.file.Path font = null;
        for (java.nio.file.Path dir : io.github.bulixengine.core.l1_base.text.font.FontScanner.defaultDirectories()) {
            if (font != null || !java.nio.file.Files.isDirectory(dir)) continue;
            try (var files = java.nio.file.Files.walk(dir, 3)) {
                font = files.filter(p -> p.toString().toLowerCase(java.util.Locale.ROOT).endsWith(".ttf")).sorted().findFirst().orElse(null);
            }
        }
        org.junit.jupiter.api.Assumptions.assumeTrue(font != null, "OS の書体のフォルダに .ttf が無い");
        String html = "<p id=\"t\" style=\"margin:4px;font:20px TestFont\">Save</p>";
        UiCase plain = UiCase.of(html).size(120, 40);
        UiCase withFont = plain.font("TestFont", font);
        assertTrue(UiDiff.between(plain, withFont, InputScript.empty(), Sampling.every(50, 0)).finding(UiDiff.Layer.PIXELS).isPresent(), font::toString);
        UiDiff.between(withFont, plain.font("TestFont", font), InputScript.empty(), Sampling.every(50, 0)).assertNone();
    }

    /** 片方にだけある要素は DOM の層で報告される。 */
    @Test
    void anAddedElementShowsInTheDomLayer() {
        UiDiff d = UiDiff.between(UiCase.of("<div id=\"a\"></div>").size(50, 50), UiCase.of("<div id=\"a\"></div><p id=\"b\">x</p>").size(50, 50),
                InputScript.empty(), Sampling.every(50, 0));
        assertEquals(List.of("+ #b"), d.finding(UiDiff.Layer.DOM).orElseThrow().details());
    }
}
