package io.github.bulixengine.common;

import io.github.bulixengine.core.diag.StageProfiler;

import io.github.bulixengine.core.dom.InteractionState;
import io.github.bulixengine.core.dom.node.ChangeKind;
import io.github.bulixengine.core.dom.node.ChangeLedger;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.layout.model.ScrollOffsets;
import io.github.bulixengine.core.paint.ExcludedNodes;
import io.github.bulixengine.core.paint.RenderFrame;
import io.github.bulixengine.core.paint.SceneSource;
import io.github.bulixengine.core.paint.model.PaintOffsets;
import io.github.bulixengine.core.paint.resource.ImageProvider;
import io.github.bulixengine.core.paint.scene.DisplayScene;
import io.github.bulixengine.core.paint.scene.DrawOps;
import io.github.bulixengine.core.paint.scene.MotionFrame;
import io.github.bulixengine.core.paint.scene.PropertyTrees;
import io.github.bulixengine.core.paint.scene.SceneHit;
import io.github.bulixengine.core.paint.scene.SceneHitTest;
import io.github.bulixengine.core.paint.scene.SceneLocation;
import io.github.bulixengine.core.paint.scene.SceneMedia;
import io.github.bulixengine.core.paint.scene.SceneQuery;
import io.github.bulixengine.core.paint.scene.SceneVideo;
import io.github.bulixengine.core.paint.scene.TransformTree;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Minecraft に依存しない 1 つの「生きた画面」の核（M4-4a。計画書 §3.6）: DOM・スタイルシート・変更台帳・箱の木とレイアウトの記憶（{@link V3Frame}）・
 * シーン・スクロール・無効化の段階・補間の状態を持ち、フレームを組む。
 *
 * <p>ホストはこれを継がずに持ち、事情（描画キューへの通知・フォント・時刻・インラインのアクション・バインディング）は {@link ViewHost} で
 * 差し込む。ホストの状態（Minecraft のサーバー同期・HUD・窓）はホストの側に置く。役割の部品: 3D のワールドは {@link Scene3DWorlds}、DOM の
 * 変更の写しと直接の書き込みは {@link DomEdits}、入力のジェスチャの途中経過は {@link InputSessionState}（入力の処理は {@link UiInput} の系）。</p>
 */
public final class EngineView implements AutoCloseable {
    /**
     * 画面更新の要求の段階（F3-2）。入口は変更台帳 1 本（M2c-3）で、段階はフレームを予約する強さだけを表す。
     * {@link #REPAINT}・{@link #RESTYLE} は台帳に載った変化を増分で反映し、{@link #REPOSITION} はスクロール量だけの変化（中身の節を動かして
     * 済ませられるか先に試す）、{@link #RELAYOUT} は前回の木と記憶を捨てて全体を作り直す（台帳に載らない全体の変化）。
     */
    public enum InvalidationLevel {
        NONE,
        REPAINT,
        REPOSITION,
        RESTYLE,
        RELAYOUT
    }

    private final String sessionId;
    private final ViewHost host;
    /** 利用者の描画上の平行移動（C6。MOD のデスクトップの要素の外形。不変の表で、変えるたびに差し替える。M3f-6）。 */
    private volatile PaintOffsets userPaintOffsets = PaintOffsets.EMPTY;
    /** 論理の側が最後に確定したフレーム（{@link #commitFrame}。M3f-6）。描画の側はどのスレッドからでもこれだけを読む。 */
    private volatile RenderFrame committed;
    /**
     * 描画の側が最後に描いたフレーム（{@link #noteDrawn}。描いた時刻とその時刻の変形の木を持つ不変の値。M9-4 ⑥）。描くスレッドが書き、
     * 当たり判定が読む。描くホストが知らせなければ null。
     */
    private volatile RenderFrame drawn;
    /** 描く絵が変わり得た回数（シーンを組み直した・スクロール量が変わった・利用者の平行移動が変わった。ホストが描くかを決める）。 */
    private volatile int paintVersion;
    /** 確定したフレームの数（{@link #commitFrame} の番号。論理の側だけが書く）と、文書を入れた回数（文書の世代。M6f-4）。 */
    private long committedFrames, documentGeneration;
    Document document;
    /** このビューの 1 フレームの組み立て（箱の木 → 断片木 → シーン。状態はこのビューに閉じる）。 */
    final V3Frame v3 = new V3Frame();
    /** このビューの段の時間の計測器（既定は無効。公開の口は {@code Inspector.of(view)}。M6f-4C）。 */
    private StageProfiler profiler = new StageProfiler();
    private int rootW = 854;
    private int rootH = 480;
    /** 1 CSS px あたりのデバイスピクセル（{@code @media (resolution)} が見る値）。 */
    private float devicePixelRatio = 1.0f;
    private final Map<String, String> env = new ConcurrentHashMap<>();
    private final ScrollState scrollState = new ScrollState();
    /** {@code scroll} イベントを送る箱をフレームごとに移す列（使い回す。M8-23）。 */
    private final java.util.ArrayList<HtmlNode> scrolledNow = new java.util.ArrayList<>(2);
    /** 減速して近づけるスクロール（ホイール・アンカー・scroll-behavior: smooth）。flushInvalidation がビューの時刻で進める。 */
    private final SmoothScrolls smoothScrolls = new SmoothScrolls(scrollState, this::requestScrollReposition);
    private final InteractionState interactionState = new InteractionState();
    private final Scene3DWorlds scene3d = new Scene3DWorlds(this);
    private final DomEdits edits = new DomEdits(this, interactionState);
    /** 次のフレームの予約（無効化の段階・位置の決め直し・リサイズとその間引き）。 */
    private final FrameRequests requests;
    /** 診断: スクロールだけの更新をシーンを組み直さずに済ませた回数・アンカーの追従のために組み直した回数・何もせずに返したフレームの数（M4-2b）。 */
    private long scrollTranslatedFrames, scrollFallbackFrames, idleFrames;
    /** 直前の全レイアウト（シーンの生成まで）にかかった時間と、それを終えた時刻（ナノ秒）。 */
    long lastLayoutCostNanos = 0L;
    long lastLayoutFinishedNanos = 0L;
    /** このビューの時計（間引き・レイアウトの所要時間・アニメーション・タイマー）。差し替えは {@link #clock(Clock)}（K0 ①）。 */
    private Clock clock = Clock.SYSTEM;

    private final InputSessionState inputState = new InputSessionState();
    /**
     * 補間の表（{@link InteractionState#motionTable}。書き手 {@code StyleAnimator} の 1 つが、スタイルの解決の段が見たスタイルの変化から始める。
     * M9-4 ⑦）から、時刻ごとの property tree の動いている値と走っている補間の重ねの文脈を作る読み口。描画・当たり判定・CSSOM は動いている値から
     * 曲線を引く。
     */
    private final ViewMotion viewMotion = new ViewMotion();
    /** {@link #flushInvalidation} の中か（フレームの外の組み立てが始めた補間は保留の開始。{@link #v3Frame}）。 */
    private boolean framing;
    /**
     * スタイルの解決の後・シーンを組む前に、組み立ての時刻（{@link InteractionState#animationTimeMs}。再スタイルで動かすプロパティと同じく、
     * そのフレームの補間を始めた時刻）の走っている補間の重ねの文脈を答える口（M3g-7。{@link V3Frame#frame}。フレームごとに作らない）。下書きを
     * 含む今の表を読むので、その組み立てが始めた補間も入る（始まった時刻の集合は時刻に依らない）。フレームの初め（台帳の凍結の前）にも呼び、
     * 時刻が進んで止まった・終わった補間の節を台帳で届ける（{@link #flushInvalidation}）。
     */
    private final java.util.function.Supplier<io.github.bulixengine.core.box.StackingMotion> stackingSource = () ->
            viewMotion.stacking(interactionState.animator().table(), interactionState.animationTimeMs());
    private final UiTimers timers;
    private final Set<String> subscriptions = ConcurrentHashMap.newKeySet();
    private final List<UiPubSub.DataBinding> dataBindings = new CopyOnWriteArrayList<>();
    private final List<UiPubSub.VirtualListBinding> virtualListBindings = new CopyOnWriteArrayList<>();

    private PropertyTrees cachedDynState;
    /** スクロール量とビューポートだけの木（錨の目標を渡す走査が読む）。 */
    private PropertyTrees cachedScrollTrees;
    private MotionFrame cachedMotion;
    /** 直近の変形の木（{@link #cachedDynRoot} のシーンと {@link #cachedMotion} の曲線で作った。M3d-7）。 */
    private TransformTree cachedTransform;
    private PaintOffsets cachedOffsets;
    private long cachedDynTime;
    private Object cachedDynRoot;
    private ScrollOffsets cachedDynScroll;
    private int cachedDynW = -1, cachedDynH = -1;
    private final UiHitSupport hits = new UiHitSupport(interactionState);
    /** レイアウトが画像の固有の大きさを引く読み方（M3f-8。{@link #imageProvider}）。 */
    private ImageProvider images = ImageProvider.standard();
    /** CSSOM View のレイアウト結果の読み口（文書が生きている間に作る）。 */
    private BoxLayoutQuery boxLayoutQuery;
    /**
     * このビューの論理のスレッド（ホストが結ぶ。{@link #logicLoop}）。CSSOM の問いがその上から来たかを見分ける（M8-21）。無ければ呼び手が
     * 論理のスレッド（ビューを直に動かすテスト・道具）。
     */
    private LogicLoop logic;
    /** CSSOM の問いの前に組んだ最中か（観測者へは知らせず、次のフレームに回す。M8-21）。 */
    private boolean answering;
    /** 問いの前に組んだシーンの知らせを、まだ観測者へ渡していないか（次のフレームが渡す。M8-21）。 */
    private boolean layoutUnnotified;
    /** 問いの前に組んだ結果を、まだフレームに出していないか（ホストの起床の条件。次の {@link #flushInvalidation} が下ろす。M8-21）。 */
    private volatile boolean builtAhead;

    /** ホストのフックの無いビュー（スタンドアロンのテスト・道具）。 */
    public EngineView(String sessionId) {
        this(sessionId, ViewHost.NONE);
    }

    public EngineView(String sessionId, ViewHost host) {
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId must not be null");
        this.host = Objects.requireNonNull(host, "host must not be null");
        this.requests = new FrameRequests(host, interactionState.changeLedger());
        this.timers = new UiTimers(sessionId, () -> clock.millis()); // タイマーもビューの時計で読む（差し替えに追従する）
        interactionState.bindStyleLookup(v3::styleOf); // CSSOM の算出スタイルは箱の木から
        interactionState.bindClock(() -> clock.millis()); // イベントの時刻もビューの時計で読む（差し替えに追従する）
        v3.images(io.github.bulixengine.core.box.ViewImages.of(this::imageSize, this::svgImage, this::imagePixels));
        v3.profiler(profiler);
    }

    /** このビューの段の時間の計測器。 */
    public StageProfiler profiler() {
        return profiler;
    }

    /** 段の時間を {@code p} へ記録する（複数のビューを 1 つの表で見るホストが同じ実体を渡す。作ってすぐ、論理の側から）。 */
    public void useProfiler(StageProfiler p) {
        this.profiler = Objects.requireNonNull(p, "profiler");
        v3.profiler(p);
    }

    // 持ち物の読み口: ホストのフック・3D のワールド・DOM を書く口・タイマーの登録簿（requestAnimationFrame / setTimeout）・購読と
    // バインディング・入力の途中経過・補間・対話状態・スクロール量・環境変数・時計
    public String sessionId() { return sessionId; }
    public ViewHost host() { return host; }
    public Scene3DWorlds scene3d() { return scene3d; }
    public DomEdits edits() { return edits; }
    public UiTimers timers() { return timers; }
    public Set<String> subscriptions() { return subscriptions; }
    public List<UiPubSub.DataBinding> dataBindings() { return dataBindings; }
    public List<UiPubSub.VirtualListBinding> virtualListBindings() { return virtualListBindings; }
    public InputSessionState inputState() { return inputState; }
    /** 補間の表の描画の側のチャネルの曲線の数（診断・テスト用）。 */
    public int motionCurveCount() { return interactionState.motionTable().channelCount(); }
    public InteractionState interactionState() { return interactionState; }
    public ScrollState scrollState() { return scrollState; }
    public SmoothScrolls smoothScrolls() { return smoothScrolls; }
    public Map<String, String> env() { return env; }
    public Clock clock() { return clock; }

    /**
     * このビューの時計を差し替える（間引き・アニメーション・タイマー。テストは {@link Clock.Manual} を渡して実時間を待たない）。待っている
     * タイマーは残りの待ち時間を保ち、別の時計の時刻は比べられないので直前のレイアウトの記録は捨てる。null は実時計。
     */
    public void clock(Clock c) {
        long before = clock.millis();
        clock = c != null ? c : Clock.SYSTEM;
        timers.shiftClock(clock.millis() - before);
        lastLayoutCostNanos = lastLayoutFinishedNanos = 0L;
    }

    /** アニメーションを進める時刻（ms。ホストが握っていればその時刻、無ければビューの時計）。 */
    public long nowMs() { return host.nowMs(clock); }

    /** 時刻 {@code nowMs} でまだ動いている補間（遷移・キーフレーム）があるか（ホストが次のフレームを描くかを決める）。 */
    public boolean hasActiveAnimation(long nowMs) { return interactionState.motionTable().channelsActiveAt(nowMs); }

    // ------------------------------------------------------------------
    // シーンと描画の値
    // ------------------------------------------------------------------

    /** 直近のフレームの不変描画シーン（まだ無ければ null）。 */
    public DisplayScene scene() { return v3.scene(); }

    /**
     * 直近のフレームの property tree（スクロール位置・ビューポート寸法と、ビューの時刻の動いている錨の曲線・利用者の平行移動。シーンが無ければ null）。
     * 動いている錨の曲線は公開した補間の表から引く（M9-4 ⑦。補間はスタイルの解決の段が始め、組み立てを終えたときに公開する）。動いている節が
     * 無いフレームは、量が変わるまで同じ値を返す。
     */
    public PropertyTrees propertyTrees() {
        DisplayScene s = v3.scene();
        if (s == null) return null;
        ScrollOffsets scroll = scrollState.offsets(); // 描画へ渡す不変の写し（M4-5a。量が変わったときだけ作り直される）
        if (cachedScrollTrees == null || cachedDynRoot != s.root || cachedDynScroll != scroll || cachedDynW != rootW || cachedDynH != rootH) {
            if (cachedDynRoot != s.root) cachedTransform = null; // 変形の木はシーンの層を指す（M3d-7）
            cachedDynRoot = s.root;
            cachedDynScroll = scroll;
            cachedDynW = rootW;
            cachedDynH = rootH;
            cachedScrollTrees = PropertyTrees.of(scroll, rootW, rootH);
            cachedDynState = null;
        }
        long now = nowMs();
        MotionFrame motion = viewMotion.frame(interactionState.motionTable(), s.root, now);
        PaintOffsets offsets = userPaintOffsets;
        if (cachedDynState == null || motion != cachedMotion || offsets != cachedOffsets || (!motion.isEmpty() && now != cachedDynTime)) {
            // 変形の木（M3d-4・M3d-5）。同じシーン・同じ曲線なら、時刻と平行移動だけを替えてカリングから外す層の列を共有する（M3d-7）
            cachedTransform = cachedTransform != null && motion == cachedMotion ? cachedTransform.at(now, offsets)
                    : TransformTree.of(s, motion, offsets, now);
            cachedMotion = motion;
            cachedOffsets = offsets;
            cachedDynTime = now;
            cachedDynState = cachedScrollTrees.withTransform(cachedTransform);
        }
        return cachedDynState;
    }

    /**
     * ビューのフレームの値（M3b-4c-2b-1）: 直近のシーンと動的な値・描画上の平行移動・ホストの重ね描き {@code overlays}（無ければ null）・
     * 描かない節 {@code exclude}（無ければ null）を、時刻 {@code nowMs} の 1 フレームにまとめる。
     *
     * <p>論理と描画の境界（M4-5a）: これが描画の側へ渡す唯一の値で、中身は全て不変（シーン・property tree・平行移動の表・3D の写し・重ね描き）。
     * 組むたびに新しい値で、前のフレームと照らさない（M3f-6 で、前の組と 7 欄を比べて使い回す {@code paintSource} を消した）。論理の側の口で、
     * 論理の側はこの前に済ませておく（{@link #flushInvalidation}。MOD はセッションの {@code prepareFrame}）。</p>
     */
    public RenderFrame renderFrame(DrawOps overlays, ExcludedNodes exclude, long nowMs) {
        return renderFrame(overlays, exclude, nowMs, 0L);
    }

    private RenderFrame renderFrame(DrawOps overlays, ExcludedNodes exclude, long nowMs, long number) {
        DisplayScene s = v3.scene();
        SceneSource source = s == null ? null
                : new SceneSource(s, propertyTrees(), v3.keyframes(), v3.devicePixelRatio(), scene3d.snapshots(s)); // 3D は変わったワールドだけ写し直す
        return new RenderFrame(overlays, userPaintOffsets, source, exclude, nowMs, number, documentGeneration);
    }

    /**
     * フレームを組んで確定し、このビューの欄 1 つで公開する（M3f-6。§3.5c ①。描画の側は {@link #committedFrame} を読むだけ）。論理の側の口。
     * 確定したフレームは確定の順の番号（1 から）と組んだ文書の世代を持つ（M6f-4。公開の {@code FrameSnapshot}）。
     */
    public RenderFrame commitFrame(DrawOps overlays, ExcludedNodes exclude, long nowMs) {
        RenderFrame f = renderFrame(overlays, exclude, nowMs, ++committedFrames);
        committed = f;
        return f;
    }

    /** 今の文書の世代（文書を入れるたびに 1 つ進む。最初の文書が 1。文書が無ければ 0）。論理の側の値（M6f-4）。 */
    public long documentGeneration() { return documentGeneration; }

    /** 確定したフレームの数（最後に確定したフレームの番号。論理の側。M6f-4C）。 */
    public long committedFrames() { return committedFrames; }

    /** 最後に確定したフレーム（まだ無ければ null）。どのスレッドからでも読める（M3f-6）。 */
    public RenderFrame committedFrame() { return committed; }

    /** 描画の側が描いたフレーム {@code f}（描く時刻の値 {@link RenderFrame#at}）を知らせる。描くスレッドの口（M9-4 ⑥）。 */
    public void noteDrawn(RenderFrame f) { drawn = f; }

    /** 最後に描いたフレーム（描くホストが知らせていなければ確定したフレーム。どちらも無ければ null）。どのスレッドからでも読める（M9-4 ⑥）。 */
    public RenderFrame drawnFrame() {
        RenderFrame d = drawn;
        return d != null ? d : committed;
    }

    /** シーンにある動画（ホストのメディアの管理が毎ティック読む。層の命令から読む。M3b-4c-2b-2b）。読むだけ（M4-5a）。 */
    public List<SceneVideo> videos() {
        return SceneMedia.videos(v3.scene());
    }

    /** 利用者の描画上の平行移動（{@link #setPaintOffset}。不変の表）。シーンの位置に変形とともに足す。 */
    public PaintOffsets paintOffsets() { return userPaintOffsets; }

    /** 描く絵が変わり得た回数。ホストは前と同じなら描かなくてよい。 */
    public int paintVersion() { return paintVersion; }

    /** 要素を描画の上だけで平行移動する（レイアウトもシーンも変えない。移動量は {@link PaintOffsets} に記録する）。 */
    public void setPaintOffset(String elementId, float dx, float dy) {
        PaintOffsets o = userPaintOffsets;
        boolean moved = o.dx(elementId) != dx || o.dy(elementId) != dy; // 新しく (0, 0) で載せるだけなら絵は変わらない（カリングだけ切る）
        userPaintOffsets = o.with(elementId, dx, dy);
        if (moved) { paintVersion++; host.invalidated(); } // 確定したフレームだけを描くホストに次のフレームを頼む（M3f-9b）
    }

    public void clearPaintOffset(String elementId) {
        PaintOffsets o = userPaintOffsets;
        boolean moved = o.dx(elementId) != 0f || o.dy(elementId) != 0f;
        userPaintOffsets = o.without(elementId);
        if (moved) { paintVersion++; host.invalidated(); }
    }

    // ------------------------------------------------------------------
    // 問い合わせ
    // ------------------------------------------------------------------


    /**
     * レイアウトが {@code <img>} の固有の大きさを引く画像の読み方（M3f-8。既定は {@link ImageProvider#standard()}: {@code data:} とクラスパスの
     * 頭を読む）。ホストが描画と同じ読み方（取得つきの {@link ImageProvider.Web}・基準のディレクトリ）を渡す。差し替えたら画像の要素を組み直す。
     */
    public void imageProvider(ImageProvider provider) {
        images = provider != null ? provider : ImageProvider.standard();
        imagesArrived();
    }

    /**
     * 画像の取得と復号が済んだ（M3f-8・決定 BZ）: 画像の要素と、背景かマスクが画像を引く要素（M9-3B）を台帳の {@link ChangeKind#REPLACED} で
     * 知らせ、箱の木がその要素の固有の大きさを引き直す（スタイルは解き直さない）。取得の済んだ回ごとに 1 度呼ぶ（文書の要素と箱の木を 1 度
     * たどる。フレームごとには呼ばない）。
     */
    public void imagesArrived() {
        HtmlNode root = rootNode();
        if (root == null) return;
        ChangeLedger ledger = interactionState.changeLedger();
        java.util.ArrayDeque<HtmlNode> stack = new java.util.ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            HtmlNode n = stack.pop();
            if (n.nodeType == io.github.bulixengine.core.dom.node.NodeType.ELEMENT
                    && (n.is(io.github.bulixengine.core.dom.element.ElementRole.IMG)
                    || (n.is(io.github.bulixengine.core.dom.element.ElementRole.VIDEO) && n.hasAttribute("poster")))) {
                ledger.append(n, ChangeKind.REPLACED);
            }
            for (HtmlNode c : n.children()) stack.push(c);
        }
        v3.imageLayerElements(n -> ledger.append(n, ChangeKind.REPLACED));
    }

    /** 画像の固有の画素数: ホストの解決（{@code PaintServices#intrinsicSize}。MOD の画像の登録簿）が先、無ければこのビューの画像の読み方。 */
    private int[] imageSize(String src) {
        int[] s = io.github.bulixengine.core.paint.PaintServices.intrinsicSize(src);
        return s != null ? s : images.intrinsicSize(src);
    }

    /**
     * ラスタの画像の画素（このビューの画像の読み方。ホストが描く画像は画素を持たない）。inline の SVG の要素のマスクの層が文書の外の画像を
     * 描くのに箱の組み立てが引く（M9-3B ②）。
     */
    private io.github.bulixengine.core.raster.Pixmap imagePixels(String src) {
        var img = images.load(src, 0, 0);
        return img == null ? null : img.pixmap();
    }

    /** 画像としての SVG の文書: ホストの取得元（{@code PaintServices#svg}。MOD の資源）が先、無ければこのビューの画像の読み方（M9-3B ②）。 */
    private io.github.bulixengine.core.raster.svg.SvgImage svgImage(String src) {
        var s = io.github.bulixengine.core.paint.PaintServices.svg(src);
        return s != null ? s : images.svg(src);
    }

    /**
     * 直近のフレームの不変描画シーンと動的状態から {@link SceneHitTest.Context} を組み立てる。動く箱は描いた時刻の姿勢で当てる
     * （{@link #hitTrees}。M9-4 ⑥）。
     */
    public SceneHitTest.Context hitTestContext() {
        return hits.context(hitTrees(), userPaintOffsets.isEmpty(), document);
    }

    /**
     * 当たり判定の木（決定 DN。M9-4 ⑥）: 描いたフレームが今のシーン・スクロール量・利用者の平行移動のままなら、その木（描いた時刻の変形）。
     * 論理の側が先へ進んだ（組み直した・スクロールした・動かした）ら、まだ描いていない今の木。描画の側は確定したフレームを自分の時刻で描き進める
     * ので（M3f-7）、論理の側の時刻で当てると、見えている位置と当たる位置がずれる。
     */
    private PropertyTrees hitTrees() {
        PropertyTrees now = propertyTrees();
        RenderFrame d = drawn;
        if (now == null || d == null || d.scene() == null) return now;
        PropertyTrees shown = d.scene().properties();
        return d.scene().scene() == v3.scene() && shown.scroll == now.scroll && d.offsets() == userPaintOffsets ? shown : now;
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

    public SceneHit localCoords(String elementId, double pixelX, double pixelY) {
        HtmlNode target = findNode(elementId);
        return target == null ? null : SceneHitTest.localCoords(scene(), hitTestContext(), target, target.hasNodeId() ? target.nodeId() : 0, pixelX, pixelY);
    }

    /** シーン内の要素 {@code node} の解決済み位置・大きさ（無ければ null）。 */
    public SceneLocation locate(HtmlNode node) {
        return BoxLayoutQuery.locate(v3.scene(), propertyTrees(), node);
    }

    /** 要素の層の全部（段組の列ごとの断片。無ければ空）。 */
    public java.util.List<SceneLocation> locateAll(HtmlNode node) {
        return BoxLayoutQuery.locateAll(v3.scene(), propertyTrees(), node);
    }

    /** DOM の {@code id} 属性（または節の鍵）が {@code id} の要素の、シーンの上の解決済みの位置・大きさ（無ければ null）。 */
    public SceneLocation locate(String id) {
        return SceneQuery.locateById(v3.scene(), propertyTrees(), id);
    }

    /**
     * 描画 ID・ネットワーク ID が指す節。ID を節へ解決する境界はここ（と {@link HtmlNode#getNodeById}）だけで、状態や座標はこの先ずっと
     * ノードをキーにして持つ。文書が無い・該当が無いときは null。
     */
    public HtmlNode findNode(String nodeId) {
        HtmlNode root = rootNode();
        return root != null ? root.getNodeById(nodeId) : null;
    }

    /** 対話状態（hover / active / focus）の持ち主になる節。擬似要素（{@code x_before}）とその中の文字は DOM に無いので、要素（{@code x}）へ読み替える。 */
    public HtmlNode findInteractiveNode(String baseId) {
        if (baseId == null || baseId.isEmpty()) return null;
        HtmlNode node = findNode(baseId);
        return node != null ? node : findNode(generatedContentOwnerId(baseId));
    }

    private static String generatedContentOwnerId(String id) {
        String base = id.endsWith("_txt") ? id.substring(0, id.length() - "_txt".length()) : id;
        for (String suffix : new String[]{"_before", "_after", "_marker"}) {
            if (base.length() > suffix.length() && base.endsWith(suffix)) return base.substring(0, base.length() - suffix.length());
        }
        return base;
    }

    /** 押下中の節の ID（無ければ空。節は {@link InteractionState} が唯一の持ち主で、書くのは {@link DomEdits}）。 */
    public String activePressedId() {
        HtmlNode active = interactionState.activeNode();
        return active != null ? active.key() : "";
    }

    /** フォーカス中の節の ID（無ければ空）。 */
    public String focusedId() {
        HtmlNode focused = interactionState.focusedNode();
        return focused != null ? focused.key() : "";
    }

    // ------------------------------------------------------------------
    // 文書
    // ------------------------------------------------------------------

    public Document document() { return document; }

    /** 文書のルート。文書が無ければ null。 */
    public HtmlNode rootNode() { return document != null ? document.root : null; }

    /** 公開面の {@link io.github.bulixengine.web.Document}。文書が無い・実装でないときは null。 */
    public io.github.bulixengine.web.Document domDocument() {
        return document != null && document.root instanceof io.github.bulixengine.web.Document doc ? doc : null;
    }

    /** 文書を結ぶ（文書の外へ出ていくイベントの送り先・変更の知らせ・CSSOM View の読み口）。続けてホストへ知らせる。 */
    public void setDocument(Document document) {
        endLifetimeIfReplaced(this.document, document);
        if (document != null && (this.document == null || this.document.root != document.root)) documentGeneration++;
        this.document = document;
        if (document != null && document.root instanceof HtmlDocument live) {
            live.setInteractionState(interactionState);
            if (boxLayoutQuery == null) { // スクロールの口はスクロール量だけの更新（ホイールと同じ）。面は問いのスレッドで選ぶ（M8-21）
                boxLayoutQuery = new BoxLayoutQuery(scrollState, requests::reposition, this::queryFrame, smoothScrolls);
            }
            live.setLayoutQuery(boxLayoutQuery);
            edits.attach(live, host);
        }
        host.documentAttached(document);
    }

    /** 文書の {@code <script>} を動かすホスト（M6f-3C。null なら動かさない）。 */
    private io.github.bulixengine.host.ScriptHost scripts;

    /** 文書の {@code <script>} を {@code host} で動かす（null で動かさない。次の読み込みから）。 */
    public void scripts(io.github.bulixengine.host.ScriptHost host) { this.scripts = host; }

    /**
     * ローカルの HTML を読み込んで、このビューの文書にする。スクリプトのホストがあれば {@code </script>} ごとに解析を止めてスクリプトを動かし、
     * 最後に {@code DOMContentLoaded}・{@code load} を送る（{@link DocumentScripts}）。
     */
    public void loadLocalHtml(String html, int width, int height) {
        DocumentScripts.load(this, scripts, html, width, height);
    }

    /** 解析を進めて増えた作者スタイル（{@code <style>}・{@code <link>}）を当てる（M6f-3C。同じなら何もしない）。 */
    void parsedStylesChanged(String authorCss) {
        Document doc = document;
        if (doc == null || Objects.equals(doc.authorCss, authorCss)) return;
        doc.authorCss = authorCss;
        doc.rebuildSheet(rootW, rootH, devicePixelRatio);
        interactionState.invalidateAll();
        markInvalidation(InvalidationLevel.RELAYOUT);
    }

    /** パース済みのテンプレートから作った {@link Document} を、指定の大きさ（0 以下なら今の大きさ）でこのビューの文書にする。 */
    public void loadTemplateDocument(Document parsedDoc, int width, int height) {
        if (parsedDoc == null) return;
        installDocument(parsedDoc.root, parsedDoc.authorCss, width > 0 ? width : (rootW > 0 ? rootW : 854), height > 0 ? height : (rootH > 0 ? rootH : 480));
    }

    /** 新しい文書を入れる（前の文書の状態は {@link #close()} で全て捨てる）。 */
    public void installDocument(HtmlNode rootNode, String authorCss, int width, int height) {
        close();
        setRootSize(width, height);
        Document doc = new Document(rootNode, null, authorCss);
        doc.rebuildSheet(width, height, devicePixelRatio);
        setDocument(doc);
        startDocument(doc);
    }

    /**
     * ホストが生きている文書の木を中身ごと差し替えた後で（同じ文書のハンドルのまま。採用と節の状態の持ち越しは呼ぶ側）、スタイルシートと全体を
     * 組み直す。{@link #close()} しないので、補間の状態・キャンバスの画素・タイマーは残る。文書が無ければ何もしない。
     */
    public void reloadDocumentInPlace(String authorCss, int width, int height) {
        Document doc = document;
        if (doc == null) return;
        boolean resized = rootW != width || rootH != height;
        setRootSize(width, height);
        if (!Objects.equals(doc.authorCss, authorCss) || doc.sheet == null) {
            doc.authorCss = authorCss;
            doc.rebuildSheet(width, height, devicePixelRatio);
        } else if (resized) { // ビューポートだけが変わったときは CSS を読み直さず、@media の条件だけ評価し直す
            doc.sheet.updateMediaEnvironment(doc.sheet.mediaEnvironment().withSize(width, height));
        }
        startDocument(doc);
    }

    /** 入れた（中身を差し替えた）文書を結び、全体を 1 フレーム組む。 */
    private void startDocument(Document doc) {
        host.initializeBindings(doc.root);
        host.tickLocalVariables(doc.root);
        interactionState.invalidateAll();
        v3.reset();
        v3Frame(true);
    }

    /**
     * ResizeObserver / IntersectionObserver へ知らせる（シーンを組み直した・見える範囲が変わった）。CSSOM の問いの前に組んだときは知らせず、次の
     * フレームに回す（M8-21。知らせはフレームの段で 1 度）。
     */
    private void notifyLayout() {
        if (document == null || !(document.root instanceof HtmlDocument live) || !v3.hasScene()) return;
        if (answering) {
            layoutUnnotified = true;
            return;
        }
        layoutUnnotified = false;
        live.notifyLayoutObservers();
    }

    /**
     * このビューの論理のスレッドを結ぶ（ホストの口。M8-21）。CSSOM の問いは、その上（呼び手のスレッドで回す論理が空いているときの呼び手を含む）
     * からなら未反映の変更を組んでから、ほかのスレッドからなら確定したフレームから答える。
     */
    public void logicLoop(LogicLoop loop) { logic = loop; }

    /**
     * CSSOM の問いに答える面（M8-21。決定 DP）: 論理のスレッドの上なら、未反映の変更をフレームと同じ経路で組んだ今のシーンと木。ほかのスレッドなら
     * 確定したフレームのシーンと木。シーンがまだ無ければ null。
     */
    BoxLayoutQuery.Frame queryFrame() {
        LogicLoop l = logic;
        return l == null ? settledFrame() : l.read(this::settledFrame, this::committedQueryFrame);
    }

    /** 論理のスレッドの問いの面: 台帳・予約に組んでいない変更があれば、先に組む（フレームの段の中の問いは組み立ての途中なので組まない）。 */
    private BoxLayoutQuery.Frame settledFrame() {
        Document doc = document;
        if (doc == null || doc.root == null) return null;
        if (!framing && !answering && v3.hasScene() && changedForQuery(doc)) {
            answering = true;
            try {
                buildPending();
            } finally {
                answering = false;
            }
            builtAhead = true;
        }
        DisplayScene s = v3.scene();
        return s == null ? null : new BoxLayoutQuery.Frame(s, propertyTrees(), doc.sheet);
    }

    /**
     * 問いの前に組む変更があるか: スクロール量だけの変化は組まない（位置は今のスクロール量の木で読む）。台帳のほかの変化・全体の組み直しの要求・
     * 採用した規則の変化は組む。
     */
    private boolean changedForQuery(Document doc) {
        return requests.level().ordinal() > InvalidationLevel.REPOSITION.ordinal()
                || interactionState.changeLedger().pendingOtherThan(ChangeKind.SCROLL) || doc.adoptedRulesChanged();
    }

    /** ほかのスレッドの問いの面: 最後に確定したフレーム（まだ無ければ null）。 */
    private BoxLayoutQuery.Frame committedQueryFrame() {
        RenderFrame f = committed;
        Document doc = document;
        return f == null || f.scene() == null ? null : new BoxLayoutQuery.Frame(f.scene().scene(), f.scene().properties(), doc != null ? doc.sheet : null);
    }

    /** 問いの前に組んだ結果を、まだフレームに出していないか（ホストはこれも起床の条件に入れる。M8-21）。 */
    public boolean builtAhead() { return builtAhead; }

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
     * 掛かる規則が替わったなら全ての要素を、そうでなければ候補を DPR で選ぶ画像だけを解き直す（{@code V3Frame}。M9-3B ②。以前は全体を作り直した）。
     */
    public void setDevicePixelRatio(float dppx) {
        if (dppx <= 0 || Math.abs(dppx - devicePixelRatio) < 0.001f) return;
        this.devicePixelRatio = dppx;
        Document doc = document;
        if (doc == null || doc.root == null) return;
        if (doc.sheet != null) doc.sheet.updateMediaEnvironment(doc.sheet.mediaEnvironment().withResolution(dppx));
        requestRender();
    }

    /**
     * ビューポート（文書全体のスクロール）のスクロールバーを描くか（既定は描く。M8-23）。消してもホイール・キー・{@code scrollTo} では
     * スクロールする（ブラウザのスクロールバーを隠す起動の設定・WebView のスクロールバーの切り替えと同じ）。要素のスクロールバーは変えない。
     */
    public void setViewportScrollbars(boolean shown) {
        v3.viewportScrollbars(shown);
        markInvalidation(InvalidationLevel.RELAYOUT); // 次のフレームでシーンを組み直す（設定は稀なので全体で）
        requestRender();
    }

    public InvalidationLevel invalidationLevel() { return requests.level(); }

    public void markInvalidation(InvalidationLevel level) { requests.mark(level); }

    /** 状態変化に伴う部分木の再スタイル（必要に応じて再レイアウトまたは再描画へ分岐）を要求する。 */
    public void requestRestyle() { requests.request(InvalidationLevel.RESTYLE); }

    /** DOM 変更に伴う再レイアウトを要求する（変更は台帳から読む。RELAYOUT は全体の作り直し）。 */
    public void requestRender() { requests.request(InvalidationLevel.RESTYLE); }

    /**
     * スクロール量だけが変わった更新を要求する。シーンは作り直さず、スクロールコンテナの中身の節を動かして済ませる
     * （範囲を越える・ほかに変化がある・アンカーが追従するときは、作り直す）。
     */
    public void requestScrollReposition() { requests.reposition(); }

    /**
     * ビューポートの大きさの変更を予約する。同じフレームに何度呼ばれても反映は描画キューで 1 回にまとめ、連続したリサイズ中はレイアウトの重さに
     * 応じて間引く（{@link #recomputeLayout} は即座に作り直す）。
     */
    public void requestResize(int width, int height) { requests.resize(width, height, rootW, rootH); }

    /** まだ反映していないリサイズの予約があるか（ホストの起床の条件。間引いている間も true）。 */
    boolean resizePending() { return requests.resizePending(); }

    // ------------------------------------------------------------------
    // フレーム
    // ------------------------------------------------------------------

    /** 描画キューから呼ばれる、このビュー 1 回分の無効化処理。 */
    public void flushInvalidation() {
        if (document == null || document.root == null) return;
        HtmlDocument live = document.root instanceof HtmlDocument d ? d : null;
        // コールバックの外で入れたマイクロタスク（ホストのスレッドが直に変えた DOM の MutationObserver の通知など）を動かす（M6f-3B。
        // コールバックの中の分はその終わりに動いている）。中の変更もこのフレームの台帳へ入る
        if (live != null) live.window().performMicrotaskCheckpoint();
        smoothScrolls.advanceTo(nowMs()); // 減速して近づけるスクロールを、補間と同じビューの時刻で進める
        // 量が変わったスクロールの箱へ scroll を送る（ビューポートは文書へ、泡立つ。要素へは泡立たない。CSSOM View §13.1。M8-23）。
        // 受け手の変更はこのフレームの台帳へ入る
        // 受け手の無い箱には作らない（既定動作が無いので見えない。スクロールのフレームで確保しない）
        scrolledNow.clear();
        scrollState.takeScrolled(scrolledNow);
        for (int i = 0, n = scrolledNow.size(); i < n; i++) {
            HtmlNode s = scrolledNow.get(i);
            if (!s.isListenedFor("scroll")) continue;
            if (s.parent() == null) s.dispatchEvent(new io.github.bulixengine.core.dom.node.CoreUIEvent("scroll", true, false, 0));
            else if (s.isConnected()) s.dispatchEvent(new io.github.bulixengine.core.dom.node.CoreUIEvent("scroll", false, false, 0));
        }
        scrolledNow.clear();
        host.afterScrollSteps(); // スクロール量の決まった後、再スタイルの前（ホストが止まったポインタの下の :hover を当て直す）
        // 時間で動くスタイル（opacity / transform / 色以外のトランジションと @keyframes）を進める。動いているうちは毎フレーム再スタイル
        if (interactionState.advanceAnimations(nowMs())) requestRestyle();
        framing = true;
        try {
            buildPending();
        } finally {
            framing = false;
        }
        builtAhead = false;
        // 監視を始めた観測者へ最初の 1 回と、CSSOM の問いの前に組んだシーンの知らせを渡す（このフレームで組み直したなら notifyLayout が渡し済み）
        if (live != null && (layoutUnnotified || live.layoutObserversAdded())) notifyLayout();
    }

    /**
     * 台帳と予約の変更を組む 1 本の経路（フレームの段 {@link #flushInvalidation} と、論理のスレッドの CSSOM の問いの前 {@link #settledFrame}。M8-21）:
     * 採用した規則・止まった補間の重ねの文脈を台帳へ入れて凍結し、再スタイル・レイアウト・シーンを済ませ、補間の表を公開する。フレームの外
     * （問いの前）の組み立てが始めた補間は次のフレームの時刻に始める（{@link #v3Frame}）。
     */
    private void buildPending() {
        if (document.adoptedRulesChanged()) { // 採用したシートが変わった（HtmlDocument#adoptedCss）: シートを作り直して全体を解き直す
            document.rebuildSheet(rootW, rootH, devicePixelRatio);
            interactionState.invalidateAll();
            markInvalidation(InvalidationLevel.RELAYOUT);
        }
        ChangeLedger ledger = interactionState.changeLedger();
        v3.beforeFreeze(interactionState, document.sheet);
        try {
            // 時刻が進んで止まった・終わった補間の節は重ねの文脈を出る（M3g-7）: 変わった節を台帳へ足し、この世代の組み立てが箱を作り直す
            v3.stackingMotion(stackingSource.get(), ledger);
            ledger.freeze(); // 変更台帳を凍結（時間で動くスタイルの印も、この世代に入るよう進めたあとで）。変化は全て台帳から読む
            flushFrozen();
        } finally {
            interactionState.publishMotion(); // 組んだ補間を不変の表にして公開する（M9-4 ③ の 1・⑦）
        }
    }

    /** 次のフレームで動かすものがあるか（コールバックの外で入れたマイクロタスク・最初の知らせを待つ交差と大きさの観測者）。 */
    public boolean observersPending() {
        if (document == null || !(document.root instanceof HtmlDocument live)) return false;
        return live.layoutObserversAdded() || live.window().hasPendingMicrotasks();
    }

    /** {@link #flushInvalidation} の、台帳を凍結した後。 */
    private void flushFrozen() {
        boolean resize = requests.resizeDue(rootW, rootH, v3.hasScene(), clock.nanos() - lastLayoutFinishedNanos, lastLayoutCostNanos);
        InvalidationLevel level = requests.consume();
        // スクロールの窓が帯の半分より動いたら、要求が無くても（スクロール量を直に書いた・滑らかなスクロールが進んだ）新しく窓に入ったチャンクを組む（M3d-1）
        boolean windowMoved = v3.windowMoved(scrollState);
        if (!windowMoved && requests.idle(resize, level, v3.hasScene())) {
            idleFrames++;
            return;
        }
        // 入口は台帳 1 本。スクロール量だけの変化は中身の節を動かし、それ以外は増分で組み直す
        boolean scrollOnly = requests.takeScrollOnly(level);
        if (level == InvalidationLevel.RELAYOUT) v3.rebuildKeepingHistory(); // 全体の作り直しの要求: 前回の木と記憶を捨てる（書体の変化など）
        if (resize) recomputeLayout(requests.pendingW(), requests.pendingH());
        else if (scrollOnly && !v3.followsScroll() && !windowMoved) {
            // アンカーが追従せず、スクロールの窓が帯の中にあれば、シーンは同じ（M3d-1。窓が動いたら新しく入ったチャンクを組む）
            scrolled();
            scrollTranslatedFrames++;
        } else {
            if (scrollOnly) scrollFallbackFrames++;
            v3Frame(false);
        }
    }

    /**
     * ビューポートを変更してレイアウト・シーンを作り直す。大きさだけの変化は増分（{@link V3Frame}）、同じ大きさでの呼び出し
     * （画像の到着など台帳の外の変化）は全体を組み直す。
     */
    public void recomputeLayout(int newRootW, int newRootH) {
        boolean sameSize = rootW == newRootW && rootH == newRootH;
        setRootSize(newRootW, newRootH);
        requests.resized(newRootW, newRootH);
        Document doc = document;
        if (doc == null || doc.root == null) return;
        long startedAt = clock.nanos();
        // @media はシートを読み直さず、新しいビューポートで条件だけ評価し直す（解き方の差し替えで全ての要素を解き直す）
        if (doc.sheet == null) {
            doc.rebuildSheet(newRootW, newRootH, devicePixelRatio);
            interactionState.invalidateAll();
        } else if (!sameSize) {
            doc.sheet.updateMediaEnvironment(doc.sheet.mediaEnvironment().withSize(newRootW, newRootH));
        }
        v3Frame(sameSize);
        lastLayoutFinishedNanos = clock.nanos();
        lastLayoutCostNanos = lastLayoutFinishedNanos - startedAt;
    }

    /** 新経路の 1 フレーム（{@code full} なら台帳を読まずに全体を作り直す）。 */
    private void v3Frame(boolean full) {
        if (document == null || document.root == null) return;
        interactionState.bindStyleSheet(document.sheet); // DOM の変更を規則の範囲（兄弟・祖先）へ広げる無効化セットを引くシート
        // 全体の作り直しは DOM を全て読むので、溜まっている変更（文書を入れたときの invalidateAll など）もこのフレームで消化する。
        // 凍結しておかないと、次のフレームが同じ変更を読んで、もう一度全体を組み直す（静止フレームにならない）
        if (full) interactionState.changeLedger().freeze();
        // 3D の記述（属性・束縛）を世界へ写す: 全体を組むフレームは文書の全部、ほかは台帳が触れたシーンだけ（M5-4 ⑤）
        if (full) scene3d.syncAll(document.root);
        else scene3d.syncChanges(document.root, interactionState.changeLedger());
        // フレームの外の組み立て（文書を読み込んだ・大きさを替えた）が始めた補間は、次のフレームの時刻に始める（保留の開始。M9-4 ⑦）
        io.github.bulixengine.core.css.StyleAnimator animator = interactionState.animator();
        animator.pendingStarts(!framing);
        boolean changed;
        try {
            changed = v3.frame(document, full ? null : interactionState.changeLedger(), rootW, rootH, devicePixelRatio, env, interactionState,
                    scrollState, host.fontResolver(), stackingSource);
        } finally {
            animator.pendingStarts(false);
        }
        interactionState.publishMotion(); // 組み立てが始めた補間を公開する（property tree・当たり判定・CSSOM はこの表を読む。M9-4 ⑦）
        if (!changed) { // シーンが前回のまま: スクロールの変化は描画器が中身の節の移動で足す
            scrolled();
            return;
        }
        paintVersion++;
        v3.takeScrollChange(scrollState); // 組み直したシーンは今のスクロール量で描く
        notifyLayout();
    }

    /** シーンを組み直さずにスクロール量だけが変わった（中身の節の移動は描画器が足す）: 描く絵の版を進める。 */
    private void scrolled() {
        if (!v3.takeScrollChange(scrollState)) return; // スクロールコンテナが動いていない
        paintVersion++;
        notifyLayout(); // 見えている範囲が変わった: 交差の観測者へ知らせる（大きさの観測者は変わらないので知らせない）
    }

    /** 診断: スクロールだけの更新をシーンを組み直さずに済ませた回数（このビュー）。 */
    public long scrollTranslatedFrames() { return scrollTranslatedFrames; }

    /** 診断: 解き直した節（要素と文字の節）の累計（このビュー。計測が 1 フレームの差を取り、Chrome の解き直した要素の数と照らす。M8-14）。 */
    public long restyledNodes() { return v3.restyledNodes(); }

    /** 診断: 整形し直した箱の累計（このビュー。整形の記憶が外れて組んだ箱。Chrome の組み直した数と照らす。M8-14）。 */
    public long laidOutBoxes() { return v3.laidOutBoxes(); }

    /** 診断: スクロールだけの更新なのに、アンカーの追従のためにシーンを組み直した回数（このビュー）。 */
    public long scrollFallbackFrames() { return scrollFallbackFrames; }

    /** 診断: 何も無効化されていなかったために早期に返したフレームの数（このビュー）。 */
    public long idleFrames() { return idleFrames; }

    /**
     * 文書の DOM が替わる（別の文書を読み込んだ・ビューを閉じた）なら、前の DOM の寿命を終える: 前の Window へ {@code pagehide} を
     * 知らせ（Java UI の Mount はここで閉じる。M6f-6A）、要素の振る舞いを切る。同じ DOM を包み直すだけなら何もしない。
     */
    private static void endLifetimeIfReplaced(Document previous, Document next) {
        if (previous == null || !(previous.root instanceof HtmlDocument old)) return;
        if (next != null && next.root == old) return;
        old.endLifetime();
    }

    /** 文書と、文書に属する状態（シーン・対話状態・補間・タイマー・3D・バインディング・入力の途中経過）を全て捨て、ホストへ知らせる。 */
    @Override
    public void close() {
        userPaintOffsets = PaintOffsets.EMPTY;
        committed = null;
        drawn = null;
        builtAhead = layoutUnnotified = false;
        hits.forget();
        paintVersion++;
        if (document != null && document.root instanceof HtmlDocument live) live.setDomChangeListener(null);
        endLifetimeIfReplaced(document, null);
        document = null;
        v3.reset();
        env.clear();
        interactionState.clear();
        requests.clear();
        inputState.clear();
        viewMotion.clear();
        cachedDynState = null;
        cachedScrollTrees = null;
        cachedTransform = null;
        subscriptions.clear();
        dataBindings.clear();
        virtualListBindings.clear();
        timers.clear();
        scene3d.clear();
        host.closed();
    }
}
