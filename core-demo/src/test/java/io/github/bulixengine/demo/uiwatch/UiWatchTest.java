package io.github.bulixengine.demo.uiwatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.testing.UiDiff;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@link UiWatch}（BX-384D の監視モードの本体）: 比べる元を覚え、保存した今の版と動きを含めて比べ、報告を書く。 */
class UiWatchTest {

    private static Path copyExample(Path dir) throws Exception {
        for (String f : new String[] {"card.html", "card.css", "card.script"}) {
            Files.copy(Path.of("core-demo/src/main/resources/uiwatch", f), dir.resolve(f));
        }
        return dir;
    }

    /** 配線つきの見本（{@code uiwatch/eye}。配線は同じフォルダの {@code EyeWiring.java}）を写す。 */
    private static Path copyEye(Path dir) throws Exception {
        for (String f : new String[] {"eye.html", "eye.css", "eye.script", "EyeWiring.java"}) {
            Files.copy(Path.of("core-demo/src/main/resources/uiwatch/eye", f), dir.resolve(f));
        }
        return dir;
    }

    /** 起動直後は違いなし。CSS の遷移を書き換えて保存すると、スタイルは 0 ms から・画素は hover の後の 250 ms から違う。比べる元を今の版にすると違いは無くなる。 */
    @Test
    void aSavedTransitionChangeIsComparedWithTheBaseline(@TempDir Path tmp) throws Exception {
        Path dir = copyExample(Files.createDirectories(tmp.resolve("src")));
        UiWatch watch = new UiWatch(dir, "card.html", "card.script", tmp.resolve("report"), 0);
        assertTrue(watch.check().isEmpty(), "起動直後は違いなし");

        Path css = dir.resolve("card.css");
        Files.writeString(css, Files.readString(css).replace("transition: transform 300ms ease, background-color 300ms ease;",
                "transition: transform 800ms linear, background-color 800ms linear;"));
        UiDiff d = watch.check();
        assertEquals(0, d.finding(UiDiff.Layer.STYLE).orElseThrow().firstAtMs());
        assertTrue(d.finding(UiDiff.Layer.STYLE).orElseThrow().details().contains("#card transition-duration: 0.3s, 0.3s → 0.8s, 0.8s"), d::report);
        assertEquals(250, d.finding(UiDiff.Layer.PIXELS).orElseThrow().firstAtMs());
        // リンクした CSS も埋め込んで比べるので、規則の層が変えた宣言を名指しする
        assertEquals(java.util.List.of("#card { transition: transform 300ms ease, background-color 300ms ease → transform 800ms linear, background-color 800ms linear }"),
                d.finding(UiDiff.Layer.RULES).orElseThrow().details(), d::report);
        assertEquals(java.util.List.of("RULES@0ms×41", "STYLE@0ms×41", "GEOMETRY@250ms×30", "PIXELS@250ms×30"), d.summary(), d::report);
        assertTrue(Files.readString(watch.report()).contains("id=\"t250\""), "報告に 250 ms の行");

        watch.rebase();
        assertTrue(watch.check().isEmpty(), "比べる元を今の版にした後は違いなし");
    }

    /**
     * Java の配線つきの頁（台本の {@code wire}）: キーフレームの位置だけを変えて保存すると、規則は 0 ms から、算出値（補間の途中の transform）・
     * 位置・画素は反射が始まった後の 450 ms の標本から違う。
     */
    @Test
    void aWiredPageIsComparedOnSave(@TempDir Path tmp) throws Exception {
        Path dir = copyEye(Files.createDirectories(tmp.resolve("src")));
        UiWatch watch = new UiWatch(dir, "eye.html", "eye.script", tmp.resolve("report"), 0);
        assertTrue(watch.check().isEmpty(), "起動直後は違いなし");

        Path css = dir.resolve("eye.css");
        Files.writeString(css, Files.readString(css).replace("15%  {", "40%  {"));
        UiDiff d = watch.check();
        assertEquals(java.util.List.of("RULES@0ms×31", "STYLE@450ms×19", "GEOMETRY@450ms×19", "PIXELS@450ms×19"), d.summary(), d::report);
        assertEquals("200 ms click(120,270)", d.finding(UiDiff.Layer.GEOMETRY).orElseThrow().lastInput());
    }

    /**
     * Java の配線を書き換えて保存すると、比べる元は覚えた時点のソースの配線、今の版は保存したソースの配線で流す（ホットリロード）:
     * 反射の遅れを 200 → 300 ms にすると、規則は違わず、算出値は比べる元の反射が始まる 400 ms の標本から違う。比べる元を今の版にすると違いは無くなる。
     */
    @Test
    void aSavedJavaWiringChangeIsReloaded(@TempDir Path tmp) throws Exception {
        Path dir = copyEye(Files.createDirectories(tmp.resolve("src")));
        UiWatch watch = new UiWatch(dir, "eye.html", "eye.script", tmp.resolve("report"), 0);
        assertTrue(watch.check().isEmpty(), "起動直後は違いなし");

        Path src = dir.resolve("EyeWiring.java");
        Files.writeString(src, Files.readString(src).replace("\"react\"), 200)", "\"react\"), 300)"));
        UiDiff d = watch.check();
        assertTrue(d.finding(UiDiff.Layer.RULES).isEmpty(), d::report);
        assertEquals(java.util.List.of("STYLE@400ms×22", "GEOMETRY@450ms×21", "PIXELS@450ms×21"), d.summary(), d::report);
        assertEquals("200 ms click(120,270)", d.finding(UiDiff.Layer.STYLE).orElseThrow().lastInput());

        watch.rebase();
        assertTrue(watch.check().isEmpty(), "比べる元を今の版にした後は違いなし");
    }

    /** コンパイルできない配線は、ファイル名と行で知らせる（比べる元はそのまま）。直して保存すれば、また比べられる。 */
    @Test
    void aJavaCompileErrorNamesTheFileAndLine(@TempDir Path tmp) throws Exception {
        Path dir = copyEye(Files.createDirectories(tmp.resolve("src")));
        UiWatch watch = new UiWatch(dir, "eye.html", "eye.script", tmp.resolve("report"), 0);
        Path src = dir.resolve("EyeWiring.java");
        String good = Files.readString(src);
        Files.writeString(src, good.replace("var pupil =", "var pupil = undefinedName; var unused ="));
        IllegalStateException e = assertThrows(IllegalStateException.class, watch::check);
        assertTrue(e.getMessage().contains("今の版の Java をコンパイルできない") && e.getMessage().contains("EyeWiring.java:13:"), e.getMessage());

        Files.writeString(src, good);
        assertTrue(watch.check().isEmpty(), "直した後は違いなし");
    }

    /** 見張るのは HTML・CSS・Java の配線・台本・書体だけ（報告やエディタの一時ファイルでは比べ直さない）。 */
    @Test
    void watchesOnlyThePageInputs(@TempDir Path tmp) throws Exception {
        UiWatch watch = new UiWatch(copyExample(tmp), "card.html", "card.script", tmp.resolve("report"), 0);
        assertTrue(watch.watches("card.css") && watch.watches("card.html") && watch.watches("card.script") && watch.watches("font.ttf")
                && watch.watches("EyeWiring.java"));
        assertTrue(!watch.watches("index.html~") && !watch.watches("0-diff.png") && !watch.watches(".card.css.swp"));
    }

    /** {@code <link rel="stylesheet">} はフォルダの CSS の中身に置き換える（無い名前はそのまま）。 */
    @Test
    void linkedStylesheetsAreInlined() {
        String html = "<head><link rel=\"stylesheet\" href=\"a.css\"><link rel=stylesheet href='b.css'></head>";
        assertEquals("<head><style>p{}</style><link rel=stylesheet href='b.css'></head>", UiWatch.inlineStyles(html, Map.of("a.css", "p{}")));
    }

    /** 台本の読めない行は、行番号つきで知らせる。 */
    @Test
    void aBadScriptLineIsReportedWithItsNumber() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> UiWatch.plan("sampling 50 1000\n200 jump 1 2\n", Path.of(".")));
        assertTrue(e.getMessage().contains("2 行目"), e.getMessage());
    }
}
