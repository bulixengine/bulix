package io.github.bulixengine.wpt;

import io.github.bulixengine.wpt.WptReftestRatchetTest.Verdict;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M6g ①: WPT の段の道具（{@link WptTierRun}・{@link WptTreeDocument}）の単体と、生成物（{@code tiers/denominator.tsv}・
 * {@code tiers/summary.tsv}）と数え方ごとの合格の一覧（{@link WptTierLists}）が食い違っていないことを、WPT の木なしで確かめる。
 * 段の合格率（計画書 §4 の KPI）は要約から読むので、要約が一覧と分母から導けることをここで固定する（手で直した値を通さない）。
 */
class WptTierListTest {
    /** {@link WptTierRun.Resources} は子の JVM の文脈を書き換える道具なので、ここでは試した後に元へ戻す。 */
    private final io.github.bulixengine.core.l5_host.engine_context.HostServices saved = io.github.bulixengine.core.l5_host.engine_context.EngineContext.current().host();

    @org.junit.jupiter.api.AfterEach
    void restoreTheContext() {
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.current().updateHost(h -> saved);
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.global().updateHost(h -> h.base(b -> b.withFontFaceRules(null)));
        io.github.bulixengine.core.l1_base.text.font.WebFonts.shared().clear();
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
        assertFalse(rows.isEmpty(), "分母が空（scripts/web-platform-tests/SelectWptTiers.java で作る）");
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

    /**
     * 要約の合格数は、数え方ごとの合格の一覧と分母の交わりと parsing の合格のファイルから数え直した値と同じ。どの一覧も、その数え方の
     * 行だけを持つ（{@code <script>} を持つ reftest を真合格の一覧に入れない。BX-324）。
     */
    @Test
    void summaryIsDerivedFromThePassingListsAndTheDenominator() throws IOException {
        List<WptTierRun.Row> rows = WptTierRun.denominator();
        Map<String, WptTierRun.Row> byTest = new HashMap<>();
        rows.forEach(r -> byTest.put(r.test(), r));
        Set<String> unstable = WptReftestRatchetTest.readList(WptTierRun.UNSTABLE);
        for (WptTierRun.Pass p : WptTierRun.Pass.values()) {
            for (String t : WptReftestRatchetTest.readList(WptTierLists.listOf(p))) {
                WptTierRun.Row r = byTest.get(t);
                assertTrue(r != null, WptTierLists.listOf(p).getFileName() + " に分母に無いテスト: " + t);
                assertEquals(p, r.pass(), WptTierLists.listOf(p).getFileName() + " に別の数え方の行: " + t + " " + r.kind() + " " + r.flags());
                assertFalse(unstable.contains(t), "結果が変わるテストを合格の一覧に入れない: " + t);
            }
        }
        for (String t : WptReftestRatchetTest.readList(WptTierLists.PASSING_SUSPECT)) {
            assertTrue(byTest.containsKey(t), "passing-suspect.txt に分母に無いテスト: " + t);
            assertFalse(WptReftestRatchetTest.readList(WptTierLists.PASSING).contains(t), "参照が描き損ねて合った組を真合格に入れない: " + t);
        }
        for (String t : unstable) assertTrue(byTest.containsKey(t), "unstable.txt に分母に無いテスト: " + t);
        List<String> want = WptTierLists.summarize(rows, WptTierLists.locked(rows), WptTierLists.parsingFilesPassing(rows));
        List<String> got = Files.readAllLines(WptTierRun.SUMMARY, StandardCharsets.UTF_8);
        assertEquals(want, got, "tiers/summary.tsv が一覧と分母から導けない（:core:wptTiers -Pwpt.update で作り直す）");
    }

    @Test
    void passesAreCountedByKindAndScriptFlag() {
        assertEquals(WptTierRun.Pass.STATIC, new WptTierRun.Row("1", "css-x", "reftest", "a.html", 0, "ai").pass());
        assertEquals(WptTierRun.Pass.SCRIPT, new WptTierRun.Row("1", "css-x", "reftest", "a.html", 0, "si").pass(), "<script> を持つ reftest は印");
        assertEquals(WptTierRun.Pass.STATIC, new WptTierRun.Row("1", "css-x", "layout", "a.html", 2, "s").pass(), "layout は JS なしで判定する");
        assertEquals(WptTierRun.Pass.CRASH, new WptTierRun.Row("1", "css-x", "crashtest", "a.html", 0, "-").pass());
        assertNull(new WptTierRun.Row("1", "css-x", "crashtest", "a.html", 0, "s").pass(), "<script> を持つ crashtest は走らせない");
        assertNull(new WptTierRun.Row("1", "css-x", "script", "a.html", 3, "s").pass());
        var rows = List.of(new WptTierRun.Row("1", "css-x", "reftest", "a.html", 0, "-"), new WptTierRun.Row("1", "css-x", "reftest", "b.html", 0, "s"),
                new WptTierRun.Row("1", "css-x", "crashtest", "c.html", 0, "-"), new WptTierRun.Row("1", "css-x", "script", "d.html", 1, "s"));
        var passed = WptTierLists.passed(rows, Map.of("a.html", Verdict.PASS, "b.html", Verdict.PASS, "c.html", Verdict.PASS), Set.of());
        List<String> summary = WptTierLists.summarize(rows, passed, Set.of());
        assertEquals("1\t(計)\t1\t4\tcrashtest 1/1\treftest 1/1\treftest-script 1/1\tscript 0/1", summary.get(1),
                "真合格は <script> を持たない reftest だけ（印と crashtest は種類の欄にだけ出す）");
    }

    /** 回帰に見えたテストが 1 本ずつなら合格しても、黙って外さずに落ちる（BX-324。結果が変わるなら unstable.txt に明示する）。 */
    @Test
    void aRegressionThatPassesAloneStillFails() throws IOException {
        List<WptTierRun.Row> rows = WptTierRun.denominator();
        String locked = WptReftestRatchetTest.readList(WptTierLists.PASSING).first();
        var passed = WptTierLists.locked(rows);
        passed.get(WptTierRun.Pass.STATIC).remove(locked);
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        AssertionError e = assertThrows(AssertionError.class, () -> WptTierLists.ratchet(rows, passed,
                WptReftestRatchetTest.readList(WptTierLists.PASSING_SUSPECT), List.of(), false, t -> {
                    asked.incrementAndGet();
                    return Verdict.PASS;
                }));
        assertTrue(e.getMessage().contains("1 本"), e.getMessage());
        assertEquals(1, asked.get(), "1 本ずつの判定は手がかりとして出す");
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
        // *.sub.* の差し込み: 同じ出所は木の相対のパス、別のポートは http の URL のまま残り、読み手が木のファイルへ引く（BX-323B の 3）
        String same = WptTreeDocument.substitute("t.sub.html", "http://{{host}}:{{ports[http][0]}}/css/a.png");
        String other = WptTreeDocument.substitute("t.sub.html", "http://{{hosts[][]}}:{{ports[http][1]}}/css/a.png?pipe=x");
        assertEquals("css/a.png", WptTreeDocument.resolve("/css/css-x/t.sub.html", same));
        assertNull(WptTreeDocument.pathOfOtherOrigin(same));
        assertNull(WptTreeDocument.resolve("/css/css-x/t.sub.html", other));
        assertEquals("css/a.png", WptTreeDocument.pathOfOtherOrigin(other));
        assertEquals("{{host}}", WptTreeDocument.substitute("t.html", "{{host}}"), "名前に .sub. の無いファイルは置き換えない");
    }

    @Test
    void namesInThePageAreCountedFromTheTreeRoot(@TempDir Path root) throws IOException {
        Files.createDirectories(root.resolve("css/css-x/support"));
        Files.createDirectories(root.resolve("css/support"));
        Files.writeString(root.resolve("css/support/common.css"), "@import url(\"deep.css\"); p { background: url(bg.png) } b { background: url('/images/b.png?x') }");
        Files.writeString(root.resolve("css/support/deep.css"), "div { background-image: url('../css-x/support/d.png') }");
        Files.writeString(root.resolve("css/css-x/t.html"), "<!DOCTYPE html><link rel=\"stylesheet\" href=\"../support/common.css\">"
                + "<link rel=match href=t-ref.html><link rel=\"alternate stylesheet\" href=\"../support/common.css\">"
                + "<style>@import '../support/deep.css' screen; i { background: url(support/i.png) }</style>"
                + "<img srcset='/images/x.png 0.5x, support/y.png 2x,data:image/png;base64,AA 3x'>"
                + "<img src=\"support/a.png\"><span style=\"background:url(support/s.png)\"></span>");
        String html = WptTreeDocument.load(root, "css/css-x/t.html");
        assertTrue(html.contains("<link rel=\"stylesheet\" href=\"css/support/common.css\">"), html);
        assertTrue(html.contains("<style>@import \"css/support/deep.css\" screen;"), html);
        assertEquals("@import url(\"deep.css\"); p { background: url(\"bg.png\") } b { background: url(\"../../images/b.png\") }",
                WptTreeDocument.sheet(root, "css/support/common.css"), "CSS の中の名前は、エンジンが数える");
        assertEquals("", WptTreeDocument.sheet(root, "css/support/none.css"));
        assertTrue(html.contains("i { background: url(\"css/css-x/support/i.png\") }"), html);
        assertTrue(html.contains("<img src=\"css/css-x/support/a.png\">"), html);
        assertTrue(html.contains("<img srcset=\"images/x.png 0.5x, css/css-x/support/y.png 2x,data:image/png;base64,AA 3x\">"), html);
        assertTrue(html.contains("style=\"background:url('css/css-x/support/s.png')\""), "属性の中の url() は属性と違う引用符: " + html);
        assertFalse(html.contains("alternate stylesheet\" href=\"../"), "代わりのスタイルシートの href も書き換える: " + html);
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

    /**
     * 参照どうしが mismatch で指し合う輪（css-text/text-align の {@code *-last-*}: 揃えの 4 つが互いに「違う」）は、wptrunner と同じく同じ組を
     * 同じ関係で 2 度比べずに断つ。全て違えば合格、どこかが同じなら不合格（BX-345 ⑫。以前は 32 手で打ち切って全て不合格にした）。
     */
    @Test
    void mutualMismatchCyclesAreCutAtTheFirstRepeatedComparison(@TempDir Path root) throws Exception {
        Path dir = Files.createDirectories(root.resolve("css/css-x"));
        String box = "<!DOCTYPE html><style>body{margin:0}</style><div style=\"width:100px;height:100px;background:%s\"></div>";
        String[] colors = {"green", "blue", "olive", "navy"};
        for (int i = 0; i < colors.length; i++) {
            StringBuilder links = new StringBuilder();
            for (int j = 0; j < colors.length; j++) if (j != i) links.append("<link rel=mismatch href=").append(colors[j]).append(".html>");
            Files.writeString(dir.resolve(colors[i] + ".html"), box.formatted(colors[i]) + links);
        }
        Files.writeString(dir.resolve("navy-too.html"), box.formatted("navy") + "<link rel=mismatch href=navy.html>");
        WptTierRun.Resources res = new WptTierRun.Resources(root);
        for (String c : colors) assertEquals(Verdict.PASS, WptTierRun.judge(res, "reftest", "css/css-x/" + c + ".html"), c);
        assertEquals(Verdict.MISMATCH, WptTierRun.judge(res, "reftest", "css/css-x/navy-too.html"), "参照（輪の入口）と同じ");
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
     * 木の Ahem で描く（字は em の正方形を塗る）。Ahem が効かなければ段の分母の 3 割の Ahem を使うテストが偶然の結果になる。木は
     * スモークの組に複製したもの（BX-324。以前は WPT の木があるときだけ試した）。固定の資源は総称ファミリも木の書体で描く。
     */
    @Test
    void ahemFromTheTreeDrawsEmSquares(@TempDir Path root) throws Exception {
        Files.createDirectories(root.resolve("fonts/CSSTest"));
        for (String f : WptSmokeSelect.ALWAYS) if (f.startsWith("fonts/")) Files.copy(WptSmokeTest.TREE.resolve(f), root.resolve(f));
        Files.writeString(root.resolve("t.html"), "<!DOCTYPE html><style>body{margin:0}</style>"
                + "<div style=\"font:20px/1 Ahem;color:black\">X</div>");
        Files.writeString(root.resolve("serif.html"), "<!DOCTYPE html><style>body{margin:0}</style>"
                + "<div style=\"font:20px/1 serif;color:black\">X</div>");
        io.github.bulixengine.core.l1_base.raster.Pixmap p = new WptTierRun.Resources(root).render("t.html");
        assertEquals(400, ink(p), "Ahem の X は 20×20 の正方形を塗る");
        io.github.bulixengine.core.l5_host.engine_context.EngineContext ctx = new io.github.bulixengine.core.l5_host.engine_context.EngineContext();
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.callWith(ctx, () -> {
            WptTierRun.Resources fixed = WptTierRun.Resources.fixed(root, ctx);
            assertEquals(400, ink(fixed.render("t.html")), "固定の資源でも Ahem");
            int serif = ink(fixed.render("serif.html"));
            assertTrue(serif > 20 && serif < 400, "serif は木の CSSTest の書体で描く: " + serif);
            return null;
        });
    }

    private static int ink(io.github.bulixengine.core.l1_base.raster.Pixmap p) {
        int ink = 0;
        // 文書は白い地に描く（WptReftestRatchetTest#render）ので、白でない画素を数える
        for (int y = 0; y < 40; y++) for (int x = 0; x < 40; x++) if (WptReftestRatchetTest.overWhite(p.get(x, y)) != 0xFFFFFFFF) ink++;
        return ink;
    }

    /**
     * 参照が地の色の箱を描き損ねたら、{@code rel=match} で合っても・{@code rel=mismatch} で違っても印（BX-324）。何も描かない参照
     * {@code blank.html} との {@code rel=mismatch}（「何かを描いた」を確かめる WPT の書き方）は合格のまま。
     */
    @Test
    void emptyMismatchesAndUnpaintedReferencesAreNotPasses(@TempDir Path root) throws Exception {
        Path dir = Files.createDirectories(root.resolve("css/css-x"));
        String square = "<!DOCTYPE html><style>body{margin:0}</style><p>Test passes if there is a green square.</p>";
        Files.writeString(dir.resolve("blank.html"), "<!DOCTYPE html><style>body{margin:0}</style>");
        Files.writeString(dir.resolve("mismatch-blank.html"), square + "<link rel=mismatch href=blank.html>");
        Files.writeString(dir.resolve("mismatch-unpainted.html"), square + "<div style=\"width:100px;height:100px;background:red\"></div>"
                + "<link rel=mismatch href=broken-ref.html>");
        Files.writeString(dir.resolve("covered-ref.html"), square + "<div style=\"width:100px;height:100px;background:blue\">"
                + "<div style=\"height:100px;background:white\"></div></div>");
        Files.writeString(dir.resolve("covered.html"), square + "<div style=\"height:100px\"></div><link rel=match href=covered-ref.html>");
        Files.writeString(dir.resolve("ref.html"), square + "<div style=\"width:100px;height:100px;background:green\"></div>");
        Files.writeString(dir.resolve("broken-ref.html"), square + "<div style=\"width:100px;height:100px;background:green;"
                + "clip-path:inset(50%)\"></div>");
        Files.writeString(dir.resolve("ok.html"), square + "<div style=\"width:100px;height:100px;background:green\"></div>"
                + "<link rel=match href=ref.html>");
        Files.writeString(dir.resolve("both-unpainted.html"), square + "<div style=\"width:100px;height:100px;background:green;"
                + "clip-path:inset(50%)\"></div><link rel=match href=broken-ref.html>");
        WptTierRun.Resources res = new WptTierRun.Resources(root);
        assertEquals(Verdict.PASS, WptTierRun.judge(res, "reftest", "css/css-x/mismatch-blank.html"), "何も描かない参照との mismatch");
        assertEquals(Verdict.SUSPECT, WptTierRun.judge(res, "reftest", "css/css-x/mismatch-unpainted.html"), "参照の描き損ねで違っただけ");
        assertEquals(Verdict.PASS, WptTierRun.judge(res, "reftest", "css/css-x/covered.html"), "不透明な白い子が覆う青い箱は咎めない");
        assertEquals(Verdict.PASS, WptTierRun.judge(res, "reftest", "css/css-x/ok.html"));
        assertEquals(Verdict.SUSPECT, WptTierRun.judge(res, "reftest", "css/css-x/both-unpainted.html"),
                "参照が描くはずの緑の箱を描かず、説明の文だけで合った");
    }

    private static void writePng(Path file) throws IOException {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(100, 100, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 100; y++) for (int x = 0; x < 100; x++) img.setRGB(x, y, 0xFF008000);
        javax.imageio.ImageIO.write(img, "png", file.toFile());
    }
}
