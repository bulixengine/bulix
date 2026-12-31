package io.github.bulixengine.core.l5_host.live_view;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.MemoryAndLatencyGateAccess;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.V3Frame;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.management.ObjectName;

/**
 * BX-186（計画書 §3.2）: ビューの保持ヒープを段ごとに分ける診断。ゲート（{@code MemoryAndLatencyGate}）と同じ文書・同じフレームを回してから、
 * 出力に近い段から順に参照を外し、そのたびに GC 後の使用量の減りを段の大きさとして出す（後で外す段は、先に外した段と共有していない分だけが
 * 数えられる）。最後にクラスごとの生存オブジェクトの上位（ビューの構築前との差）を出す。
 *
 * <pre>./gradlew :core:heapBreakdown [-Pheap.doc=varied-list-2000] [-Pheap.scenario=open|hover] [-Pheap.detail=true]</pre>
 */
public final class V3HeapBreakdownMain {
    private V3HeapBreakdownMain() { }

    private static final class NullBackend implements RenderBackend {
        @Override public void render(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame frame) { }
        @Override public Pixmap pixmap() { throw new UnsupportedOperationException(); }
        @Override public float devicePixelRatio() { return 1f; }
    }

    public static void main(String[] args) throws Exception {
        io.github.bulixengine.core.MeasureEntry.applyWorkerThreads(); // -Dbulix.threads（エンジンの本体は読まない。BX-241）
        String docs = System.getProperty("heap.doc", "varied-list-2000,large-list-2000");
        String scenario = System.getProperty("heap.scenario", "open");
        try (StandaloneHost warm = new StandaloneHost(MemoryAndLatencyGateAccess.largeList(50), 800, 600, FontResolver.FALLBACK)) {
            warm.frame(1000, new NullBackend(), true);
        }
        for (String doc : docs.split(",")) run(doc.trim(), scenario, true);
    }

    /** BX-221 のゲートが見る段（DOM・ビュー・その他／箱の木と {@code Style}／断片木とレイアウトの記憶）。 */
    static final String STAGE_DOM = "DOM・ビュー・その他";
    static final String STAGE_BOX = "箱の木（BoxNode・BoxChunk と Style）";
    static final String STAGE_FRAGMENT = "断片木とレイアウトの記憶（LayoutFragment・FlowChunk・LayoutCache）";

    /**
     * BX-221 のゲート（計画書 §3.7）: DOM・ビュー・箱の木・断片木の段の保持ヒープの合計（MB）。{@code MemoryAndLatencyGate} の子 JVM が
     * {@code heap-stages:<文書>:<場面>} の行として判定する。段の外し方は {@link #main} の内訳と同じ（同じ関数を通す）。
     */
    public static double engineStagesMb(String doc, String scenario) throws Exception {
        try (StandaloneHost warm = new StandaloneHost(MemoryAndLatencyGateAccess.largeList(50), 800, 600, FontResolver.FALLBACK)) {
            warm.frame(1000, new NullBackend(), true);
        }
        Map<String, Long> stages = run(doc, scenario, false);
        return mb(stages.get(STAGE_DOM) + stages.get(STAGE_BOX) + stages.get(STAGE_FRAGMENT));
    }

    private static Map<String, Long> run(String doc, String scenario, boolean print) throws Exception {
        String html = MemoryAndLatencyGateAccess.loadHtml(doc);
        if (print) domOnly(doc, html);
        Map<String, Long> histBefore = histogram();
        long base = used();
        StandaloneHost view = new StandaloneHost(html, 800, 600, FontResolver.FALLBACK);
        NullBackend backend = new NullBackend();
        long[] now = {1000};
        view.frame(now[0], backend, true);
        if (scenario.equals("open")) {
            for (int i = 0; i < 4; i++) view.frame(now[0] += 16, backend, true);
        } else {
            MemoryAndLatencyGateAccess.steps(view, doc, scenario, 100, now, backend);
        }
        html = null;
        long total = used();
        Map<String, Long> histFull = histogram();
        Map<String, String> countsFull = new LinkedHashMap<>(COUNTS); // 後の段ごとの調べが COUNTS を書き換えるので、全体の個数を先に写す

        if (DETAIL) opCensus(view.ui().v3().scene());
        Map<String, Long> stages = new LinkedHashMap<>();
        lastHist = DETAIL ? histogram() : null;
        STAGE_TOP.clear();
        long prev = releaseStages(view, stages, total); // 段を外す局所変数（ビューへの逆参照を持つ）はこの呼び出しの中で消える
        view.close();
        view = null;
        prev = record(stages, STAGE_DOM, prev);
        if (!print) return stages;

        System.out.printf(Locale.ROOT, "%n== %s:%s  保持ヒープ全体 %.2f MB ==%n", doc, scenario, mb(total - base));
        for (var e : stages.entrySet()) {
            System.out.printf(Locale.ROOT, "  %-60s %8.2f MB%n", e.getKey(), mb(e.getValue()));
            if (STAGE_TOP.containsKey(e.getKey())) System.out.print(STAGE_TOP.get(e.getKey()));
        }
        System.out.printf(Locale.ROOT, "  %-60s %8.2f MB%n", "（測りきれない差: 共有・GC の揺れ）", mb(prev - base));
        if (prev - base > (total - base) / 4) {
            System.out.println("  !! 測りきれない差が全体の 1/4 を超えた: 段の外し漏れ（シーン・列・箱を持つ新しい欄を releaseStages に足していないか）");
        }
        System.out.println("  -- 生存オブジェクトの上位（構築前との差。クラス: MB / 個数） --");
        printTop(histBefore, histFull, 30, countsFull);
        System.out.println("  -- ビューを閉じた後にも残るもの（構築前との差） --");
        Map<String, Long> histAfter = histogram();
        printTop(histBefore, histAfter, 12, COUNTS);
        return stages;
    }

    /**
     * 出力に近い段から参照を外して、段ごとの減りを {@code stages} に記録する。ビューと窓が持つ出力は、文書の間だけ要る物 {@code LiveDocument} と
     * 描画の側の物 {@code DrawSide} に集まっているので（BX-382）、それぞれ丸ごと空にする。段の中の外す欄は名前で引く（無くなれば落ちる）。
     */
    private static long releaseStages(StandaloneHost view, Map<String, Long> stages, long prev) throws Exception {
        EngineView ui = view.ui();
        // 1. 表示リストとその索引（ビューと窓が持つ出力）。描画の側は前に描いたもの、文書の側は確定したフレーム・描いたフレーム・
        //    直近の property tree・当たり判定の文脈（どれもシーンの層を引ける）
        set(view, "drawing", fresh(get(view, "drawing")));
        LiveDocument live = (LiveDocument) get(ui, "live");
        empty(live.committed);
        live.drawn = null;
        empty(live.trees);
        empty(live.hits);
        empty(live.motion); // 動いている節の姿勢も、作ったシーンの根を覚える
        prev = record(stages, "表示リストと索引（ビュー・窓が持つ分）", prev);
        // CSSOM の問い（BoxLayoutQuery）はシーンも索引も持たない（BX-352。問いごとにビューの面を読む）
        V3Frame v3 = ui.v3();
        set(v3, "scene", null);
        Object emitter = get(v3, "emitter");
        // 前回のシーンと、窓の外の組んでいない分の覚え（BX-271）・前回の箱と断片の索引（どれもシーンの層を引ける）
        for (String f : new String[]{"prevScene", "unbuiltSource", "overflow"}) release(emitter, f);
        release(get(emitter, "layers"), "source"); // 描画命令を作る口（層を作る LayerMaker が持つ）
        Object latestBoxes = field(emitter.getClass(), "latestBoxes").get(emitter); // 構築の間だけの作業領域（BX-278）
        for (String f : new String[]{"latest", "diverged", "pending", "walked"}) release(latestBoxes, f);
        prev = record(stages, "描画シーン（DisplayScene / SceneLayer / SceneChunk）", prev);
        Object pipeline = get(v3, "pipeline");
        Object layout = get(pipeline, "layout");
        for (Field f : layout.getClass().getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
            f.setAccessible(true);
            if (f.getType().getSimpleName().equals("LayoutSession")) continue;
            f.set(layout, null);
        }
        prev = record(stages, STAGE_FRAGMENT, prev);
        set(pipeline, "boxRoot", null);
        set(get(pipeline, "compiler"), "root", null);
        release(v3, "history"); // 前のフレームの算出値（トランジションの始点）
        prev = record(stages, STAGE_BOX, prev);
        set(v3, "pipeline", null);
        set(v3, "emitter", null);
        return record(stages, "新経路の残り（解き方・セッション）", prev);
    }

    /**
     * 解析しただけの文書（ビュー・スタイル・箱を作らない）の保持量と中身の上位（BX-221 ②③ のスパイク: DOM の節そのものの大きさを、スタイルの
     * 算出値と分けて見る。ビューの段の「DOM・ビュー・その他」はシートと宣言の解析結果・ビューの状態も含む）。
     */
    private static void domOnly(String doc, String html) throws Exception {
        Map<String, Long> before = histogram();
        long base = used();
        io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode root = io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser.parseDocument(html);
        long held = used() - base;
        Map<String, Long> after = histogram();
        int[] counts = new int[2];
        ArrayDeque<io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            var n = stack.pop();
            counts[n.nodeType == io.github.bulixengine.core.l2_document.dom.dom_types.NodeType.ELEMENT ? 0 : 1]++;
            for (var c : n.children()) stack.push(c);
        }
        System.out.printf(Locale.ROOT, "%n== %s  DOM だけ（解析した文書。要素 %d・ほかの節 %d）%.2f MB（節あたり %.0f B） ==%n",
                doc, counts[0], counts[1], mb(held), (double) held / (counts[0] + counts[1]));
        printTop(before, after, 14, COUNTS);
        java.lang.ref.Reference.reachabilityFence(root);
    }

    private static void printTop(Map<String, Long> before, Map<String, Long> after, int limit, Map<String, String> counts) {
        List<Map.Entry<String, Long>> diff = new ArrayList<>();
        for (var e : after.entrySet()) {
            long d = e.getValue() - before.getOrDefault(e.getKey(), 0L);
            if (d > 0) diff.add(Map.entry(e.getKey(), d));
        }
        diff.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        for (int i = 0; i < Math.min(limit, diff.size()); i++) {
            var e = diff.get(i);
            System.out.printf(Locale.ROOT, "  %-80s %8.2f MB  %s%n", e.getKey(), mb(e.getValue()), counts.getOrDefault(e.getKey(), ""));
        }
    }

    /** {@code o} と同じ型の、何も持っていない新しい物。 */
    private static Object fresh(Object o) throws Exception {
        var made = o.getClass().getDeclaredConstructor();
        made.setAccessible(true);
        return made.newInstance();
    }

    /** {@code o} が覚えている物を全て外す（書き換えられる参照の欄は null に、中身を替える入れ物は空に。作りの一部の final の欄は残す）。 */
    private static void empty(Object o) throws Exception {
        for (Field f : o.getClass().getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
            f.setAccessible(true);
            if (!java.lang.reflect.Modifier.isFinal(f.getModifiers())) f.set(o, null);
            else if (f.get(o) instanceof java.util.concurrent.atomic.AtomicReference<?> r) r.set(null);
        }
    }

    private static long record(Map<String, Long> stages, String name, long prev) {
        long now = used();
        stages.put(name, Math.max(0, prev - now));
        if (DETAIL) {
            try {
                Map<String, Long> h = histogram();
                if (lastHist != null) STAGE_TOP.put(name, topDrops(lastHist, h, 14));
                lastHist = h;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        return now;
    }

    /**
     * 層の描画命令の中身の調べ（BX-201 に足し、BX-203 で詰めた命令〔{@code DrawOps}〕の形に直した）: 命令の種類ごとの数、詰めた語の数、
     * 参照の表の欄の数と種類ごとの数（同じ参照・同じ値の文字列は層の中で 1 欄を共有する）、行の値を命令に持つ文字の命令の数。
     */
    private static void opCensus(io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene scene) {
        if (scene == null) return;
        Map<String, int[]> byType = new java.util.TreeMap<>(), refKinds = new java.util.TreeMap<>();
        int ops = 0, layers = 0, withOps = 0, lines = 0;
        long words = 0, refs = 0, metas = 0;
        var c = new io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps.Cursor();
        ArrayDeque<io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer> stack = new ArrayDeque<>();
        stack.push(scene.root);
        while (!stack.isEmpty()) {
            var l = stack.pop();
            layers++;
            var o = l.ops();
            if (!o.isEmpty()) {
                withOps++;
                words += o.words();
                refs += o.refCount();
                metas += o.metaCount();
                for (int i = 0; i < o.refCount(); i++) {
                    Object r = o.ref(i);
                    refKinds.computeIfAbsent(r == null ? "null" : r.getClass().getSimpleName(), k -> new int[1])[0]++;
                }
            }
            c.reset(o);
            while (c.nextEntry()) { // 錨の記録（描く命令に数えない。BX-209A）も「錨」として数える
                ops++;
                byType.computeIfAbsent(c.isAnchor() ? "錨" : String.valueOf(c.type()), k -> new int[1])[0]++;
                if (c.hasLine()) lines++;
            }
            for (var ch : l.children.chunks) for (var k : ch.layers) stack.push(k);
        }
        System.out.printf(Locale.ROOT, "%n  -- 層の描画命令の調べ: 層 %d（命令を持つ層 %d）・命令 %d（種類ごと %s）%n", layers, withOps, ops,
                byType.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()[0]).collect(java.util.stream.Collectors.joining(", ")));
        System.out.printf(Locale.ROOT, "     詰めた語 %d（命令あたり %.1f 語）・メタの表の欄 %d・参照の表の欄 %d（%s）・行の値を持つ文字の命令 %d%n",
                words, ops == 0 ? 0.0 : (double) words / ops, metas, refs,
                refKinds.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()[0]).collect(java.util.stream.Collectors.joining(", ")),
                lines);
    }

    /** {@code -Pheap.detail=true}: 段ごとに減ったクラスの上位も出す（段の中身を分ける。BX-201 で命令を型付きにする見込みを出すのに使った）。 */
    private static final boolean DETAIL = Boolean.getBoolean("heap.detail");
    private static Map<String, Long> lastHist;
    private static final Map<String, String> STAGE_TOP = new LinkedHashMap<>();

    private static String topDrops(Map<String, Long> before, Map<String, Long> after, int limit) {
        List<Map.Entry<String, Long>> d = new ArrayList<>();
        for (var e : before.entrySet()) {
            long x = e.getValue() - after.getOrDefault(e.getKey(), 0L);
            if (x > 0) d.add(Map.entry(e.getKey(), x));
        }
        d.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(limit, d.size()); i++) {
            String k = d.get(i).getKey();
            sb.append(String.format(Locale.ROOT, "      %-76s %7.2f MB%n", k.substring(k.lastIndexOf('.') + 1), mb(d.get(i).getValue())));
        }
        return sb.toString();
    }

    private static Field field(Class<?> c, String name) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) { /* 親を見る */ }
        }
        return null;
    }

    private static void set(Object o, String name, Object value) throws Exception {
        Field f = field(o.getClass(), name);
        if (f == null) {
            throw new IllegalStateException("欄が無い: " + o.getClass().getSimpleName() + "." + name
                    + "（ビューの欄の名前が変わった。releaseStages を今の形に直す）");
        }
        f.set(o, value);
    }

    /** 欄を外す: 可変の欄は null に、final の表と集合は空にする（final の欄は書き換えられないので中身を外す）。 */
    private static void release(Object o, String name) throws Exception {
        Field f = field(o.getClass(), name);
        if (f == null) throw new IllegalStateException("欄が無い: " + o.getClass().getSimpleName() + "." + name);
        if (!java.lang.reflect.Modifier.isFinal(f.getModifiers())) {
            f.set(o, null);
        } else if (f.get(o) instanceof Map<?, ?> m) {
            m.clear();
        } else if (f.get(o) instanceof java.util.Collection<?> c) {
            c.clear();
        } else {
            throw new IllegalStateException("外せない final の欄: " + name);
        }
    }

    private static Object get(Object o, String name) throws Exception {
        Field f = field(o.getClass(), name);
        if (f == null) throw new IllegalStateException(o.getClass() + "." + name);
        return f.get(o);
    }

    private static final Map<String, String> COUNTS = new LinkedHashMap<>();

    /** クラス名 → バイト数（{@code GC.class_histogram}。生存オブジェクトだけ）。 */
    private static Map<String, Long> histogram() throws Exception {
        String out = (String) ManagementFactory.getPlatformMBeanServer().invoke(new ObjectName("com.sun.management:type=DiagnosticCommand"),
                "gcClassHistogram", new Object[]{null}, new String[]{String[].class.getName()});
        Map<String, Long> m = new LinkedHashMap<>();
        for (String line : out.split("\n")) {
            String[] p = line.trim().split("\\s+");
            if (p.length < 4 || !p[0].endsWith(":")) continue;
            try {
                m.merge(p[3], Long.parseLong(p[2]), Long::sum);
                COUNTS.put(p[3], p[1]);
            } catch (NumberFormatException ignored) { /* 見出し */ }
        }
        return m;
    }

    private static long used() {
        for (int i = 0; i < 5; i++) {
            System.gc();
            try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        Runtime r = Runtime.getRuntime();
        return r.totalMemory() - r.freeMemory();
    }

    private static double mb(long bytes) {
        return bytes / 1048576.0;
    }
}
