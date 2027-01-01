package io.github.bulixengine.benchmark.engine_comparison;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.bulixengine.benchmark.engine_comparison.BenchScenario.Input;
import io.github.bulixengine.benchmark.engine_comparison.TrialRecord.Kinds;
import io.github.bulixengine.benchmark.engine_comparison.TrialRecord.Names;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Chrome との比較の場面（計画書 BX-331）: 本エンジン側の駆動が定義どおりの仕事をすること（入力の数・スクロールの終わり・終わりの状態）と、
 * Chrome 側（{@code chrome-trial.js}）が同じ定義・同じ記録の形を使うことを確かめる。Chrome そのものはここでは動かさない
 * （{@code run-matrix.sh pair} が両側を回し、{@link PairSummary} が組ごとに仕事の値を照合する）。
 */
class BenchScenariosTest {
    private static final Path CHROME_TRIAL = Path.of("core/src/benchmark/other_engines/chrome-trial.js");
    private static final Path CHROME_CHECK = Path.of("core/src/benchmark/other_engines/chrome-check.js");
    private static final Path CHROME_COMMON = Path.of("core/src/benchmark/other_engines/chrome-cdp.js");

    /** 窓を短くした写し（ホイールは周期の和が 0 なので暖機 0 でよい）。 */
    static BenchScenario shrink(BenchScenario s) {
        int frames = s.input() == Input.OPEN ? 2 : s.input() == Input.WHEEL ? 13 : 8; // 偶数: HOVER の最後は 2 つ目の対象
        int warm = s.input() == Input.WHEEL ? 0 : 3;
        return s.withFrames(frames, warm, s.input() == Input.WHEEL ? 0 : s.chromeWarmup());
    }

    /** 窓の中で反映される入力の数（値が前のフレームと変わる入力の数。ホイールは目盛りを回したフレーム）。 */
    private static int expectedReflected(BenchScenario s) {
        return switch (s.input()) {
            case IDLE, OPEN -> -1;
            case WHEEL -> s.expectedInputs();
            default -> {
                int n = 0;
                for (int k = 0; k < s.frames(); k++) {
                    // 値の表の隣り合う値が同じなら変わらない（三角波の折り返しは同じ値を 2 度当てない）
                    if (s.values().isEmpty() || s.values().size() == 1 || !s.valueAt(k).equals(s.valueAt(k - 1))) n++;
                }
                yield n;
            }
        };
    }

    @Test
    void everyScenarioDoesTheDefinedWorkOnTheEngine() {
        List<String> bad = new ArrayList<>();
        for (BenchScenario full : BenchScenarios.all()) {
            BenchScenario s = shrink(full);
            TrialRecord r;
            try (SoftwareRenderBackend be = new SoftwareRenderBackend(s.width(), s.height(), s.dpr())) {
                r = CoreTrial.run(s, FontResolver.FALLBACK, "fallback", be, false, 1, 0);
            }
            TrialRecord.Work w = r.work;
            check(bad, s, "docHash", BenchScenarios.hash(BenchScenarios.documentText(s)), w.docHash);
            // ページから見える寸法と倍率（BX-353。前は倍率を描画器にだけ渡し、ページの devicePixelRatio は 1 のままだった）
            check(bad, s, "view", s.viewWidthAfter(s.input() == Input.OPEN ? 0 : s.frames()) + "x" + s.height() + "@" + s.dpr(), w.width + "x" + w.height + "@" + w.dpr);
            if (s.input() != Input.OPEN) check(bad, s, "inputs", String.valueOf(s.expectedInputs()), String.valueOf(w.inputs));
            check(bad, s, "reflected", String.valueOf(expectedReflected(s)), String.valueOf(w.reflected));
            if (s.input() == Input.QUERY && (!r.segments.containsKey(Names.QUERY) || r.segments.get(Names.QUERY).n != s.frames())) bad.add(s.id() + ": 問いの区間が無い");
            switch (s.input()) {
                case SCROLL, WHEEL, QUERY -> check(bad, s, "scrollFinal", String.valueOf(s.expectedScrollTarget()), String.valueOf(w.scrollFinal));
                case HOVER -> check(bad, s, "endState", "hover=true", w.endState);
                case STYLE -> check(bad, s, "endState", "style=" + s.valueAt(s.frames() - 1), w.endState);
                case TEXT -> check(bad, s, "endState", "text=" + s.valueAt(s.frames() - 1), w.endState);
                case RESIZE -> check(bad, s, "endState", "width=" + (s.width() - ((s.frames() - 1) & 1)), w.endState);
                case CHILD -> check(bad, s, "endState", "children=2000", w.endState); // 窓 8 回（最後は外す）で元の数
                default -> { }
            }
            if (s.input() == Input.SCROLL || s.input() == Input.QUERY) {
                float travel = 0, prev = Float.parseFloat(s.valueAt(-1));
                for (int k = 0; k < s.frames(); k++) {
                    float y = Float.parseFloat(s.valueAt(k));
                    travel += Math.abs(y - prev);
                    prev = y;
                }
                check(bad, s, "scrollTravel", String.valueOf(travel), String.valueOf(w.scrollTravel));
            }
            String timed = s.input() == Input.OPEN ? Names.OPEN : Names.TO_SUBMIT;
            if (!r.segments.containsKey(timed) || r.segments.get(timed).n == 0) bad.add(s.id() + ": " + timed + " の標本が無い");
            if (s.input() == Input.OPEN && !r.segments.containsKey(Names.COLD_OPEN)) bad.add(s.id() + ": コールドの標本が無い");
            if (!r.missing.containsKey(Names.TO_PRESENT)) bad.add(s.id() + ": 窓なしで提示を測れないことを書いていない");
            if (w.probe.length != 4) bad.add(s.id() + ": 見本の矩形が無い");
            if (r.alloc == null) bad.add(s.id() + ": 確保量が無い");
            TrialRecord back = TrialRecord.parse(r.toJson());
            check(bad, s, "JSON の往復", r.toJson(), back.toJson());
        }
        assertEquals(List.of(), bad, "本エンジン側の駆動が場面の定義と違う仕事をした");
    }

    private static void check(List<String> bad, BenchScenario s, String what, String expected, String actual) {
        if (!expected.equals(actual)) bad.add(s.id() + ": " + what + " 期待 " + expected + " / 実際 " + actual);
    }

    @Test
    void exportWritesTheSameDocumentBytesAndDefinitions(@TempDir Path dir) throws IOException {
        BenchScenarios.exportJson(dir, BenchScenarios.all());
        JsonObject root = JsonParser.parseString(Files.readString(dir.resolve("scenarios.json"))).getAsJsonObject();
        assertEquals(BenchScenario.WHEEL_NOTCH_PX, root.get("wheelNotchPx").getAsInt());
        assertEquals(BenchScenarios.FONT, root.get("font").getAsString());
        var arr = root.getAsJsonArray("scenarios");
        assertEquals(BenchScenarios.all().size(), arr.size());
        for (int i = 0; i < arr.size(); i++) {
            JsonObject o = arr.get(i).getAsJsonObject();
            BenchScenario s = BenchScenarios.byId(o.get("id").getAsString());
            String text = Files.readString(dir.resolve(o.get("docFile").getAsString()), StandardCharsets.UTF_8);
            assertEquals(BenchScenarios.documentText(s), text, s.id());
            assertEquals(BenchScenarios.hash(text), o.get("docHash").getAsString(), s.id());
            assertEquals(s.chromeWarmup(), o.get("warmup").getAsInt(), s.id());
            assertEquals(s.frames(), o.get("frames").getAsInt(), s.id());
            assertEquals(s.values().size(), o.getAsJsonArray("values").size(), s.id());
            assertTrue(text.contains("font-family: " + BenchScenarios.FONT + " !important"), s.id() + " に書体の強制が無い");
            // doctype が無いと Chrome は互換モードで組み、裸の :hover がリンクにしか当たらず行の高さも変わる（本エンジンは常に標準のモード）
            assertTrue(text.stripLeading().regionMatches(true, 0, "<!doctype", 0, 9), s.id() + " が doctype で始まらない");
        }
    }

    @Test
    void theCatalogCoversTheAuditedScenesAndEveryInputKind() {
        Set<Input> used = EnumSet.noneOf(Input.class);
        for (BenchScenario s : BenchScenarios.all()) used.add(s.input());
        assertEquals(EnumSet.allOf(Input.class), used, "使っていない入力の種類がある");
        // §4.5 の CPU 描画の表の行（hover・DPR 2・2 つのリストのスクロール・文字の大きさの変更）
        for (String id : List.of("large-list-2000/scroll/cpu", "varied-list-2000/scroll/cpu", "showcase/hover/cpu", "showcase/hover/cpu@2",
                "varied-list-2000/fontsize/cpu")) {
            BenchScenarios.byId(id);
        }
        BenchScenario dpr2 = BenchScenarios.byId("showcase/hover/cpu@2");
        assertEquals(2f, dpr2.dpr());
        // BX-353 の表・grid・flex の 1 件の変更・hover・挿入と削除・スクロール・CSSOM の問い
        for (String doc : List.of("table-2000", "grid-2000", "flex-2000")) {
            for (String kind : List.of("text", "hover", "child", "scroll", "query")) BenchScenarios.byId(doc + "/" + kind + "/gl");
        }
    }

    /**
     * 低性能 PC の一覧（{@code PAIR_CPU=all}。BX-353）: 全ての GL の場面に CPU 描画の写しが 1 つずつあり（既に CPU の行がある場面は重ねない）、
     * 写しは描画器と Chrome の型だけが違い、書き出しにも載る。
     */
    @Test
    void cpuCopiesCoverEveryGlScenarioOnce(@TempDir Path dir) throws IOException {
        List<BenchScenario> all = BenchScenarios.all(), wide = BenchScenarios.withCpuCopies();
        assertEquals(all, wide.subList(0, all.size()), "開発機の一覧はそのまま先頭に残る");
        Set<String> ids = new java.util.HashSet<>();
        for (BenchScenario s : wide) assertTrue(ids.add(s.id()), "名前が重なる: " + s.id());
        for (BenchScenario s : all) {
            if (s.backend() != BenchScenario.Backend.GL) continue;
            BenchScenario c = BenchScenarios.byId(s.onCpu().id());
            assertEquals(BenchScenario.Backend.CPU, c.backend(), c.id());
            assertEquals("soft", c.chromeMode(), c.id());
            assertEquals(s.input(), c.input(), c.id());
            assertEquals(s.values(), c.values(), c.id());
            assertEquals(s.check(), c.check(), c.id());
            assertEquals(BenchScenarios.documentText(s), BenchScenarios.documentText(c), c.id());
        }
        assertTrue(ids.contains("showcase/hover/cpu") && ids.contains("table-2000/query/cpu") && ids.contains("animation_test.html/idle/cpu"));
        BenchScenarios.exportJson(dir, wide);
        var arr = JsonParser.parseString(Files.readString(dir.resolve("scenarios.json"))).getAsJsonObject().getAsJsonArray("scenarios");
        assertEquals(wide.size(), arr.size());
    }

    /** 倍率 2 の場面で、ページの {@code devicePixelRatio} と {@code @media (resolution)} が 2 になる（BX-353。前は 1 で、描画器だけが 2 だった）。 */
    @Test
    void theScenarioDprReachesThePage() {
        BenchScenario s = BenchScenarios.byId("showcase/hover/cpu@2");
        var host = TrialDriver.host(s, BenchScenarios.documentText(s), FontResolver.FALLBACK);
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(s.width(), s.height(), s.dpr())) {
            host.frame(1000, be, true);
            assertEquals(2f, host.document().getDefaultView().getDevicePixelRatio());
            assertTrue(host.document().getDefaultView().matchMedia("(resolution: 2dppx)").isMatches());
            assertEquals(800, host.document().getDefaultView().getInnerWidth());
        } finally {
            host.close();
        }
    }

    /** 挿入の場面の写しは id を持たない（{@code #item-10} が写しを指さない）。表の行の写しは同じ列の数のセルを持つ。 */
    @Test
    void cloneInsertionsKeepTheAnchorAddressable() {
        BenchScenario s = shrink(BenchScenarios.byId("table-2000/child/gl"));
        var host = TrialDriver.host(s, BenchScenarios.documentText(s), FontResolver.FALLBACK);
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(s.width(), s.height())) {
            host.frame(1000, be, true);
            TrialDriver d = new TrialDriver(s, host);
            d.prepare();
            d.apply(0);
            host.frame(1016, be, false);
            var body = TrialDriver.pick(host.document(), "tbody");
            assertEquals(2001, body.getChildElementCount());
            var copy = body.getChildren().item(9);
            assertFalse(copy.hasAttribute("id"));
            assertEquals(4, copy.getChildElementCount());
            assertEquals("item-10", body.getChildren().item(10).getAttribute("id"));
        } finally {
            host.close();
        }
    }

    /** 直接のスクロールの全周期の位置に、本エンジンで届く（はみ出しで切られると両側の仕事が文書の高さで変わる）。 */
    @Test
    void scrollPositionsAreReachable() {
        List<String> bad = new ArrayList<>();
        for (BenchScenario s : BenchScenarios.all()) {
            if (!s.scrolls()) continue;
            io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost h = new io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost(BenchScenarios.documentText(s),
                    s.width(), s.height(), FontResolver.FALLBACK);
            try (SoftwareRenderBackend be = new SoftwareRenderBackend(s.width(), s.height())) {
                h.frame(1000, be, true);
            }
            var el = TrialDriver.pick(h.document(), s.targets().get(0));
            int room = el.getScrollHeight() - el.getClientHeight(), need = 0;
            if (s.input() != Input.WHEEL) for (String v : s.values()) need = Math.max(need, Integer.parseInt(v));
            else need = 3 * BenchScenario.WHEEL_NOTCH_PX;
            if (room < need) bad.add(s.id() + ": スクロールできる量 " + room + " < " + need);
            h.close();
        }
        assertEquals(List.of(), bad);
    }

    @Test
    void longerWarmupKeepsTheInputCycle() {
        BenchScenario wheel = BenchScenarios.byId("large-list-2000/wheel/gl"), text = BenchScenarios.byId("showcase/text/gl"), open = BenchScenarios.byId("showcase/open/gl");
        assertEquals(8028, wheel.warmedUp(8000).coreWarmup(), "周期 36 フレームの倍数へ切り上げる");
        assertEquals(8000, text.warmedUp(8000).coreWarmup());
        assertEquals(text.chromeWarmup(), text.warmedUp(8000).chromeWarmup(), "Chrome の側は変えない");
        assertEquals(open, open.warmedUp(8000), "開く場面はフレームで数えない");
    }

    @Test
    void wheelScenariosKeepWarmupsOutOfTheFinalPosition() {
        BenchScenario w = BenchScenarios.byId("large-list-2000/wheel/gl");
        assertEquals(0, (w.coreWarmup() - w.chromeWarmup()) % (BenchScenario.WHEEL_EVERY * w.values().size()));
        assertThrows(IllegalArgumentException.class, () -> new BenchScenario("x/wheel/gl", "large-list-2000", Input.WHEEL, BenchScenario.Backend.GL,
                800, 600, 1f, 30, 10, 36, List.of("#scroller"), "body", BenchScenarios.WHEEL_NOTCHES, "", w.check()), "暖機が周期の倍数でない");
        assertThrows(IllegalArgumentException.class, () -> new BenchScenario("x/wheel/gl", "large-list-2000", Input.WHEEL, BenchScenario.Backend.GL,
                800, 600, 1f, 30, 36, 36, List.of("#scroller"), "body", List.of("1", "1"), "", w.check()), "周期の和が 0 でない");
    }

    /** Chrome 側が全部の入力の種類・記録の欄・区間の定義を同じ名前で書くこと（片側だけ直すと組の照合や比が黙って外れる）。 */
    @Test
    void theChromeSideUsesTheSameKindsFieldsAndSegments() throws IOException {
        String common = Files.readString(CHROME_COMMON, StandardCharsets.UTF_8);
        String js = Files.readString(CHROME_TRIAL, StandardCharsets.UTF_8) + common;
        String check = Files.readString(CHROME_CHECK, StandardCharsets.UTF_8) + common;
        List<String> missing = new ArrayList<>();
        for (Input in : Input.values()) {
            if (in == Input.OPEN) continue; // 開くは駆動の外（Page.navigate を繰り返す）
            if (!common.contains("case '" + in.name() + "'")) missing.add("入力 " + in);
        }
        // 照合の記録の欄（chrome-check.js）
        for (Class<?> c : List.of(CheckRecord.class, CheckRecord.Point.class)) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (!check.matches("(?s).*\\b" + f.getName() + "\\b\\s*:.*") && !check.contains(f.getName() + ",")) missing.add("欄 " + c.getSimpleName() + "." + f.getName());
            }
        }
        // 本エンジンと同じ重ねるスクロールバー（BX-353）
        if (!common.contains("OverlayScrollbar")) missing.add("重ねるスクロールバーの指定");
        // ホイールの前のポインタの移動（本エンジンの TrialDriver#prepare の mouseMove と同じ。無いと Chrome だけ :hover が付かない）
        if (!common.contains("send({ type: 'move', x: wheelAt[0], y: wheelAt[1] })")) missing.add("ホイールの前のポインタの移動");
        // 画面写しの名前は両側で末尾の .html だけを除く（対の写しが隣に並ぶ。前は本エンジン側が途中の .html も消していた）
        if (!check.contains("S.docFile.replace(/\\.html$/, '')")) missing.add("画面写しの名前の規則");
        assertEquals("animation_test.html_idle_gl", CoreCheck.pngStem(BenchScenarios.byId("animation_test.html/idle/gl")));
        assertTrue(js.contains("S.input === 'OPEN'"), "開くの経路");
        for (Class<?> c : List.of(TrialRecord.class, TrialRecord.Work.class, TrialRecord.Env.class, TrialRecord.Gc.class)) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (!js.matches("(?s).*\\b" + f.getName() + "\\b\\s*:.*") && !js.contains(f.getName() + ",")) missing.add("欄 " + c.getSimpleName() + "." + f.getName());
            }
        }
        for (String kind : List.of(Kinds.TO_SUBMIT_AT_DEADLINE, Kinds.TO_PRESENT, Kinds.STYLE_LAYOUT, Kinds.DRAW, Kinds.INPUT_TO_PRESENT, Kinds.CPU, Kinds.OPEN,
                Kinds.QUERY)) {
            if (!js.contains("'" + kind + "'")) missing.add("区間の定義 " + kind);
        }
        for (String name : List.of(Names.TO_SUBMIT, Names.TO_PRESENT, Names.STYLE_LAYOUT, Names.DRAW, Names.INPUT_TO_PRESENT, Names.CPU, Names.COLD_OPEN,
                Names.OPEN, Names.GPU, Names.QUERY)) {
            if (!js.contains("." + name + " =") && !js.contains("." + name + ",") && !js.contains(name + ":")) missing.add("区間の名前 " + name);
        }
        assertEquals(List.of(), missing, "chrome-trial.js が本エンジン側と同じ名前を使っていない");
        assertFalse(js.contains("'" + Kinds.TO_SUBMIT + "'"), "Chrome の toSubmit は描く期限を待つので、本エンジンと同じ定義の名前を書かない");
    }
}
