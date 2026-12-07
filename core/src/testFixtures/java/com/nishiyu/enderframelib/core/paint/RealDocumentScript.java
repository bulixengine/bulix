package com.nishiyu.enderframelib.core.paint;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.nishiyu.enderframelib.common.EngineView;
import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.common.TestBoxes;
import com.nishiyu.enderframelib.common.TestItem;
import com.nishiyu.enderframelib.common.TestItems;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.HtmlText;
import com.nishiyu.enderframelib.core.dom.parser.MarkdownParser;
import com.nishiyu.enderframelib.core.paint.model.PaintOffsets;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.CRC32;

/**
 * T2 の実文書の操作の手順（開く → ホバー → ホバーを外す → スクロール → 文字の変更 → 幅の変更）と、GPU と SOFTWARE の画素の比べ方。
 * {@code RealDocumentFramesTest}（{@code :core}。SOFTWARE のゴールデン・差分と全体の作り直し・GL）と {@code VkRealDocumentFramesTest}
 * （{@code :core-vulkan}〔Java 25〕。計画書 §3.8 M6c ⑤）が共に使う。
 */
public final class RealDocumentScript {
    private RealDocumentScript() { }

    public static final int W = 800, H = 600;
    private static final long T0 = 10_000L;
    private static final Path FIXTURES = Path.of("mod/src/main/resources/data/enderframelib/enderframe_ui");
    private static final Path TEST_FIXTURES = Path.of("core/src/test/resources/benchmark");

    /** 同梱の実文書（{@code FineProfileMain} / {@code CostGateMain} と同じ 9 本）。 */
    public static final List<String> DOCS = List.of("showcase.html", "voidwave.html", "surface_test.html", "animation_test.html",
            "media_test.html", "hud_test.html", "item_block_test.html", "machine_ui.html", "guidebook.md");

    public static String html(String name) throws IOException {
        Path p = FIXTURES.resolve(name);
        if (!Files.exists(p)) p = TEST_FIXTURES.resolve(name);
        String text = Files.readString(p, StandardCharsets.UTF_8).replace("\r\n", "\n");
        return name.endsWith(".md") ? MarkdownParser.toHtml(text) : text;
    }

    /** 1 フレームの記録。画素は比べるときだけ持つ（ゴールデンはハッシュだけ）。 */
    public record Frame(String name, int[] pixels, List<TestItem> items, PaintOffsets offsets, String hits) {
        public String itemsKey() { return Long.toHexString(itemsHash(items, offsets)) + " " + items.size() + " " + Long.toHexString(crc(hits)); }
        public String pixelsKey() { return Long.toHexString(pixelsHash(pixels)); }
    }

    // ---- 操作の手順 --------------------------------------------------------------------------------------

    /**
     * 操作の手順を流して、記録するフレームごとに {@code sink} を呼ぶ。{@code full} なら各フレームの前に全体の再レイアウトを強いる
     * （近道の印は呼び出し側が切る）。時刻は固定の列なので、アニメーション・遷移の途中も同じ入力なら同じ絵になる。
     */
    public static void script(String doc, RenderBackend backend, boolean full, boolean keepPixels,
                       Consumer<Frame> sink) throws IOException {
        scriptWithView(doc, backend, full, keepPixels, (v, f) -> sink.accept(f));
    }

    /** {@link #script} の、記録するフレームごとにビューも渡す版（走査器の影の確かめがビューのシーンを読む。M3b-4b-2）。 */
    public static void scriptWithView(String doc, RenderBackend backend, boolean full, boolean keepPixels,
                               java.util.function.BiConsumer<StandaloneHost, Frame> sink) throws IOException {
        String html = html(doc);
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long[] t = {T0};
            Recorder rec = new Recorder(v, backend, full, keepPixels, sink, doc);
            rec.frame("open", t[0]);

            // ホバー: :hover の規則が掛かる項目（interactiveState）の中心へ、実際の入力の経路でマウスを動かす
            List<double[]> targets = hoverTargets(v);
            for (int i = 0; i < targets.size(); i++) {
                v.mouseMove(targets.get(i)[0], targets.get(i)[1]);
                rec.frame("hover" + i + "a", t[0] += 40);   // 遷移の途中
                rec.frame("hover" + i + "b", t[0] += 400);  // 遷移の確定後
            }
            v.mouseMove(-50, -50);
            rec.frame("leave", t[0] += 400);

            // スクロール: 画面の中央（文書そのもの）と、見えている最初のスクロールコンテナ
            v.mouseMove(W / 2.0, H / 2.0);
            v.scroll(0, -3); // 負が下方向
            rec.frame("scrollA", t[0] += 16);
            rec.frame("scrollB", t[0] += 300);
            double[] sc = firstScrollContainer(v);
            if (sc != null) {
                v.mouseMove(sc[0], sc[1]);
                v.scroll(0, -2);
                rec.frame("innerScrollA", t[0] += 16);
                rec.frame("innerScrollB", t[0] += 300);
            }
            v.mouseMove(-50, -50);
            v.scroll(0, 9);
            rec.frame("scrollBack", t[0] += 300);

            // 文字の変更（ボタンの外の最初の文字。長さの違う 2 つへ）
            HtmlText text = firstText(v.root());
            if (text != null) {
                String original = text.getData();
                text.setData("T2 changed text that is noticeably longer than before " + doc);
                rec.frame("textLong", t[0] += 16);
                text.setData("T2");
                rec.frame("textShort", t[0] += 16);
                text.setData(original);
                rec.frame("textBack", t[0] += 16);
            }

            // 幅の変更（ホストの経路。反映は実時間で間引かれるので、反映されるまで描いてから記録する）
            com.nishiyu.enderframelib.common.ResizeSettle.freezeClock(v); // 止めた時計: 間引きは起きず、実時間を待たない（K0 ①）
            v.resize(700, H);
            // 反映は実時間で間引かれる（直前のレイアウトにかかった時間の 2 倍が過ぎるまで待つ）。毎フレーム再レイアウトを強制すると
            // 間引きが解けず、リサイズが一度も反映されない（full 側が 800 のままだった）ので、待つ間は強制しない。反映されるまで描き
            // （最大 200 回）、仮想時刻は最初の 6 回だけ進める（進めると、アニメーションの位相が実行の速さで変わる）
            for (int k = 0; k < 200 && (k < 6 || !widthApplied(v, 700)); k++) {
                rec.frameWithoutForcedRelayout(k < 6 ? (t[0] += 500) : t[0]);
            }
            for (int k = 0; k < 3; k++) rec.frameUnrecorded(t[0]); // 反映の直後の保留中の後処理を落ち着かせる（full は強制の再レイアウト）。時刻は進めない
            rec.frame("resize700", t[0] += 500);
        }
    }

    /** リサイズが反映された（レイアウトの基準幅が {@code w} になった）か。 */
    private static boolean widthApplied(StandaloneHost v, int w) {
        return v.ui().rootW() == w;
    }

    private static final class Recorder {
        final StandaloneHost v;
        final RenderBackend backend;
        final boolean full, keepPixels;
        final java.util.function.BiConsumer<StandaloneHost, Frame> sink;
        final String doc;

        Recorder(StandaloneHost v, RenderBackend backend, boolean full, boolean keepPixels,
                 java.util.function.BiConsumer<StandaloneHost, Frame> sink, String doc) {
            this.v = v; this.backend = backend; this.full = full; this.keepPixels = keepPixels; this.sink = sink; this.doc = doc;
        }

        /** {@link #frameUnrecorded} から、full の強制の再レイアウトだけを除いた 1 フレーム（実時間の間引きを待つとき用）。 */
        void frameWithoutForcedRelayout(long now) {
            v.frame(now, backend, true);
        }

        void frameUnrecorded(long now) {
            if (full) v.ui().markInvalidation(EngineView.InvalidationLevel.RELAYOUT);
            v.frame(now, backend, true);
        }

        void frame(String name, long now) {
            frameUnrecorded(now);
            int[] px = backend.pixmap().pixels().clone();
            List<TestItem> items = List.copyOf(TestItems.of(v.ui()));
            sink.accept(v, new Frame(doc + "/" + name, keepPixels ? px : new int[]{(int) pixelsHash(px)},
                    items, TestItems.offsets(v.ui()), hits(v)));
        }
    }

    /** 8 × 6 の格子でヒットテストした要素の ID。 */
    private static String hits(StandaloneHost v) {
        StringBuilder h = new StringBuilder();
        for (int y = 50; y < H; y += 100) {
            for (int x = 50; x < W; x += 100) {
                var hit = v.ui().hitTest(x, y);
                h.append(hit == null ? "-" : hit.baseId()).append(' ');
            }
        }
        return h.toString();
    }

    /**
     * ホバーする点（最大 3 つ）。先に {@code button}・{@code a}・class に {@code btn} を含む要素（FineProfileMain・Chrome 側の trace.js と
     * 同じ選び方）、足りなければ :hover の規則が掛かる部品の大きさの項目。中心のヒットテストがその要素に当たるものだけ。
     */
    private static List<double[]> hoverTargets(StandaloneHost v) {
        List<double[]> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<TestItem> items = TestItems.of(v.ui());
        List<String> preferred = new ArrayList<>();
        collectHoverables(v.root(), preferred);
        for (String key : preferred) {
            if (out.size() >= 3) break;
            for (TestItem it0 : items) {
                if (!key.equals(it0.baseId()) || it0.type() == com.nishiyu.enderframelib.core.paint.model.ElementType.NODE
                        || it0.width() <= 4 || it0.height() <= 4) continue;
                TestItem it = TestItems.absolute(items, it0);
                double cx = it.x() + it.width() / 2.0, cy = it.y() + it.height() / 2.0;
                if (cx < 0 || cy < 0 || cx >= W || cy >= H) break;
                var hit = v.ui().hitTest(cx, cy);
                if (hit != null && within(hit.node(), key) && seen.add(key)) out.add(new double[]{cx, cy});
                break;
            }
        }
        for (TestItem it0 : items) {
            if (out.size() >= 3) break;
            if (!it0.hasMeta() || !it0.interactiveState() || it0.width() <= 4 || it0.height() <= 4) continue;
            // :hover の規則を持つ祖先（html・body・大きな入れ物）ではなく、部品の大きさのものを選ぶ
            if (it0.type() == com.nishiyu.enderframelib.core.paint.model.ElementType.NODE || (long) it0.width() * it0.height() * 8 > (long) W * H) continue;
            TestItem it = TestItems.absolute(items, it0); // 項目の座標は親相対
            double cx = it.x() + it.width() / 2.0, cy = it.y() + it.height() / 2.0;
            if (cx < 0 || cy < 0 || cx >= W || cy >= H) continue;
            var hit = v.ui().hitTest(cx, cy);
            // 中心がその要素自身（か、その中の文字）に当たるものだけ（上に別の要素が重なっていない）
            if (hit == null || !within(hit.node(), it0.baseId())) continue;
            if (!seen.add(it0.baseId())) continue;
            out.add(new double[]{cx, cy});
        }
        return out;
    }

    private static void collectHoverables(HtmlNode n, List<String> out) {
        if (n instanceof com.nishiyu.enderframelib.core.dom.node.HtmlElement
                && ("button".equals(n.tag) || "a".equals(n.tag) || n.hasClass("btn"))) out.add(n.key());
        for (HtmlNode c : n.children()) collectHoverables(c, out);
    }

    /** {@code node} が要素 {@code baseId} 自身かその子孫か（DOM の親連鎖をたどる）。 */
    private static boolean within(HtmlNode node, String baseId) {
        for (HtmlNode cur = node; cur != null; cur = cur.parent()) {
            if (baseId.equals(cur.key())) return true;
        }
        return false;
    }

    /** 画面の中にある、文書の根でない最初のスクロールコンテナの中心。 */
    private static double[] firstScrollContainer(StandaloneHost v) {
        TestBoxes.Box root = TestBoxes.root(v.ui());
        return root == null ? null : findScroll(root, root);
    }

    private static double[] findScroll(TestBoxes.Box b, TestBoxes.Box root) {
        if (b != root && b.isScrollContainer() && b.w() > 20 && b.h() > 20 && b.x() >= 0 && b.y() >= 0 && b.x() + b.w() / 2 < W && b.y() + b.h() / 2 < H
                && b.node != null && !b.isAnonymous && !"body".equals(b.node.tag) && !"html".equals(b.node.tag)) {
            return new double[]{b.x() + b.w() / 2.0, b.y() + b.h() / 2.0};
        }
        for (TestBoxes.Box c : b.paintChildren()) {
            double[] r = findScroll(c, root);
            if (r != null) return r;
        }
        return null;
    }

    /** body の下で最初の、空白だけでない文字（button / label の中は除く。FineProfileMain の text と同じ選び方）。 */
    private static HtmlText firstText(HtmlNode n) {
        for (HtmlNode c : n.children()) {
            if (c instanceof HtmlText tx) {
                if (!tx.getData().isBlank() && !"button".equals(n.tag) && !"label".equals(n.tag)
                        && !"style".equals(n.tag) && !"script".equals(n.tag) && !"title".equals(n.tag)) return tx;
                continue;
            }
            if ("head".equals(c.tag)) continue;
            HtmlText r = firstText(c);
            if (r != null) return r;
        }
        return null;
    }

    // ---- ハッシュ ----------------------------------------------------------------------------------------

    public static long crc(String s) {
        CRC32 c = new CRC32();
        c.update(s.getBytes(StandardCharsets.UTF_8));
        return c.getValue();
    }

    /** {@code GoldenFrameTest} と同じ要約（key() はプロセス内の採番なので ID 文字列で）。 */
    public static long itemsHash(List<TestItem> items) {
        return itemsHash(items, PaintOffsets.EMPTY);
    }

    public static long itemsHash(List<TestItem> items, PaintOffsets offsets) {
        PaintOffsets off = offsets != null ? offsets : PaintOffsets.EMPTY;
        CRC32 c = new CRC32();
        StringBuilder sb = new StringBuilder();
        for (TestItem it : items) {
            sb.setLength(0);
            sb.append(it.id()).append('|').append(it.type()).append('|')
                    .append(it.x()).append(',').append(it.y()).append(',').append(it.width()).append(',').append(it.height()).append('|')
                    .append(it.color()).append(',').append(it.bgColor()).append(',').append(it.radius()).append('|')
                    .append(Float.floatToIntBits(it.opacity())).append('|')
                    .append(Float.floatToIntBits(off.translateX(it))).append(',').append(Float.floatToIntBits(off.translateY(it))).append(',')
                    .append(Float.floatToIntBits(it.scaleX())).append(',').append(Float.floatToIntBits(it.scaleY())).append(',')
                    .append(Float.floatToIntBits(it.rotate())).append('|').append(it.text()).append('\n');
            c.update(sb.toString().getBytes(StandardCharsets.UTF_8));
        }
        return c.getValue();
    }

    public static long pixelsHash(int[] px) {
        CRC32 c = new CRC32();
        byte[] b = new byte[4];
        for (int p : px) {
            b[0] = (byte) p; b[1] = (byte) (p >> 8); b[2] = (byte) (p >> 16); b[3] = (byte) (p >> 24);
            c.update(b);
        }
        return c.getValue();
    }

    private static int maxDiff(int[] a, int[] b) {
        int max = 0;
        for (int i = 0; i < a.length; i++) {
            if (a[i] == b[i]) continue;
            for (int sh = 0; sh < 32; sh += 8) max = Math.max(max, Math.abs(((a[i] >>> sh) & 0xFF) - ((b[i] >>> sh) & 0xFF)));
        }
        return max;
    }

    /** 差が {@link #GPU_TOLERANCE} を超える画素の数と外接矩形（原因の切り分け用）。 */
    public static String diffBox(int[] a, int[] b) {
        int n = 0, x0 = W, y0 = H, x1 = -1, y1 = -1;
        for (int i = 0; i < a.length; i++) {
            if (maxDiff(new int[]{a[i]}, new int[]{b[i]}) <= GPU_TOLERANCE) continue;
            n++;
            int x = i % W, y = i / W;
            x0 = Math.min(x0, x); y0 = Math.min(y0, y); x1 = Math.max(x1, x); y1 = Math.max(y1, y);
        }
        return "（" + n + " 画素・範囲 " + x0 + "," + y0 + " – " + x1 + "," + y1 + "）";
    }

    public interface BackendFactory { RenderBackend open() throws Exception; }

    public static void gpuVsSoftware(String api, BackendFactory factory, List<String> bad, Map<String, Integer> worst) throws Exception {
        for (String doc : DOCS) {
            List<Frame> cpu = new ArrayList<>(), flat = new ArrayList<>(), gpu = new ArrayList<>();
            // 描き方（ラスタ）の一致を見る: GPU も CPU も層割りの層を保って描く（M3g-10。同じ簿記で同じ層を保つ）。ただし GPU は背景のフィルターを
            // 読む層割りを保たない（CPU は保つ）ので、層を保たない CPU の絵とも比べ、近い方を差とする（保つ層の絵は層の倍率で写すぶん違いうる）
            try (SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f)) {
                script(doc, sw, false, true, cpu::add);
            }
            try (SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f).retainLayers(false)) {
                script(doc, sw, false, true, flat::add);
            }
            try (var g = factory.open()) {
                script(doc, g, false, true, gpu::add);
            }
            assertEquals(cpu.size(), gpu.size(), api + " " + doc + " のフレーム数");
            int docWorst = 0;
            int allowed = GPU_KNOWN.getOrDefault(api + " " + doc, GPU_TOLERANCE);
            for (int f = 0; f < cpu.size(); f++) {
                int d = Math.min(maxDiff(cpu.get(f).pixels(), gpu.get(f).pixels()), maxDiff(flat.get(f).pixels(), gpu.get(f).pixels()));
                docWorst = Math.max(docWorst, d);
                if (d > allowed) { bad.add(api + " " + gpu.get(f).name() + ": SOFTWARE との最大差 " + d + "（許容 " + allowed + "）" + diffBox(cpu.get(f).pixels(), gpu.get(f).pixels())); break; }
            }
            worst.put(api + " " + doc, docWorst);
        }
    }

    /** GPU と SOFTWARE の 1 チャンネルの最大差の許容（{@code GpuBaselineTest} と同じ）。 */
    public static final int GPU_TOLERANCE = 8;

    /**
     * 既知の GPU と SOFTWARE の差（API と文書 → 許す最大差）。{@code golden/realdocs-gpu-known.txt}。原因を直したら行を消す
     * （ENGINE_REARCHITECTURE_PLAN T2 の残り）。載っていない組み合わせは {@link #GPU_TOLERANCE}。
     */
    private static final Map<String, Integer> GPU_KNOWN = readGpuKnown();

    private static Map<String, Integer> readGpuKnown() {
        Map<String, Integer> m = new LinkedHashMap<>();
        try {
            Path known = Path.of("core/src/test/resources/golden/realdocs-gpu-known.txt"); // 作業ディレクトリはリポジトリ直下
            if (Files.exists(known)) {
                for (String line : Files.readString(known, StandardCharsets.UTF_8).split("\n")) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    int tab = line.indexOf('\t');
                    m.put(line.substring(0, tab), Integer.parseInt(line.substring(tab + 1).trim().split("\\s+")[0]));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return m;
    }
}
