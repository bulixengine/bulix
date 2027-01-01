package io.github.bulixengine.benchmark.engine_comparison;

import io.github.bulixengine.benchmark.engine_comparison.TrialRecord.Kinds;
import io.github.bulixengine.benchmark.engine_comparison.TrialRecord.Names;
import io.github.bulixengine.benchmark.engine_comparison.TrialRecord.Segment;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 交互の比較の集計（計画書 BX-331・BX-353）: 組の照合・比を取る区間の選び方・組ごとの比の中央値・未判定と未実行、ページから見える倍率と
 * 反映された入力の照合、表示の照合で外す場面。
 */
class PairSummaryTest {
    private static final String SC = "large-list-2000/scroll/gl";

    /** 場面 {@link #SC} の照合の記録（同じ値の両側）。 */
    static CheckRecord check(String side) {
        BenchScenario def = BenchScenarios.byId(SC);
        CheckRecord c = new CheckRecord();
        c.side = side;
        c.scenario = SC;
        c.docHash = "abc";
        c.width = 800;
        c.height = 600;
        c.dpr = 1;
        c.inputs = def.check().frames();
        c.reflected = def.check().frames();
        c.rects.addAll(def.check().rects());
        c.cellPx = BenchScenario.Check.CELL_PX;
        c.cols = 40;
        c.rows = 30;
        for (int k : def.check().at()) {
            CheckRecord.Point p = new CheckRecord.Point();
            p.k = k;
            p.rects = new float[c.rects.size()][];
            for (int i = 0; i < p.rects.length; i++) p.rects[i] = new float[]{8, 8 + 27 * i, 784, 27};
            p.cells = new int[c.cols * c.rows];
            java.util.Arrays.fill(p.cells, 0xffffff);
            c.points.add(p);
        }
        return c;
    }

    private static List<CheckRecord> checks() {
        return List.of(check("core"), check("chrome"));
    }

    private static PairSummary.Result summarize(List<TrialRecord> l) {
        return PairSummary.summarize(l, checks(), null);
    }

    private static TrialRecord rec(String side, int rep, int order, double cpu, double styleLayout) {
        TrialRecord r = new TrialRecord();
        r.side = side;
        r.scenario = SC;
        r.rep = rep;
        r.order = order;
        TrialRecord.Work w = r.work;
        w.docHash = "abc";
        w.width = 800;
        w.height = 600;
        w.dpr = 1;
        w.font = "Arial";
        w.input = "SCROLL";
        w.backend = side.equals("core") ? "gl" : "gpu";
        w.frames = 300;
        w.inputs = 300;
        w.scrollFinal = 396;
        w.scrollTravel = 1200;
        w.probe = new float[]{8, 7701, side.equals("core") ? 784 : 769, 27};
        r.segments.put(Names.CPU, Segment.meanOnly(Kinds.CPU, cpu, 300));
        r.segments.put(Names.STYLE_LAYOUT, Segment.of(Kinds.STYLE_LAYOUT, new double[]{styleLayout, styleLayout, styleLayout * 3}, 3));
        r.segments.put(Names.TO_SUBMIT, Segment.of(side.equals("core") ? Kinds.TO_SUBMIT : Kinds.TO_SUBMIT_AT_DEADLINE, new double[]{1, 2}, 2));
        if (side.equals("core")) r.missing.put(Names.TO_PRESENT, "窓なし");
        else r.segments.put(Names.TO_PRESENT, Segment.of(Kinds.TO_PRESENT, new double[]{16}, 1));
        return r;
    }

    /** 3 組（先手を入れ替える）。cpu の比は 0.5・1・4、styleLayout の比は各 2。 */
    private static List<TrialRecord> threePairs() {
        List<TrialRecord> l = new ArrayList<>();
        l.add(rec("core", 1, 0, 1, 2));
        l.add(rec("chrome", 1, 1, 2, 1));
        l.add(rec("chrome", 2, 0, 2, 1));
        l.add(rec("core", 2, 1, 2, 2));
        l.add(rec("core", 3, 0, 8, 2));
        l.add(rec("chrome", 3, 1, 2, 1));
        return l;
    }

    @Test
    void theRatioIsTheMedianOfPerPairRatiosOverComparableSegmentsOnly() {
        PairSummary.Row row = summarize(threePairs()).row(SC);
        assertTrue(row.comparable(), row.verdict());
        assertEquals(3, row.validPairs());
        PairSummary.Ratio cpu = row.ratios().get(Names.CPU);
        assertEquals(1.0, cpu.median(), 1e-9, "組ごとの比 0.5・1・4 の中央値（中央値どうしの比 2/2 = 1 ではなく組の比で取る）");
        assertEquals(0.5, cpu.min(), 1e-9);
        assertEquals(4.0, cpu.max(), 1e-9);
        assertEquals(2.0, row.ratios().get(Names.STYLE_LAYOUT).median(), 1e-9);
        assertEquals(2.0, row.ratios().get(Names.STYLE_LAYOUT).medianP95(), 1e-9);
        // 定義が違う区間・片側に無い区間は比を取らず、理由を残す
        assertFalse(row.ratios().containsKey(Names.TO_SUBMIT));
        assertTrue(row.excluded().get(Names.TO_SUBMIT).contains("定義が違う"), row.excluded().toString());
        assertEquals("core: 窓なし", row.excluded().get(Names.TO_PRESENT));
        // 見本の矩形の差（スクロールバーの幅）は印だけ
        assertTrue(row.mismatches().stream().allMatch(m -> !m.hard() && m.field().equals("probe")), row.mismatches().toString());
        String md = PairSummary.markdown(summarize(threePairs()));
        assertTrue(md.contains("| " + SC + " | 比較可 | 3 | 1.00（0.50〜4.00）"), md);
    }

    @Test
    void aSegmentWhoseChromeValueIsBelowTheClockTickIsNotCompared() {
        // Chrome の問いの時間が全部 0（隔離しない頁の performance.now() は 100 µs 刻み）だと比が無限になる。比べずに理由を残す
        List<TrialRecord> l = threePairs();
        for (TrialRecord r : l) {
            double v = r.side.equals("core") ? 0.012 : 0;
            r.segments.put(Names.QUERY, Segment.of(Kinds.QUERY, new double[]{v, v, v}, 3));
        }
        PairSummary.Row row = summarize(l).row(SC);
        assertFalse(row.ratios().containsKey(Names.QUERY), row.ratios().toString());
        assertTrue(row.excluded().get(Names.QUERY).contains("刻みより短い"), row.excluded().toString());
        assertFalse(PairSummary.markdown(summarize(l)).contains("Infinity"));
    }

    @Test
    void aPairWithDifferentWorkIsLeftOut() {
        List<TrialRecord> l = threePairs();
        l.get(5).work.docHash = "other";           // 3 組目の文書が違う
        l.get(3).work.scrollFinal = 380;           // 2 組目のスクロールの終わりが違う
        PairSummary.Row row = summarize(l).row(SC);
        assertEquals(1, row.validPairs());
        assertFalse(row.comparable());
        assertTrue(row.verdict().startsWith("未判定"), row.verdict());
        List<String> fields = row.mismatches().stream().filter(PairSummary.Mismatch::hard).map(PairSummary.Mismatch::field).toList();
        assertEquals(List.of("scrollFinal", "docHash"), fields);
        // 外した組は比に入らない（1 組目だけ: cpu 0.5）
        assertEquals(0.5, row.ratios().get(Names.CPU).median(), 1e-9);
    }

    @Test
    void directScrollTravelMustMatchButWheelTravelIsOnlyFlagged() {
        List<TrialRecord> l = threePairs();
        l.get(0).work.scrollTravel = 1196;
        assertTrue(summarize(l).row(SC).mismatches().stream().anyMatch(m -> m.field().equals("scrollTravel") && m.hard()));
        for (TrialRecord r : l) r.work.input = "WHEEL";
        assertTrue(summarize(l).row(SC).mismatches().stream().anyMatch(m -> m.field().equals("scrollTravel") && !m.hard()));
    }

    @Test
    void withoutSwappingTheFirstSideTheSceneIsUndecided() {
        List<TrialRecord> l = threePairs();
        for (TrialRecord r : l) r.order = r.side.equals("core") ? 0 : 1;
        PairSummary.Row row = summarize(l).row(SC);
        assertEquals(3, row.validPairs());
        assertFalse(row.comparable());
        assertEquals("未判定（先手の入れ替えが無い）", row.verdict());
    }

    @Test
    void scenesWithoutRecordsOrWithOneSideAreListedAsNotRun() {
        List<TrialRecord> l = new ArrayList<>(threePairs());
        TrialRecord only = rec("core", 1, 0, 1, 1);
        only.scenario = "showcase/hover/gl";
        l.add(only);
        PairSummary.Result res = PairSummary.summarize(l, checks(), BenchScenarios.all());
        assertEquals("Chrome の記録なし", res.unexecuted().get("showcase/hover/gl"));
        assertEquals("記録なし", res.unexecuted().get("voidwave.html/open/gl"));
        assertFalse(res.unexecuted().containsKey(SC));
        // 一覧の定義の入力の数（300）と照合する
        PairSummary.Row row = res.row(SC);
        assertNotNull(row);
        assertTrue(row.comparable(), row.verdict());
    }

    /** ページから見える倍率・寸法が場面の定義と違う組は外す（BX-353。倍率を描画器にだけ渡してページに渡さなかった BX-331 の誤りを捕まえる）。 */
    @Test
    void aPairWhosePageDprDiffersFromTheDefinitionIsLeftOut() {
        List<TrialRecord> l = threePairs();
        l.get(0).work.dpr = 2;     // 1 組目の本エンジンだけ倍率 2
        for (TrialRecord r : l) if (r.rep == 2) r.work.dpr = 2; // 2 組目は両側とも 2（両側が同じでも定義と違えば外す）
        PairSummary.Row row = PairSummary.summarize(l, checks(), BenchScenarios.all()).row(SC);
        assertEquals(1, row.validPairs());
        List<String> fields = row.mismatches().stream().filter(PairSummary.Mismatch::hard).map(PairSummary.Mismatch::field).distinct().toList();
        assertTrue(fields.contains("view(定義)/core") && fields.contains("view(定義)/chrome") && fields.contains("dpr"), fields.toString());
    }

    /** 反映された入力の数が両側で {@link DisplayCheck#REFLECT_SLACK} を超えて違う組は外す（Chrome がポインタの移動をまとめると減る）。 */
    @Test
    void aPairWhereInputsWereNotReflectedAlikeIsLeftOut() {
        List<TrialRecord> l = threePairs();
        for (TrialRecord r : l) r.work.reflected = 300;
        l.get(1).work.reflected = 298;      // 1 組目: 差 2 は許す（窓の端の届きの遅れ）
        l.get(2).work.reflected = 150;      // 2 組目: 半分しか反映されていない
        PairSummary.Row row = summarize(l).row(SC);
        assertEquals(2, row.validPairs());
        assertEquals(List.of("reflected"), row.mismatches().stream().filter(PairSummary.Mismatch::hard).map(PairSummary.Mismatch::field).toList());
    }

    /** 表示の照合が違えば、時間の組が全て揃っていても場面を外す。照合の記録が無ければ未判定。 */
    @Test
    void aSceneWhoseDisplayDiffersOrIsUncheckedIsNotCompared() {
        CheckRecord chrome = check("chrome");
        chrome.points.get(1).rects[2] = new float[]{8, 8 + 54 + 5, 784, 27};   // k=47 の #item-5 が 5px 下
        PairSummary.Row row = PairSummary.summarize(threePairs(), List.of(check("core"), chrome), null).row(SC);
        assertFalse(row.comparable());
        assertEquals("外した（表示が違う）", row.verdict());
        assertEquals(5f, row.display().rectPx(), 1e-6);
        assertTrue(row.mismatches().stream().anyMatch(m -> m.hard() && m.field().equals("rect #item-5 k=47")), row.mismatches().toString());
        PairSummary.Row none = PairSummary.summarize(threePairs(), List.of(check("core")), null).row(SC);
        assertFalse(none.comparable());
        assertEquals("未判定（表示の照合が無い）", none.verdict());
        String md = PairSummary.markdown(PairSummary.summarize(threePairs(), List.of(check("core"), chrome), null));
        assertTrue(md.contains("| " + SC + " | 違う | 5.00 |"), md);
    }

    /** 版の違う記録（BX-331 の版 1）は数えず、数だけを出す。 */
    @Test
    void recordsOfAnotherSchemaAreNotMixed() {
        List<TrialRecord> l = threePairs();
        TrialRecord old = rec("core", 4, 1, 100, 100);
        old.schema = 1;
        l.add(old);
        PairSummary.Result res = summarize(l);
        assertEquals(1, res.staleRecords());
        assertEquals(3, res.row(SC).validPairs());
        assertEquals(1.0, res.row(SC).ratios().get(Names.CPU).median(), 1e-9);
        assertTrue(PairSummary.markdown(res).contains("版の違う記録 1 件"));
    }

    @Test
    void recordsRoundTripThroughJsonIncludingMissingNumbers() {
        TrialRecord r = rec("chrome", 1, 1, 2, 1);
        r.work.scrollFinal = Float.NaN;
        TrialRecord back = TrialRecord.parse(r.toJson());
        assertTrue(Float.isNaN(back.work.scrollFinal));
        assertEquals(r.toJson(), back.toJson());
        // Chrome 側は欠けた数を null で書く
        TrialRecord js = TrialRecord.parse("{\"side\":\"chrome\",\"scenario\":\"" + SC + "\",\"rep\":1,\"order\":0,\"work\":{\"scrollFinal\":null,\"probe\":[]},"
                + "\"segments\":{\"cpu\":{\"kind\":\"" + Kinds.CPU + "\",\"n\":300,\"mean\":1.5,\"p50\":null}},\"alloc\":null}");
        assertTrue(Float.isNaN(js.work.scrollFinal));
        assertTrue(Double.isNaN(js.segments.get(Names.CPU).p50));
        assertEquals(1.5, PairSummary.central(js.segments.get(Names.CPU)), 1e-9);
    }

    /**
     * 両側の描いたフレームの数が違う場面は、入力 1 つあたりの和（平均 × 回数 ÷ 入力の数）の比も出す（BX-313K ①。Chrome のホイールは 3 フレームに
     * 1 度だけ動かすので、1 フレームの比は違う仕事のフレームを比べる）。数が同じ場面には出さない。
     */
    @Test
    void scenariosDrawingDifferentFrameCountsAlsoCompareTheSumPerInput() {
        List<TrialRecord> l = threePairs();
        for (TrialRecord r : l) {
            boolean core = r.side.equals("core");
            r.work.updated = core ? 50 : 150;
            // core は 50 回 × 0.9 ms、Chrome は 150 回 × 0.1 ms（1 フレームの比は 9、入力あたりの和の比は 45 / 15 = 3）
            double[] ms = new double[core ? 50 : 150];
            java.util.Arrays.fill(ms, core ? 0.9 : 0.1);
            r.segments.put(Names.DRAW, Segment.of(Kinds.DRAW, ms, ms.length));
        }
        String md = PairSummary.markdown(summarize(l));
        assertTrue(md.contains("| " + SC + " | 50 / 150 | 1.00（0.50〜4.00） | 3.00（3.00〜3.00） |"), md);
        for (TrialRecord r : l) r.work.updated = 300;
        String same = PairSummary.markdown(summarize(l));
        assertFalse(same.contains("| " + SC + " | 300 / 300"), same);
    }
}
