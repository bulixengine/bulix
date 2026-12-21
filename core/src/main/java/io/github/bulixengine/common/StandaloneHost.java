package io.github.bulixengine.common;
import io.github.bulixengine.platform.window.Clipboard;

import io.github.bulixengine.platform.window.CursorShape;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.WindowEvents;

import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.paint.ExcludedNodes;
import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.core.paint.PreparedFrame;
import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.core.paint.RenderFrame;
import io.github.bulixengine.core.paint.resource.ImageProvider;
import io.github.bulixengine.core.paint.scene.SceneAnimations;
import io.github.bulixengine.core.paint.scene.SceneHitTest;
import io.github.bulixengine.core.text.font.SystemFonts;
import io.github.bulixengine.core.text.model.FontResolver;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Minecraft なしで HTML/CSS を「生きた画面」として動かす窓のホスト（M4-4b。以前の {@code StandaloneView}）。1 画面の核 {@link EngineView}
 * と入力の部品 {@link UiInput} を持ち、ここが持つのは表示領域の大きさ・クリップボードの接続・描画ループだけ。窓の入力
 * （{@link #mouseMove} / {@link #mouseButton} / {@link #scroll} / {@link #keyDown} / {@link #charTyped} ほか）は、窓の座標を CSS px
 * （文書の左上が原点）にして入力の振り分け {@link InputRouter}（{@link UiInput#router()}）へ渡す。キーは GLFW のキーコード（{@link Keys}）。
 *
 * <p><b>スレッド（M3f-6。計画書 §3.5c・決定 CE）</b>: 論理の側（DOM・タイマー・入力・再スタイル・レイアウト・シーン）は論理のスレッド
 * {@link LogicLoop} で動き、描画の側（{@link #draw}）は論理の側が最後に確定したフレーム（{@link EngineView#committedFrame}）を参照で読んで描く
 * だけ。{@link #frame} は「論理のスレッドに次のフレームを頼む（{@link #requestFrame}）」と「確定したフレームを描く」を続けて呼ぶ。
 * 論理のスレッドを呼び手のスレッドで回す（既定。{@link LogicLoop#CALLER}）と、頼んだフレームは戻る前に組み終わるので、描くのは今のフレーム。
 * ワーカー（{@link LogicLoop#worker}）を渡すと、描画のスレッドは論理の側を待たず、新しいフレームが確定するまで前のフレームを描き続ける
 * （初めは地の色だけ）。入力の口はどのスレッドから呼んでもよく、入れた順に論理のスレッドで動く。答えを返す口は、論理のスレッドが戻るまでに
 * 答えればその答えを、まだなら確定したフレームから答える（{@link LogicLoop#answer}）。{@link #ui()}・{@link #root()}・{@link #document()} ほか
 * 論理の側の物は論理のスレッドで触る（ほかのスレッドからは {@link #post}）。</p>
 *
 * <p><b>起床（M6a-1。決定 DK）</b>: {@link #needsFrame}・{@link #untilWakeMs} は読むだけで、論理のスレッドに仕事を入れない。答えるのは
 * 描画の側（まだ描いていない確定したフレーム・補間・画像の到着）、片付けていない入力（{@link LogicLoop#pendingWork}）、論理の側が仕事を
 * 片付けるたびに公開する起床の条件（{@link Wake}: 今フレームが要るか・いちばん早いタイマーの時刻）。タイマーはあるだけでは起こさず、
 * 期限に起こす。論理の側が仕事を片付けたとき・画像が届いたときは {@link #onWake} の口を呼び、眠っている窓のスレッドを起こす。</p>
 */
public final class StandaloneHost implements AutoCloseable {

    /**
     * 窓のためのビューのフック: フォントと、アニメーションの時刻（フレームの時刻）だけを差し込む。最初のフレームの前はフレームの時刻が無いので
     * ビューの時計の時刻を答える（窓はフレームに同じ壁時計の時刻を渡す）。
     */
    private final class Hooks implements ViewHost {
        @Override
        public FontResolver fontResolver() {
            return fonts;
        }

        @Override
        public long nowMs(Clock clock) {
            return framed ? lastNow : clock.millis();
        }

        @Override
        public void afterScrollSteps() {
            router.hoverAfterScroll(); // スクロールで中身が止まったポインタの下を動いたら :hover を当て直す（このフレームの再スタイルに入る）
        }

        @Override
        public void documentAttached(Document document) {
            // 文書の Window のタイマーをこのビューの登録簿へ（公開の View は onDocument で自分の口に差し替える）
            if (document.root instanceof io.github.bulixengine.core.dom.node.HtmlDocument d) d.window().attach(new WindowTimers(ui.timers()));
            onDocument.accept(document);
        }

        @Override public void closed() { onClosed.run(); }

        @Override public void runInlineAction(HtmlNode node, io.github.bulixengine.web.Event event, String action) { input.runInlineAction(node, event, action); }
    }

    /** 文書を入れた直後（スクリプトの前。ビューの面が新しい文書の Window にタイマーの口を差し込む。M6f-3C）。 */
    private volatile Consumer<Document> onDocument = d -> { };

    /** {@code action} を文書を入れた直後に呼ぶ（最初のスクリプトより前。ビューの面の口）。 */
    void onDocumentAttached(Consumer<Document> action) {
        onDocument = action;
    }

    /** 文書の状態を全て捨てた後（次の文書の前と閉じるとき。論理の側。最初の文書の前にも 1 度来る）。 */
    private volatile Runnable onClosed = () -> { };

    /** {@code action} を文書の状態を全て捨てた後に呼ぶ（ビューの面の口。M6f-7G-4）。 */
    void onDocumentClosed(Runnable action) {
        onClosed = action;
    }

    /**
     * 論理の側が仕事を片付けるたびに公開する起床の条件（M6a-1）。
     *
     * @param now   今フレームが要るか（再描画の求め・無効化・台帳・補間・スクロールの減速・{@code requestAnimationFrame}・3D の変更）
     * @param dueMs いちばん早いタイマーの時刻（{@code clock} のミリ秒。無ければ {@link Long#MAX_VALUE}）
     * @param clock ビューの時計（タイマーの時刻はこの時計で比べる）
     */
    private record Wake(boolean now, long dueMs, Clock clock) {
        /** 今から次に起きるまでのミリ秒（0 = 今。{@link Long#MAX_VALUE} = 知らせが来るまで）。 */
        long untilMs() {
            if (now) return 0;
            if (dueMs == Long.MAX_VALUE) return Long.MAX_VALUE;
            return Math.max(0, dueMs - clock.millis());
        }
    }

    private volatile int width;
    private volatile int height;
    /** 面の DPR（1 CSS px の画素数）。ビュー（{@code @media (resolution)}・{@code srcset}）と描画器の大きさが読む唯一の値（M6a-6）。 */
    private volatile float devicePixelRatio;
    private final FontResolver fonts;
    private final LogicLoop loop;
    private final EngineView ui;
    private final UiInput input;
    private final InputRouter router;
    /** 頁から窓を操作する口（M6c ②。窓の側は {@link WindowedView} が繋ぐ）。 */
    private final WindowControls windowControls = new WindowControls(this::post);

    // ---- 論理の側（論理のスレッドだけが読み書きする） ----
    /** 前に確定したフレームのシーンの根（変わったら補間の続く時刻を求め直す）。 */
    private Object lastSceneRoot;
    private boolean committedOnce;
    private boolean redraw = true;
    private boolean animating;
    private long compositorUntil;
    private int lastPaintVersion = -1;
    private long lastNow;
    /** 1 度でもフレームを組んだか（それまでは {@link #lastNow} がフレームの時刻でない）。 */
    private boolean framed;
    /** 直近に確定したフレームで見た 3D ワールドの変更回数の合計（変わっていれば確定し直す）。 */
    private long sceneSignature;
    private long lastFlushNs = -1;

    // ---- 論理の側と描画の側の受け渡し ----
    /** 頼まれた次のフレームの時刻と、強制か（{@link #requestFrame}。まとめて 1 回組む）。 */
    private volatile long tickAt;
    private volatile boolean tickForced;
    private final AtomicBoolean tickQueued = new AtomicBoolean();
    private final Runnable tickTask = this::tick;
    private volatile InputFacts facts = InputFacts.NONE;
    /** 論理の側の起床の条件（仕事を片付けるたびに論理のスレッドが書く。初めは「今」）。 */
    private volatile Wake wake = new Wake(true, Long.MAX_VALUE, Clock.SYSTEM);
    /** 論理の側が仕事を片付けた・画像が届いたときに呼ぶ（眠っている窓のスレッドを起こす。どのスレッドからも呼ばれる）。 */
    private volatile Runnable waker = () -> { };
    /** 画像の取得の到着の知らせを外す口（{@link #images} で結んだもの）。 */
    private Runnable unhookImages = () -> { };
    private volatile String timings = "";
    /** {@link #close} を呼んだ（論理の側の頼みのフレームと入力を捨てる）。 */
    private volatile boolean closing;
    /** 文書を外し終えたら完了する結果（{@link #beginClose}。閉じ始める前は null）。 */
    private CompletableFuture<Void> closed;

    // ---- 描画の側（描画のスレッドだけが読み書きする） ----
    /** ビューの描画器が前に描いたもの（追加の出力はそれぞれ自分の {@link DrawTarget} を持つ。M6f-7B）。 */
    private final DrawTarget mainTarget = new DrawTarget();
    /** 前に描いたフレームのシーンの根と、そのシーンの補間（{@code @keyframes}・層の命令の補間）を描き続ける終わりの時刻（M3f-7）。 */
    private Object drawnSceneRoot;
    private long drawnUntil;
    /** 画像の取得の口（{@link #images} で渡した読み方の Web の部分。無ければ null）と、前に見た取れた画像の数（画像の取得の世代。決定 CA）。 */
    private volatile ImageProvider.Web webImages;
    /** {@link #images} で渡した画像の読み方そのもの（窓の描画器へ渡す）。 */
    private volatile ImageProvider paintImages;
    private int seenImages = -1;
    /** 確定したフレームがまだ無いときに描く、地の色だけのフレーム。 */
    private final RenderFrame blank = RenderFrame.empty(0L);
    /** 外の事情（画像の取得・書体）で同じフレームでも描き直す求めの回数（描画先ごとに見た回数と比べる。M6f-7B）。 */
    private final java.util.concurrent.atomic.AtomicLong redraws = new java.util.concurrent.atomic.AtomicLong();

    /**
     * 1 つの描画先が前に描いたもの（描画のスレッドだけが読み書きする。M6f-7B）: フレームの値（確定したフレームが同じ実体で、その補間も止まって
     * いれば描かない）・描いた時刻・除いた要素（変われば同じフレームでも描き直す）・見た描き直しの求めの回数。
     */
    static final class DrawTarget {
        private RenderFrame frame;
        private long at;
        private ExcludedNodes exclude;
        private long redraws;
        private long fonts;
    }

    /** ホストが書体の中身を差し替えた回数（公開の {@code invalidate().fonts()}。描画先ごとに見た回数と比べ、違えば全面を描き直す。M6f-7B）。 */
    private final java.util.concurrent.atomic.AtomicLong fontSwaps = new java.util.concurrent.atomic.AtomicLong();

    /** ホストが書体の中身を差し替えた（同じ名前で字形が変わる）: 測り直して組み直し、全ての描画先が次に全面を描き直す。 */
    void hostFontsChanged() {
        if (fonts instanceof HostFonts h) h.clear(); // 拡張の書体の答えと送り幅を忘れる（M6f-7F）
        fontSwaps.incrementAndGet();
        fontsChanged();
    }

    /** HTML なしで空の文書（{@code <html><head/><body/>}）から始める。 */
    public StandaloneHost(int width, int height) {
        this("", width, height);
    }

    public StandaloneHost(String html, int width, int height) {
        this(html, width, height, SystemFonts.system());
    }

    /** このビューの書体の解決（窓の描画器が同じ書体で描く。M6f-7W）。 */
    FontResolver fontResolver() {
        return fonts;
    }

    public StandaloneHost(String html, int width, int height, FontResolver fonts) {
        this(html, width, height, fonts, new LogicLoop(LogicLoop.CALLER));
    }

    /** 論理のスレッド {@code loop} で動かす（窓は {@link LogicLoop#worker}。{@link #close} は自分で作ったワーカーを止める）。 */
    public StandaloneHost(String html, int width, int height, FontResolver fonts, LogicLoop loop) {
        this(html, width, height, 1f, fonts, loop);
    }

    /** 面の DPR {@code devicePixelRatio} で始める（最初の文書をその DPR で組む。後から変えるのは {@link #resize(int, int, float)}）。 */
    public StandaloneHost(String html, int width, int height, float devicePixelRatio, FontResolver fonts, LogicLoop loop) {
        if (!(devicePixelRatio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        this.width = width;
        this.height = height;
        this.devicePixelRatio = devicePixelRatio;
        this.fonts = fonts;
        this.loop = loop;
        this.ui = new EngineView("standalone", new Hooks());
        ui.logicLoop(loop); // CSSOM の問いは論理のスレッドの上なら組んでから、ほかなら確定したフレームから答える（M8-21）
        this.input = new UiInput(ui);
        this.router = input.router();
        loop.afterDrain(this::afterDrain);
        loop.post(() -> {
            long t0 = Clock.SYSTEM.nanos();
            ui.setDevicePixelRatio(devicePixelRatio); // 文書の前に置くので、最初の組み立てがこの DPR の @media で解く
            if (html == null) return; // 最初の文書は後で入れる（ビューの面が時計・スクリプトの口を結んでから。M6f-3C）
            ui.loadLocalHtml(html, width, height);
            timings = "load=" + (Clock.SYSTEM.nanos() - t0) / 1_000_000 + "ms";
        });
    }

    /** 論理のスレッドで {@code task} を動かす（入れた順。ほかのスレッドから DOM・タイマー・ビューを触る口）。 */
    public void post(Runnable task) {
        loop.post(task);
    }

    /** 文書を別の HTML に差し替える（入力中の編集・一覧・スクロール先は捨てる）。 */
    public void load(String html) {
        loop.post(() -> replaceDocument(html));
    }

    /** {@link #load} の論理の側（論理のスレッドで呼ぶ。ビューの面が文書の世代を替える仕事の中から直に呼ぶ）。 */
    void replaceDocument(String html) {
        router.documentReplaced();
        ui.loadLocalHtml(html, width, height);
        lastPaintVersion = -1;
        lastSceneRoot = null;
        redraw = true;
        committedOnce = false;
    }

    /** 論理の実行列（ビューの面がスレッドの条件を確かめる）。 */
    LogicLoop loop() {
        return loop;
    }

    /** 1 画面の核（DOM・タイマー・状態を直接触りたいとき。論理のスレッドで触る）。 */
    public EngineView ui() {
        return ui;
    }

    /** 入力の部品（テキスト欄の編集・{@code <select>} の一覧・フォーカスとポインタの捕捉・スクロール。{@link UiInput}）。 */
    public UiInput input() {
        return input;
    }

    /** 窓の入力の振り分け（ポインタの位置・要素インスペクタを含む。{@link InputRouter}）。 */
    public InputRouter router() {
        return router;
    }

    /** {@code <scene-3d>} の 3D ワールド（{@link Scene3DWorlds}）。 */
    public Scene3DWorlds scene3d() {
        return ui.scene3d();
    }

    /** 文書の DOM。 */
    public HtmlNode root() {
        return ui.rootNode();
    }

    /** {@code requestAnimationFrame} / {@code setTimeout} の登録簿。 */
    public UiTimers timers() {
        return ui.timers();
    }

    /** 文書の DOM（公開 {@link io.github.bulixengine.web.Document} ビュー）。文書が無ければ null。 */
    public io.github.bulixengine.web.Document document() {
        return ui.domDocument();
    }

    /** フォーカス中の要素の id。無ければ空。 */
    public String focusedId() {
        return loop.read(() -> {
            HtmlNode f = ui.interactionState().focusedNode();
            return f != null ? f.key() : "";
        }, () -> facts.focusedId());
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** 面の DPR（{@link #resize(int, int, float)} で最後に渡した値）。描画器はこの値で画素の大きさを決める。 */
    public float devicePixelRatio() {
        return devicePixelRatio;
    }

    /** 直近の再レイアウトの内訳（調べる用）。 */
    public String lastTimings() {
        return timings;
    }

    /** 論理の側が最後に確定したフレーム（別のスレッドへ渡せる不変の値。まだ無ければ null）。 */
    public RenderFrame committedFrame() {
        return ui.committedFrame();
    }

    /** 最後に描いたフレーム（描いた時刻の値。まだ描いていなければ確定したフレーム。M9-4 ⑥）。どのスレッドからでも読める。 */
    public RenderFrame drawnFrame() {
        return ui.drawnFrame();
    }

    // ------------------------------------------------------------------
    // 窓の接続（大きさ・クリップボード・画像・書体・時計）
    // ------------------------------------------------------------------

    /** クリップボードの実体（窓では GLFW のクリップボードにつなぐ）。既定はこのビューの中だけのメモリ。 */
    public void setClipboard(Clipboard clipboard) {
        loop.post(() -> input.textEdit().clipboard(clipboard));
    }

    /** {@link #images} で渡した Web の画像の読み方（無ければ {@code null}。取れた画像の知らせと、窓と一緒に閉じる物）。 */
    ImageProvider.Web webImages() {
        return webImages;
    }

    /** {@link #images} で渡した画像の読み方（無ければ {@code null}。窓の描画器が同じ読み方で描く。M6f-7W）。 */
    ImageProvider paintImages() {
        return paintImages;
    }

    /** 画像の読み方（描画とレイアウトが同じ読み方で引く）。既定は {@link ImageProvider#standard()}。 */
    public StandaloneHost images(ImageProvider provider) {
        paintImages = provider;
        ImageProvider.Web w = provider instanceof ImageProvider.Web x ? x
                : provider instanceof io.github.bulixengine.core.paint.software.OverrideImages o ? o.web() : null;
        // 読み方を替えた時点までの到着は数えない（数えると、何も届いていないのに最初の描画の後に 1 度組み直して描き直していた。M6f-7G-3）
        if (w != null) seenImages = w.arrivals();
        webImages = w;
        unhookImages.run();
        ImageProvider.Web web = webImages;
        unhookImages = web != null ? web.onArrival(this::wake) : () -> { };
        loop.post(() -> {
            ui.imageProvider(provider); // レイアウトも同じ読み方で <img> の固有の大きさを引く（M3f-8）
        });
        return this;
    }

    /** 書体の登録が変わった（{@code @font-face} の取得完了など）。文字の幅が変わりうるので測り直して再レイアウトする。 */
    public void fontsChanged() {
        redraws.incrementAndGet();
        loop.post(() -> {
            ui.markInvalidation(EngineView.InvalidationLevel.RELAYOUT);
            redraw = true;
        });
    }

    /**
     * ホストの画像の出所の答えが変わった（公開の {@code invalidate().images()}。非同期の取得が届いた。M6f-7G）: 画像を引く要素の固有の大きさを
     * 引き直して組み直し（{@link EngineView#imagesArrived}。文字は測り直さない）、描き直す。
     */
    void hostImagesChanged() {
        redraws.incrementAndGet();
        loop.post(() -> {
            ui.imagesArrived();
            redraw = true;
        });
    }

    /** 確定したフレームを組み直さずに描き直す（描画の側だけ。外のテクスチャの中身が変わった。公開の {@code invalidate().paint}。M6f-4B）。 */
    void repaint() {
        redraws.incrementAndGet();
        wake();
    }

    /** 外の事情（画像の取得完了など）で描き直したいとき。 */
    public void invalidate() {
        redraws.incrementAndGet();
        loop.post(() -> redraw = true);
    }

    /** このビューの時計を差し替える（間引き・アニメーション・ダブルクリック・タイマー。テストは {@link Clock.Manual} を渡して実時間を待たない）。 */
    public void clock(Clock c) {
        loop.post(() -> ui.clock(c)); // テキスト欄の多重クリックの判定も、既定でビューの時計を読む（TextEditController）
    }

    /**
     * 表示領域の大きさ（CSS px）が変わった。次のフレームで再レイアウトする（連続したリサイズは {@link EngineView} が間引く）。
     * 描画先のバックエンドは呼び出し側が同じ大きさで作り直す。組み直したフレームが確定するまでは、前のフレームを左上に合わせて描く。
     */
    public void resize(int newWidth, int newHeight) {
        resize(newWidth, newHeight, devicePixelRatio);
    }

    /**
     * 表示領域の大きさ（CSS px）と面の DPR を変える（M6a-6。ホストが面の DPR をビューへ渡す唯一の口: 公開 API の面・窓・モニターの移動）。
     * DPR が変われば {@code @media (resolution)}・{@code srcset} を解き直す。描画器は呼び出し側が {@link #devicePixelRatio()} の大きさで作り直す。
     */
    public void resize(int newWidth, int newHeight, float newDevicePixelRatio) {
        if (newWidth <= 0 || newHeight <= 0 || !(newDevicePixelRatio > 0f)) return;
        boolean sized = newWidth != width || newHeight != height;
        boolean scaled = newDevicePixelRatio != devicePixelRatio;
        if (!sized && !scaled) return;
        width = newWidth;
        height = newHeight;
        devicePixelRatio = newDevicePixelRatio;
        loop.post(() -> {
            if (scaled) ui.setDevicePixelRatio(newDevicePixelRatio);
            if (!sized) return;
            router.resized();
            ui.requestResize(newWidth, newHeight);
        });
    }

    /** 点が対話要素の上にあるか（CSS px）。ゲームが、クリックを UI に渡すか自分で処理するかを決めるのに使う。 */
    public boolean isPointerOverUi(double x, double y) {
        return loop.read(() -> ui.isPointerOverUi(x, y), () -> {
            RenderFrame f = ui.drawnFrame();
            return f != null && f.scene() != null && SceneHitTest.isPointerOverUi(f.scene().scene(), frameHitContext(f), x, y);
        });
    }

    /**
     * 点（CSS px）の下のポインタの形（{@link CursorShape#at}。M6c ②。当たり判定は UA の {@code :focus-visible} で全ての要素を当てる）。窓のスレッドが毎回の移動で聞くので、論理のスレッドを待たず、
     * 描いたフレーム（描いた時刻の姿勢。M9-4 ⑥）から答える（Chrome もポインタの形は描いた結果から決めてホストへ送る）。
     */
    public CursorShape cursorAt(double x, double y) {
        InputFacts f = inputFacts();
        if (f.dragging()) return f.dragCursor();
        RenderFrame rf = ui.drawnFrame();
        if (rf == null || rf.scene() == null) return CursorShape.DEFAULT;
        return Cursors.at(SceneHitTest.hitTest(rf.scene().scene(), frameHitContext(rf), x, y));
    }

    /** 頁から窓を操作する口（閉じる・最小化・最大化・元に戻すの求めと窓の状態。M6c ②）。 */
    public WindowControls windowControls() {
        return windowControls;
    }

    /**
     * 点（CSS px）が窓の何か（M6c ②）: 点の下で {@code app-region} を持つか Java から最大化のボタンと示した（{@link WindowControls#setMaximizeButton}）
     * 最も手前の箱が、そのボタンなら最大化のボタン、{@code drag} なら題の棒（その中の {@code no-drag} の箱は頁の中）。値を持たない箱は通り抜ける
     * ので、ボタンの中の文字や子の箱もボタン。窓の系が OS の当たり判定（{@code WM_NCHITTEST}）の中で同期で聞くので、確定したフレームから答える。
     */
    public WindowEvents.Region regionAt(double x, double y) {
        return AppRegions.regionAt(ui.drawnFrame(), l -> windowControls.isMaximizeButton(l.node), x, y);
    }

    /** 確定したフレームの当たり判定の文脈（描画のスレッドの答え。inert と画像の透過は論理の側でだけ見る）。 */
    private static SceneHitTest.Context frameHitContext(RenderFrame f) {
        return SceneHitTest.Context.of(f.scene().properties(), null, f.offsets().isEmpty());
    }

    // ------------------------------------------------------------------
    // 描画ループ
    // ------------------------------------------------------------------

    /**
     * 見た目が変わりうる状態か（入力の反映待ち・アニメーション・期限の来たタイマー・まだ描いていないフレーム）。false なら描き直さなくてよい。
     * 読むだけで論理のスレッドに仕事を入れない（M6a-1。描画の側から呼ぶ）。
     */
    public boolean needsFrame() {
        return untilWakeMs() == 0;
    }

    /**
     * 次にフレームが要るまでのミリ秒（描画の側から呼ぶ。読むだけ。M6a-1）: 0 は今。期限のあるタイマーだけが待っていればその時刻まで、
     * 何も無ければ {@link Long#MAX_VALUE}（入力か {@link #onWake} の知らせが来るまで眠ってよい）。
     */
    public long untilWakeMs() {
        if (drawSideNeedsFrame() || loop.pendingWork() > 0) return 0;
        return loop.read(this::currentWake, () -> wake).untilMs();
    }

    /**
     * 論理の側が仕事を片付けた・画像が届いたときに呼ぶ口（どのスレッドからも呼ばれる。窓は眠っている窓の系を起こす。M6a-1）。
     * 呼ぶのは状態が変わりうるときだけで、静止した画面では呼ばない。
     */
    public void onWake(Runnable r) {
        waker = r != null ? r : () -> { };
    }

    private void wake() {
        waker.run();
    }

    /** 描画の側にフレームが要るか（まだ描いていない確定したフレーム・外の事情の描き直し・補間・画像の到着と画像のアニメーション）。 */
    private boolean drawSideNeedsFrame() {
        DrawTarget m = mainTarget;
        if (ui.committedFrame() != m.frame || redraws.get() != m.redraws || (m.frame != null && movingAt(m.frame, m.at))) return true;
        ImageProvider.Web web = webImages;
        return web != null && (web.arrivals() != seenImages || web.hasAnimation());
    }

    /**
     * 論理のスレッドが仕事を片付けるたびに: ワーカーなら起床の条件と答え（フォーカス・IME のキャレット）を公開し、眠っている窓のスレッドを
     * 起こす。呼び手のスレッドで回すときは {@link LogicLoop#read} が同じ値をその場で読むので公開しない（ほかのスレッドが論理を動かしている
     * 間だけ公開した値を読み、それは初めの「今」のままなので取りこぼさない側に倒れる）。知らせはどちらでも呼ぶ（ほかのスレッドが入れた仕事は、
     * 呼び手のスレッドの方式ではそのスレッドで動く）。
     */
    private void afterDrain() {
        if (!loop.runsOnCaller()) {
            wake = currentWake();
            publishFacts();
        }
        wake();
    }

    /** 論理の側の起床の条件（論理のスレッドで読む）。 */
    private Wake currentWake() {
        boolean now = redraw || router.redrawPending() || animating || lastNow < compositorUntil || !ui.smoothScrolls().isEmpty()
                || ui.invalidationLevel() != EngineView.InvalidationLevel.NONE || ui.interactionState().changeLedger().hasPending() || ui.resizePending()
                || ui.timers().hasAnimationFrames() || ui.scene3d().changeSignature() != sceneSignature || ui.observersPending()
                || ui.builtAhead();
        Wake was = wake;
        long due = ui.timers().nextDueMs();
        Clock c = ui.clock();
        return was.now() == now && was.dueMs() == due && was.clock() == c ? was : new Wake(now, due, c);
    }

    /**
     * 時刻 {@code nowMs} のフレームを論理のスレッドに頼み（{@link #requestFrame}）、確定したフレームを {@code backend} に描く（{@link #draw}）。
     *
     * @return 描いたか（新しく確定したフレームが無く {@code force} でもなければ描かない）
     */
    public boolean frame(long nowMs, RenderBackend backend, boolean force) {
        noticeImages();
        requestFrame(nowMs, force);
        return draw(backend, nowMs, force);
    }

    /**
     * 取得中の画像が取れた・画像のアニメーションが動いている間は描き直す（描画の側。窓のホストと {@code View} が同じ合図で動く）。
     * 取れた画像は取得のスレッドで復号まで済んでいて（M3f-8）、論理の側へ知らせて画像の要素の固有の大きさを引き直す。
     */
    void noticeImages() {
        ImageProvider.Web web = webImages;
        if (web == null) return;
        int done = web.arrivals();
        boolean arrived = done != seenImages;
        if (arrived || web.hasAnimation()) {
            seenImages = done;
            invalidate();
        }
        if (arrived) loop.post(ui::imagesArrived);
    }

    /**
     * 論理のスレッドに時刻 {@code nowMs} のフレームを頼む（ホストの描画の合図。Chrome の BeginFrame）。まだ組んでいない頼みがあれば時刻だけを
     * 進めて 1 回にまとめる。{@code force} なら変化が無くてもフレームを確定し直す。
     */
    public void requestFrame(long nowMs, boolean force) {
        tickAt = nowMs;
        if (force) tickForced = true;
        if (tickQueued.compareAndSet(false, true)) loop.postFrame(tickTask);
    }

    /** 論理の側の 1 フレーム: {@code requestAnimationFrame} / タイマー → 補間 → 必要な分の再スタイル・再レイアウト・シーン → 確定。 */
    private void tick() {
        tickQueued.set(false);
        if (closing) return; // 閉じた後はタイマー・rAF・観測者・補間を動かさない（M6f-2）
        long nowMs = tickAt;
        boolean force = tickForced;
        tickForced = false;
        long prevNow = lastNow;
        lastNow = nowMs;
        framed = true;
        ui.interactionState().setAnimationTime(nowMs);
        // 前の仕事の外（ホストのスレッドが直に）で入れたマイクロタスクを、このフレームのコールバックより先に動かす（M6f-3B）
        if (ui.document() != null && ui.document().root instanceof io.github.bulixengine.core.dom.node.HtmlDocument d) d.window().performMicrotaskCheckpoint();
        ui.timers().runAnimationFrames((double) nowMs);
        ui.timers().runDueTimers(); // ホイール・アンカー・scroll-behavior: smooth の減速は flushInvalidation がビューの時刻で進める
        long t0 = Clock.SYSTEM.nanos();
        ui.flushInvalidation();
        int paintVersion = ui.paintVersion(); // シーン・スクロール量・利用者の平行移動のどれかが変わったら進む
        boolean changed = paintVersion != lastPaintVersion;
        if (changed) {
            lastFlushNs = Clock.SYSTEM.nanos() - t0;
            timings = "flush=" + (lastFlushNs / 1_000_000) + "ms";
        }
        long sceneSig = ui.scene3d().changeSignature();
        if (sceneSig != sceneSignature) { // 3D のノード・カメラ・ライトなどが変わった（DOM は変わらないので、ここで拾う）
            sceneSignature = sceneSig;
            redraw = true;
        }
        boolean wasAnimating = animating;
        animating = ui.interactionState().motionTable().runningAt(nowMs); // 確定したフレームが公開した補間の表（M9-4 ③ の 1）
        boolean wasRedraw = router.takeRedraw() | redraw;
        redraw = false;
        publishFacts(); // 見た目の変わらない変化（何も描かない欄からのフォーカスの移り）も、フレームを確定しないまま答えに出す
        if (!changed && !force && !wasRedraw && committedOnce && !wasAnimating && prevNow >= compositorUntil) {
            return; // 窓を抜けた最初の 1 枚は最終値のために確定する
        }
        lastPaintVersion = paintVersion;
        OverlayOps overlays = new OverlayOps(); // シーンの外の重ね描き（キャレット・選択・一覧・インスペクタ）。描画器はシーンの後ろに描く
        router.overlay(overlays, width, height);
        ui.commitFrame(overlays.build(), null, nowMs);
        Object sceneRoot = ui.scene() != null ? ui.scene().root : null;
        if (sceneRoot != lastSceneRoot) { // 組み直したシーン: 補間を描き続ける時刻を求め直す
            lastSceneRoot = sceneRoot;
            compositorUntil = SceneAnimations.until(ui.scene(), nowMs);
        }
        // 確定（3D の写し）がワールドを更新することがある（初回にビューポートの縦横比をカメラへ入れる）。それは確定したフレームに含まれるので、
        // 次のフレームで「3D が変わった」と数えて一度余計に確定しないよう、ここで署名を取り直す
        sceneSignature = ui.scene3d().changeSignature();
        committedOnce = true;
    }

    /** 入力の状態（フォーカス・押下・編集・IME のキャレット）を、論理のスレッドの外から聞かれる答えに出す（変わったときだけ差し替える）。 */
    private void publishFacts() {
        InputFacts now = InputFacts.of(ui, router);
        if (!now.sameAs(facts)) facts = now;
    }

    /** 入力の状態（論理の側の今の値か、論理が塞がっていれば公開した値。M6f-4B）。 */
    InputFacts inputFacts() {
        return loop.read(() -> InputFacts.of(ui, router), () -> facts);
    }

    /**
     * 公開の入力 1 つ（M6f-4B）: 論理の側で {@code action} を動かし、結果のビット（{@link InputRouter#PREVENTED}・{@link InputRouter#CONSUMED}）を
     * {@code done} へ渡す（閉じた後に動いたら 0。失敗しても渡してから投げ直す）。
     */
    void dispatch(Consumer<InputRouter> action, java.util.function.IntConsumer done) {
        loop.post(() -> {
            if (closing) {
                done.accept(0);
                return;
            }
            router.beginInput();
            int out = 0;
            try {
                action.accept(router);
                out = router.endInput();
            } finally {
                done.accept(out);
            }
        });
    }

    /**
     * 描画の側の 1 フレーム: 論理の側が最後に確定したフレームを時刻 {@code nowMs} で {@code backend} に描く（論理の側の状態は読まない。M3f-6）。
     * 確定したフレームの補間（property tree の曲線 {@code MotionFrame}・シーンの {@code @keyframes}）は描画の側が自分の時刻で引くので、論理の
     * スレッドが重い再レイアウトで次のフレームをまだ確定していなくても、補間は描くたびに進む（M3f-7。Chrome の合成スレッドの補間。MOD の
     * {@code SurfaceRenderer} と同じ {@link RenderFrame#at}）。確定したフレームが前に描いたものと同じ実体で、その補間も止まっていて、
     * {@code force} でも外の事情の描き直しでもなければ描かない。まだ確定したフレームが無ければ地の色だけを描く。
     *
     * @param nowMs 描く時刻（ミリ秒。確定したフレームの時刻より前なら確定したフレームの時刻で描く）
     * @return 描いたか
     */
    public boolean draw(RenderBackend backend, long nowMs, boolean force) {
        return drawFrame(backend, latestFrame(), null, nowMs, force) != null;
    }

    /** 論理の側が最後に確定したフレーム（まだ無ければ地の色だけのフレーム）。描画の側が描くもの。 */
    RenderFrame latestFrame() {
        RenderFrame f = ui.committedFrame();
        return f != null ? f : blank;
    }

    /**
     * 確定したフレーム {@code f} を、要素 {@code exclude} の塗りを除いて（null なら除かない。公開の {@code View#render} の引数。M6f-7B）時刻
     * {@code nowMs} で描く（{@link #draw} と公開の {@code View#render} の 1 つの経路。M6f-4）。描いたら描いた準備（描いた時刻の値
     * {@link PreparedFrame#frame} と描き直した範囲）、描かなかったら null。
     */
    PreparedFrame drawFrame(RenderBackend backend, RenderFrame f, ExcludedNodes exclude, long nowMs, boolean force) {
        return drawFrame(backend, mainTarget, f, exclude, nowMs, force);
    }

    /** {@link #drawFrame} を描画先 {@code target}（ビューの描画器か追加の出力。M6f-7B）へ。描いたフレームの写しはビューの描画器の分だけ残す。 */
    PreparedFrame drawFrame(RenderBackend backend, DrawTarget target, RenderFrame f, ExcludedNodes exclude, long nowMs, boolean force) {
        long seen = redraws.get(), swaps = fontSwaps.get();
        boolean again = seen != target.redraws;
        if (swaps != target.fonts) backend.invalidate(); // 字形が変わった: この描画先は全面を描き直す
        long at = Math.max(nowMs, f.nowMs());
        if (f != target.frame) noteScene(f);
        boolean moving = f == target.frame && at != target.at && (movingAt(f, target.at) || movingAt(f, at));
        boolean sameExclude = java.util.Objects.equals(exclude, target.exclude);
        if (f == target.frame && sameExclude && !force && !again && !moving) return null;
        RenderFrame shown = f.at(at).withExclude(exclude); // 描く時刻の値（変形の木もこの時刻。当たり判定とカーソルが読む。M9-4 ⑥）
        var profiler = ui.profiler();
        long t0 = profiler.begin(io.github.bulixengine.core.diag.PipelineStage.PAINT); // 描画器の準備と描画（ビューの計測器。M6f-4C）
        PreparedFrame prepared;
        try {
            prepared = backend.prepare(shown);
            backend.render(prepared);
        } finally {
            profiler.end(io.github.bulixengine.core.diag.PipelineStage.PAINT, t0);
        }
        if (target == mainTarget) ui.noteDrawn(shown);
        target.frame = f;
        target.at = at;
        target.exclude = exclude;
        target.redraws = seen;
        target.fonts = swaps;
        return prepared;
    }

    /** 確定したフレーム {@code f} のシーンが前に描いたものと違えば、補間を描き続ける終わりの時刻を求め直す（論理の側の {@link #tick} と同じ規則）。 */
    private void noteScene(RenderFrame f) {
        Object root = f.scene() != null ? f.scene().scene().root : null;
        if (root == drawnSceneRoot) return;
        drawnSceneRoot = root;
        drawnUntil = f.scene() != null ? SceneAnimations.until(f.scene().scene(), f.nowMs()) : f.nowMs();
        retainMedia(f);
    }

    /**
     * 組み直したシーンが使わなくなった動画・GIF の再生を閉じる（M6a-6。文書の差し替え・要素の削除で復号器を放し、起こし続けない）。
     * 再生を持っているときだけ、シーンの動画の命令を読む（費用はシーンが変わったときの層の数で、描くフレームごとではない）。
     */
    private void retainMedia(RenderFrame f) {
        ImageProvider.Web web = webImages;
        if (web == null || !web.holdsMedia()) return;
        java.util.Set<Object> keys = new java.util.HashSet<>(); // 要素の再生の状態の参照（GIF の画像は中身の指定。M6f-7H-2）
        if (f.scene() != null) for (var v : io.github.bulixengine.core.paint.scene.SceneMedia.videos(f.scene().scene())) keys.add(v.key());
        web.retainMedia(keys);
    }

    /** 確定したフレーム {@code f} の補間が時刻 {@code t} に動いているか（シーンの補間の窓の中か、property tree の曲線が動いている）。 */
    private boolean movingAt(RenderFrame f, long t) {
        if (f.scene() == null) return false;
        return t < drawnUntil || f.scene().properties().transform.motion().activeAt(t);
    }

    // ------------------------------------------------------------------
    // 窓の入力（CSS px にして入力の振り分けへ渡すだけ。規則は InputRouter。入れた順に論理のスレッドで動く）
    // ------------------------------------------------------------------

    /** ポインタの移動（{@link InputRouter#mouseMove}）。 */
    public void mouseMove(double x, double y) {
        input(() -> router.mouseMove(x, y));
    }

    /** ポインタが窓の外へ出た。 */
    public void mouseLeave() {
        input(router::mouseLeave);
    }

    /** 左ボタンの押下と解放。 */
    public void mouseButton(boolean down) {
        mouseButton(down, 0);
    }

    /** ボタン（GLFW の番号: 0=左・1=右・2=中）の押下と解放（{@link InputRouter#mouseButton}）。 */
    public void mouseButton(boolean down, int hostButton) {
        input(() -> router.mouseButton(down, hostButton));
    }

    /**
     * ホイール（上・左に回すと正。{@link InputRouter#scroll}）。使ったか。論理のスレッドがまだ答えていなければ、確定したフレームでポインタの
     * 下にスクロールする箱があるかで答える。
     */
    public boolean scroll(double notchesX, double notchesY) {
        return loop.answer(() -> !closing && router.scroll(notchesX, notchesY), () -> {
            RenderFrame f = ui.drawnFrame();
            return f != null && f.scene() != null
                    && !SceneHitTest.scrollContainersAt(f.scene().scene(), frameHitContext(f), router.pointerX(), router.pointerY()).isEmpty();
        });
    }

    /** キーの押下（{@link InputRouter#keyDown}）。 */
    public void keyDown(int key, int mods) {
        input(() -> router.keyDown(key, mods));
    }

    public void keyUp(int key, int mods) {
        input(() -> router.keyUp(key, mods));
    }

    /** 文字の入力（Unicode のコードポイント）。フォーカス中のテキスト欄に入ったか（まだ答えが無ければ、確定したフレームでテキスト欄にフォーカスがあるか）。 */
    public boolean charTyped(int codePoint) {
        return loop.answer(() -> !closing && router.charTyped(codePoint), () -> facts.caret() != null);
    }

    public void compositionStart() {
        input(router::compositionStart);
    }

    public void compositionUpdate(String data, int cursor) {
        input(() -> router.compositionUpdate(data, cursor));
    }

    public void compositionEnd(String data) {
        input(() -> router.compositionEnd(data));
    }

    /** 窓からの外部ドラッグ入出力（M6f-3G）。 */
    public DropEffect dragEnter(double x, double y, int mods, DragData data) {
        return loop.answer(() -> !closing ? router.dragEnter(x, y, mods, data) : DropEffect.NONE, () -> DropEffect.NONE);
    }

    public DropEffect dragOver(double x, double y, int mods, DragData data) {
        return loop.answer(() -> !closing ? router.dragOver(x, y, mods, data) : DropEffect.NONE, () -> DropEffect.NONE);
    }

    public void dragLeave() {
        input(router::dragLeave);
    }

    public DropEffect dragDrop(double x, double y, int mods, DragData data) {
        return loop.answer(() -> !closing ? router.dragDrop(x, y, mods, data) : DropEffect.NONE, () -> DropEffect.NONE);
    }

    public void completeExternalDrag(DropEffect effect) {
        input(() -> router.completeExternalDrag(effect));
    }

    void setExternalDragHandler(java.util.function.Predicate<DragData> handler) {
        loop.post(() -> router.setExternalDragHandler(handler));
    }

    void attachWindowDrag(boolean attached) {
        loop.post(() -> router.setWindowAttached(attached));
    }

    DragData takeOutgoingDrag() {
        return router.takeOutgoingDrag();
    }

    void rejectOutgoingDrag() {
        loop.post(router::rejectOutgoingDrag);
    }

    /** フォーカス中のテキスト欄のキャレットの矩形 {x, y, w, h}（CSS px。IME の候補窓の配置用）。 */
    public float[] imeCursorRect() {
        return loop.read(router::imeCursorRect, () -> {
            float[] r = facts.caret();
            return r != null ? r.clone() : null;
        });
    }

    /** {@code #id} へ、その要素を囲むスクロールする箱を減速して寄せる。論理のスレッドがまだ答えていなければ、頼みを渡したかを返す。 */
    public boolean scrollToAnchor(String id) {
        return loop.answer(() -> router.scrollToAnchor(id), () -> id != null && !id.isEmpty());
    }

    /** ナビゲーション（{@code href} が {@code #id} 以外）の受け皿。既定は何もしない。論理のスレッドで呼ばれる。 */
    public void onNavigate(Consumer<String> handler) {
        loop.post(() -> router.onNavigate(handler));
    }

    /** 入力を論理のスレッドへ入れる（閉じた後に動く入力は捨てる。M6f-2）。 */
    private void input(Runnable task) {
        loop.post(() -> {
            if (!closing) task.run();
        });
    }

    /**
     * 文書を閉じ、自分で作ったワーカーを止める: {@link #beginClose} の後、論理の側が文書を外し終えるまで待ち（割り込まれても待ち続ける）、
     * {@link #finishClose} する。文書を外す仕事の失敗と、待つ間に呼び手のスレッドで片付けた別の仕事の失敗は、全て待った後に投げる。
     */
    @Override
    public void close() {
        CloseFailures failures = new CloseFailures();
        CompletableFuture<Void> done = beginClose(failures::add);
        try {
            loop.await(done, failures::add, false);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e); // 割り込みで戻らない待ち方なので来ない
        }
        closeFailure(done, failures);
        failures.attempt(this::finishClose);
        failures.throwIfAny();
    }

    /** 結果の出た {@code done}（{@link #beginClose}）が失敗なら、その原因を {@code failures} へ足す。 */
    static void closeFailure(CompletableFuture<Void> done, CloseFailures failures) {
        done.whenComplete((v, e) -> { // 結果は出ているので、このスレッドでその場で呼ぶ
            if (e != null) failures.add(e instanceof java.util.concurrent.CompletionException c && c.getCause() != null ? c.getCause() : e);
        });
    }

    /**
     * 閉じ始める（M6f-7H-1。どのスレッドからでもよく、2 度目からは同じ結果を返す）: 以後に動く頼みのフレームと入力は何もしない（閉じた後に
     * タイマー・{@code requestAnimationFrame}・イベントのハンドラを呼ばない。M6f-2）。論理の側の実行列の終わりに文書を外す仕事を入れ、
     * 外し終えたら完了する結果を返す。今動いている仕事は止めない（外す仕事はその後に動く）。呼び手方式で入れた呼び手がそのまま片付けた
     * 別の仕事の失敗は {@code failures} へ渡す（外す仕事は実行列に残り、待つ呼び手が片付ける）。
     */
    synchronized CompletableFuture<Void> beginClose(Consumer<Throwable> failures) {
        if (closed != null) return closed;
        CompletableFuture<Void> done = new CompletableFuture<>();
        closed = done;
        closing = true;
        waker = () -> { };
        unhookImages.run();
        unhookImages = () -> { };
        try {
            loop.post(() -> {
                try {
                    ui.close(); // 文書の寿命の知らせ（onDocumentDetached）はここで 1 度
                    done.complete(null);
                } catch (Throwable e) {
                    done.completeExceptionally(e); // 失敗は待つ呼び手へ渡す（呼び手のスレッドの片付けを止めない）
                }
            });
        } catch (RuntimeException | Error e) {
            failures.accept(e);
        }
        return done;
    }

    /** 閉じ終える（{@link #beginClose} の結果が出た後に）: 自分で作ったワーカーを止める（残った仕事は動かしても何もしない）。 */
    void finishClose() {
        loop.close(1000);
    }
}
