package io.github.bulixengine.api.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.benchmark.paper_experiments.ReplayScenario;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link UiBaseline}（BX-384C）: 前の版の全標本を基準のファイルに書き、今の版と比べる（コミットをまたぐ比較）。 */
class UiBaselineTest {

    private static final InputScript SCRIPT = InputScript.empty().move(200, 140, 100).click(700, 100, 240).wheel(1600, 190, 400, -5);
    private static final Sampling SAMPLING = Sampling.every(50, 2000);

    private static UiCase version(String v) {
        return UiCase.of(ReplayScenario.variant(v)).setup(ReplayScenario::wire);
    }

    /** 書いて読み戻した基準は、記録した写しと全標本の全部の値（要素の並びと親・規則・スタイル・矩形・文字・画素のハッシュ）が同じ。 */
    @Test
    void writeThenReadKeepsEveryValueOfEverySample(@TempDir Path dir) throws Exception {
        UiBaseline recorded = UiBaseline.record(version("base"), SCRIPT, SAMPLING);
        Path file = dir.resolve("card.baseline");
        recorded.write(file);
        UiBaseline read = UiBaseline.read(file);
        assertEquals(recorded.sampling(), read.sampling());
        assertEquals(recorded.script(), read.script());
        assertEquals(recorded.samples().size(), read.samples().size());
        for (int i = 0; i < recorded.samples().size(); i++) {
            UiSnapshot a = recorded.samples().get(i), b = read.samples().get(i);
            String at = "標本 " + i;
            assertEquals(a.labels, b.labels, at);
            assertEquals(a.parents, b.parents, at);
            assertEquals(a.rules, b.rules, at);
            assertEquals(a.styles, b.styles, at);
            assertEquals(a.rects, b.rects, at);
            assertEquals(a.texts, b.texts, at);
            assertEquals(a.pixelHash, b.pixelHash, at);
        }
        long size = Files.size(file);
        assertTrue(size < 200_000, "差だけを書くので小さい: " + size + " B");
    }

    /** 同じ版を基準と比べると、どの層も違わない。遷移の長さだけを変えた版は、スタイル 0 ms・位置と画素 250 ms から違う。 */
    @Test
    void theFileFindsTheSameDifferencesAsALiveComparison(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("card.baseline");
        UiBaseline.record(version("base"), SCRIPT, SAMPLING).write(file);
        UiBaseline base = UiBaseline.read(file);
        UiDiff same = UiDiff.against(base, version("base"), SCRIPT);
        assertTrue(same.isEmpty(), same::report);

        UiDiff d = UiDiff.against(base, version("motion"), SCRIPT);
        assertEquals(0, d.finding(UiDiff.Layer.STYLE).orElseThrow().firstAtMs());
        assertTrue(d.finding(UiDiff.Layer.STYLE).orElseThrow().details().contains("#card transition-duration: 0.3s, 0.3s → 0.8s, 0.8s"), d::report);
        assertEquals(250, d.finding(UiDiff.Layer.GEOMETRY).orElseThrow().firstAtMs());
        UiDiff.Finding px = d.finding(UiDiff.Layer.PIXELS).orElseThrow();
        assertEquals(250, px.firstAtMs());
        assertTrue(px.details().get(0).startsWith("画素のハッシュが違う"), px.details().get(0));
        UiDiff live = UiDiff.between(version("base"), version("motion"), SCRIPT, SAMPLING);
        assertEquals(live.summary(), d.summary(), "ファイルとの比較も、同時に流した比較と同じ層・時刻・標本の数");
    }

    /** 台本が基準と違えば比べない（入力の時刻や名前が違う基準と比べても意味がない）。 */
    @Test
    void aDifferentScriptIsRejected() {
        UiBaseline base = UiBaseline.record(version("base"), SCRIPT, Sampling.every(50, 300));
        assertThrows(IllegalArgumentException.class, () -> UiDiff.against(base, version("base"), SCRIPT.move(250, 10, 10)));
    }

    /** {@code assertUnchanged} は選んだ層だけを見る: 見た目を変えないリファクタリングは画素では通り、スタイルでは落ちる。 */
    @Test
    void assertUnchangedChecksOnlyTheChosenLayers() {
        UiDiff d = UiDiff.between(version("base"), version("refactor"), SCRIPT, Sampling.every(50, 300));
        d.assertUnchanged(UiDiff.Layer.PIXELS, UiDiff.Layer.DOM);
        assertThrows(AssertionError.class, () -> d.assertUnchanged(UiDiff.Layer.STYLE));
        assertEquals(List.of("RULES@0ms×7", "STYLE@0ms×7"), d.summary());
    }

    /** 規則の層の無い前の形式（{@code UiBaseline 1}）も読める。規則は比べず、他の層は今までどおり比べる。 */
    @Test
    void aFileOfThePreviousFormatIsReadWithoutTheRulesLayer(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("card.baseline");
        UiBaseline.record(version("base"), SCRIPT, SAMPLING).write(file);
        List<String> lines = Files.readAllLines(file);
        assertEquals("# Bulix UiBaseline 2", lines.get(0));
        List<String> v1 = new java.util.ArrayList<>();
        v1.add("# Bulix UiBaseline 1");
        for (String l : lines.subList(1, lines.size())) if (!l.equals("rules") && !l.startsWith("rule\t")) v1.add(l);
        Files.write(file, v1);
        UiDiff d = UiDiff.against(UiBaseline.read(file), version("motion"), SCRIPT);
        assertTrue(d.finding(UiDiff.Layer.RULES).isEmpty(), d::report);
        assertEquals(0, d.finding(UiDiff.Layer.STYLE).orElseThrow().firstAtMs());
    }
}
