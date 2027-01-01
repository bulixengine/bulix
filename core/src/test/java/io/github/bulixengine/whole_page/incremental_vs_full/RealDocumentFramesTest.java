package io.github.bulixengine.whole_page.incremental_vs_full;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.test_support.FontEnvironment;
import io.github.bulixengine.test_support.page_samples.RealDocumentScript;
import io.github.bulixengine.test_support.page_samples.TestItem;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-133: 同梱の実文書 9 本を、操作の手順（開く → ホバー → ホバーを外す → スクロール → 文字の変更 → 幅の変更）で流して、
 * BX-098・BX-100・BX-136 の成果（差分の経路で描いた絵）を固定する。
 * <ol>
 *   <li>{@link #framesMatchGolden}: 毎フレームの SOFTWARE の画素・表示リストの要約・ヒットテストを、記録した基準と比べる
 *       （{@code golden/realdocs.txt} は OS に依らない表示リストとヒットテスト、画素は OS ごとの {@code golden/realdocs-pixels-<os>.txt}。
 *       取り直しは {@code -Dgolden.update=true}。差分を目で確かめてからコミット）。</li>
 *   <li>{@link #incrementalMatchesFullRebuildEveryFrame}: 同じ手順を「差分の経路（既定）」と「近道をすべて切って毎フレーム全体を
 *       作り直す」で流し、毎フレームの画素・表示リストの値・ヒットテストが一致すること。差分の経路が実際に使われたことも確かめる。</li>
 *   <li>{@link #glMatchesSoftwareEveryFrame}: GPU のある機械では、同じ手順の GL の画素が SOFTWARE と一致すること（CI では中断）。
 *       Vulkan は {@code :core-vulkan} の {@code VkRealDocumentFramesTest}（Java 25。計画書 §3.8 BX-259 ⑤）。</li>
 * </ol>
 * 手順と比べ方は {@link RealDocumentScript}（testFixtures）。
 */
class RealDocumentFramesTest {
    private static final int W = RealDocumentScript.W, H = RealDocumentScript.H;
    private static final List<String> DOCS = RealDocumentScript.DOCS;

    // ---- ① ゴールデン ------------------------------------------------------------------------------------

    /**
     * 実文書は MOD の画面のもの（{@code mc-scene}・{@code mc-bar} ほか）なので、MOD と同じ語彙を明示して入れた文脈で流す（BX-363A。前は
     * 試験のクラスパスの SPI の宣言が全ての試験に黙って効いていた。ゴールデンはその語彙で取ったもの）。
     */
    private static Map<String, String[]> runAll() throws IOException {
        return runAll(f -> { });
    }

    private static Map<String, String[]> runAll(java.util.function.Consumer<RealDocumentScript.Frame> each) throws IOException {
        Map<String, String[]> out = new LinkedHashMap<>();
        java.io.IOException[] failed = new java.io.IOException[1];
        io.github.bulixengine.test_support.McTestHostElements.run(() -> {
            for (String doc : DOCS) {
                try (SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f)) {
                    RealDocumentScript.script(doc, sw, false, true, f -> {
                        each.accept(f);
                        out.put(f.name(), new String[]{f.itemsKey(), f.pixelsKey()});
                    });
                } catch (java.io.IOException e) {
                    failed[0] = e;
                    return;
                }
            }
        });
        if (failed[0] != null) throw failed[0];
        return out;
    }

    /** 透明で、文字も画像も影も枠も図形も持たない四角か（背景色が動きうる四角は途中の色を描くので除く）。値の欄だけで見る（命令を作る側の判定を呼ばない）。 */
    private static boolean paintsNothing(TestItem it) {
        return it.type() == io.github.bulixengine.core.l4_paint.paint_item.ElementType.RECT && it.bgColor() >>> 24 == 0
                && (it.text() == null || it.text().isEmpty()) && it.content() == null && it.shaderGradient() == null && it.figure() == null
                && it.circleBorder() == null && it.roundedBorder() == null && it.shadowBlur() == 0f && it.shadowShape() == null
                && it.transitionDuration() == 0 && it.animDef().isEmpty();
    }

    private static String osKey() {
        String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        return os.contains("win") ? "windows" : os.contains("mac") ? "mac" : "linux";
    }

    private static Map<String, String> read(String resource) throws IOException {
        try (InputStream in = RealDocumentFramesTest.class.getResourceAsStream(resource)) {
            if (in == null) return null;
            Map<String, String> m = new LinkedHashMap<>();
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                if (line.isBlank() || line.startsWith("#")) continue;
                int tab = line.indexOf('\t');
                m.put(line.substring(0, tab), line.substring(tab + 1).trim());
            }
            return m;
        }
    }

    private static void write(Path file, String header, Map<String, String> m) throws IOException {
        StringBuilder sb = new StringBuilder(header);
        m.forEach((k, v) -> sb.append(k).append('\t').append(v).append('\n'));
        Files.createDirectories(file.getParent());
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
    }

    @Test
    void framesMatchGolden() throws IOException {
        List<String> blank = new ArrayList<>();
        Map<String, String[]> now = runAll(f -> {
            for (TestItem it : f.items()) if (paintsNothing(it)) blank.add(f.name() + " " + it.id());
        });
        assertEquals(List.of(), blank, "何も描かない四角の命令がある（背景の無い箱は命令を持たない。BX-399C）");
        Map<String, String> items = new LinkedHashMap<>(), pixels = new LinkedHashMap<>();
        now.forEach((k, v) -> { items.put(k, v[0]); pixels.put(k, v[1]); });
        String pixelsFile = "golden/realdocs-pixels-" + osKey() + ".txt";
        if (Boolean.getBoolean("golden.update")) {
            write(Path.of("core/src/test/resources/golden/realdocs.txt"),
                    "# RealDocumentFramesTest（BX-133）: 実文書 × 操作の手順の、表示リストの要約ハッシュ 項目数 ヒットテストのハッシュ。OS に依らない。\n"
                            + "# 取り直しは -Dgolden.update=true（差分を目で確かめてからコミット）。\n", items);
            write(Path.of("core/src/test/resources/" + pixelsFile),
                    "# RealDocumentFramesTest（BX-133）: SOFTWARE の画素のハッシュ（書体の描画が OS で違うので OS ごと）。\n"
                            + FontEnvironment.HEADER + FontEnvironment.fingerprint() + "\n", pixels);
            return;
        }
        Map<String, String> goldenItems = read("/golden/realdocs.txt");
        assertNotNull(goldenItems, "ゴールデンが無い。-Dgolden.update=true で記録する");
        List<String> bad = new ArrayList<>();
        for (var e : items.entrySet()) if (!e.getValue().equals(goldenItems.get(e.getKey()))) bad.add("items " + e.getKey() + " now=" + e.getValue() + " golden=" + goldenItems.get(e.getKey()));
        for (String k : goldenItems.keySet()) if (!items.containsKey(k)) bad.add(k + " が実行されなかった");
        Map<String, String> goldenPixels = read("/" + pixelsFile);
        String pixelsText;
        try (InputStream in = RealDocumentFramesTest.class.getResourceAsStream("/" + pixelsFile)) {
            pixelsText = in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        // 記録の無い OS・書体の環境が記録と違う（CI の ubuntu-latest など）ときは、表示リストとヒットテストだけ比べる
        if (goldenPixels != null && FontEnvironment.pixelsComparable(pixelsText, "RealDocumentFramesTest")) {
            for (var e : pixels.entrySet()) if (!e.getValue().equals(goldenPixels.get(e.getKey()))) bad.add("pixels " + e.getKey() + " now=" + e.getValue() + " golden=" + goldenPixels.get(e.getKey()));
        }
        assertTrue(bad.isEmpty(), "ゴールデンと違う（" + bad.size() + " 件）: " + (bad.size() > 12 ? bad.subList(0, 12) : bad));
    }

    @Test
    void scriptIsDeterministic() throws IOException {
        // ゴールデンの前提: 同じ入力で 2 回流して同じ値になる（実時間に依る経路が混じっていない）
        Map<String, String[]> a = runAll(), b = runAll();
        List<String> bad = new ArrayList<>();
        a.forEach((k, v) -> { if (!java.util.Arrays.equals(v, b.get(k))) bad.add(k + " " + java.util.Arrays.toString(v) + " vs " + java.util.Arrays.toString(b.get(k))); });
        assertEquals(List.of(), bad);
        assertTrue(a.size() >= DOCS.size() * 8, "記録したフレームが少ない: " + a.size());
        for (String doc : DOCS) assertTrue(a.containsKey(doc + "/textLong"), doc + " の文字の変更が流れていない");
    }

    // ---- ② 差分の経路 = 全体の作り直し -------------------------------------------------------------------

    /**
     * 項目の見えている値。位置は祖先の節（親相対の原点と、節の移動量）を足した画面の位置にする: 差分の経路はスクロールの量を
     * 中身の節の移動量で持ち、全体の作り直しは子の位置に焼き込むので、項目の欄をそのまま比べると表現の違いで食い違う。
     * クリップは合成の仕方が同じ理由で違いうるので比べない（画素で比べる）。
     *
     * <p>比べるのは画面（{@code W}×{@code H}）に掛かる項目だけ（節は構成も比べない）: スクロールコンテナの中の流れ・表・flex の塊は窓と先読みの帯
     * だけを組み（BX-271・BX-354）、差分の経路は帯の半分の内のスクロールで前に組んだ帯を保つが、全体の作り直しは今の位置で帯を組むので、画面の外で
     * 組んだ項目の集まりは設計上違う（帯は 400 CSS px 以上なので、違う項目は画面の外にある）。見えるものは画素と当たり判定で全面を比べる。</p>
     */
    private static List<String> visibleValues(List<TestItem> items, PaintOffsets offsets) {
        PaintOffsets off = offsets != null ? offsets : PaintOffsets.EMPTY;
        Map<String, TestItem> byId = new java.util.HashMap<>(items.size() * 2);
        for (TestItem it : items) byId.putIfAbsent(it.id(), it);
        List<String> out = new ArrayList<>(items.size());
        for (TestItem it : items) {
            if (it.type() == io.github.bulixengine.core.l4_paint.paint_item.ElementType.NODE) continue; // 節は描かれない入れ物（効き目は子孫の位置で見る）
            float x = it.x(), y = it.y();
            boolean node = false;
            String pid = it.parentId();
            for (int guard = 0; pid != null && !pid.isEmpty() && guard < 64; guard++) {
                TestItem anc = byId.get(pid);
                if (anc == null) break;
                if (anc.type() == io.github.bulixengine.core.l4_paint.paint_item.ElementType.NODE) {
                    if (anc.relativeOrigin()) { x += anc.x(); y += anc.y(); }
                    x += off.translateX(anc);
                    y += off.translateY(anc);
                }
                pid = anc.parentId();
            }
            if (x + it.width() < 0 || y + it.height() < 0 || x > W || y > H) continue; // 画面の外
            out.add(it.id() + "|" + it.type() + "|" + x + "," + y + "," + it.width() + "," + it.height() + "|"
                    + Integer.toHexString(it.color()) + "," + Integer.toHexString(it.bgColor()) + "," + it.radius() + "," + it.opacity() + "|"
                    + (node ? "" : off.translateX(it) + "," + off.translateY(it) + ",") + it.scaleX() + "," + it.scaleY() + "," + it.rotate() + "|" + it.text());
        }
        return out;
    }

    /**
     * 文書ごとに「差分の経路（既定）」と「近道を切って毎フレーム全体を作り直す」を流して、最初に食い違ったフレームの説明を集める。
     * {@code withItems} なら表示リストの値も 1 対 1 で比べる（スクロールの節の近道は両方で入れたまま）。
     */
    private static List<String> compareIncrementalWithFull(boolean withItems) throws Exception {
        List<String> bad = new ArrayList<>();
        for (String doc : DOCS) {
            List<RealDocumentScript.Frame> incremental = new ArrayList<>(), full = new ArrayList<>();
            try (SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f)) {
                RealDocumentScript.script(doc, sw, false, true, incremental::add);
            }
            try (SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f).partialRepaint(false)) {
                RealDocumentScript.script(doc, sw, true, true, full::add);
            }
            assertEquals(full.size(), incremental.size(), doc + " のフレーム数");
            for (int f = 0; f < full.size(); f++) {
                RealDocumentScript.Frame e = full.get(f), a = incremental.get(f);
                String why = null;
                if (!e.hits().equals(a.hits())) why = "ヒットテスト\n  full: " + e.hits() + "\n  incr: " + a.hits();
                else if (!withItems) { }
                else {
                    List<String> ev = visibleValues(e.items(), e.offsets()), av = visibleValues(a.items(), a.offsets());
                    if (ev.size() != av.size()) why = "画面に掛かる項目数 " + ev.size() + " ≠ " + av.size();
                    for (int i = 0; i < ev.size() && why == null; i++) {
                        if (!ev.get(i).equals(av.get(i))) why = "項目 " + i + "\n  full: " + ev.get(i) + "\n  incr: " + av.get(i);
                    }
                }
                if (why == null && !java.util.Arrays.equals(e.pixels(), a.pixels())) {
                    int n = 0;
                    for (int i = 0; i < e.pixels().length; i++) if (e.pixels()[i] != a.pixels()[i]) n++;
                    why = "画素 " + n + " 個";
                }
                if (why != null) { bad.add(a.name() + ": " + why); break; } // 文書ごとに最初の食い違いだけ
            }
        }
        return bad;
    }

    @Test
    void incrementalMatchesFullRebuildEveryFrame() throws Exception {
        assertEquals(List.of(), compareIncrementalWithFull(true));
    }

    /** スクロールする中身の節（sticky を含むものも）まで切った作り直しと、画素とヒットテストが毎フレーム一致する。 */
    @Test
    void incrementalMatchesRebuildWithoutScrollNodesEveryFrame() throws Exception {
        assertEquals(List.of(), compareIncrementalWithFull(false));
    }

    // ---- ③ GPU = SOFTWARE -----------------------------------------------------------------------------

    @Test
    void glMatchesSoftwareEveryFrame() throws Exception {
        try (var probe = io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends.gl(8, 8)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない（CI）: " + t);
        }
        List<String> bad = new ArrayList<>();
        Map<String, Integer> worst = new LinkedHashMap<>();
        RealDocumentScript.gpuVsSoftware("GL", () -> io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends.gl(W, H), bad, worst);
        System.out.println("BX-133 GL vs SOFTWARE max diff per doc: " + worst);
        assertEquals(List.of(), bad);
    }
}
