package io.github.bulixengine.core.l5_host.live_view;

import io.github.bulixengine.core.l2_document.dom.tree_observers.LayoutObservers;
import io.github.bulixengine.core.l2_document.dom.resource_loading.ResourceLoads;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentScripts;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l1_base.stage_timing.StageProfiler;

import io.github.bulixengine.core.l2_document.dom.BoundValues;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.ReactiveDomBinder;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.ExcludedNodes;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.SceneSource;
import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l4_paint.image_resources.AskedImages;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneMedia;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneQuery;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneVideo;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.CommittedFrame;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.V3Frame;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.BoxLayoutQuery;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.DomEdits;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.Scene3DWorlds;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.ViewNodes;
import io.github.bulixengine.core.l5_host.live_view.pointer_state.InputSessionState;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.SmoothScrolls;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.UiTimers;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minecraft に依存しない 1 つの「生きた画面」の核（BX-247A。計画書 §3.6）: 文書を持ち、フレームを組む。
 *
 * <p>持ち物は 2 つに分かれる（BX-382）。文書の間だけ要る状態（DOM・変更台帳・箱の木とレイアウトの記憶・シーン・スクロール・補間・タイマー・3D の世界・
 * 入力の途中経過）は {@link LiveDocument} 1 つにまとめ、文書が替わる・ビューを閉じるときに丸ごと入れ替える。ここの欄に置くのは、文書が替わっても続く
 * 設定（{@link ViewSettings} と、ビューポートの大きさ・組み立ての環境）と数えだけ。</p>
 *
 * <p>ホストはこれを継がずに持ち、事情（描画キューへの通知・フォント・時刻・インラインのアクション）は {@link ViewHost} で
 * 差し込む。ホストの状態（Minecraft のサーバー同期・HUD・窓）はホストの側に置く。役割の部品: 3D のワールドは {@link Scene3DWorlds}、DOM の
 * 変更の写しと直接の書き込みは {@link DomEdits}、入力のジェスチャの途中経過は {@link InputSessionState}（入力の処理は {@code UiInput} の系）。</p>
 */
public final class EngineView implements AutoCloseable, ViewNodes {
    private final ViewSettings settings;
    private final ViewHost host;
    /** 今の文書と、その文書の間だけ要る状態（文書が無ければ空のもの）。論理の側が丸ごと入れ替え、描画の側はここから確定したフレームを読む。 */
    private volatile LiveDocument live;
    /** 描く絵が変わり得た回数（シーンを組み直した・スクロール量が変わった・利用者の平行移動が変わった。ホストが描くかを決める）。 */
    private volatile int paintVersion;
    /** 確定したフレームの数（{@link #commitFrame} の番号。論理の側だけが書く）と、入れた文書の数（次の文書の世代の元。BX-362）。 */
    private long committedFrames, documents;
    private int rootW = 854;
    private int rootH = 480;
    /** 1 CSS px あたりのデバイスピクセル（{@code @media (resolution)} が見る値）。 */
    private float devicePixelRatio = 1.0f;
    private final Map<String, String> env = new ConcurrentHashMap<>();
    /** 診断: スクロールだけの更新をシーンを組み直さずに済ませた回数・アンカーの追従のために組み直した回数・何もせずに返したフレームの数（BX-245B）。 */
    private long scrollTranslatedFrames, scrollFallbackFrames, idleFrames;
    /** 診断: 前の文書までに解き直した節と整形し直した箱の数（{@link #restyledNodes}・{@link #laidOutBoxes}）。 */
    private long pastRestyled, pastLaidOut;
    /** 直前の全レイアウト（シーンの生成まで）にかかった時間と、それを終えた時刻（ナノ秒）。 */
    long lastLayoutCostNanos = 0L;
    long lastLayoutFinishedNanos = 0L;

    /** {@link #flushInvalidation} の中か（フレームの外の組み立てが始めた補間は保留の開始。{@link #buildFrame}）。 */
    private boolean framing;
    /**
     * スタイルの解決の後・シーンを組む前に、組み立ての時刻（{@link InteractionState#animationTimeMs}。再スタイルで動かすプロパティと同じく、
     * そのフレームの補間を始めた時刻）の走っている補間の重ねの文脈を答える口（BX-306。{@link V3Frame#frame}。フレームごとに作らない）。下書きを
     * 含む今の表を読むので、その組み立てが始めた補間も入る（始まった時刻の集合は時刻に依らない）。フレームの初め（台帳の凍結の前）にも呼び、
     * 時刻が進んで止まった・終わった補間の節を台帳で届ける（{@link #flushInvalidation}）。
     */
    private final java.util.function.Supplier<io.github.bulixengine.core.l2_document.box_tree.box_inputs.StackingMotion> stackingSource = () -> {
        LiveDocument d = live;
        return d.motion.stacking(d.interaction.animator().table(), d.interaction.animationTimeMs());
    };
    /**
     * このビューの論理のスレッド（ホストが結ぶ。{@link #logicLoop}）。CSSOM の問いがその上から来たかを見分ける（BX-352）。無ければ呼び手が
     * 論理のスレッド（ビューを直に動かすテスト・道具）。
     */
    private LogicLoop logic;
    /** CSSOM の問いの前に組んだ最中か（観測者へは知らせず、次のフレームに回す。BX-352）。 */
    private boolean answering;

    /** ホストのフックの無いビュー（スタンドアロンのテスト・道具）。 */
    public EngineView(String sessionId) {
        this(sessionId, ViewHost.NONE);
    }

    public EngineView(String sessionId, ViewHost host) {
        this.settings = new ViewSettings(sessionId, host);
        this.host = host;
        this.live = new LiveDocument(settings, this, null, 0);
    }

    /** このビューの段の時間の計測器。 */
    public StageProfiler profiler() { return settings.profiler; }

    /** 段の時間を {@code p} へ記録する（複数のビューを 1 つの表で見るホストが同じ実体を渡す。作ってすぐ、論理の側から）。 */
    public void useProfiler(StageProfiler p) {
        settings.profiler = Objects.requireNonNull(p, "profiler");
        live.v3.profiler(p);
    }

    // 持ち物の読み口。文書の間だけ要る物（3D の世界・DOM を書く口・タイマー・入力の途中経過・対話状態・スクロール量・フレームの組み立て）は今の文書の
    // 物を返すので、文書をまたいで持ち続けない
    public ViewHost host() { return host; }
    public Clock clock() { return settings.clock; }
    public Map<String, String> env() { return env; }
    public Scene3DWorlds scene3d() { return live.scene3d; }
    public DomEdits edits() { return live.edits; }
    public UiTimers timers() { return live.timers; }
    public InputSessionState inputState() { return live.input; }
    public InteractionState interactionState() { return live.interaction; }
    public ScrollState scrollState() { return live.scroll; }
    public SmoothScrolls smoothScrolls() { return live.smooth; }
    /** 今の文書の 1 フレームの組み立て（箱の木 → 断片木 → シーン）。 */
    public V3Frame v3() { return live.v3; }
    /** 補間の表の描画の側のチャネルの曲線の数（診断・テスト用）。 */
    public int motionCurveCount() { return live.interaction.motionTable().channelCount(); }

    /** ビューが見えるか（{@link #setVisible}）。 */
    public boolean visible() { return settings.visible; }

    /** ビューが見えるかを替え、変わったら今の文書へ {@code visibilitychange} を送る（Page Visibility。BX-376）。 */
    public void setVisible(boolean visible) {
        if (settings.visible == visible) return;
        settings.visible = visible;
        HtmlDocument dom = live.dom();
        if (dom != null) dom.visibilityChanged();
    }

    /**
     * このビューの時計を差し替える（間引き・アニメーション・タイマー。テストは {@link Clock.Manual} を渡して実時間を待たない）。待っている
     * タイマーは残りの待ち時間を保ち、別の時計の時刻は比べられないので直前のレイアウトの記録は捨てる。null は実時計。
     */
    public void clock(Clock c) {
        double before = settings.clock.now();
        settings.clock = c != null ? c : Clock.SYSTEM;
        live.timers.shiftClock(settings.clock.now() - before);
        lastLayoutCostNanos = lastLayoutFinishedNanos = 0L;
    }

    /** アニメーションを進める時刻（ms。ホストが握っていればその時刻、無ければビューの時計）。 */
    public double nowMs() { return host.nowMs(settings.clock); }

    /** 時刻 {@code nowMs} でまだ動いている補間（遷移・キーフレーム）があるか（ホストが次のフレームを描くかを決める）。 */
    public boolean hasActiveAnimation(double nowMs) { return live.interaction.motionTable().channelsActiveAt(nowMs); }

    // ------------------------------------------------------------------
    // シーンと描画の値
    // ------------------------------------------------------------------

    /** 直近のフレームの不変描画シーン（まだ無ければ null）。 */
    public DisplayScene scene() { return live.v3.scene(); }

    /**
     * 直近のフレームの property tree（スクロール位置・ビューポート寸法と、ビューの時刻の動いている錨の曲線・利用者の平行移動。シーンが無ければ null）。
     * 動いている錨の曲線は公開した補間の表から引く（BX-329 ⑦。補間はスタイルの解決の段が始め、組み立てを終えたときに公開する）。動いている節が
     * 無いフレームは、量が変わるまで同じ値を返す。
     */
    public PropertyTrees propertyTrees() {
        LiveDocument d = live;
        DisplayScene s = d.v3.scene();
        if (s == null) return null;
        double now = nowMs();
        // スクロール量は描画へ渡す不変の写し（BX-248A。量が変わったときだけ作り直される）
        return d.trees.of(s, d.scroll.offsets(), d.smooth.curves(), rootW, rootH, d.motion.frame(d.interaction.motionTable(), s.root, now), d.offsets, now);
    }

    /**
     * ビューのフレームの値（BX-224）: 直近のシーンと動的な値・描画上の平行移動・ホストの重ね描き {@code overlays}（無ければ null）・
     * 描かない節 {@code exclude}（無ければ null）を、時刻 {@code nowMs} の 1 フレームにまとめる。
     *
     * <p>論理と描画の境界（BX-248A）: これが描画の側へ渡す唯一の値で、中身は全て不変（シーン・property tree・平行移動の表・3D の写し・重ね描き）。
     * 組むたびに新しい値で、前のフレームと照らさない（BX-273 で、前の組と 7 欄を比べて使い回す {@code paintSource} を消した）。論理の側の口で、
     * 論理の側はこの前に済ませておく（{@link #flushInvalidation}。MOD はセッションの {@code prepareFrame}）。</p>
     */
    public RenderFrame renderFrame(DrawOps overlays, ExcludedNodes exclude, double nowMs) {
        RenderFrame f = renderFrame((OverlayOps) null, exclude, nowMs, 0L);
        return overlays == null ? f : f.withOverlays(overlays);
    }

    private RenderFrame renderFrame(OverlayOps overlays, ExcludedNodes exclude, double nowMs, long number) {
        LiveDocument d = live;
        DisplayScene s = d.v3.scene();
        SceneSource source = s == null ? null
                : new SceneSource(s, propertyTrees(), d.v3.keyframes(), d.v3.devicePixelRatio(), d.scene3d.snapshots(s)); // 3D は変わったワールドだけ写し直す
        return RenderFrame.compose(overlays, d.offsets, source, exclude, nowMs, number, d.generation);
    }

    /**
     * フレームを組んで（重ね描き {@code overlays} は無ければ null）確定し、このビューの欄 1 つで公開する（BX-273。§3.5c ①。描画の側は {@link #committedFrame} を読むだけ）。論理の側の口。
     * 確定したフレームは確定の順の番号（1 から）と組んだ文書の世代を持つ（BX-362。公開の {@code FrameSnapshot}）。
     */
    public RenderFrame commitFrame(OverlayOps overlays, ExcludedNodes exclude, double nowMs) {
        RenderFrame f = renderFrame(overlays, exclude, nowMs, ++committedFrames);
        live.committed.commit(f);
        if (live.root() != null) live.v3.committed(live.root());
        return f;
    }

    /** 今の文書の世代（文書を入れるたびに 1 つ進む。最初の文書が 1。文書が無ければ 0）。論理の側の値（BX-362）。 */
    public long documentGeneration() { return live.generation; }

    /** 確定したフレームの数（最後に確定したフレームの番号。論理の側。BX-362C）。 */
    public long committedFrames() { return committedFrames; }

    /** 最後に確定したフレーム（まだ無ければ null）。どのスレッドからでも読める（BX-273）。 */
    public RenderFrame committedFrame() { return live.committed.frame(); }

    /** 今の文書の、最後に確定したフレームの欄（外へ渡す写しもここに置く。BX-382）。どのスレッドからでも読める。 */
    public CommittedFrame committed() { return live.committed; }

    /**
     * 描画の側が描いたフレーム {@code f}（描く時刻の値 {@link RenderFrame#at}）を知らせる。描くスレッドの口（BX-329 ⑥）。描く間に文書が替わった・閉じたなら
     * 覚えない（当たり判定が前の文書を読まない。BX-382）。
     */
    public void noteDrawn(RenderFrame f) {
        LiveDocument d = live;
        if (f.document() != d.generation) return;
        RenderFrame was = d.drawn;
        d.drawn = f.retain() ? f : null; // 次に描くまで、当たり判定が読む
        if (was != null) was.release();
    }

    /** 最後に描いたフレーム（描くホストが知らせていなければ確定したフレーム。どちらも無ければ null）。どのスレッドからでも読める（BX-329 ⑥）。 */
    public RenderFrame drawnFrame() {
        LiveDocument d = live;
        RenderFrame f = d.drawn;
        return f != null ? f : d.committed.frame();
    }

    /** シーンにある動画（ホストのメディアの管理が毎ティック読む。層の命令から読む。BX-226）。読むだけ（BX-248A）。 */
    public List<SceneVideo> videos() {
        return SceneMedia.videos(live.v3.scene());
    }

    /** 利用者の描画上の平行移動（{@link #setPaintOffset}。不変の表）。シーンの位置に変形とともに足す。 */
    public PaintOffsets paintOffsets() { return live.offsets; }

    /** 描く絵が変わり得た回数。ホストは前と同じなら描かなくてよい。 */
    public int paintVersion() { return paintVersion; }

    /** 要素を描画の上だけで平行移動する（レイアウトもシーンも変えない。移動量は {@link PaintOffsets} に記録する）。 */
    public void setPaintOffset(String elementId, float dx, float dy) {
        LiveDocument d = live;
        PaintOffsets o = d.offsets;
        boolean moved = o.dx(elementId) != dx || o.dy(elementId) != dy; // 新しく (0, 0) で載せるだけなら絵は変わらない（カリングだけ切る）
        d.offsets = o.with(elementId, dx, dy);
        if (moved) { paintVersion++; host.invalidated(); } // 確定したフレームだけを描くホストに次のフレームを頼む（BX-274B）
    }

    public void clearPaintOffset(String elementId) {
        LiveDocument d = live;
        PaintOffsets o = d.offsets;
        boolean moved = o.dx(elementId) != 0f || o.dy(elementId) != 0f;
        d.offsets = o.without(elementId);
        if (moved) { paintVersion++; host.invalidated(); }
    }

    // ------------------------------------------------------------------
    // 問い合わせ
    // ------------------------------------------------------------------


    /**
     * レイアウトが {@code <img>} の固有の大きさを引く画像の読み方（BX-290。既定は {@link ImageProvider#standard()}: {@code data:} とクラスパスの
     * 頭を読む）。ホストが描画と同じ読み方（取得つきの {@link ImageProvider.Web}・基準のディレクトリ）を渡す。差し替えたら画像の要素を組み直す。
     */
    public void imageProvider(ImageProvider provider) {
        settings.images = provider != null ? provider : ImageProvider.standard();
        imagesArrived();
    }

    public ImageProvider images() { return settings.images; }

    /**
     * 今の文書が使う画像を数え直し、使い終えたものをホストへ知らせる（ホストが知らせを受けないなら何もしない。BX-404）。フレームを確定した後に呼ぶ: 描く側が次に
     * 読むフレームは、もうその画像を使わない。
     */
    public void tellUnusedImages() {
        AskedImages asked = settings.images.asked();
        if (asked == null) return;
        HtmlDocument dom = live.dom();
        if (settings.uses == null) settings.uses = new ImageUses();
        settings.uses.settle(live.v3.boxRoot(), dom != null ? ResourceLoads.ifUsed(dom) : null, asked);
    }

    /**
     * 画像の取得と復号が済んだ（BX-290・決定 BZ）: 画像の要素と、背景かマスクが画像を引く要素（BX-323B）を台帳の {@link ChangeKind#REPLACED} で
     * 知らせ、箱の木がその要素の固有の大きさを引き直す（スタイルは解き直さない）。取得の済んだ回ごとに 1 度呼ぶ（文書の要素と箱の木を 1 度
     * たどる。フレームごとには呼ばない）。
     */
    public void imagesArrived() {
        LiveDocument d = live;
        HtmlNode root = d.root();
        if (root == null) return;
        ChangeLedger ledger = d.interaction.changeLedger();
        java.util.ArrayDeque<HtmlNode> stack = new java.util.ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            HtmlNode n = stack.pop();
            if (n.nodeType == io.github.bulixengine.core.l2_document.dom.dom_types.NodeType.ELEMENT
                    && (n.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.IMG)
                    || (n.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.VIDEO) && n.hasAttribute("poster")))) {
                ledger.append(n, ChangeKind.REPLACED);
            }
            for (HtmlNode c : n.children()) stack.push(c);
        }
        d.v3.imageLayerElements(n -> ledger.append(n, ChangeKind.REPLACED));
        d.imagesReasked = true;
    }

    /**
     * 直近のフレームの不変描画シーンと動的状態から {@link SceneHitTest.Context} を組み立てる。動く箱は描いた時刻の姿勢で当てる
     * （{@link #hitTrees}。BX-329 ⑥）。
     */
    public SceneHitTest.Context hitTestContext() {
        LiveDocument d = live;
        return d.hits.context(hitTrees(), d.offsets.isEmpty(), d.document, d.scene3d.shown());
    }

    /**
     * 当たり判定の木（決定 DN。BX-329 ⑥）: 描いたフレームが今のシーン・スクロール量・利用者の平行移動のままなら、その木（描いた時刻の変形）。
     * 論理の側が先へ進んだ（組み直した・スクロールした・動かした）ら、まだ描いていない今の木。描画の側は確定したフレームを自分の時刻で描き進める
     * ので（BX-287）、論理の側の時刻で当てると、見えている位置と当たる位置がずれる。
     */
    private PropertyTrees hitTrees() {
        LiveDocument d = live;
        PropertyTrees now = propertyTrees();
        RenderFrame f = d.drawn;
        if (now == null || f == null || f.scene() == null) return now;
        PropertyTrees shown = f.scene().properties();
        return f.scene().scene() == d.v3.scene() && shown.scroll.isOf(now.scroll) && f.offsets() == d.offsets ? shown : now;
    }

    public SceneHit hitTest(double pixelX, double pixelY) {
        return SceneHitTest.hitTest(scene(), hitTestContext(), pixelX, pixelY);
    }

    /** 点が対話要素の上にあるか（ゲーム側が、クリックを UI に渡すか自分で処理するかを決めるのに使う）。 */
    public boolean isPointerOverUi(double pixelX, double pixelY) {
        return SceneHitTest.isPointerOverUi(scene(), hitTestContext(), pixelX, pixelY);
    }

    /** 点の下にあるスクロール可能なコンテナを手前から順に返す。 */
    public List<SceneHit> scrollContainersAt(double pixelX, double pixelY) {
        return SceneHitTest.scrollContainersAt(scene(), hitTestContext(), pixelX, pixelY);
    }

    /** 点を要素 {@code target} の座標で見たもの（要素の外の点も。絵に出ていなければ null）。 */
    public SceneHit localCoords(HtmlNode target, double pixelX, double pixelY) {
        return target == null ? null : SceneHitTest.localCoords(scene(), hitTestContext(), target, target.hasNodeId() ? target.nodeId() : 0, pixelX, pixelY);
    }

    /** シーン内の要素 {@code node} の解決済み位置・大きさ（無ければ null）。 */
    public SceneLocation locate(HtmlNode node) {
        return BoxLayoutQuery.locate(live.v3.scene(), propertyTrees(), node);
    }

    /** 要素の層の全部（段組の列ごとの断片。無ければ空）。 */
    public java.util.List<SceneLocation> locateAll(HtmlNode node) {
        return BoxLayoutQuery.locateAll(live.v3.scene(), propertyTrees(), node);
    }

    /** DOM の {@code id} 属性（または節の鍵）が {@code id} の要素の、シーンの上の解決済みの位置・大きさ（無ければ null）。 */
    public SceneLocation locate(String id) {
        return SceneQuery.locateById(live.v3.scene(), propertyTrees(), id);
    }

    /**
     * 描画 ID・ネットワーク ID が指す節。ID を節へ解決する境界はここ（と {@link HtmlNode#getNodeById}）だけで、状態や座標はこの先ずっと
     * ノードをキーにして持つ。文書が無い・該当が無いときは null。
     */
    public HtmlNode findNode(String nodeId) {
        HtmlNode root = rootNode();
        return root != null ? root.getNodeById(nodeId) : null;
    }

    /**
     * 当てた所のポインターのイベントの的で、対話状態（hover / active）の持ち主になる要素（無い・もう文書に無いなら null）。擬似要素とその中の文字・
     * 生成した画像は DOM に無いので持ち主の要素へ読み替え、文字の節は文字を持つ要素へ上る（UI Events の的は要素。BX-368 まで文字の上の押下・
     * ホバー・ホイールの的が {@code Text} だった）。層が持つ節の実体から引く（BX-390 までは {@code id} で引き直し、同じ {@code id} の要素が
     * 2 つある頁では、どれを指しても文書で最初の要素に届いた）。
     */
    public HtmlNode target(SceneHit hit) {
        HtmlNode node = hit == null ? null : hit.node(), root = rootNode();
        while (node != null && (node.nodeType != NodeType.ELEMENT || node.isPseudoNode())) node = node.parent();
        return node != null && root != null && root.contains(node) ? node : null;
    }

    /** 押下中の節の ID（無ければ空。節は {@link InteractionState} が唯一の持ち主で、書くのは {@link DomEdits}）。 */
    public String activePressedId() {
        HtmlNode active = live.interaction.activeNode();
        return active != null ? active.key() : "";
    }

    /** フォーカス中の節の ID（無ければ空）。 */
    public String focusedId() {
        HtmlNode focused = live.interaction.focusedNode();
        return focused != null ? focused.key() : "";
    }

    // ------------------------------------------------------------------
    // 文書
    // ------------------------------------------------------------------

    public Document document() { return live.document; }

    /** 文書のルート。文書が無ければ null。 */
    public HtmlNode rootNode() { return live.root(); }

    /** 公開面の {@link io.github.bulixengine.api.dom.Document}。文書が無い・実装でないときは null。 */
    public io.github.bulixengine.api.dom.Document domDocument() {
        return live.root() instanceof io.github.bulixengine.api.dom.Document doc ? doc : null;
    }

    /** 利用者のコードの例外の受け口を替える（最初の文書より前に）。 */
    public void errors(UserErrors errors) { settings.errors = Objects.requireNonNull(errors, "errors"); }

    public UserErrors errors() { return settings.errors; }

    /** 文書の {@code <script>} を動かすホスト（BX-361C。null なら動かさない）。 */
    private io.github.bulixengine.api.ScriptHost scripts;

    /** 文書の {@code <script>} を {@code host} で動かす（null で動かさない。次の読み込みから）。 */
    public void scripts(io.github.bulixengine.api.ScriptHost host) { this.scripts = host; }

    /**
     * ローカルの HTML を読み込んで、このビューの文書にする。スクリプトのホストがあれば {@code </script>} ごとに解析を止めてスクリプトを動かし、
     * 最後に {@code DOMContentLoaded}・{@code load} を送る（{@link DocumentScripts}）。
     */
    public void loadLocalHtml(String html, int width, int height) {
        DocumentScripts.load(d -> installDocument(d, width, height), scripts, html);
        fillBindings(live); // 最初のスクリプトの後に解析した分
    }

    /** 新しい文書を入れ、全体を 1 フレーム組む（前の文書はその状態ごと手放す）。 */
    public void installDocument(Document doc, int width, int height) {
        dropDocument();
        setRootSize(width, height);
        doc.rebuildSheet(width, height, devicePixelRatio);
        LiveDocument d = new LiveDocument(settings, this, doc, ++documents);
        live = d;
        d.attach();
        host.documentAttached(doc);
        if (settings.state != null) ReactiveDomBinder.applyAll(doc.root, settings.state); // 最初のフレームから値の入った文書を組む
        refreshSheets(d);
        d.interaction.invalidateAll();
        buildFrame(true);
        if (d.dom() != null) d.dom().focusAutofocus(); // 最初のフレームの後（箱のある要素だけがフォーカスを受ける）
    }

    /**
     * 状態の値の表 {@code values} をこのビューへ結び、名前 {@code changed} の値を読む所へ写す（null なら、写した後で書き換わった所も含めて全てへ）。
     * この後に入れる文書・足す節も、この表を読む（BX-382）。論理の側から。
     */
    public void applyState(BoundValues values, @Nullable Collection<String> changed) {
        settings.state = values;
        HtmlNode root = rootNode();
        if (root == null) return;
        if (changed == null) ReactiveDomBinder.applyAgain(root, values);
        else ReactiveDomBinder.apply(root, values, changed);
    }

    /** 足した節・束縛を変えた節へ、状態の値を写す（変更台帳を凍結する前）。 */
    private void fillBindings(LiveDocument d) {
        if (settings.state != null && d.root() != null) ReactiveDomBinder.fill(d.root(), settings.state, d.interaction.changeLedger());
    }

    /** シートの源が変わったなら作り直す（BX-361D）。替わった規則が当たる要素だけを解き直し、レイアウトがスタイルの外で読む規則なら全体を作り直す（BX-370）。 */
    private void refreshSheets(LiveDocument d) {
        var before = d.document.sheet;
        if (!d.document.sheetSourcesChanged() || !d.document.refreshSheetSources(rootW, rootH, devicePixelRatio)) return;
        markInvalidation(before == null || d.document.sheet.changesLayoutInputs(before) ? InvalidationLevel.RELAYOUT : InvalidationLevel.RESTYLE);
    }

    /**
     * 今の文書の寿命を終え、その状態を丸ごと手放して（文書の無い空の状態に替えて）、ホストへ知らせる。{@code pagehide} の知らせの間は、まだ前の文書が今の
     * 文書。知らせが投げても手放す。
     */
    private void dropDocument() {
        LiveDocument was = live;
        try {
            was.end();
        } finally {
            pastRestyled += was.v3.restyledNodes();
            pastLaidOut += was.v3.laidOutBoxes();
            if (settings.uses != null) settings.uses.documentGone();
            live = new LiveDocument(settings, this, null, 0);
            env.clear();
            paintVersion++;
            host.closed();
        }
    }

    /**
     * ResizeObserver / IntersectionObserver へ知らせる（シーンを組み直した・見える範囲が変わった）。CSSOM の問いの前に組んだときは知らせず、次の
     * フレームに回す（BX-352。知らせはフレームの段で 1 度）。
     */
    private void notifyLayout() {
        LiveDocument d = live;
        HtmlDocument dom = d.dom();
        if (dom == null || !d.v3.hasScene()) return;
        if (answering) {
            d.layoutUnnotified = true;
            return;
        }
        d.layoutUnnotified = false;
        LayoutObservers.deliver(dom);
    }

    /**
     * このビューの論理のスレッドを結ぶ（ホストの口。BX-352）。CSSOM の問いは、その上（呼び手のスレッドで回す論理が空いているときの呼び手を含む）
     * からなら未反映の変更を組んでから、ほかのスレッドからなら確定したフレームから答える。
     */
    public void logicLoop(LogicLoop loop) { logic = loop; }

    /**
     * CSSOM の問いに答える面（BX-352。決定 DP）: 論理のスレッドの上なら、未反映の変更をフレームと同じ経路で組んだ今のシーンと木。ほかのスレッドなら
     * 確定したフレームのシーンと木。シーンがまだ無ければ null。
     */
    public BoxLayoutQuery.Frame queryFrame() {
        LogicLoop l = logic;
        return l == null ? settledFrame(null) : l.read(() -> settledFrame(null), this::committedQueryFrame);
    }

    /**
     * 節 {@code scope} の中身だけを問う {@link #queryFrame()}（BX-381。編集の状態・キャレット）: 組むのは、{@code scope} の部分木か祖先に、まだ組んで
     * いない変更があるときだけ。文書のほかの所の変更では、今のシーンから答える。論理のスレッドの上からだけ呼ぶ。
     */
    public BoxLayoutQuery.Frame queryFrame(HtmlNode scope) { return settledFrame(scope); }

    /** 直近に組んだ箱の木の、節 {@code node} の箱（無ければ null）。{@link #queryFrame} の後なら今の DOM の箱。 */
    @Nullable
    public BoxNode boxOf(HtmlNode node) { return live.v3.boxOf(node); }

    /**
     * 論理のスレッドの問いの面: 台帳・予約に組んでいない変更（{@code scope} があれば、その部分木か祖先の変更）があれば、先に組む（フレームの段の中の
     * 問いは組み立ての途中なので組まない）。ホストの描く側が置いた知らせ（大きさ・届いた画像・書体。{@link LogicLoop#leave}）は、その前に読む。
     */
    private BoxLayoutQuery.Frame settledFrame(@Nullable HtmlNode scope) {
        boolean building = framing || answering;
        if (!building && logic != null) logic.takeNotices();
        LiveDocument d = live;
        if (d.root() == null) return null;
        if (!building && d.v3.hasScene()
                && (scope == null ? changedForQuery(d) : d.interaction.changeLedger().pendingAround(scope, ChangeKind.SCROLL))) {
            answering = true;
            try {
                buildPending();
            } finally {
                answering = false;
            }
            d.builtAhead = true;
        }
        DisplayScene s = d.v3.scene();
        return s == null ? null : new BoxLayoutQuery.Frame(s, propertyTrees(), d.document.sheet, d.scene3d.shown());
    }

    /**
     * 問いの前に組む変更があるか: スクロール量だけの変化は組まない（位置は今のスクロール量の木で読む）。台帳のほかの変化・全体の組み直しの要求・
     * 採用した規則の変化は組む。
     */
    private static boolean changedForQuery(LiveDocument d) {
        return d.requests.level().ordinal() > InvalidationLevel.REPOSITION.ordinal()
                || d.interaction.changeLedger().pendingOtherThan(ChangeKind.SCROLL) || d.document.sheetSourcesChanged();
    }

    /** ほかのスレッドの問いの面: 最後に確定したフレーム（まだ無ければ null）。 */
    private BoxLayoutQuery.Frame committedQueryFrame() {
        LiveDocument d = live;
        RenderFrame f = d.committed.frame();
        return f == null || f.scene() == null ? null
                : new BoxLayoutQuery.Frame(f.scene().scene(), f.scene().properties(), d.document != null ? d.document.sheet : null, f.scene().scene3d());
    }

    /** 問いの前に組んだ結果を、まだフレームに出していないか（ホストはこれも起床の条件に入れる。BX-352）。 */
    public boolean builtAhead() { return live.builtAhead; }

    // ------------------------------------------------------------------
    // 大きさと無効化の要求
    // ------------------------------------------------------------------

    public int rootW() { return rootW; }

    public int rootH() { return rootH; }

    /** ビューポートの大きさを書く（組み直さない。組み直すのは {@link #requestResize}・{@link #recomputeLayout}）。 */
    public void setRootSize(int width, int height) {
        this.rootW = width;
        this.rootH = height;
    }

    public float devicePixelRatio() { return devicePixelRatio; }

    /**
     * デバイスピクセル比を変える（{@code @media (resolution)}・srcset・SVG の画素数が変わる）。{@code @media} の条件を評価し直し、次のフレームが
     * 切り替わった規則が当たる要素と、候補を DPR で選ぶ画像だけを解き直す（{@code V3Frame}。BX-323B ②・BX-370。以前は全体を作り直した）。
     */
    public void setDevicePixelRatio(float dppx) {
        if (dppx <= 0 || Math.abs(dppx - devicePixelRatio) < 0.001f) return;
        this.devicePixelRatio = dppx;
        Document doc = live.document;
        if (doc == null || doc.root == null) return;
        if (doc.sheet != null) doc.sheet.updateMediaEnvironment(doc.sheet.mediaEnvironment().withResolution(dppx));
        live.environmentChanged();
        requestRender();
    }

    /**
     * ビューポート（文書全体のスクロール）のスクロールバーを描くか（既定は描く。BX-356）。消してもホイール・キー・{@code scrollTo} では
     * スクロールする（ブラウザのスクロールバーを隠す起動の設定・WebView のスクロールバーの切り替えと同じ）。要素のスクロールバーは変えない。
     */
    public void setViewportScrollbars(boolean shown) {
        settings.viewportScrollbars = shown;
        live.v3.viewportScrollbars(shown);
        markInvalidation(InvalidationLevel.RELAYOUT); // 次のフレームでシーンを組み直す（設定は稀なので全体で）
        requestRender();
    }

    public InvalidationLevel invalidationLevel() { return live.requests.level(); }

    public void markInvalidation(InvalidationLevel level) { live.requests.mark(level); }

    /** 状態変化に伴う部分木の再スタイル（必要に応じて再レイアウトまたは再描画へ分岐）を要求する。 */
    public void requestRestyle() { live.requests.request(InvalidationLevel.RESTYLE); }

    /** DOM 変更に伴う再レイアウトを要求する（変更は台帳から読む。RELAYOUT は全体の作り直し）。 */
    public void requestRender() { live.requests.request(InvalidationLevel.RESTYLE); }

    /**
     * スクロール量だけが変わった更新を要求する。シーンは作り直さず、スクロールコンテナの中身の節を動かして済ませる
     * （範囲を越える・ほかに変化がある・アンカーが追従するときは、作り直す）。
     */
    public void requestScrollReposition() { live.requests.reposition(); }

    /**
     * ビューポートの大きさの変更を予約する。同じフレームに何度呼ばれても反映は描画キューで 1 回にまとめ、連続したリサイズ中はレイアウトの重さに
     * 応じて間引く（{@link #recomputeLayout} は即座に作り直す）。
     */
    public void requestResize(int width, int height) { live.requests.resize(width, height, rootW, rootH); }

    /** まだ反映していないリサイズの予約があるか（ホストの起床の条件。間引いている間も true）。 */
    public boolean resizePending() { return live.requests.resizePending(); }

    // ------------------------------------------------------------------
    // フレーム
    // ------------------------------------------------------------------

    /** 描画キューから呼ばれる、このビュー 1 回分の無効化処理。 */
    public void flushInvalidation() {
        if (logic != null && !framing && !answering) logic.takeNotices(); // ホストの描く側が置いた知らせ（LogicLoop#leave）
        LiveDocument d = live;
        if (d.root() == null) return;
        HtmlDocument dom = d.dom();
        // コールバックの外で入れたマイクロタスク（ホストのスレッドが直に変えた DOM の MutationObserver の通知など）を動かす（BX-361B。
        // コールバックの中の分はその終わりに動いている）。中の変更もこのフレームの台帳へ入る
        if (dom != null) dom.window().performMicrotaskCheckpoint();
        d.smooth.advanceTo(nowMs(), d.v3.devicePixelRatio()); // 減速して近づけるスクロールの、この時刻の量
        // 量が変わったスクロールの箱へ scroll を送る（ビューポートは文書へ、泡立つ。要素へは泡立たない。CSSOM View §13.1。BX-356）。
        // 受け手の変更はこのフレームの台帳へ入る
        // 受け手の無い箱には作らない（既定動作が無いので見えない。スクロールのフレームで確保しない）
        d.scrolledNow.clear();
        d.scroll.takeScrolled(d.scrolledNow);
        for (int i = 0, n = d.scrolledNow.size(); i < n; i++) {
            HtmlNode s = d.scrolledNow.get(i);
            if (s.isListenedFor("scroll")) d.input.events.send(s, new io.github.bulixengine.core.l2_document.dom.event_objects.CoreUIEvent("scroll", s.parent() == null, false, 0));
        }
        d.scrolledNow.clear();
        d.scene3d.dropDetachedPanels();
        host.afterScrollSteps(); // スクロール量の決まった後、再スタイルの前（ホストが止まったポインタの下の :hover を当て直す）
        // 時間で動くスタイル（opacity / transform / 色以外のトランジションと @keyframes）を進める。動いているうちは毎フレーム再スタイル
        if (d.interaction.advanceAnimations(nowMs())) requestRestyle();
        framing = true;
        try {
            buildPending();
        } finally {
            framing = false;
        }
        if (d.imagesReasked) { // 使う画像を全て引き直した。ここで聞かれていない画像だけを手放せる
            d.imagesReasked = false;
            settings.images.releaseUnasked();
        }
        d.builtAhead = false;
        // 監視を始めた観測者へ最初の 1 回と、CSSOM の問いの前に組んだシーンの知らせを渡す（このフレームで組み直したなら notifyLayout が渡し済み）
        if (dom != null && (d.layoutUnnotified || LayoutObservers.waiting(dom))) notifyLayout();
    }

    /**
     * 台帳と予約の変更を組む 1 本の経路（フレームの段 {@link #flushInvalidation} と、論理のスレッドの CSSOM の問いの前 {@link #settledFrame}。BX-352）:
     * 足した節へ状態の値を写し、採用した規則・止まった補間の重ねの文脈を台帳へ入れて凍結し、再スタイル・レイアウト・シーンを済ませ、補間の表を公開する。フレームの外
     * （問いの前）の組み立てが始めた補間は次のフレームの時刻に始める（{@link #buildFrame}）。
     */
    private void buildPending() {
        LiveDocument d = live;
        fillBindings(d);
        refreshSheets(d);
        ChangeLedger ledger = d.interaction.changeLedger();
        d.v3.beforeFreeze(d.interaction, d.document.sheet);
        try {
            // 時刻が進んで止まった・終わった補間の節は重ねの文脈を出る（BX-306）: 変わった節を台帳へ足し、この世代の組み立てが箱を作り直す
            d.v3.stackingMotion(stackingSource.get(), ledger);
            ledger.freeze(); // 変更台帳を凍結（時間で動くスタイルの印も、この世代に入るよう進めたあとで）。変化は全て台帳から読む
            flushFrozen();
        } finally {
            d.interaction.publishMotion(); // 組んだ補間を不変の表にして公開する（BX-329 ③ の 1・⑦）
        }
    }

    /** 次のフレームで動かすものがあるか（コールバックの外で入れたマイクロタスク・最初の知らせを待つ交差と大きさの観測者）。 */
    public boolean observersPending() {
        HtmlDocument dom = live.dom();
        return dom != null && LayoutObservers.waiting(dom) || microtasksPending();
    }

    /** まだ動かしていないマイクロタスクがあるか（コールバックの外で入れた分。次のフレームが動かす）。 */
    public boolean microtasksPending() {
        HtmlDocument dom = live.dom();
        return dom != null && dom.window().hasPendingMicrotasks();
    }

    /** {@link #flushInvalidation} の、台帳を凍結した後。 */
    private void flushFrozen() {
        LiveDocument d = live;
        boolean resize = d.requests.resizeDue(rootW, rootH, d.v3.hasScene(), settings.clock.nanos() - lastLayoutFinishedNanos, lastLayoutCostNanos);
        InvalidationLevel level = d.requests.consume();
        // スクロールの窓が帯の半分より動いたら、要求が無くても（スクロール量を直に書いた・滑らかなスクロールが進んだ）新しく窓に入ったチャンクを組む（BX-271）
        boolean windowMoved = d.v3.windowMoved(d.scroll);
        if (d.scene3d.changedOnScreen(d.v3.scene())) paintVersion++; // 3D の世界だけの変化は、文書を組み直さずに描き直す
        if (!windowMoved && d.requests.idle(resize, level, d.v3.hasScene())) {
            idleFrames++;
            return;
        }
        // 入口は台帳 1 本。スクロール量だけの変化は中身の節を動かし、それ以外は増分で組み直す
        boolean scrollOnly = d.requests.takeScrollOnly(level);
        if (level == InvalidationLevel.RELAYOUT) d.v3.rebuildKeepingHistory(); // 全体の作り直しの要求: 前回の木と記憶を捨てる（書体の変化など）
        if (resize) recomputeLayout(d.requests.pendingW(), d.requests.pendingH());
        else if (scrollOnly && !d.v3.followsScroll() && !windowMoved) {
            // アンカーが追従せず、スクロールの窓が帯の中にあれば、シーンは同じ（BX-271。窓が動いたら新しく入ったチャンクを組む）
            scrolled();
            scrollTranslatedFrames++;
        } else {
            if (scrollOnly) scrollFallbackFrames++;
            buildFrame(false);
        }
    }

    /**
     * ビューポートを変更してレイアウト・シーンを作り直す。大きさだけの変化は増分（{@link V3Frame}）、同じ大きさでの呼び出し
     * （画像の到着など台帳の外の変化）は全体を組み直す。
     */
    public void recomputeLayout(int newRootW, int newRootH) {
        boolean sameSize = rootW == newRootW && rootH == newRootH;
        setRootSize(newRootW, newRootH);
        LiveDocument d = live;
        d.requests.resized(newRootW, newRootH);
        Document doc = d.document;
        if (doc == null || doc.root == null) return;
        long startedAt = settings.clock.nanos();
        // @media はシートを読み直さず、新しいビューポートで条件だけ評価し直す（フレームは切り替わった規則が当たる要素を解き直す）
        if (doc.sheet == null) {
            doc.rebuildSheet(newRootW, newRootH, devicePixelRatio);
            d.interaction.invalidateAll();
        } else if (!sameSize) {
            doc.sheet.updateMediaEnvironment(doc.sheet.mediaEnvironment().withSize(newRootW, newRootH));
            d.environmentChanged();
        }
        buildFrame(sameSize);
        lastLayoutFinishedNanos = settings.clock.nanos();
        lastLayoutCostNanos = lastLayoutFinishedNanos - startedAt;
    }

    /** 今の文書の 1 フレームを組む（{@code full} なら台帳を読まずに全体を作り直す）。 */
    private void buildFrame(boolean full) {
        LiveDocument d = live;
        if (d.root() == null) return;
        InteractionState interactionState = d.interaction;
        interactionState.bindStyleSheet(d.document.sheet); // DOM の変更を規則の範囲（兄弟・祖先）へ広げる無効化セットを引くシート
        // 全体の作り直しは DOM を全て読むので、溜まっている変更（文書を入れたときの invalidateAll など）もこのフレームで消化する。
        // 凍結しておかないと、次のフレームが同じ変更を読んで、もう一度全体を組み直す（静止フレームにならない）
        if (full) {
            fillBindings(d);
            interactionState.changeLedger().freeze();
        }
        // フレームの外の組み立て（文書を読み込んだ・大きさを替えた）が始めた補間は、次のフレームの時刻に始める（保留の開始。BX-329 ⑦）
        io.github.bulixengine.core.l2_document.css.animation.StyleAnimator animator = interactionState.animator();
        animator.pendingStarts(!framing);
        boolean changed;
        try {
            changed = d.v3.frame(d.document, full ? null : interactionState.changeLedger(), rootW, rootH, devicePixelRatio, env, interactionState,
                    d.scroll, host.fontResolver(), stackingSource);
        } finally {
            animator.pendingStarts(false);
        }
        interactionState.publishMotion(); // 組み立てが始めた補間を公開する（property tree・当たり判定・CSSOM はこの表を読む。BX-329 ⑦）
        if (!changed) { // シーンが前回のまま: スクロールの変化は描画器が中身の節の移動で足す
            scrolled();
            return;
        }
        paintVersion++;
        d.v3.takeScrollChange(d.scroll); // 組み直したシーンは今のスクロール量で描く
        notifyLayout();
    }

    /** シーンを組み直さずにスクロール量だけが変わった（中身の節の移動は描画器が足す）: 描く絵の版を進める。 */
    private void scrolled() {
        if (!live.v3.takeScrollChange(live.scroll)) return; // スクロールコンテナが動いていない
        paintVersion++;
        notifyLayout(); // 見えている範囲が変わった: 交差の観測者へ知らせる（大きさの観測者は変わらないので知らせない）
    }

    /** 診断: スクロールだけの更新をシーンを組み直さずに済ませた回数（このビュー）。 */
    public long scrollTranslatedFrames() { return scrollTranslatedFrames; }

    /** 診断: 解き直した節（要素と文字の節）の累計（このビュー。計測が 1 フレームの差を取り、Chrome の解き直した要素の数と照らす。BX-349）。 */
    public long restyledNodes() { return pastRestyled + live.v3.restyledNodes(); }

    /** 診断: 整形し直した箱の累計（このビュー。整形の記憶が外れて組んだ箱。Chrome の組み直した数と照らす。BX-349）。 */
    public long laidOutBoxes() { return pastLaidOut + live.v3.laidOutBoxes(); }

    /** 診断: スクロールだけの更新なのに、アンカーの追従のためにシーンを組み直した回数（このビュー）。 */
    public long scrollFallbackFrames() { return scrollFallbackFrames; }

    /** 診断: 何も無効化されていなかったために早期に返したフレームの数（このビュー）。 */
    public long idleFrames() { return idleFrames; }

    /** ビューを閉じる: 文書をその状態ごと手放し（ホストへ知らせる）、画像の読み方・状態の値・スクリプトのホストも手放す。 */
    @Override
    public void close() {
        try {
            dropDocument();
        } finally {
            AskedImages asked = settings.images.asked();
            settings.images = ImageProvider.standard();
            if (asked != null) asked.end(); // 文書を外した知らせの後に、残りの画像を全て
            settings.state = null;
            scripts = null;
        }
    }
}
