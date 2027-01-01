package io.github.bulixengine.test_support.page_samples;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.view_surface.EngineSurface;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.SceneSource;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneTraversal;
import io.github.bulixengine.core.l4_paint.scene_traversal.WalkAnchor;
import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.OpItem;
import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * テスト・ベンチの道具（BX-233）: ビュー・1 回だけのフレームのシーンから、表示項目の列（親相対。中身を 1 つの節にまとめるスクロール
 * コンテナはスクロール 0 で組む。カリングしない）をその場で組む。本体はこの列を持たず読まない（走査器は描くときにシーンをたどり、ホストはシーンの
 * 問い合わせと準備の値を読む）。列は走査（{@link SceneTraversal}）が描く順に渡す節の錨と項目を並べたもの（BX-206B。以前は一時アダプタが組んだ）。
 * 以前の {@code EngineView#relativeElements}・{@code FrameRender.Frame#items}・{@code SoftwareRendering.displayList}・
 * {@code UiDocumentCompiler#renderDocument} を置き換えた。項目はテストの値 {@link TestItem}（BX-209C。以前は値の項目 {@code DisplayItem}）。
 * 親相対の列を絶対座標へ直す道具（{@link #absolute(List)}。以前の {@code TestFlatItems}・{@code DisplayItem#resolveAbsolute}）もここに置く。
 */
public final class TestItems {
    private TestItems() { }

    /** ビュー {@code ui} の直近のシーンの列（シーンが無ければ空。必要なら先に環境変数と描画キューを更新する）。 */
    public static List<TestItem> of(EngineView ui) {
        RenderFrame f = ui.renderFrame(null, null, 0L);
        return f.scene() != null ? of(f.scene()) : List.of();
    }

    /** エンジンが作った公開のビュー {@code v} の直近のシーンの列（論理の側から呼ぶ）。 */
    public static List<TestItem> of(io.github.bulixengine.host.View v) {
        if (!(v instanceof EngineSurface s)) throw new IllegalArgumentException("エンジンが作ったビューでない");
        return of(s.view());
    }

    /** スタンドアロンのビュー {@code v} の直近のシーンの列。 */
    public static List<TestItem> of(StandaloneHost v) {
        return of(v.ui());
    }

    /** 1 回だけ組んだフレーム {@code f} の列（シーンが無ければ空）。 */
    public static List<TestItem> of(FrameRender.Frame f) {
        return f.source() != null ? of(f.source()) : List.of();
    }

    /** シーン {@code s}（動的な値・キーフレーム・装置の画素比）から組んだ列。 */
    public static List<TestItem> of(SceneSource s) {
        return walk(s, null).items();
    }

    /** シーン {@code scene} を動的な値 {@code dyn}・キーフレーム {@code keyframes}（画素比 1）でたどった列。 */
    public static List<TestItem> of(DisplayScene scene, PropertyTrees dyn, Map<String, Keyframes> keyframes) {
        return of(source(scene, dyn, keyframes));
    }

    /** シーン {@code scene} でまとめたスクロールコンテナの中身（{@link #of(DisplayScene, PropertyTrees, Map)} と同じたどり）。 */
    public static List<ScrollContent> contents(DisplayScene scene, PropertyTrees dyn, Map<String, Keyframes> keyframes) {
        return walk(source(scene, dyn, keyframes), null).contents();
    }

    /**
     * シーン {@code scene} を描くフレーム（列だけのフレームと違い、描画器がシーンをたどるので、まとめたスクロールコンテナの中身を今のスクロール量で描く）。
     */
    public static RenderFrame frame(DisplayScene scene, PropertyTrees dyn, Map<String, Keyframes> keyframes, long nowMs) {
        return new RenderFrame(null, PaintOffsets.EMPTY, source(scene, dyn, keyframes), null, nowMs);
    }

    private static SceneSource source(DisplayScene scene, PropertyTrees dyn, Map<String, Keyframes> keyframes) {
        return new SceneSource(scene, dyn, keyframes, 1f);
    }

    /**
     * 1 回のたどりの結果: 描く順の項目と節の錨の値（{@link #items}）・それぞれの親の錨の値（{@link #parents}。無ければ null）・マスク画像の項目か
     * （{@link #masks}）・まとめたスクロールコンテナの中身（{@link #contents}）。
     */
    /**
     * 走査が中身を 1 つの節にまとめたスクロールコンテナの値（道具の値。本体は {@link SceneTraversal.Content} を持つだけで値にしない）: コンテナの節・
     * 中身の節の ID・つまみの節の ID・スクロール 1px あたりのつまみの移動量と組んだときの丸めの端数・中の sticky の箱の節の ID。中身は
     * スクロール 0 で組む。
     */
    public record ScrollContent(HtmlNode node, String contentId, String thumbVId, String thumbHId, float kx, float ky, float fx0, float fy0,
                                List<String> stickyIds) {
        static ScrollContent of(SceneTraversal.Content c) {
            List<String> ids = new ArrayList<>(c.stickyCount());
            for (int i = 0; i < c.stickyCount(); i++) ids.add(c.stickyId(i));
            return new ScrollContent(c.node(), c.id(), c.thumbVId(), c.thumbHId(), c.kx(), c.ky(), c.fx0(), c.fy0(), List.copyOf(ids));
        }
    }

    public record Walked(List<TestItem> items, List<TestItem> parents, List<Boolean> masks, List<ScrollContent> contents) {
        /** 位置 {@code i} の親の錨の位置（無ければ -1。錨の値の同一性で引く）。 */
        public int parent(int i) {
            TestItem p = parents.get(i);
            if (p == null) return -1;
            for (int k = 0; k < items.size(); k++) if (items.get(k) == p) return k;
            return -1;
        }

        /** 位置 {@code i} がマスク画像の項目か。 */
        public boolean isMask(int i) { return masks.get(i); }
    }

    /**
     * フレーム {@code f} で走査器が描く項目（節の錨を含み、重ね描きを後ろに足す）: シーンは走査器と同じ範囲（利用者の平行移動が無ければビューポートに
     * かかるチャンクだけ）でたどる。シーンが無ければ列。
     */
    public static List<TestItem> drawn(RenderFrame f) {
        List<TestItem> out = new ArrayList<>();
        if (f.scene() != null) {
            PropertyTrees d = f.scene().properties();
            float[] cull = f.offsets().isEmpty() ? new float[]{0f, 0f, Math.round(d.viewportW()), Math.round(d.viewportH())} : null;
            out.addAll(walk(f.scene(), cull).items());
        }
        out.addAll(of(f.overlays()));
        return out;
    }

    /**
     * 重ね描きの詰めた命令 {@code overlays}（{@code OverlayOps}）を、走査器が描くときと同じ丸めで値の項目にしたもの（BX-209B。重ね描きは原点からの
     * 座標で、親もクリップの積み直しも無い）。
     */
    public static List<TestItem> of(DrawOps overlays) {
        List<TestItem> out = new ArrayList<>();
        OpItem o = new OpItem();
        for (DrawOps.Cursor c = new DrawOps.Cursor().reset(overlays); c.next(); ) {
            c.load(o);
            int left = Math.round(c.x()), top = Math.round(c.y());
            o.place(left, top, Math.round(c.x() + c.w()) - left, Math.round(c.y() + c.h()) - top, o.metaClip(), null, 0f, 0f, 0, 0, null, null, 0);
            out.add(TestItem.of(o));
        }
        return out;
    }

    /** HTML を 1 度だけ組んだシーンのフレーム（システムの書体。時刻は {@link RenderFrame#at} で決める。BX-209B で列だけのフレームの代わり）。 */
    public static RenderFrame sceneFrame(String html, int width, int height) {
        return sceneFrame(html, width, height, SystemFonts.system());
    }

    /** {@link #sceneFrame(String, int, int)} の、初めて見た錨の補間（キーフレーム）を時刻 {@code startMs} に始めるフレーム（BX-281）。 */
    public static RenderFrame sceneFrameAt(String html, int width, int height, long startMs) {
        return SoftwareRendering.frame(html, width, height, SystemFonts.system()).renderFrameAt(startMs);
    }

    /** 書体 {@code fonts} で {@link #sceneFrame(String, int, int)}。 */
    public static RenderFrame sceneFrame(String html, int width, int height, FontResolver fonts) {
        return SoftwareRendering.frame(html, width, height, fonts).renderFrame();
    }

    /** シーン {@code s} を描く範囲 {@code cull}（ビューポートの座標の minX・minY・maxX・maxY。null なら全部）でたどる。 */
    public static Walked walk(SceneSource s, float[] cull) {
        List<TestItem> items = new ArrayList<>(), parents = new ArrayList<>();
        List<Boolean> masks = new ArrayList<>();
        SceneTraversal t = traversal(s);
        t.readUnbuilt(cull == null); // 全部をたどるときは窓の外の組んでいないチャンクも項目にする（増分と最初から組んだシーンを窓に依らずに比べる。BX-271）
        // 走査が渡す項目は語から読む読み口（BX-208）なので、値の項目にして並べる。錨は 1 度だけ値にして、子の親の照合に同じ実体を使う
        java.util.Map<WalkAnchor, TestItem> anchors = new java.util.IdentityHashMap<>();
        t.walk(s.scene(), s.properties(), cull, new SceneTraversal.Visitor() {
            @Override
            public void anchor(WalkAnchor a) {
                items.add(valueOf(a));
                parents.add(a.parent() != null ? valueOf(a.parent()) : null);
                masks.add(false);
            }

            @Override
            public void item(OpItem item, WalkAnchor parent, boolean mask) {
                items.add(value(item));
                parents.add(parent != null ? valueOf(parent) : null);
                masks.add(mask);
            }

            private TestItem valueOf(WalkAnchor a) {
                return anchors.computeIfAbsent(a, k -> value(k.item()));
            }
        });
        List<ScrollContent> contents = new ArrayList<>();
        for (SceneTraversal.Content c : t.contents()) contents.add(ScrollContent.of(c));
        return new Walked(items, parents, masks, contents);
    }

    /**
     * ビュー {@code ui} の列（{@link #of(EngineView)}）から画面の上の位置を読むときに足す描画上の平行移動: 利用者の分に、列で中身を 1 つの節にまとめた
     * スクロールコンテナの中身の今のスクロール量での移動を足す（走査がまとめた中身の節・つまみ・中の sticky の錨に渡す移動と同じ。
     * {@link #absolute(List, TestItem, PaintOffsets)}。BX-206B で本体の {@code ScrollTranslation} からここへ移した）。
     */
    public static PaintOffsets offsets(EngineView ui) {
        PaintOffsets base = ui.paintOffsets();
        List<SceneTraversal.Content> contents = liveContents(ui);
        ScrollState scroll = ui.scrollState();
        if (contents.isEmpty() || scroll == null) return base;
        PaintOffsets out = base;
        for (SceneTraversal.Content info : contents) {
            float dx = scroll.getScrollX(info.node()); // 中身はスクロール 0 で組む
            float dy = scroll.getScrollY(info.node());
            out = ifActive(out, info.id(), -dx, -dy);
            // つまみは組んだときと同じ整数の位置へ（小数のまま動かすと角の縁の画素が組み直しと違う）
            if (info.thumbVId() != null) out = ifActive(out, info.thumbVId(), 0f, Math.round(info.fy0() + info.ky() * dy));
            if (info.thumbHId() != null) out = ifActive(out, info.thumbHId(), Math.round(info.fx0() + info.kx() * dx), 0f);
            // 中身の中の sticky の箱: 中身と一緒に動いた分に、貼り付きのずれの増減を足す
            for (int i = 0; i < info.stickyCount(); i++) out = ifActive(out, info.stickyId(i), 0f, info.stickyExtraAt(i, dy));
        }
        return out;
    }

    /** 載っている要素は値を替え、載っていない要素は (0, 0) でなければ載せる。 */
    private static PaintOffsets ifActive(PaintOffsets o, String id, float dx, float dy) {
        if (dx == 0f && dy == 0f && o.dx(id) == 0f && o.dy(id) == 0f) {
            for (int i = 0; i < o.size(); i++) if (o.idAt(i).equals(id)) return o.with(id, dx, dy);
            return o;
        }
        return o.with(id, dx, dy);
    }

    /** 描く項目の値（走査が渡す語の読み口はその場で写す。値はそのまま）。 */
    public static TestItem value(PaintItem p) {
        return TestItem.of(p);
    }

    /** ビュー {@code ui} の列で中身を 1 つの節にまとめたスクロールコンテナ（シーンが無ければ空）。 */
    public static List<ScrollContent> contents(EngineView ui) {
        RenderFrame f = ui.renderFrame(null, null, 0L);
        return f.scene() != null ? walk(f.scene(), null).contents() : List.of();
    }

    /** {@link #contents(EngineView)} の、走査の記録そのもの（中の sticky の移動を今のスクロール量で求める。{@link #offsets}）。 */
    private static List<SceneTraversal.Content> liveContents(EngineView ui) {
        RenderFrame f = ui.renderFrame(null, null, 0L);
        if (f.scene() == null) return List.of();
        SceneTraversal t = traversal(f.scene()).readUnbuilt(true); // 全部をたどる（窓の外も。BX-271）
        t.walk(f.scene().scene(), f.scene().properties(), null, new SceneTraversal.Visitor() {
            @Override public void anchor(WalkAnchor a) { }

            @Override public void item(OpItem item, WalkAnchor parent, boolean mask) { }
        });
        return t.contents();
    }

    private static SceneTraversal traversal(SceneSource s) {
        PropertyTrees dyn = s.properties();
        SceneTraversal t = new SceneTraversal(Math.round(dyn.viewportW()), Math.round(dyn.viewportH()), s.keyframes());
        t.setDevicePixelRatio(s.devicePixelRatio());
        return t;
    }

    /** HTML をレイアウトして組んだ列（アニメーションの補間前。{@link SoftwareRendering#frame}）。 */
    public static List<TestItem> displayList(String html, int width, int height, FontResolver fonts) {
        return of(SoftwareRendering.frame(html, width, height, fonts));
    }

    /** システムフォントで {@link #displayList(String, int, int, FontResolver)}。 */
    public static List<TestItem> displayList(String html, int width, int height) {
        return displayList(html, width, height, SystemFonts.system());
    }

    /** 文書を 1 度だけ組んだ列（{@link FrameRender#document}）。 */
    public static List<TestItem> document(Document doc, int w, int h, Map<String, String> env, ScrollState scroll, FontResolver fonts) {
        return document(doc, w, h, env, scroll, fonts, new InteractionState());
    }

    public static List<TestItem> document(Document doc, int w, int h, Map<String, String> env, ScrollState scroll, FontResolver fonts,
                                             InteractionState state) {
        return of(FrameRender.document(doc, w, h, env, scroll, fonts, state));
    }

    // ---- 親相対の列を絶対座標へ（以前の TestFlatItems・DisplayItem#resolveAbsolute） ----

    /**
     * 親相対の列 {@code items}（{@code relativeOrigin} を持つ NODE の下の項目は、その NODE の位置からの相対座標）を、平坦な絶対座標の列へ直す
     * （元の列は変えない。相対の NODE が 1 つも無ければ同じ列）。直す欄は位置・影の形・シェーダーグラデーション（作るときに原点を引いたものを
     * 足し戻す）と NODE の {@code relativeOrigin} の印。項目を 1 つずつ絶対座標で読む・描くテストの道具（AWT の描画器・項目の要約）が使う。
     */
    public static List<TestItem> absolute(List<TestItem> items) {
        int n = items.size();
        boolean any = false;
        for (int i = 0; i < n && !any; i++) any = isOrigin(items.get(i));
        if (!any) return items;
        Map<Long, Integer> indexOf = new HashMap<>(n * 2);
        for (int i = 0; i < n; i++) {
            TestItem it = items.get(i);
            indexOf.put(it.key(), i);
            if (it.id() != null && !it.id().isEmpty()) indexOf.putIfAbsent(PaintKeys.keyOf(it.id()), i);
        }
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            TestItem it = items.get(i);
            Integer p = null;
            if (it.parentKey() != 0L) p = indexOf.get(it.parentKey());
            if (p == null && it.parentId() != null) p = indexOf.get(PaintKeys.keyOf(it.parentId()));
            parent[i] = p == null || p == i ? -1 : p;
        }
        int[] ox = new int[n], oy = new int[n];
        boolean[] done = new boolean[n];
        List<TestItem> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            resolve(items, parent, ox, oy, done, i);
            TestItem it = items.get(i);
            int dx = ox[i], dy = oy[i];
            boolean rel = isOrigin(it);
            if (dx != 0 || dy != 0 || rel) {
                TestItem.Builder b = it.toBuilder().bounds(it.x() + dx, it.y() + dy, it.width(), it.height());
                if (rel) b.relativeOrigin(false);
                if (it.shadowShape() != null && (dx != 0 || dy != 0)) b.shadow(it.shadowBlur(), it.shadowShape().offset(dx, dy));
                if (it.shaderGradient() != null && (dx != 0 || dy != 0)) b.gradient(it.shaderGradient().offset(dx, dy));
                it = b.build();
            }
            out.add(it);
        }
        return out;
    }

    /** 親相対の列 {@code items} の項目 {@code it} の絶対位置（{@code relativeOrigin} を持つ祖先の NODE の位置を足し合わせた位置の写し）。 */
    public static TestItem absolute(List<TestItem> items, TestItem it) {
        if (it == null || items == null) return it;
        int ax = it.x(), ay = it.y();
        String pid = it.parentId();
        for (int guard = 0; pid != null && !pid.isEmpty() && guard < 64; guard++) {
            TestItem anc = byId(items, pid);
            if (anc == null) break;
            if (isOrigin(anc)) {
                ax += anc.x();
                ay += anc.y();
            }
            pid = anc.parentId();
        }
        return it.withPosition(ax, ay);
    }

    /**
     * {@link #absolute(List, TestItem)} に、描画上の平行移動 {@code offsets}（スクロールの中身の節の移動など。走査器が節の姿勢に足す量）を自分と
     * 祖先の節の分だけ足した位置（列はスクロールコンテナをスクロール 0 で組むので、画面の上の位置には平行移動が要る）。
     */
    public static TestItem absolute(List<TestItem> items, TestItem it, PaintOffsets offsets) {
        TestItem abs = absolute(items, it);
        if (abs == null || offsets == null || offsets.isEmpty()) return abs;
        float dx = 0f, dy = 0f;
        TestItem cur = it;
        for (int guard = 0; cur != null && guard < 64; guard++) {
            if (cur.type() == ElementType.NODE) {
                dx += offsets.dx(cur.id());
                dy += offsets.dy(cur.id());
            }
            String pid = cur.parentId();
            if (pid == null || pid.isEmpty()) break;
            cur = byId(items, pid);
        }
        return dx == 0f && dy == 0f ? abs : abs.withPosition(Math.round(abs.x() + dx), Math.round(abs.y() + dy));
    }

    private static boolean isOrigin(TestItem it) {
        return it.type() == ElementType.NODE && it.relativeOrigin();
    }

    private static TestItem byId(List<TestItem> items, String id) {
        for (int i = 0, n = items.size(); i < n; i++) if (id.equals(items.get(i).id())) return items.get(i);
        return null;
    }

    /** 項目 {@code i} の原点（その項目が相対で測る基準の絶対位置）を、親をたどって求める。 */
    private static void resolve(List<TestItem> items, int[] parent, int[] ox, int[] oy, boolean[] done, int i) {
        if (done[i]) return;
        int p = parent[i];
        if (p >= 0 && !done[p]) {
            // 親は木の上なので、深さの分だけ辿る（循環は親の連鎖の長さで打ち切る）
            ArrayDeque<Integer> stack = new ArrayDeque<>();
            for (int cur = p, guard = 0; cur >= 0 && !done[cur] && guard++ < items.size(); cur = parent[cur]) stack.push(cur);
            while (!stack.isEmpty()) {
                int c = stack.pop();
                int pc = parent[c];
                setOrigin(items, ox, oy, c, pc >= 0 && done[pc] ? pc : -1);
                done[c] = true;
            }
        }
        setOrigin(items, ox, oy, i, p);
        done[i] = true;
    }

    /** 項目 {@code c} の原点を、親 {@code p}（無ければ -1）の原点と、親が原点を作る NODE ならその位置から置く。 */
    private static void setOrigin(List<TestItem> items, int[] ox, int[] oy, int c, int p) {
        if (p < 0) {
            ox[c] = 0;
            oy[c] = 0;
            return;
        }
        TestItem pi = items.get(p);
        ox[c] = ox[p] + (isOrigin(pi) ? pi.x() : 0);
        oy[c] = oy[p] + (isOrigin(pi) ? pi.y() : 0);
    }
}
