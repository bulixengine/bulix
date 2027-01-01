package io.github.bulixengine.api.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.benchmark.paper_experiments.ReplayScenario;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link UiReport}（BX-384D）: 前後の比較を、時間の帯と標本ごとの前・後・差の画面を並べた HTML にする。 */
class UiReportTest {

    private static final InputScript SCRIPT = InputScript.empty().move(200, 140, 100).click(700, 100, 240).wheel(1600, 190, 400, -5);

    private static UiCase version(String v) {
        return UiCase.of(ReplayScenario.variant(v)).setup(ReplayScenario::wire);
    }

    /** 遷移の長さだけを変えた版: 結果は同時に流した比較と同じで、報告には 250 ms の行・原因の行・差の画像が載る。 */
    @Test
    void aTransitionChangeIsReportedOnTheTimeline(@TempDir Path dir) throws Exception {
        Sampling sampling = Sampling.every(50, 1000);
        UiDiff d = UiReport.write(dir, version("base"), version("motion"), SCRIPT, sampling);
        assertEquals(UiDiff.between(version("base"), version("motion"), SCRIPT, sampling).summary(), d.summary());

        String html = Files.readString(dir.resolve("index.html"));
        assertTrue(html.contains("id=\"t250\"") && html.contains("200 ms move(140,100)"), "250 ms の行と直前の入力");
        assertTrue(html.contains("#card transition-duration: 0.3s, 0.3s → 0.8s, 0.8s"), "原因の行");
        assertFalse(html.contains("http-equiv=\"refresh\""), "既定は読み直さない");

        BufferedImage diff = ImageIO.read(dir.resolve("250-diff.png").toFile());
        BufferedImage after = ImageIO.read(dir.resolve("250-after.png").toFile());
        assertEquals(800, diff.getWidth());
        assertEquals(600, diff.getHeight());
        assertEquals(0xFFE0103C, diff.getRGB(140, 100), "遷移で動いたカードの画素は赤");
        assertEquals(0xFFFFFFFF, after.getRGB(5, 595) | 0xFF000000, "後の画面は白の背景");
        assertTrue(Files.exists(dir.resolve("0-before.png")), "最初の標本は違いが無くても載せる");
        assertFalse(Files.exists(dir.resolve("50-before.png")), "画素が同じ標本の画像は書かない");
        assertFalse(html.contains("id=\"t50\""), "前の標本と同じ差（スタイルだけ）が続く標本は行を出さない");
    }

    /** 同じ版どうしは「違いなし」の最初の標本だけ。監視モードの読み直しの指定は HTML に入る。前の報告の画像は消える。 */
    @Test
    void theSameVersionGivesAnEmptyReport(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("999-diff.png"), "old");
        UiDiff d = UiReport.write(dir, version("base"), version("base"), SCRIPT, Sampling.every(50, 300), 2);
        assertTrue(d.isEmpty());
        String html = Files.readString(dir.resolve("index.html"));
        assertTrue(html.contains("違いなし") && html.contains("http-equiv=\"refresh\" content=\"2\""));
        assertFalse(Files.exists(dir.resolve("999-diff.png")), "前の報告の画像は残さない");
    }
}
