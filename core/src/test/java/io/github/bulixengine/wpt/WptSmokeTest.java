package io.github.bulixengine.wpt;

import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.wpt.WptReftestRatchetTest.Verdict;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-324: 常時回す WPT のスモークの組。WPT の段の分母（{@link WptTierRun}。今の版の WPT）の段 1・段 2 の全ての仕様から選んで
 * 複製したテスト（{@code wpt/smoke/smoke.tsv}・{@code wpt/smoke/tree/}。{@link WptSmokeSelect} の生成物）を、OS の書体を使わずに
 * （木の Ahem と CSSTest の書体だけ。{@link WptTierRun.Resources#fixed}）描いて判定し、1 本でも落ちたら落ちる。OS に依らないので
 * Windows でも Linux の CI でも同じに判定する（BX-324 の前の 300 組は古い版の 4 仕様だけで、OS の書体に左右されるので Windows でしか
 * 判定していなかった）。
 *
 * <p>落ちたら: 回帰なら直す。直した不具合で偶然の合格が外れた（テストと参照が同じく誤っていた）なら、段の一覧を締めてから
 * {@code :core:wptSmokeSelect} で選び直す。調べるときは {@code -Dwpt.smoke.diag=<テスト>[,...]} で {@code build/wpt-smoke-diag/} へ PNG を書く。</p>
 */
public class WptSmokeTest {
    static final Path DIR = Path.of("core/src/test/resources/wpt/smoke");
    public static final Path TREE = DIR.resolve("tree");
    static final Path LIST = DIR.resolve("smoke.tsv");

    /** 判定の種類（{@link WptTierRun#judge} の引数）。 */
    static String kindOf(WptTierRun.Row row) {
        return row.kind().equals("layout") ? "layout:" + row.subtests() : row.kind();
    }

    /** 一覧の行（{@code [種類, テスト]}）。 */
    static List<String[]> entries() throws IOException {
        List<String[]> out = new ArrayList<>();
        for (String line : Files.readAllLines(LIST, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            out.add(line.split("\t", 2));
        }
        return out;
    }

    @Test
    void everySmokeTestPassesOnEveryOs() throws Exception {
        List<String[]> entries = entries();
        EngineContext ctx = new EngineContext();
        Map<String, Verdict> verdicts = EngineContext.callWith(ctx, () -> {
            WptTierRun.Resources res = WptTierRun.Resources.fixed(TREE, ctx);
            Map<String, Verdict> out = new TreeMap<>();
            for (String[] e : entries) {
                Verdict v;
                try {
                    v = WptTierRun.judge(res, e[0], e[1]);
                } catch (Throwable t) {
                    v = Verdict.ERROR;
                }
                out.put(e[1], v);
            }
            return out;
        });
        Map<String, int[]> bySpec = new TreeMap<>();
        List<String> failed = new ArrayList<>();
        verdicts.forEach((t, v) -> {
            int[] c = bySpec.computeIfAbsent(t.split("/")[1], k -> new int[2]);
            c[1]++;
            if (v == Verdict.PASS) c[0]++;
            else failed.add(v + " " + t);
        });
        System.out.println("WPT-SMOKE " + (verdicts.size() - failed.size()) + "/" + verdicts.size() + " " + bySpec.entrySet().stream()
                .map(x -> x.getKey() + " " + x.getValue()[0] + "/" + x.getValue()[1]).toList());
        assertEquals(List.of(), failed, "WPT のスモークの組で落ちた（回帰なら直す。偶然の合格が外れたなら :core:wptSmokeSelect で選び直す）");
    }

    /** 一覧は段の分母の全ての仕様（真合格のある仕様）にかかり、真合格（{@code <script>} を持たない）か crashtest の行だけを持つ。 */
    @Test
    void theListCoversEveryTierSpecWithTruePassesOnly() throws IOException {
        Map<String, WptTierRun.Row> rows = new HashMap<>();
        for (WptTierRun.Row r : WptTierRun.denominator()) rows.put(r.test(), r);
        Set<String> statics = WptReftestRatchetTest.readList(WptTierLists.PASSING);
        Set<String> crashes = WptReftestRatchetTest.readList(WptTierLists.PASSING_CRASH);
        Set<String> covered = new TreeSet<>(), want = new TreeSet<>();
        for (String t : statics) if (rows.containsKey(t) && !rows.get(t).flags().contains("f")) want.add(rows.get(t).spec());
        for (String[] e : entries()) {
            WptTierRun.Row r = rows.get(e[1]);
            assertTrue(r != null, "分母に無い行: " + e[1]);
            assertEquals(kindOf(r), e[0], "種類が分母と違う: " + e[1]);
            assertTrue(r.pass() == WptTierRun.Pass.STATIC ? statics.contains(e[1]) : r.pass() == WptTierRun.Pass.CRASH && crashes.contains(e[1]),
                    "真合格か crashtest の一覧に無い行（<script> を持つ reftest は入れない）: " + e[1]);
            assertTrue(Files.isRegularFile(TREE.resolve(e[1].replaceAll("[?#].*$", ""))), "木に無い: " + e[1]);
            covered.add(r.spec());
        }
        assertEquals(want, covered, "スモークの組がかからない仕様がある（:core:wptSmokeSelect で選び直す）");
        for (String f : WptSmokeSelect.ALWAYS) assertTrue(Files.isRegularFile(TREE.resolve(f)), "木に無い: " + f);
    }

    /** 調べる用: {@code -Dwpt.smoke.diag=<テスト>[,...]} のテストと最初の参照を、固定の書体で描いて PNG にする。 */
    @Test
    void diagnose() throws Exception {
        String ids = System.getProperty("wpt.smoke.diag");
        org.junit.jupiter.api.Assumptions.assumeTrue(ids != null && !ids.isBlank());
        Path out = Path.of("build/wpt-smoke-diag");
        Files.createDirectories(out);
        EngineContext ctx = new EngineContext();
        EngineContext.callWith(ctx, () -> {
            WptTierRun.Resources res = WptTierRun.Resources.fixed(TREE, ctx);
            for (String id : ids.split(",")) {
                String file = id.trim();
                List<String[]> refs = WptTierRun.refs(Files.readString(TREE.resolve(file), StandardCharsets.UTF_8), file);
                String base = file.replaceAll("[^A-Za-z0-9.-]", "_");
                WptReftestRatchetTest.writePng(res.render(file), out.resolve(base + ".test.png"));
                if (!refs.isEmpty()) WptReftestRatchetTest.writePng(res.render(refs.get(0)[0]), out.resolve(base + ".ref.png"));
                System.out.println("WPT-SMOKE-DIAG " + WptTierRun.judge(res, refs.isEmpty() ? "crashtest" : "reftest", file) + " " + file);
            }
            return null;
        });
    }
}
