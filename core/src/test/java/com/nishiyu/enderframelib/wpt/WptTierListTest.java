package com.nishiyu.enderframelib.wpt;

import com.nishiyu.enderframelib.wpt.WptReftestRatchetTest.Verdict;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M6g ①: WPT の段の道具（{@link WptTierRun}・{@link WptTreeDocument}）の単体と、生成物（{@code tiers/denominator.tsv}・
 * {@code tiers/summary.tsv}）と合格の一覧（{@code reftest-passing-v3.txt}）が食い違っていないことを、WPT の木なしで確かめる。
 * 段の合格率（計画書 §4 の KPI）は要約から読むので、要約が一覧と分母から導けることをここで固定する（手で直した値を通さない）。
 */
class WptTierListTest {
    /** {@link WptTierRun.Resources} は子の JVM の文脈を書き換える道具なので、ここでは試した後に元へ戻す。 */
    private final com.nishiyu.enderframelib.core.HostServices saved = com.nishiyu.enderframelib.core.EngineContext.current().host();

    @org.junit.jupiter.api.AfterEach
    void restoreTheContext() {
        com.nishiyu.enderframelib.core.EngineContext.current().updateHost(h -> saved);
        com.nishiyu.enderframelib.core.css.CssParser.fontFaceCallback = null;
        com.nishiyu.enderframelib.core.text.font.WebFonts.clear();
    }

    @Test
    void denominatorRowsBelongToTheDeclaredTiers() throws IOException {
        Map<String, String> tiers = new HashMap<>();
        for (String line : Files.readAllLines(WptTierRun.TIERS.resolve("tiers.txt"), StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] p = line.split("\t");
            if (!p[0].equals("-")) tiers.put(p[1], p[0]);
        }
        List<WptTierRun.Row> rows = WptTierRun.denominator();
        assertFalse(rows.isEmpty(), "分母が空（scripts/SelectWptTiers.java で作る）");
        Set<String> kinds = Set.of("reftest", "crashtest", "parsing", "layout", "script");
        Set<String> seen = new HashSet<>();
        for (WptTierRun.Row r : rows) {
            assertEquals(tiers.get(r.spec()), r.tier(), "段が tiers.txt と違う: " + r.test());
            assertTrue(kinds.contains(r.kind()), "種類が不明: " + r);
            assertTrue(r.test().startsWith("css/" + r.spec() + "/"), "仕様のディレクトリの外: " + r.test());
            assertFalse(r.test().contains("grid-lanes"), "grid-lanes は段に入れない（2026-11-18 決定）");
            assertTrue(seen.add(r.test()), "重複: " + r.test());
        }
        String head = Files.readAllLines(WptTierRun.DENOMINATOR, StandardCharsets.UTF_8).get(0);
        assertTrue(head.matches(".*WPT [0-9a-f]{40}.*"), "分母の見出しに WPT の版が無い: " + head);
    }

    /** 要約の合格数は、合格の一覧と分母の交わり（reftest・crashtest）と parsing の合格のファイルから数え直した値と同じ。 */
    @Test
    void summaryIsDerivedFromThePassingListAndTheDenominator() throws IOException {
        List<WptTierRun.Row> rows = WptTierRun.denominator();
        Set<String> listed = WptReftestRatchetTest.readList(WptTierRun.PASSING);
        Set<String> passed = new HashSet<>();
        for (WptTierRun.Row r : rows) if (r.runnable() && listed.contains(r.test())) passed.add(r.test());
        for (WptTierRun.Row r : rows) {
            if (!r.runnable()) assertFalse(listed.contains(r.test()), "走らせない種類が合格の一覧にある: " + r.test());
        }
        Set<String> inDenominator = new HashSet<>();
        rows.forEach(r -> inDenominator.add(r.test()));
        for (String t : WptReftestRatchetTest.readList(WptTierRun.UNSTABLE)) {
            assertTrue(inDenominator.contains(t), "unstable.txt に分母に無いテスト: " + t);
            assertFalse(listed.contains(t), "結果が変わるテストを合格の一覧に入れない: " + t);
        }
        List<String> want = WptTierRun.summarize(rows, passed, WptTierRun.parsingFilesPassing(rows), Map.of());
        List<String> got = Files.readAllLines(WptTierRun.SUMMARY, StandardCharsets.UTF_8);
        assertEquals(want, got, "tiers/summary.tsv が一覧と分母から導けない（:core:wptTiers -Pwpt.update で作り直す）");
    }

    @Test
    void urlsAreResolvedAgainstTheDocumentAndMadeRootRelative() {
        assertEquals("css/css-x/support/a.png", WptTreeDocument.resolve("/css/css-x/t.html", "support/a.png"));
        assertEquals("css/support/b.css", WptTreeDocument.resolve("/css/css-x/sub/t.html", "../../support/b.css"));
        assertEquals("fonts/Ahem.ttf", WptTreeDocument.resolve("/css/css-x/t.html", "/fonts/Ahem.ttf"));
        assertEquals("css/css-x/i.svg#frag", WptTreeDocument.resolve("/css/css-x/t.html", "i.svg#frag"));
        assertEquals("css/css-x/a%20b.png".replace("%20", " "), WptTreeDocument.resolve("/css/css-x/t.html", "a b.png"));
        assertNull(WptTreeDocument.resolve("/css/css-x/t.html", "data:image/png;base64,AAAA"));
        assertNull(WptTreeDocument.resolve("/css/css-x/t.html", "http://example.com/a.png"));
        assertNull(WptTreeDocument.resolve("/css/css-x/t.html", "#x"));
    }

    @Test
    void stylesheetsAndImportsAreInlinedWithTheirOwnBase(@TempDir Path root) throws IOException {
        Files.createDirectories(root.resolve("css/css-x/support"));
        Files.createDirectories(root.resolve("css/support"));
        Files.writeString(root.resolve("css/support/common.css"), "@import url(\"deep.css\"); p { background: url(bg.png) }");
        Files.writeString(root.resolve("css/support/deep.css"), "div { background-image: url('../css-x/support/d.png') }");
        Files.writeString(root.resolve("css/css-x/t.html"), "<!DOCTYPE html><link rel=\"stylesheet\" href=\"../support/common.css\">"
                + "<link rel=match href=t-ref.html><link rel=\"alternate stylesheet\" href=\"../support/common.css\">"
                + "<style>@import '../support/deep.css' screen; i { background: url(support/i.png) }</style>"
                + "<img src=\"support/a.png\"><span style=\"background:url(support/s.png)\"></span>");
        String html = WptTreeDocument.load(root, "css/css-x/t.html");
        assertTrue(html.contains(">div { background-image: url(\"css/css-x/support/d.png\") } p { background: url(\"css/support/bg.png\") }</style>"), html);
        assertTrue(html.contains("@media screen{div { background-image: url(\"css/css-x/support/d.png\") }}"), html);
        assertTrue(html.contains("i { background: url(\"css/css-x/support/i.png\") }"), html);
        assertTrue(html.contains("<img src=\"css/css-x/support/a.png\">"), html);
        assertTrue(html.contains("style=\"background:url('css/css-x/support/s.png')\""), "属性の中の url() は属性と違う引用符: " + html);
        assertFalse(html.contains("alternate stylesheet\" href=\"../"), "代わりのスタイルシートは読まないが、href は書き換える: " + html);
    }

    @Test
    void referenceLinksAreReadInDocumentOrder() {
        List<String[]> refs = WptTierRun.refs("<link href='a-ref.html' rel='match'><link rel=\"mismatch\" href=\"/css/x/b.html\">"
                + "<link rel=author href=x.html><h:link rel=\"match\" href=\"../c.xht\"/>", "css/css-y/t.html");
        assertEquals(3, refs.size());
        assertEquals(List.of("css/css-y/a-ref.html", "=="), List.of(refs.get(0)));
        assertEquals(List.of("css/x/b.html", "!="), List.of(refs.get(1)));
        assertEquals(List.of("css/c.xht", "=="), List.of(refs.get(2)));
    }

    /** 参照の候補はどれか 1 つ、参照の参照は続けて比べる（wptrunner）。木の画像は根を基準に読む。 */
    @Test
    void reftestsFollowAlternativesAndChains(@TempDir Path root) throws Exception {
        Path dir = Files.createDirectories(root.resolve("css/css-x"));
        String green = "<!DOCTYPE html><style>body{margin:0}</style><div style=\"width:100px;height:100px;background:green\"></div>";
        String red = green.replace("green", "red");
        Files.writeString(dir.resolve("alt.html"), green + "<link rel=match href=red.html><link rel=match href=green.html>");
        Files.writeString(dir.resolve("chain.html"), green + "<link rel=match href=green-chained.html>");
        Files.writeString(dir.resolve("green-chained.html"), green + "<link rel=match href=red.html>");
        Files.writeString(dir.resolve("mismatch.html"), green + "<link rel=mismatch href=red.html>");
        Files.writeString(dir.resolve("green.html"), green);
        Files.writeString(dir.resolve("red.html"), red);
        writePng(dir.resolve("g.png"));
        Files.writeString(dir.resolve("image.html"), "<!DOCTYPE html><style>body{margin:0} div{width:100px;height:100px;"
                + "background:url(g.png)}</style><div></div><link rel=match href=green.html>");
        WptTierRun.Resources res = new WptTierRun.Resources(root);
        assertEquals(Verdict.PASS, WptTierRun.judge(res, "reftest", "css/css-x/alt.html"), "候補のどれか 1 つに合えば合格");
        assertEquals(Verdict.MISMATCH, WptTierRun.judge(res, "reftest", "css/css-x/chain.html"), "参照の参照にも合わなければ不合格");
        assertEquals(Verdict.PASS, WptTierRun.judge(res, "reftest", "css/css-x/mismatch.html"));
        assertEquals(Verdict.PASS, WptTierRun.judge(res, "reftest", "css/css-x/image.html"), "木の画像を読む");
        assertEquals(Verdict.PASS, WptTierRun.judge(res, "crashtest", "css/css-x/red.html"));
    }

    /** {@code checkLayout} を呼ぶだけ（包みは許す）のものだけを JS なしで判定する。 */
    @Test
    void layoutTestsAreJudgedOnlyWhenTheScriptJustCallsCheckLayout() {
        String harness = "<script src=\"/resources/testharness.js\"></script><script src=\"/resources/testharnessreport.js\"></script>"
                + "<script src=\"/resources/check-layout-th.js\"></script>";
        assertEquals(List.of(".grid"), WptLayoutCheck.selectors(harness + "<body onload=\"checkLayout('.grid')\">"));
        assertEquals(List.of(".a", "#b > div"), WptLayoutCheck.selectors(harness
                + "<script>setup({ explicit_done: true });\n// 注釈\ndocument.fonts.ready.then(() => { checkLayout('.a'); checkLayout(\"#b > div\", false); done(); });</script>"));
        assertNull(WptLayoutCheck.selectors(harness + "<script>document.body.offsetTop; container.style.width = '5px'; checkLayout('.a');</script>"),
                "DOM を変えるスクリプト");
        assertNull(WptLayoutCheck.selectors(harness + "<script src=\"support/build.js\"></script><script>checkLayout('.a')</script>"),
                "ほかのスクリプトを読む");
        assertNull(WptLayoutCheck.selectors(harness + "<script>checkLayout(sel)</script>"), "引数が字面でない");
        assertNull(WptLayoutCheck.selectors(harness), "checkLayout を呼ばない");
    }

    @Test
    void layoutExpectationsAreComparedWithTheCssomValues(@TempDir Path root) throws Exception {
        Path dir = Files.createDirectories(root.resolve("css/css-x"));
        String head = "<!DOCTYPE html><script src=\"/resources/check-layout-th.js\"></script><style>body{margin:0}"
                + ".c{position:relative;width:200px} .c > div{height:10px;margin-left:7px;padding:3px}</style><body onload=\"checkLayout('.c')\">";
        Files.writeString(dir.resolve("ok.html"), head + "<div class=c data-expected-width=200><div data-expected-width=193 data-offset-x=7 "
                + "data-offset-y=0 data-expected-height=16 data-expected-padding-top=3 data-expected-margin-left=7 data-expected-display=block>"
                + "</div></div>");
        Files.writeString(dir.resolve("bad.html"), head + "<div class=c><div data-expected-width=190></div></div>");
        WptTierRun.Resources res = new WptTierRun.Resources(root);
        assertEquals(Verdict.PASS, WptLayoutCheck.judge(res, "css/css-x/ok.html", 1));
        assertEquals(Verdict.MISMATCH, WptLayoutCheck.judge(res, "css/css-x/ok.html", 2), "小テストの数が wpt.fyi と違う");
        assertEquals(Verdict.MISMATCH, WptLayoutCheck.judge(res, "css/css-x/bad.html", 1));
    }

    /**
     * WPT の木があるとき（環境変数 {@code EFL_WPT_ROOT}）だけ: 木の Ahem で描く（字は em の正方形を塗る）。Ahem が効かなければ
     * 段の分母の 3 割の Ahem を使うテストが偶然の結果になる。
     */
    @Test
    void ahemFromTheTreeDrawsEmSquares() throws IOException {
        String env = System.getenv("EFL_WPT_ROOT");
        org.junit.jupiter.api.Assumptions.assumeTrue(env != null && Files.isRegularFile(Path.of(env, "fonts/Ahem.ttf")), "WPT の木が無い");
        Path root = Files.createTempDirectory("wpt-ahem");
        Files.createDirectories(root.resolve("fonts"));
        Files.copy(Path.of(env, "fonts/Ahem.ttf"), root.resolve("fonts/Ahem.ttf"));
        Files.writeString(root.resolve("t.html"), "<!DOCTYPE html><style>body{margin:0}</style>"
                + "<div style=\"font:20px/1 Ahem;color:black\">X</div>");
        com.nishiyu.enderframelib.core.raster.Pixmap p = new WptTierRun.Resources(root).render("t.html");
        int ink = 0;
        for (int y = 0; y < 40; y++) for (int x = 0; x < 40; x++) if ((p.get(x, y) >>> 24) == 0xFF) ink++;
        assertEquals(400, ink, "Ahem の X は 20×20 の正方形を塗る");
    }

    private static void writePng(Path file) throws IOException {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(100, 100, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 100; y++) for (int x = 0; x < 100; x++) img.setRGB(x, y, 0xFF008000);
        javax.imageio.ImageIO.write(img, "png", file.toFile());
    }
}
