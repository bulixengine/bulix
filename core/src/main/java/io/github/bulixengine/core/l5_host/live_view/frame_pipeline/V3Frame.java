package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.core.l3_layout.FormattingEngines;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l2_document.box_tree.box_types.RememberedScroll;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StackingMotion;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l1_base.stage_timing.PipelineStage;
import io.github.bulixengine.core.l1_base.stage_timing.StageProfiler;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.AnchorScroll;
import io.github.bulixengine.core.l3_layout.FragmentPipeline;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.ScrollOffsets;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.SceneAnchorFollow;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.SceneWindows;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 新経路（Engine v3）の 1 ビューの 1 フレーム（BX-196）: 凍結した変更台帳 → 箱の木（{@code BoxTreeCompiler}）→ 断片
 * （{@code FragmentLayout}）→ {@link DisplayScene}（{@link SceneEmitter}）。表示リストはビューが持たず、描画器の準備がシーンから組む（BX-233）。
 * 入口は台帳 1 本で、状態はこのビューに閉じる（プロセス共有はしない）。
 *
 * <p>{@link DisplayScene} は親相対座標・スクロール 0・unstuck で不変のため、スクロールだけの変化では {@code DisplayScene} を作り直さず
 * {@link PropertyTrees} を渡して描く。台帳の {@code SCROLL} 祖先の照合は不要になった。</p>
 */
public final class V3Frame {
    private FragmentPipeline pipeline;
    /** 段の時間の計測器（持ち主のビューのもの。BX-362C）。 */
    private StageProfiler profiler = StageProfiler.OFF;
    private SceneEmitter emitter;
    private StyleSheet sheet;
    private Map<String, String> env;
    private FontResolver fonts;
    private int width = -1, height = -1;
    private float dpr = 1f;
    /** 組み立て器とシーンを組む道具が共有する整形の文脈（全体の作り直しで作り直す）。 */
    private LayoutSession session;
    /** シーンを組んだ文書のキーフレーム（{@link SceneEmitter} と描画器の列の組み立てが同じ実体を引く）。 */
    private Map<String, io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes> keyframes = Map.of();
    private ScrollState scroll;
    private DisplayScene scene;
    /**
     * 流れの外の要素のアンカーの覚えたスクロール量（G8。計画書 §3.2「G8 の後半の設計」）。ビューの履歴で、アンカーの再計算点
     * （{@link #settleAnchors}）でだけ書き換え、台帳の {@link ChangeKind#ANCHOR} で箱の木へ入る。全体の作り直しをまたいで持ち、文書の
     * 入れ替えで捨てる。
     */
    private final Map<HtmlNode, RememberedScroll> remembered = new java.util.IdentityHashMap<>();
    /** ビューの画像の固有の画素数の口（BX-290。箱の木が置換要素の写しを作るときに引く。全体の作り直しをまたいで結び直す）。 */
    private io.github.bulixengine.core.l2_document.box_tree.box_types.ViewImages images;
    /**
     * 箱の木に写している走っている補間の重ねの文脈（BX-306。{@link StackingMotion}）。替えるときは、前の値と違う節を同じ世代の台帳の
     * {@link ChangeKind#MOTION} で箱の木へ届ける（{@link #stackingMotion}・{@link #frame} の 2 回目の組み立て）。全体の作り直しをまたいで持ち、
     * 文書の入れ替えで捨てる。
     */
    private StackingMotion stacking = StackingMotion.NONE;
    /** 次の全体の作り直しに渡す、作り直す前の要素の算出スタイル（{@link #rebuildKeepingHistory}。そのフレームだけ持つ）。 */
    private Map<HtmlNode, io.github.bulixengine.core.l2_document.css.computed_style.Style> history;
    /** シーンを組んだときの、文書の番号を読んだ回（{@link io.github.bulixengine.core.l2_document.dom.node_tree.NodeIds#readings}。確定するときに番号の空間へ返す。BX-386）。 */
    private int numbersRead;
    /** 診断: 捨てた組み立て器が解き直した節・整形し直した箱の数（{@link #restyledNodes}）。 */
    private long retiredRestyled, retiredLaidOut;

    /**
     * 1 フレームを作る。{@code ledger} はこのフレームの凍結済みの台帳（null なら全体を作り直す）。環境変数・書体・スクロールの状態の入れ物が前回と
     * 違えば、全体を作り直す。ビューポートの大きさ・装置の画素比・シートの変化は、解き方を差し替えて増分で組む（足された・消えた規則が当たる要素
     * 〔BX-370〕、候補を DPR で選ぶ画像などだけを解き直す。描く項目は新しい画素比・{@code @keyframes} で組み直す。BX-323B ②）。
     *
     * <p>シーンが前回から変わったかを返す（根が前回と同じ実体で、台帳が再スタイルとスクロールだけなら false）。表示項目の列は組まない
     * （描画器が準備でシーンから組む。BX-226）。</p>
     */
    boolean frame(Document doc, ChangeLedger ledger, int w, int h, float devicePixelRatio, Map<String, String> envNow,
                            InteractionState state, ScrollState scrollState, FontResolver fontResolver) {
        return frame(doc, ledger, w, h, devicePixelRatio, envNow, state, scrollState, fontResolver, null);
    }

    /**
     * {@link #frame} の、スタイルの解決の後・シーンを組む前に走っている補間の重ねの文脈を引く版（BX-306）。{@code motion} はこのフレームの
     * スタイルの解決が始めた補間を引き取ってから、フレームの時刻の重ねの文脈を答える（null か、null を答えれば前の値のまま）。前の値と違えば、違う節だけを
     * 箱の木で作り直してから（スタイルは解き直さない）シーンを組む。補間が終わった節は、ビューがフレームの初めに台帳で届ける
     * （{@link #stackingMotion}）。
     */
    public boolean frame(Document doc, ChangeLedger ledger, int w, int h, float devicePixelRatio, Map<String, String> envNow,
                  InteractionState state, ScrollState scrollState, FontResolver fontResolver,
                  java.util.function.Supplier<StackingMotion> motion) {
        boolean rebuild = pipeline == null || !Objects.equals(envNow == null ? Map.of() : envNow, env)
                || fontResolver != fonts || scrollState != scroll;
        boolean rescaled = !rebuild && Float.compare(devicePixelRatio, dpr) != 0;
        boolean resized = !rebuild && (w != width || h != height || rescaled);
        if (resized || !rebuild && doc.sheet != sheet) {
            width = w;
            height = h;
            sheet = doc.sheet;
            pipeline.restyleWith(new StyleSource(doc.sheet, state, env, w, h, fonts));
        }
        // 描く項目が @keyframes（中身が同じなら前の表のまま）と画素比（SVG の画素数・image-set() の候補）を読む: 層の描く項目を組み直す。箱と断片は使い回す
        Map<String, io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes> frames = doc.sheet != null ? doc.sheet.keyframes : Map.of();
        boolean moved = !rebuild && !frames.equals(keyframes);
        if (moved) keyframes = frames;
        if (rescaled) dpr = devicePixelRatio;
        if (rescaled || moved) newEmitter(w, h);
        StyleSource fresh = null;
        if (rebuild) {
            width = w;
            height = h;
            sheet = doc.sheet;
            env = envNow == null ? Map.of() : Map.copyOf(envNow);
            fonts = fontResolver;
            scroll = scrollState;
            dpr = devicePixelRatio;
            session = FormattingEngines.session(fontResolver);
            fresh = new StyleSource(doc.sheet, state, env, w, h, fontResolver);
            fresh.history(history);
            history = null;
            retire();
            pipeline = new FragmentPipeline(fresh, session).profiler(profiler);
            pipeline.compiler().remembered(remembered);
            pipeline.compiler().stackingMotion(stacking);
            pipeline.compiler().images(images);
            keyframes = frames;
            newEmitter(w, h);
            ledger = null;
        }
        LayoutFragment frag = pipeline.frame(doc.root, ledger, w, h);
        StackingMotion next = motion != null ? motion.get() : null;
        if (next != null && !next.equals(stacking)) { // このフレームのスタイルの変化が補間を始めた・止めた節（BX-306）: 箱だけを作り直す
            ChangeLedger recalc = new ChangeLedger();
            stacking.forEachDifference(next, n -> recalc.append(n, ChangeKind.MOTION));
            stacking = next;
            pipeline.compiler().stackingMotion(next);
            recalc.freeze();
            frag = pipeline.frame(doc.root, recalc, w, h);
        }
        if (fresh != null) fresh.history(null);
        SceneLayer prevRoot = scene != null ? scene.root : null;
        long t0 = profiler.begin(PipelineStage.PAINT_TREE);
        scene = emitter.emit(frag, pipeline.boxRoot(), w, h, scroll != null ? scroll.offsets() : null);
        profiler.end(PipelineStage.PAINT_TREE, t0);
        settleAnchors(doc, w, h);
        numbersRead = doc.root.nodeIds().readings();
        return ledger == null || resized || scene.root != prevRoot || !onlyRestyleOrScroll(ledger);
    }

    /** ビューポートのスクロールバーを描くか（{@link io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene#viewportScrollbars}。BX-356）。 */
    /** 診断: {@code node} に掛かる規則（まだ組んでいなければ null。{@code Inspector}。BX-362C）。 */
    public io.github.bulixengine.core.l2_document.css.stylesheet.MatchedRules matchedRules(HtmlNode node) {
        return pipeline != null ? pipeline.styles().matchedRules(node) : null;
    }

    /** 段の時間を {@code p} へ記録する（ビューが作ったときに 1 度）。 */
    public void profiler(StageProfiler p) {
        this.profiler = java.util.Objects.requireNonNull(p);
        if (pipeline != null) pipeline.profiler(p);
    }

    private boolean viewportScrollbars = true;

    /** ビューポートのスクロールバーを描くかを決める（次にシーンを組むフレームから効く）。 */
    public void viewportScrollbars(boolean on) {
        viewportScrollbars = on;
        if (emitter != null) emitter.viewportScrollbars(on);
    }

    /** シーンを組む道具を、今のキーフレームと画素比で作り直す（前のシーンの層を使い回さない）。 */
    private void newEmitter(int w, int h) {
        emitter = new SceneEmitter(session);
        emitter.viewportScrollbars(viewportScrollbars);
        io.github.bulixengine.core.l4_paint.box_painting.LayerOps layerOps = new io.github.bulixengine.core.l4_paint.box_painting.LayerOps(w, h, keyframes);
        layerOps.setDevicePixelRatio(dpr);
        emitter.opsSource(layerOps);
    }

    /**
     * 走っている補間の重ねの文脈を {@code next} にする（BX-306。フレームの初め、台帳 {@code ledger} を凍結する前に呼ぶ）。前の値と違う節
     * （時刻が進んで補間が終わった・止まった節）を {@link ChangeKind#MOTION} で台帳へ足すので、その世代の組み立てが箱を作り直す。
     */
    public void stackingMotion(StackingMotion next, ChangeLedger ledger) {
        if (next == null || next.equals(stacking)) return;
        stacking.forEachDifference(next, n -> ledger.append(n, ChangeKind.MOTION));
        stacking = next;
        if (pipeline != null) pipeline.compiler().stackingMotion(next);
    }

    /**
     * アンカーの再計算点（G8。CSS Anchor Positioning 1 §3.3・§6.5）。
     */
    private void settleAnchors(Document doc, int w, int h) {
        if (remembered.isEmpty() && !SceneAnchorFollow.any(scene)) return;
        List<SceneLayer> nodes = new java.util.ArrayList<>();
        SceneAnchorFollow.collect(scene, nodes);
        Map<HtmlNode, RememberedScroll> keep = new java.util.IdentityHashMap<>();
        ChangeLedger recalc = null;
        for (SceneLayer n : nodes) {
            HtmlNode el = n.node();
            if (el == null || el.isPseudoNode()) continue;
            AnchorScroll a = n.follow();
            RememberedScroll known = remembered.get(el);
            RememberedScroll now = SceneAnchorFollow.snapshot(a, scroll);
            boolean point = known == null ? !now.zero() : SceneAnchorFollow.needsRecalculation(a, scroll);
            keep.put(el, point || known == null ? now : known);
            if (point) {
                if (recalc == null) recalc = new ChangeLedger();
                recalc.append(el, ChangeKind.ANCHOR);
            }
        }
        // 窓の外の組んでいないチャンクの中の箱（BX-271）: 層が無いので集まらないが、文書にあって組んだ層に無い要素は覚えた量を持ち続ける
        // （窓に入ったフレームで再計算点を判定する。外した量を覚え直すと、窓へ入るたびに再計算点になる）
        if (SceneWindows.hasUnbuilt(scene)) {
            for (Map.Entry<HtmlNode, RememberedScroll> e : remembered.entrySet()) {
                HtmlNode el = e.getKey();
                if (!keep.containsKey(el) && !scene.contains(el.nodeId())) keep.put(el, e.getValue());
            }
        }
        remembered.clear();
        remembered.putAll(keep);
        if (recalc == null) return;
        recalc.freeze();
        long t0 = profiler.begin(PipelineStage.PAINT_TREE);
        LayoutFragment frag = pipeline.frame(doc.root, recalc, w, h);
        scene = emitter.emit(frag, pipeline.boxRoot(), w, h, scroll != null ? scroll.offsets() : null);
        profiler.end(PipelineStage.PAINT_TREE, t0);
    }

    /**
     * 要素 {@code root} の部分木だけを、ビューポート {@code w}×{@code h} の根として一から組んで描く（{@code FrameRender#subtree}）。
     */
    void subtree(HtmlNode root, StyleSheet sheet, int w, int h, ScrollState scrollState, FontResolver fontResolver) {
        width = w;
        height = h;
        this.sheet = sheet;
        scroll = scrollState;
        fonts = fontResolver;
        session = FormattingEngines.session(fontResolver);
        retire();
        pipeline = new FragmentPipeline(new StyleSource(sheet, new InteractionState(), Map.of(), w, h, fontResolver), session).profiler(profiler);
        pipeline.compiler().images(images);
        remembered.clear();
        keyframes = sheet != null ? sheet.keyframes : Map.of();
        dpr = 1f; // 部分木の組み立ては装置の画素比を指定しない（一時アダプタの既定）
        newEmitter(w, h);
        LayoutFragment frag = pipeline.frameSubtree(root, w, h);
        this.scene = emitter.emit(frag, pipeline.boxRoot(), w, h, scroll != null ? scroll.offsets() : null);
    }

    /** 画像の固有の画素数と SVG の文書を答える口を結ぶ（BX-290・BX-323B。答えが変わった要素は、ビューが台帳の {@link ChangeKind#REPLACED} で知らせる）。 */
    public void images(io.github.bulixengine.core.l2_document.box_tree.box_types.ViewImages images) {
        this.images = images;
        if (pipeline != null) pipeline.compiler().images(images);
    }

    /**
     * 台帳を凍結する前の準備: DOM の変更を規則の範囲（兄弟・祖先・{@code :has()}）へ広げる無効化セットを引くシートを結ぶ。{@code :has()} の
     * 持ち主になり得る祖先は、箱の木が台帳の節から解き直す（{@code NonLocalReach}。BX-262 ⑩）。
     */
    public void beforeFreeze(InteractionState state, StyleSheet sheet) {
        state.bindStyleSheet(sheet);
    }

    private static boolean onlyRestyleOrScroll(ChangeLedger ledger) {
        if (ledger.frozenOverflow()) return false;
        for (int i = 0, n = ledger.frozenSize(); i < n; i++) {
            if (!ledger.frozenIs(i, ChangeKind.STYLE) && !ledger.frozenIs(i, ChangeKind.STYLE_SUBTREE) && !ledger.frozenIs(i, ChangeKind.SCROLL)) return false;
            if (ledger.frozenNode(i) == null && ledger.frozenIs(i, ChangeKind.STYLE)) return false;
        }
        return true;
    }

    /** ビューが最後に描く絵の版を進めたときの、全ての節のスクロール位置（{@link #takeScrollChange}）。 */
    private ScrollOffsets scrollPainted = ScrollOffsets.EMPTY;

    /**
     * 前に呼んだときから、シーン内のスクロールコンテナの位置が変わったか（スクロールしない要素の値は描画に効かない）。今の位置を覚える
     * （BX-226。ビューが描く絵の版を進めるかを決める）。
     */
    public boolean takeScrollChange(ScrollState state) {
        if (state == null || scene == null) return false;
        ScrollOffsets now = state.offsets();
        if (now == scrollPainted) return false; // 量が変わっていなければ同じ写し
        boolean[] changed = {false};
        now.changedSince(scrollPainted, n -> {
            if (changed[0] || n == null) return;
            SceneLayer l = scene.scrollerOf(n.paintHandle(), n);
            if (l != null && l.isScrollContainer()) changed[0] = true;
        });
        scrollPainted = now;
        return changed[0];
    }

    /** スクロール量の変化でシーンを組み直すか（アンカーが追従する・覚えたスクロール量がある。{@link #settleAnchors} が見る条件）。 */
    public boolean followsScroll() {
        return scene != null && (!remembered.isEmpty() || SceneAnchorFollow.any(scene));
    }

    /**
     * 今のスクロール量 {@code state} で、シーンのスクロールの窓のどれかが帯の半分より動いたか（BX-271。{@link SceneWindows#stale}）。真なら
     * スクロールだけのフレームでもシーンを組み直す（新しく窓に入ったチャンクだけを組む）。
     */
    public boolean windowMoved(ScrollState state) {
        return scene != null && state != null && SceneWindows.stale(scene, state.offsets());
    }

    /** シーンを組んだ文書のキーフレーム（描画器が列を組むときに引く。{@link SceneEmitter} と同じ実体）。 */
    public Map<String, io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes> keyframes() {
        return keyframes;
    }

    /** シーンを組んだ装置の画素比。 */
    public float devicePixelRatio() {
        return dpr;
    }

    /** 覚えたスクロール量の表（G8）。 */
    Map<HtmlNode, RememberedScroll> remembered() {
        return java.util.Collections.unmodifiableMap(remembered);
    }

    /** 直近のフレームの描画シーン（まだ無ければ null）。 */
    public DisplayScene scene() {
        return scene;
    }

    /** 直近のシーンが確定した（BX-386）: 載せなくなった節の番号を、文書 {@code root} の空間が再利用に回す。 */
    public void committed(HtmlNode root) {
        if (scene != null) root.nodeIds().committed(numbersRead);
    }

    /** 直近のシーンがあるか。 */
    public boolean hasScene() {
        return scene != null;
    }

    /** 直近のフレームに対する動的状態（スクロール位置・ビューポート寸法。シーンが無ければ null）。 */
    PropertyTrees propertyTrees(ScrollState currentScroll) {
        return scene != null ? PropertyTrees.of((currentScroll != null ? currentScroll : scroll).offsets(), width, height) : null;
    }

    /** シーン生成器（テストが再利用数を読む。まだ無ければ null）。 */
    SceneEmitter emitter() {
        return emitter;
    }

    /** 要素 {@code node} の算出スタイル（CSSOM の {@code getComputedStyle}）。 */
    public io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle styleOf(HtmlNode node) {
        io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode b = boxOf(node);
        return b != null && b.kind != io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind.TEXT ? new io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle(b.style) : null;
    }

    /** 直近のフレームの箱の木の根（まだ組んでいなければ null）。 */
    public io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode boxRoot() {
        return pipeline != null ? pipeline.boxRoot() : null;
    }

    /**
     * 直近のフレームの節 {@code node} の箱（無ければ null）。箱の子は DOM の子と 1 対 1 なので、根から節までの子の位置だけで下りる（費用は木の
     * 深さで、文書の大きさに比例しない）。
     */
    public io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode boxOf(HtmlNode node) {
        io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode b = pipeline != null ? pipeline.boxRoot() : null;
        if (b == null || node == null) return null;
        java.util.ArrayDeque<HtmlNode> path = new java.util.ArrayDeque<>();
        for (HtmlNode cur = node; cur != null && cur != b.node; cur = cur.parent()) path.push(cur);
        HtmlNode parent = b.node;
        for (HtmlNode cur : path) {
            int i = parent == null ? -1 : cur.indexInParent(); // cur.parent == parent。子の並びが保つ位置（O(1)）
            if (i < 0 || i >= b.children.size()) return null;
            b = b.children.get(i);
            parent = cur;
        }
        return b.node == node ? b : null;
    }

    /**
     * 背景かマスクが画像の URL を引く要素（疑似要素と、{@code content}・マーカーの画像なら持ち主。BX-345 ㉓）と、inline の SVG の要素のマスクの層が文書の外の
     * 画像を引く {@code svg} を {@code out} へ渡す（画像が届いたら箱を作り直して固有の大きさと画像を写し直す。BX-323B。
     * {@link io.github.bulixengine.core.l2_document.box_tree.box_node.LayerImages#referencesImages}・{@link io.github.bulixengine.core.l2_document.svg.SvgSnapshot#referencesImages}）。
     * 文書の中の参照先の {@code <mask>} の中の要素のマスクの層が文書の外の画像を引くなら、その参照先も渡す（参照の表が写し直して参照する要素を
     * 作り直す）。箱の木を 1 度たどる。
     */
    public void imageLayerElements(java.util.function.Consumer<HtmlNode> out) {
        io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode root = pipeline != null ? pipeline.boxRoot() : null;
        if (root == null) return;
        java.util.ArrayDeque<io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode> stack = new java.util.ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode b = stack.pop();
            if (b.node != null && b.node.nodeType == io.github.bulixengine.core.l2_document.dom.dom_types.NodeType.ELEMENT
                    && (io.github.bulixengine.core.l2_document.box_tree.box_node.LayerImages.referencesImages(b)
                    || b.values.svg() != null && b.values.svg().referencesImages())) {
                out.accept(b.node);
            }
            for (int i = 0, n = b.flow.size(); i < n; i++) stack.push(b.flow.get(i));
            if (b.outsideMarker() != null) stack.push(b.outsideMarker());
        }
        pipeline.compiler().referenceImageTargets(out); // 参照先の <mask> の中の要素のマスクの層の画像
    }

    /** 前回の木と記憶を捨てて次のフレームで全体を作る（トランジションの履歴と覚えたスクロール量は引き継ぐ）。 */
    public void rebuildKeepingHistory() {
        Map<HtmlNode, io.github.bulixengine.core.l2_document.css.computed_style.Style> before = pipeline != null && pipeline.boxRoot() != null
                ? io.github.bulixengine.core.l2_document.box_tree.BoxTreeCompiler.elementStyles(pipeline.boxRoot()) : null;
        Map<HtmlNode, RememberedScroll> keepScroll = new java.util.IdentityHashMap<>(remembered);
        StackingMotion keepStacking = stacking;
        reset();
        history = before;
        remembered.putAll(keepScroll);
        stacking = keepStacking;
    }

    /** 部分木 {@code subtree} が文書から外れた: 中の箱の覚えたスクロール量を忘れる（戻した箱は、置き直した所から追従する）。 */
    public void removed(HtmlNode subtree) {
        if (!remembered.isEmpty()) remembered.keySet().removeIf(subtree::contains);
    }

    /** 文書を入れ替えた（前回の木を捨てて次のフレームで全体を作る）。 */
    void reset() {
        history = null;
        remembered.clear();
        stacking = StackingMotion.NONE;
        retire();
        pipeline = null;
        scene = null;
    }

    /** 組み立て器を捨てる前に、診断の累計（{@link #restyledNodes}・{@link #laidOutBoxes}）へ足す。 */
    private void retire() {
        if (pipeline == null) return;
        retiredRestyled += pipeline.restyledNodes();
        retiredLaidOut += pipeline.laidOutBoxes();
    }

    /** 診断: このビューが解き直した節の累計（捨てた組み立て器の分を含む。計測が 1 フレームの差を取る）。 */
    public long restyledNodes() {
        return retiredRestyled + (pipeline != null ? pipeline.restyledNodes() : 0);
    }

    /** 診断: このビューが整形し直した箱の累計（捨てた組み立て器の分を含む）。 */
    public long laidOutBoxes() {
        return retiredLaidOut + (pipeline != null ? pipeline.laidOutBoxes() : 0);
    }
}
