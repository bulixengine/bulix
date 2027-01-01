package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.SceneWalkAccess;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.SceneWalkAccess;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 走査器（{@link SceneWalker}。BX-217 で全バックエンドの描画の経路）が、表示項目の列を入力にして、描く項目を順に・正しい姿勢と
 * 層の鎖で渡すこと（旧 {@code PaintSceneDriverTest} を移した）。前のフレームの索引・姿勢は使い回さない。
 */
public class SceneWalkerTest {

    private record Visit(String id, float flat, List<String> layers, Matrix2D pose, float opacity) {}

    private static class Recorder implements Painter {
        final List<Visit> visits = new ArrayList<>();
        final List<List<String>> syncs = new ArrayList<>();
        List<String> current = List.of();
        SceneWalker walker;

        @Override
        public void syncLayers(List<SceneWalker.Group> want, io.github.bulixengine.core.l4_paint.scene_traversal.LayerContext at) {
            current = want.stream().map(g -> g.box() + "#" + g.step()).toList();
            syncs.add(current);
        }

        @Override
        public void drawItem(io.github.bulixengine.core.l4_paint.paint_item.PaintItem el, LayerContext.Item item, float flat) {
            SceneWalker.Resolved r = item.resolved();
            visits.add(new Visit(el.id(), flat, current, r.pose(), r.opacity()));
        }
    }

    /** 列（期待の値を読む）と同じ文書のシーンのフレーム（描く。BX-209B で列だけのフレームを消した）を、列の実体で引く。 */
    private static final Map<List<TestItem>, RenderFrame> FRAMES = new java.util.IdentityHashMap<>();

    private static List<TestItem> items(String body) {
        String html = "<html><body style='margin:0'>" + body + "</body></html>";
        List<TestItem> list = List.copyOf(TestItems.displayList(html, 200, 100));
        FRAMES.put(list, TestItems.sceneFrame(html, 200, 100));
        return list;
    }

    private static Recorder run(SceneWalker w, List<TestItem> items, PaintOffsets offsets, long t, float dpr) {
        Recorder rec = new Recorder();
        rec.walker = w;
        RenderFrame f = items.isEmpty() ? RenderFrame.empty(t) : FRAMES.get(items).withOffsets(offsets).at(t);
        w.run(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame.full(f), Matrix2D.scale(dpr, dpr), rec, null);
        return rec;
    }

    private static Recorder run(SceneWalker w, List<TestItem> items, long t, float dpr) {
        return run(w, items, PaintOffsets.EMPTY, t, dpr);
    }

    @Test
    public void visitsEveryDrawableItemInOrderAndNeverTheAnchors() {
        List<TestItem> items = items("<div style='width:50px;height:20px;background:#f00'></div>"
                + "<div style='width:50px;height:20px;background:#0f0'></div>");
        Recorder rec = run(new SceneWalker(), items, 0, 1f);
        List<String> expected = items.stream().filter(i -> i.type() != ElementType.NODE).map(TestItem::id).toList();
        assertEquals(expected, rec.visits.stream().map(Visit::id).toList());
        assertTrue(!expected.isEmpty());
        assertEquals(List.of(), rec.syncs.get(rec.syncs.size() - 1), "最後は層を全部閉じる");
    }

    @Test
    public void frameTransformScalesThePose() {
        List<TestItem> items = items("<div style='margin-left:10px;width:50px;height:20px;background:#f00'></div>");
        Recorder one = run(new SceneWalker(), items, 0, 1f);
        Recorder two = run(new SceneWalker(), items, 0, 2f);
        assertEquals(one.visits.size(), two.visits.size());
        for (int i = 0; i < one.visits.size(); i++) {
            assertEquals(one.visits.get(i).pose().meanScale() * 2, two.visits.get(i).pose().meanScale(), 1e-9);
        }
    }

    @Test
    public void groupWithSeveralPartsOpensALayerAndSinglePartIsFlattened() {
        // 子が 2 つ以上あるグループは層にする。1 つだけなら層にせず、不透明度を項目に掛ける
        List<TestItem> multi = items("<div style='opacity:.5;width:60px;height:30px'>"
                + "<div style='width:20px;height:10px;background:#f00'></div><div style='width:20px;height:10px;background:#00f'></div></div>");
        Recorder m = run(new SceneWalker(), multi, 0, 1f);
        assertTrue(m.visits.stream().anyMatch(v -> !v.layers().isEmpty()), "層が開く");

        List<TestItem> single = items("<div style='opacity:.5;width:60px;height:30px;background:#f00'></div>");
        Recorder s = run(new SceneWalker(), single, 0, 1f);
        assertTrue(s.visits.stream().allMatch(v -> v.layers().isEmpty()), "層は要らない");
        assertTrue(s.visits.stream().anyMatch(v -> Math.abs(v.flat() - 0.5f) < 1e-4 || v.opacity() < 0.99f), "不透明度は項目へ");
    }

    /**
     * グループを層にするかは、錨の箱の部分木の項目の数（シーンの値）で決める（BX-322。以前は項目を 1 つ待たせて次の項目で決めた）: 外側（部品 2 つ
     * 以上）は層、内側（部品 1 つ）と列の最後のグループ（部品 1 つ）は項目に掛ける。描く順は列の順のまま。
     */
    @Test
    public void groupLayeringFollowsTheItemCountOfTheScene() {
        List<TestItem> items = items("<div style='opacity:.5;width:60px;height:30px'>"
                + "<div style='opacity:.4;width:20px;height:10px;background:#f00'></div>"
                + "<div style='width:20px;height:10px;background:#00f'></div></div>"
                + "<div style='width:20px;height:10px;background:#0f0'></div>"
                + "<div style='opacity:.3;width:20px;height:10px;background:#ff0'></div>");
        Recorder rec = run(new SceneWalker(), items, 0, 1f);
        assertEquals(items.stream().filter(i -> i.type() != ElementType.NODE).map(TestItem::id).toList(),
                rec.visits.stream().map(Visit::id).toList(), "描く順が列の順と違う");
        Visit red = visitOf(rec, items, 0xFFFF0000), blue = visitOf(rec, items, 0xFF0000FF);
        Visit green = visitOf(rec, items, 0xFF00FF00), yellow = visitOf(rec, items, 0xFFFFFF00);
        assertEquals(1, red.layers().size(), "外側のグループ（部品 2 つ）だけが層: " + red.layers());
        assertEquals(red.layers(), blue.layers(), "外側のグループの部品は同じ層");
        assertEquals(0.4f, red.flat(), 1e-4, "内側のグループ（部品 1 つ）は項目に掛ける");
        assertEquals(List.of(), green.layers());
        assertEquals(1f, green.flat(), 1e-6);
        assertEquals(List.of(), yellow.layers(), "列の最後のグループ（部品 1 つ）は層にしない");
        assertEquals(0.3f, yellow.flat(), 1e-4);
    }

    /**
     * BX-322: 描く範囲が部品を飛ばしても、グループを層にするかは変わらない（範囲で見えた部品の数で決めると、部分の描き直しだけが不透明度を項目へ掛け、
     * 全面の描画と画素が違った。GPU は {@code GpuPartialRepaintTest#groupWithItemsOutsideTheRepaintMatchesAFullRepaint}）。
     */
    @Test
    public void culledPartsDoNotChangeTheLayering() {
        List<TestItem> items = items("<div style='position:absolute;left:0;top:0;opacity:.5;width:190px;height:40px;background:#f00'>"
                + "<div style='width:20px;height:10px;background:#00f'></div></div>");
        Recorder full = run(new SceneWalker(), items, 0, 1f);
        Visit red = visitOf(full, items, 0xFFFF0000);
        assertEquals(1, red.layers().size(), "前提: 部品 2 つのグループは層: " + red.layers());
        Recorder part = new Recorder() {
            @Override public float[] repaintBounds() { return new float[]{150f, 0f, 190f, 40f}; } // 中の青い箱（0〜20 px）を飛ばす
        };
        part.walker = new SceneWalker();
        part.walker.run(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame.full(FRAMES.get(items).at(0)), Matrix2D.IDENTITY, part, null);
        String blue = items.stream().filter(i -> i.type() != ElementType.NODE && i.bgColor() == 0xFF0000FF).findFirst().orElseThrow().id();
        assertTrue(part.visits.stream().noneMatch(v -> v.id().equals(blue)), "前提: 範囲の外の部品を飛ばした");
        Visit partRed = visitOf(part, items, 0xFFFF0000);
        assertEquals(red.layers(), partRed.layers(), "範囲で飛ばした部品でグループの層が変わった");
        assertEquals(red.flat(), partRed.flat(), 1e-6, "範囲で描くときだけ不透明度を項目に掛けた");
    }

    private static Visit visitOf(Recorder rec, List<TestItem> items, int bg) {
        String id = items.stream().filter(i -> i.type() != ElementType.NODE && i.bgColor() == bg).findFirst().orElseThrow().id();
        return rec.visits.stream().filter(v -> v.id().equals(id)).findFirst().orElseThrow();
    }

    /**
     * 補間で変わる項目の描き直す範囲と描く前の判定は、前の走査で描いた項目の記録から求め、描く前に列をたどらない（BX-206A）。色だけの補間は項目の
     * 範囲を、姿勢の補間は前と今の姿勢の範囲を足す（BX-275。以前は全面）。1 度も描いていない走査器は動く項目を知らない（最初のフレームはシーンの違いで全面を描く）。
     */
    @Test
    public void outsideSceneChangesComeFromThePreviousWalk() {
        String html = "<style>body{margin:0}@keyframes c{from{background:#f00}to{background:#00f}}"
                + "@keyframes m{from{transform:translateX(0)}to{transform:translateX(40px)}}"
                + "#a{position:absolute;left:10px;top:10px;width:30px;height:20px;animation:c 1s linear infinite}"
                + "#b{position:absolute;left:200px;top:60px;width:30px;height:20px;background:#0c0}</style><div id=a></div><div id=b></div>";
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(300, 100);
             StandaloneHost v = new StandaloneHost(html, 300, 100, FontResolver.FALLBACK)) {
            v.frame(1000L, backend, true);
            SceneWalker walker = new SceneWalker();
            RenderFrame f = v.ui().renderFrame(null, null, 1000L);
            PreparedFrame p = PreparedFrame.full(f);
            assertTrue(!walker.changesOutsideScene(p), "描いていない走査器がシーンを先にたどって動く項目を見つけた");
            SceneDamage scene = new SceneDamage();
            SceneWalkAccess.damage(v, scene, walker, 1000L, new Recorder());
            assertTrue(walker.changesOutsideScene(new PreparedFrame(f.at(1050L), null, true, p)),
                    "前の走査で描いた補間の項目が動いているのに描かない");
            SceneDamage.Rects r = SceneWalkAccess.damage(v, scene, walker, 1050L, new Recorder());
            assertTrue(!r.full(), "色だけの補間で全面になった: " + r.fullReason());
            assertTrue(r.covers(25f, 20f), "補間の項目の範囲が入っていない");
            assertTrue(!r.covers(215f, 70f), "動かない項目まで描き直す");

            v.root().getNodeById("a").setAttribute("style", "background:#f00;animation:m 1s linear infinite"); // 何も描かない箱は動いても描き直さない（BX-399C）
            v.frame(1100L, backend, true);
            SceneWalkAccess.damage(v, scene, walker, 1100L, new Recorder());
            SceneDamage.Rects moved = SceneWalkAccess.damage(v, scene, walker, 1150L, new Recorder());
            assertTrue(!moved.full(), "姿勢の補間で全面になった: " + moved.fullReason());
            assertTrue(moved.covers(25f, 20f), "動く項目の範囲が入っていない");
            assertTrue(!moved.covers(215f, 70f), "動かない項目まで描き直す");
            SceneDamage.Rects later = SceneWalkAccess.damage(v, scene, walker, 1600L, new Recorder()); // 前は x≈12〜42、今は x≈30〜60
            assertTrue(later.covers(14f, 20f) && later.covers(55f, 20f), "前の位置か今の位置が入っていない");
        }
    }

    @Test
    public void animationsAdvanceWithTimeAndTheGenerationAdvancesEveryWalk() {
        List<TestItem> items = items("<style>@keyframes mv { from { transform: translateX(0) } to { transform: translateX(100px) } }</style>"
                + "<div style='width:20px;height:20px;background:#f00;animation:mv 1s linear infinite'></div>");
        SceneWalker w = new SceneWalker();
        Recorder a = run(w, items, 100_000, 1f);
        long gen = w.generation();
        Recorder b = run(w, items, 100_500, 1f);
        assertEquals(gen + 1, w.generation(), "項目はたどるたびに組むので、世代は走査のたびに進む（BX-206B）");
        boolean moved = false;
        for (int i = 0; i < a.visits.size(); i++) moved |= a.visits.get(i).pose().e() != b.visits.get(i).pose().e();
        assertTrue(moved, "時刻で姿勢が変わる");
    }

    /**
     * シーンのフレームの項目の親は走査の入れ子が渡す錨で、項目の親の鍵・ID から引き直さない（BX-206B。以前は列の階層）: シーンの背景は
     * 変形する箱の錨の回転を受け、同じ項目を重ね描き（親を持たない）に置くと、親の鍵があっても回転を受けない。
     */
    @Test
    public void parentsComeFromTheTraversalNotTheItemKeys() throws Exception {
        try (StandaloneHost v = new StandaloneHost("<html><body style='margin:0'><div id=a style='margin:20px;transform:rotate(30deg);"
                + "width:40px;height:40px;background:#f00'></div></body></html>", 200, 100, FontResolver.FALLBACK)) {
            v.frame(1000L, new SoftwareRenderBackend(200, 100, 1f), true);
            RenderFrame f = v.ui().renderFrame(null, null, 1000L);
            TestItem bg = io.github.bulixengine.test_support.page_samples.TestItems.of(v.ui()).stream().filter(i -> "a_bg".equals(i.id())).findFirst().orElseThrow();
            assertTrue(bg.parentKey() != 0L || bg.parentId() != null, "前提: 背景は親の鍵を持つ");
            Recorder rec = walk(PreparedFrame.full(f.withOverlays(new io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps()
                    .rect("a_bg", bg.x(), bg.y(), bg.width(), bg.height(), bg.bgColor()).build())));
            List<Matrix2D> poses = rec.visits.stream().filter(x -> x.id().equals("a_bg")).map(x -> x.pose()).toList();
            assertEquals(2, poses.size(), "シーンの背景と重ね描き");
            assertNotEquals(0.0, poses.get(0).b(), 1e-6, "シーンの背景は親の錨の回転を受ける");
            assertEquals(0.0, poses.get(1).b(), 1e-9, "重ね描きは親を持たないので回転を受けない");
        }
    }

    private static Recorder walk(PreparedFrame p) {
        SceneWalker w = new SceneWalker();
        Recorder rec = new Recorder();
        rec.walker = w;
        w.run(p, Matrix2D.IDENTITY, rec, null);
        return rec;
    }

    @Test
    public void userOffsetsTranslateTheNodeAndItsParts() {
        List<TestItem> items = items("<div id='box' style='width:50px;height:20px;background:#f00'></div>");
        long parentKey = items.stream().filter(i -> i.type() != ElementType.NODE && i.parentKey() != 0L)
                .reduce((x, y) -> y).orElseThrow().parentKey(); // 最後の部品（箱の背景）の錨
        TestItem node = items.stream().filter(i -> i.type() == ElementType.NODE && i.key() == parentKey).findFirst().orElseThrow();
        Recorder base = run(new SceneWalker(), items, 0, 1f);
        PaintOffsets off = PaintOffsets.EMPTY.with(node.id(), 7f, 3f);
        Recorder moved = run(new SceneWalker(), items, off, 0, 1f);
        boolean any = false;
        for (int i = 0; i < base.visits.size(); i++) {
            double dx = moved.visits.get(i).pose().e() - base.visits.get(i).pose().e();
            double dy = moved.visits.get(i).pose().f() - base.visits.get(i).pose().f();
            if (dx != 0 || dy != 0) {
                assertEquals(7.0, dx, 1e-6);
                assertEquals(3.0, dy, 1e-6);
                any = true;
            }
        }
        assertTrue(any, "節の部品が平行移動を受ける");
    }

    /**
     * 高さ 0 の要素は節の錨を出さない。その子は親の鎖でも祖先のフィルターの層に入る（BX-193 で錨を出さない箱を親の鎖と座標の原点から
     * 素通しにした。{@code ZeroSizeAncestorTest}）。描画の経路と同じ入力（ビューの列・平行移動・シーン）で、子の背景が層の中で描かれること。
     */
    @Test
    public void filterLayerCoversItemsWhoseAnchorIsNotDrawn() {
        String html = "<style>body{margin:0}</style><div id=f style='filter:blur(1px);width:200px;height:60px'>"
                + "<div id=z style='height:0'><div id=c style='width:40px;height:20px;background:#c33'></div></div></div>";
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(300, 100);
             StandaloneHost v = new StandaloneHost(html, 300, 100, FontResolver.FALLBACK)) {
            v.frame(1000L, backend, true);
            Recorder rec = new Recorder();
            rec.walker = new SceneWalker();
            SceneWalkAccess.walk(v, rec.walker, 1000L, Matrix2D.IDENTITY, rec);
            List<TestItem> items = TestItems.of(v.ui());
            String childBg = items.stream().filter(it -> it.bgColor() == 0xFFCC3333 && it.type() != ElementType.NODE)
                    .findFirst().orElseThrow().id();
            Visit child = rec.visits.stream().filter(x -> childBg.equals(x.id())).findFirst().orElseThrow();
            assertTrue(!child.layers().isEmpty(), "高さ 0 の要素の子の背景がフィルターの層に入っていない: " + rec.visits);
        }
    }

    /**
     * ビューの表示項目の列はスクロール量を焼き込まない（BX-193・BX-217）: 中身を 1 つの節にまとめるスクロールコンテナをスクロールしても、
     * 列の項目の位置は同じで、走査器が描く中身の項目の姿勢だけがスクロール量だけ動く。焼き込む・平行移動の向きを取り違える変異で落ちる。
     */
    @Test
    public void viewListDoesNotDependOnTheScrollOfOneNodeContainers() {
        StringBuilder html = new StringBuilder("<style>body{margin:0}.r{height:40px}</style><div id=s style='overflow:auto;width:200px;height:100px'>");
        for (int i = 0; i < 10; i++) html.append("<div class=r style='background:#").append(i % 2 == 0 ? "c33" : "3c3").append("'>").append(i).append("</div>");
        html.append("</div><div id=x style='width:20px;height:12px;background:#00f'></div>");
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(300, 200);
             StandaloneHost v = new StandaloneHost(html.toString(), 300, 200, FontResolver.FALLBACK)) {
            SceneWalker walker = new SceneWalker();
            v.frame(1000L, backend, true);
            v.mouseMove(50, 50);
            v.frame(1100L, backend, true);
            Recorder top = new Recorder();
            top.walker = walker;
            SceneWalkAccess.walk(v, walker, 1100L, Matrix2D.IDENTITY, top);
            Map<String, String> before = boxes(TestItems.of(v.ui()));
            v.scroll(0, -2);
            v.frame(1500L, backend, true);
            float dy = v.ui().propertyTrees().scroll.offsets().asMap().values().stream().findFirst().map(xy -> xy[1]).orElse(0f);
            assertTrue(dy > 0f, "前提: 中身がスクロールした");
            assertEquals(before, boxes(TestItems.of(v.ui())), "スクロールで列の項目の位置が変わった（スクロール量を焼き込んだ）");
            Recorder scrolled = new Recorder();
            scrolled.walker = walker;
            SceneWalkAccess.walk(v, walker, 1500L, Matrix2D.IDENTITY, scrolled);
            // 描くフレームは見えるチャンクだけを組む（BX-227）ので、スクロールで入ってきた項目は前に無い。両方に描いた項目を ID で対にする
            assertTrue(scrolled.visits.size() >= top.visits.size(), "スクロールで描く項目が減った");
            Map<String, Integer> afterById = new HashMap<>();
            for (int i = 0; i < scrolled.visits.size(); i++) afterById.putIfAbsent(scrolled.visits.get(i).id(), i);
            int moved = 0;
            List<TestItem> items = TestItems.of(v.ui());
            Map<String, TestItem> byId = new HashMap<>();
            for (TestItem it : items) byId.put(it.id(), it);
            for (int i = 0; i < top.visits.size(); i++) {
                TestItem a = byId.get(top.visits.get(i).id());
                Integer j = afterById.get(top.visits.get(i).id());
                if (a == null || j == null) continue;
                double d = scrolled.visits.get(j).pose().f() - top.visits.get(i).pose().f();
                if (a.type() == ElementType.TEXT || a.bgColor() == 0xFFCC3333 || a.bgColor() == 0xFF33CC33) {
                    assertEquals(-dy, d, 1e-3, "中身の項目がスクロール量だけ動かない: " + a.id());
                    moved++;
                }
            }
            assertTrue(moved >= 10, "中身の項目が少ない: " + moved);
            // スクロールしたまま列を組み直しても（ほかの箱の変化）、中身の項目はスクロール 0 の位置のまま
            List<TestItem> beforeRebuild = TestItems.of(v.ui());
            v.root().getNodeById("x").setAttribute("style", "width:30px;height:12px;background:#00f");
            v.frame(1600L, backend, true);
            assertTrue(beforeRebuild != TestItems.of(v.ui()), "前提: 列を組み直した");
            Map<String, String> after = boxes(TestItems.of(v.ui()));
            for (var e : before.entrySet()) if (e.getValue().startsWith("RECT") && after.containsKey(e.getKey()) && !e.getKey().startsWith("x")) {
                assertEquals(e.getValue(), after.get(e.getKey()), "組み直した列にスクロール量が焼き込まれた: " + e.getKey());
            }
        }
    }

    /**
     * 列はスクロール 0 で組むので、画面の上の位置は平行移動を足して求める（{@code TestItems#absolute(List, TestItem, PaintOffsets)}。
     * MOD のツールチップ・面の上のキャレットが使う）。内側のコンテナをスクロールした後の行の背景の位置が、シーンから求めた位置
     * （{@code EngineView#locate}）と合うこと。平行移動を足さない変異で落ちる。
     */
    @Test
    public void absolutePositionOfAnItemFollowsTheScrollOffsets() {
        StringBuilder html = new StringBuilder("<style>body{margin:0}.r{height:40px;background:#c33}</style><div id=s style='overflow:auto;width:200px;height:100px'>");
        for (int i = 0; i < 10; i++) html.append("<div class=r id=r").append(i).append(">").append(i).append("</div>");
        html.append("</div>");
        try (SoftwareRenderBackend backend = new SoftwareRenderBackend(300, 200);
             StandaloneHost v = new StandaloneHost(html.toString(), 300, 200, FontResolver.FALLBACK)) {
            v.frame(1000L, backend, true);
            v.mouseMove(50, 50);
            v.scroll(0, -2);
            v.frame(1500L, backend, true);
            var node = v.root().getNodeById("r3");
            var loc = v.ui().locate(node);
            List<TestItem> items = TestItems.of(v.ui());
            TestItem bg = items.stream().filter(it -> it.type() != ElementType.NODE && it.bgColor() == 0xFFCC3333
                    && PaintKeys.nodeHandleOf(it.key()) == node.nodeId()).findFirst().orElseThrow();
            TestItem abs = TestItems.absolute(items, bg, TestItems.offsets(v.ui()));
            assertTrue(loc.y() != TestItems.absolute(items, bg).y(), "前提: スクロールで位置が動いた");
            assertEquals(loc.y(), abs.y(), 1.0, "画面の上の位置がシーンと違う");
        }
    }

    /** 列の項目の id → 箱（スクロールで変わらないこと）。 */
    private static Map<String, String> boxes(List<TestItem> items) {
        Map<String, String> m = new HashMap<>();
        for (TestItem it : items) m.put(it.id(), it.type() + " " + it.x() + "," + it.y() + " " + it.width() + "x" + it.height());
        return m;
    }

    @Test
    public void emptyListDoesNothing() {
        Recorder rec = run(new SceneWalker(), List.of(), 0, 1f);
        assertTrue(rec.visits.isEmpty());
        assertTrue(rec.syncs.isEmpty());
    }
}
