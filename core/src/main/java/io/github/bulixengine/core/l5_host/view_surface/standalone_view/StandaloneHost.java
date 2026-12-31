package io.github.bulixengine.core.l5_host.view_surface.standalone_view;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.frame_handoff.DrawSide;
import io.github.bulixengine.core.l5_host.frame_handoff.DrawTarget;
import io.github.bulixengine.core.l5_host.frame_handoff.FrameFollower;
import io.github.bulixengine.core.l5_host.frame_handoff.ViewArea;
import io.github.bulixengine.core.l5_host.frame_handoff.Wake;
import io.github.bulixengine.core.l5_host.host_media.AppRegions;
import io.github.bulixengine.core.l5_host.host_media.Cursors;
import io.github.bulixengine.core.l5_host.host_media.HostFonts;
import io.github.bulixengine.core.l5_host.host_media.LoadNotices;
import io.github.bulixengine.core.l5_host.view_surface.engine_resources.CloseFailures;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputDevice;
import io.github.bulixengine.core.l5_host.user_input.InputFacts;
import io.github.bulixengine.core.l5_host.user_input.InputRouter;
import io.github.bulixengine.core.l5_host.live_view.InvalidationLevel;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.Scene3DWorlds;
import io.github.bulixengine.core.l5_host.user_input.UiInput;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.UiTimers;
import io.github.bulixengine.core.l5_host.live_view.ViewHost;
import io.github.bulixengine.platform.window.Clipboard;

import io.github.bulixengine.platform.window.CursorShape;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.WindowEvents;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.ExcludedNodes;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.SceneAnimations;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Minecraft なしで HTML/CSS を「生きた画面」として動かす窓のホスト（BX-247B。以前の {@code StandaloneView}）。1 画面の核 {@link EngineView}
 * と入力の部品 {@link UiInput} を持ち、ここが持つのは表示領域の大きさ・クリップボードの接続・描画ループだけ。窓の入力
 * （{@link #mouseMove} / {@link #mouseButton} / {@link #scroll} / {@link #keyDown} / {@link #charTyped} ほか）は、窓の座標を CSS px
 * （文書の左上が原点）にして入力の振り分け {@link InputRouter}へ渡す。キーは GLFW のキーコード（{@code Keys}）。
 *
 * <p><b>スレッド（BX-273。計画書 §3.5c・決定 CE）</b>: 論理の側（DOM・タイマー・入力・再スタイル・レイアウト・シーン）は論理のスレッド
 * {@link LogicLoop} で動き、描画の側（{@link #draw}）は論理の側が最後に確定したフレーム（{@link EngineView#committedFrame}）を参照で読んで描く
 * だけ。{@link #frame} は「論理のスレッドに次のフレームを頼む（{@link #requestFrame}）」と「確定したフレームを描く」を続けて呼ぶ。
 * 論理のスレッドを呼び手のスレッドで回す（既定。{@link LogicLoop#CALLER}）と、頼んだフレームは戻る前に組み終わるので、描くのは今のフレーム。
 * ワーカー（{@link LogicLoop#worker}）を渡すと、描画のスレッドは論理の側を待たず、新しいフレームが確定するまで前のフレームを描き続ける
 * （初めは地の色だけ）。入力の口はどのスレッドから呼んでもよく、入れた順に論理のスレッドで動く。答えを返す口は、論理のスレッドが戻るまでに
 * 答えればその答えを、まだなら確定したフレームから答える（{@link LogicLoop#answer}）。{@link #ui()}・{@link #root()}・{@link #document()} ほか
 * 論理の側の物は論理のスレッドで触る（ほかのスレッドからは {@link #post}）。</p>
 *
 * <p><b>起床（BX-338。決定 DK）</b>: {@link #needsFrame}・{@link #untilWakeMs} は読むだけで、論理のスレッドに仕事を入れない。答えるのは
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
        public double nowMs(Clock clock) {
            return framed ? lastNow : clock.now();
        }

        @Override
        public void afterScrollSteps() {
            page.router.hoverAfterScroll(); // スクロールで中身が止まったポインタの下を動いたら :hover を当て直す（このフレームの再スタイルに入る）
        }

        @Override
        public void documentAttached(Document document) {
            // 文書の Window のタイマーをこのビューの登録簿へ（公開の View は onDocument で自分の口に差し替える）
            if (document.root instanceof io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument d) d.window().attach(new WindowTimers(ui.timers()));
            onDocument.accept(document);
        }

        @Override
        public void removed(HtmlNode subtree) {
            page.router.removed(subtree);
        }

        @Override
        public void focusLeaves() {
            page.router.focusLeaves();
        }

        /** ビューが文書の状態を手放した（次の文書の前と閉じるとき）: ホストの側の、文書の間だけ要る物も丸ごと手放す（BX-382）。 */
        @Override
        public void closed() {
            page = new HostedDocument(ui, device);
            onClosed.run();
        }

        @Override
        public void runInlineAction(HtmlNode node, io.github.bulixengine.web.Event event, String action) {
            page.input.runInlineAction(node, event, action);
        }
    }

    /** 文書を入れた直後（スクリプトの前。ビューの面が新しい文書の Window にタイマーの口を差し込む。BX-361C）。 */
    private volatile Consumer<Document> onDocument = d -> { };

    /** {@code action} を文書を入れた直後に呼ぶ（最初のスクリプトより前。ビューの面の口）。 */
    public void onDocumentAttached(Consumer<Document> action) {
        onDocument = action;
    }

    /** 文書の状態を全て捨てた後（次の文書の前と閉じるとき。論理の側。最初の文書の前にも 1 度来る）。 */
    private volatile Runnable onClosed = () -> { };

    /** {@code action} を文書の状態を全て捨てた後に呼ぶ（ビューの面の口。BX-366D）。 */
    public void onDocumentClosed(Runnable action) {
        onClosed = action;
    }

    /** 描く側から論理の側への知らせの種類（{@link #tell}）。 */
    private enum Notice { SIZE, REDRAW, IMAGES, HOST_IMAGES, FONTS, ASKED_IMAGES }

    private final ViewArea area;
    private volatile FontResolver fonts;
    private final LogicLoop loop;
    private final EngineView ui;
    private final LoadNotices loads;
    /** 入力の装置（ポインタの位置・クリップボード・遷移の受け皿ほか。文書をまたいで続く）。 */
    private volatile InputDevice device = new InputDevice();
    /** 今の文書の間だけ要る物（入力の部品・確定の歩み）。 */
    private volatile HostedDocument page;
    /** 頁から窓を操作する口（BX-259 ②。窓の側は {@code WindowedView} が繋ぐ）。 */
    private final WindowControls windowControls = new WindowControls(this::post, () -> page);

    // ---- 論理の側（論理のスレッドだけが読み書きする） ----
    private double lastNow;
    /** 1 度でもフレームを組んだか（それまでは {@link #lastNow} がフレームの時刻でない）。 */
    private boolean framed;

    // ---- 論理の側と描画の側の受け渡し ----
    /** 頼まれた次のフレームの時刻と、強制か（{@link #requestFrame}。まとめて 1 回組む）。 */
    private volatile double tickAt;
    private java.util.function.DoubleConsumer beforeTick = t -> { };
    /** フレームの後に呼ぶ者（読み上げの木の受け手がある間だけ。無ければ null。論理の側だけ。BX-222A）。 */
    private FrameFollower follower;
    private volatile boolean tickForced;
    private final AtomicBoolean tickQueued = new AtomicBoolean();
    private final Runnable tickTask = this::tick;
    /** 論理の側の起床の条件（仕事を片付けるたびに論理のスレッドが書く。初めは「今」）。 */
    private volatile Wake wake = new Wake(true, Double.POSITIVE_INFINITY, Clock.SYSTEM, false);
    /** 論理の側が仕事を片付けた・画像が届いたときに呼ぶ（眠っている窓のスレッドを起こす。どのスレッドからも呼ばれる）。 */
    private volatile Runnable waker = () -> { };
    /** 直近の読み込みか、その後のフレームの反映にかかった時間（ミリ秒。フレームでは文字列を組まない）。 */
    private volatile long lastWorkMs;
    private volatile boolean lastWorkWasLoad = true;
    /**
     * 閉じ始めた（論理の側の頼みのフレームと入力を捨てる）。公開のビュー（{@code EngineSurface}）と 1 つの印を使う: 別々に持つと、ビューの印が立ってから
     * {@link #beginClose} がここの印を立てるまでの間に動いた頼みのフレームが、閉じた後にタイマーと {@code requestAnimationFrame} を呼んだ（不具合 52）。
     */
    public final AtomicBoolean closing = new AtomicBoolean();
    /** 文書を外し終えたら完了する結果（{@link #beginClose}。閉じ始める前は null）。 */
    private CompletableFuture<Void> closed;

    // ---- 描画の側 ----
    /** 描画の側が持つ物（前に描いたもの・画像の読み方）。閉じ終えると空の物に替える。 */
    private volatile DrawSide drawing = new DrawSide();
    /** 確定したフレームがまだ無いときに描く、地の色だけのフレーム。 */
    private final RenderFrame blank = RenderFrame.empty(0L);
    /** ホストが書体の中身を差し替えた（同じ名前で字形が変わる）: 測り直して組み直し、全ての描画先が次に全面を描き直す。 */
    public void hostFontsChanged() {
        if (fonts instanceof HostFonts h) h.clear(); // 拡張の書体の答えと送り幅を忘れる（BX-365F）
        drawing.fontsSwapped();
        fontsChanged();
    }

    /** HTML なしで空の文書（{@code <html><head/><body/>}）から始める。 */
    public StandaloneHost(int width, int height) {
        this("", width, height);
    }

    public StandaloneHost(String html, int width, int height) {
        this(html, width, height, SystemFonts.system());
    }

    /** このビューの書体の解決（窓の描画器が同じ書体で描く。BX-365I）。 */
    public FontResolver fontResolver() {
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
        this.area = new ViewArea(width, height, devicePixelRatio);
        this.fonts = fonts;
        this.loop = loop;
        this.ui = new EngineView("standalone", new Hooks());
        this.loads = new LoadNotices(ui, loop, closing::get);
        ui.logicLoop(loop); // CSSOM の問いは論理のスレッドの上なら組んでから、ほかなら確定したフレームから答える（BX-352）
        this.page = new HostedDocument(ui, device);
        loop.afterDrain(this::afterDrain);
        loop.post(() -> {
            long t0 = Clock.SYSTEM.nanos();
            ui.setDevicePixelRatio(devicePixelRatio); // 文書の前に置くので、最初の組み立てがこの DPR の @media で解く
            if (html == null) return; // 最初の文書は後で入れる（ビューの面が時計・スクリプトの口を結んでから。BX-361C）
            replaceDocument(html);
            lastWorkMs = (Clock.SYSTEM.nanos() - t0) / 1_000_000;
            lastWorkWasLoad = true;
        });
    }

    /** 論理のスレッドで {@code task} を動かす（入れた順。ほかのスレッドから DOM・タイマー・ビューを触る口）。 */
    public void post(Runnable task) {
        loop.post(task);
    }

    /**
     * 描く側（とどのスレッドからでもよい知らせ）から論理の側へ知らせる（BX-408。{@link LogicLoop#leave}）: 呼び手方式では、論理の側を動かさずに置き、
     * 眠っているホストを起こす。{@link #untilWakeMs} は、論理の側が読むまで 0 を答える。
     */
    public void tell(Object kind, Runnable apply) {
        if (loop.leave(kind, apply)) wake();
    }

    /** 文書を別の HTML に差し替える（入力中の編集・一覧・スクロール先は捨てる）。 */
    public void load(String html) {
        loop.post(() -> replaceDocument(html));
    }

    /** {@link #load} の論理の側（論理のスレッドで呼ぶ。ビューの面が文書の世代を替える仕事の中から直に呼ぶ）。 */
    public void replaceDocument(String html) {
        area.take(); // まだ読んでいない大きさの知らせがあれば、先に受け取る（1 度で組む）
        ui.loadLocalHtml(html, area.takenWidth(), area.takenHeight());
    }

    /** 論理の実行列（ビューの面がスレッドの条件を確かめる）。 */
    public LogicLoop loop() {
        return loop;
    }

    /** 1 画面の核（DOM・タイマー・状態を直接触りたいとき。論理のスレッドで触る）。 */
    public EngineView ui() {
        return ui;
    }

    /** 今の文書の入力の部品（テキスト欄の編集・{@code <select>} の一覧・フォーカスとポインタの捕捉・スクロール。{@link UiInput}）。 */
    public UiInput input() {
        return page.input;
    }

    /** 今の文書への、窓の入力の振り分け（要素インスペクタを含む。{@link InputRouter}）。 */
    public InputRouter router() {
        return page.router;
    }

    /** 入力の装置（印字キーの名前・ホイールの刻みほか。文書が替わっても続く）。 */
    public InputDevice device() {
        return device;
    }

    /** 3D の世界と、それを映す窓 {@code <viewport-3d>}（{@link Scene3DWorlds}）。 */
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
        }, () -> page.facts.focusedId());
    }

    public int width() {
        return area.width();
    }

    public int height() {
        return area.height();
    }

    /** 面の DPR（{@link #resize(int, int, float)} で最後に渡した値）。描画器はこの値で画素の大きさを決める。 */
    public float devicePixelRatio() {
        return area.devicePixelRatio();
    }

    /** 直近の再レイアウトの内訳（調べる用）。 */
    public String lastTimings() {
        return (lastWorkWasLoad ? "load=" : "flush=") + lastWorkMs + "ms";
    }

    /** 論理の側が最後に確定したフレーム（別のスレッドへ渡せる不変の値。まだ無ければ null）。 */
    public RenderFrame committedFrame() {
        return ui.committedFrame();
    }

    /** 最後に描いたフレーム（描いた時刻の値。まだ描いていなければ確定したフレーム。BX-329 ⑥）。どのスレッドからでも読める。 */
    public RenderFrame drawnFrame() {
        return ui.drawnFrame();
    }

    // ------------------------------------------------------------------
    // 窓の接続（大きさ・クリップボード・画像・書体・時計）
    // ------------------------------------------------------------------

    /** クリップボードの実体（窓では GLFW のクリップボードにつなぐ）。既定はこのビューの中だけのメモリ。 */
    public void setClipboard(Clipboard clipboard) {
        loop.post(() -> device.clipboard(clipboard));
    }

    /** {@link #images} で渡した Web の画像の読み方（無ければ {@code null}。取れた画像の知らせと、窓と一緒に閉じる物）。 */
    public ImageProvider.Web webImages() {
        return drawing.webImages();
    }

    /** {@link #images} で渡した画像の読み方（無ければ {@code null}。窓の描画器が同じ読み方で描く。BX-365I）。 */
    public ImageProvider paintImages() {
        return drawing.images();
    }

    /**
     * 画像の読み方（描画とレイアウトが同じ読み方で引く）。既定は {@link ImageProvider#standard()}。{@link ImageProvider.Web} は背景で読むので、
     * 描いた絵に画像がまだ無いことがある: 届くと {@link #onWake} で知らせ、次の {@link #frame} が描き直す。待つなら {@link #settleImages}。
     */
    public StandaloneHost images(ImageProvider provider) {
        drawing.images(provider, () -> { if (loads.landed()) wake(); }, provider == null || provider.asked() == null ? null : () -> {
            if (!closing.get()) tell(Notice.ASKED_IMAGES, ui::tellUnusedImages); // もう使っていない、前の絵の画像かもしれない（BX-404）
        });
        loop.post(() -> {
            ui.imageProvider(provider); // レイアウトも同じ読み方で <img> の固有の大きさを引く（BX-290）
        });
        return this;
    }

    /** 書体の登録が変わった（{@code @font-face} の取得完了など）。文字の幅が変わりうるので測り直して再レイアウトする。 */
    public void fontsChanged() {
        drawing.redrawn();
        tell(Notice.FONTS, () -> {
            ui.markInvalidation(InvalidationLevel.RELAYOUT);
            page.redraw = true;
        });
    }

    /**
     * ホストの画像の出所の答えが変わった（公開の {@code invalidate().images()}。非同期の取得が届いた。BX-366）: 画像を引く要素の固有の大きさを
     * 引き直して組み直し（{@link EngineView#imagesArrived}。文字は測り直さない）、描き直す。
     */
    public void hostImagesChanged() {
        drawing.redrawn();
        tell(Notice.HOST_IMAGES, () -> {
            loads.hostImagesChanged();
            page.redraw = true;
        });
    }

    /** 確定したフレームを組み直さずに描き直す（描画の側だけ。外のテクスチャの中身が変わった。公開の {@code invalidate().paint}。BX-362B）。 */
    public void repaint() {
        drawing.redrawn();
        wake();
    }

    /** 外の事情（画像の取得完了など）で描き直したいとき。 */
    public void invalidate() {
        drawing.redrawn();
        tell(Notice.REDRAW, () -> page.redraw = true);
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
        resize(newWidth, newHeight, devicePixelRatio());
    }

    /**
     * 表示領域の大きさ（CSS px）と面の DPR を変える（BX-351。ホストが面の DPR をビューへ渡す唯一の口: 公開 API の面・窓・モニターの移動）。
     * DPR が変われば {@code @media (resolution)}・{@code srcset} を解き直す。描画器は呼び出し側が {@link #devicePixelRatio()} の大きさで作り直す。
     */
    public void resize(int newWidth, int newHeight, float newDevicePixelRatio) {
        if (!area.set(newWidth, newHeight, newDevicePixelRatio)) return;
        tell(Notice.SIZE, () -> {
            if (area.receive(ui)) page.router.resized();
        });
    }

    /** 点が対話要素の上にあるか（CSS px）。ゲームが、クリックを UI に渡すか自分で処理するかを決めるのに使う。 */
    public boolean isPointerOverUi(double x, double y) {
        return loop.read(() -> ui.isPointerOverUi(x, y), () -> {
            RenderFrame f = ui.drawnFrame();
            return f != null && f.scene() != null && SceneHitTest.isPointerOverUi(f.scene().scene(), f.hitContext(), x, y);
        });
    }

    /**
     * 点（CSS px）の下のポインタの形（{@link CursorShape#at}。BX-259 ②。当たり判定は UA の {@code :focus-visible} で全ての要素を当てる）。窓のスレッドが毎回の移動で聞くので、論理のスレッドを待たず、
     * 描いたフレーム（描いた時刻の姿勢。BX-329 ⑥）から答える（Chrome もポインタの形は描いた結果から決めてホストへ送る）。
     */
    public CursorShape cursorAt(double x, double y) {
        InputFacts f = inputFacts();
        if (f.dragging()) return f.dragCursor();
        RenderFrame rf = ui.drawnFrame();
        if (rf == null || rf.scene() == null) return CursorShape.DEFAULT;
        return Cursors.at(rf.hit(x, y));
    }

    /** 頁から窓を操作する口（閉じる・最小化・最大化・元に戻すの求めと窓の状態。BX-259 ②）。 */
    public WindowControls windowControls() {
        return windowControls;
    }

    /**
     * 点（CSS px）が窓の何か（BX-259 ②）: 点の下で {@code app-region} を持つか Java から最大化のボタンと示した（{@link WindowControls#setMaximizeButton}）
     * 最も手前の箱が、そのボタンなら最大化のボタン、{@code drag} なら題の棒（その中の {@code no-drag} の箱は頁の中）。値を持たない箱は通り抜ける
     * ので、ボタンの中の文字や子の箱もボタン。窓の系が OS の当たり判定（{@code WM_NCHITTEST}）の中で同期で聞くので、確定したフレームから答える。
     */
    public WindowEvents.Region regionAt(double x, double y) {
        return AppRegions.regionAt(ui.drawnFrame(), l -> windowControls.isMaximizeButton(l.node()), x, y);
    }

    // ------------------------------------------------------------------
    // 描画ループ
    // ------------------------------------------------------------------

    /**
     * 見た目が変わりうる状態か（入力の反映待ち・アニメーション・期限の来たタイマー・まだ描いていないフレーム）。false なら描き直さなくてよい。
     * 読むだけで論理のスレッドに仕事を入れない（BX-338。描画の側から呼ぶ）。
     */
    public boolean needsFrame() {
        return untilWakeMs() == 0;
    }

    /**
     * 次にフレームが要るまでのミリ秒（描画の側から呼ぶ。読むだけ。BX-338）: 0 は今。期限のあるタイマーだけが待っていればその時刻まで、
     * 何も無ければ {@code Double#POSITIVE_INFINITY}（入力か {@link #onWake} の知らせが来るまで眠ってよい）。
     */
    public double untilWakeMs() {
        if (closing.get()) return Double.POSITIVE_INFINITY;
        if (loop.pendingWork() > 0) return 0;
        boolean told = loop.noticed(); // 論理の側がまだ読んでいない知らせは、次のフレームで読む
        Wake w = loop.read(this::currentWake, () -> wake);
        return !w.hidden() && (told || drawing.needsFrame(ui.committedFrame())) ? 0 : w.untilMs();
    }

    /** 見えないビューがタイマーを動かす間隔の下限（ミリ秒。Chrome の後ろの頁と同じ、1 秒に 1 度。BX-376）。 */
    private static final double HIDDEN_TIMER_GAP_MS = 1000;

    /**
     * ビューが見えるかを知らせる（公開の {@code View#setVisible}・窓の最小化。BX-376）。見えない間の {@link #tick} はタイマーだけを間引いて動かし、描画の更新は
     * 見えるまで待つ。どのスレッドからでもよい。
     */
    public void setVisible(boolean visible) {
        loop.post(() -> {
            if (closing.get()) return;
            if (visible && !ui.visible()) page.redraw = true; // 止めていた間の変化と、終わった補間の最後の値を、次のフレームで確定する
            ui.setVisible(visible);
        });
    }

    /** ビューが見えないか（論理の側の今の値か、論理が塞がっていれば公開した値）。 */
    public boolean hidden() {
        return loop.read(() -> !ui.visible(), () -> wake.hidden());
    }

    /**
     * 論理の側が仕事を片付けた・画像が届いたときに呼ぶ口（どのスレッドからも呼ばれる。窓は眠っている窓の系を起こす。BX-338）。
     * 呼ぶのは状態が変わりうるときだけで、静止した画面では呼ばない。
     */
    public void onWake(Runnable r) {
        waker = r != null ? r : () -> { };
    }

    private void wake() {
        waker.run();
    }

    /**
     * 論理のスレッドが仕事を片付けるたびに: ワーカーなら起床の条件と答え（フォーカス・IME のキャレット）を公開し、眠っている窓のスレッドを
     * 起こす。呼び手のスレッドで回すときは {@link LogicLoop#read} が同じ値をその場で読むので公開しない（ほかのスレッドが論理を動かしている
     * 間だけ公開した値を読み、それは初めの「今」のままなので取りこぼさない側に倒れる）。知らせはどちらでも呼ぶ（ほかのスレッドが入れた仕事は、
     * 呼び手のスレッドの方式ではそのスレッドで動く）。
     */
    private void afterDrain() {
        publishAnswers();
        loads.afterDrain();
        wake();
    }

    /**
     * 論理のスレッドが、起床の条件と入力の状態を公開する（呼び手のスレッドで回すときは要らない）。仕事と入力の結果を知らせる前にも呼び、結果を
     * 受け取ったスレッドがその仕事の後の状態を読めるようにする（BX-374）。動いている仕事を済んだと数えるのは、公開した後
     * （{@link #untilWakeMs} が、古い条件で眠ってよいと答えないように）。
     */
    public void publishAnswers() {
        if (!loop.runsOnCaller()) {
            wake = currentWake();
            page.publishFacts(ui);
        }
        loop.finishTask();
    }

    /** 論理の側の起床の条件（論理のスレッドで読む）。 */
    private Wake currentWake() {
        HostedDocument p = page;
        boolean hidden = !ui.visible();
        boolean now = loads.ready() || (hidden ? ui.microtasksPending() : p.redraw || p.router.redrawPending() || p.animating || lastNow < p.compositorUntil || !ui.smoothScrolls().isEmpty()
                || ui.invalidationLevel() != InvalidationLevel.NONE || ui.interactionState().changeLedger().hasPending() || ui.resizePending()
                || ui.timers().hasAnimationFrames() || ui.observersPending()
                || ui.builtAhead());
        Wake was = wake;
        double due = ui.timers().nextDueMs(hidden ? HIDDEN_TIMER_GAP_MS : 0);
        if (follower != null && !hidden) due = Math.min(due, follower.dueMs());
        Clock c = ui.clock();
        return was.now() == now && was.dueMs() == due && was.clock() == c && was.hidden() == hidden ? was : new Wake(now, due, c, hidden);
    }

    /**
     * 時刻 {@code nowMs} のフレームを論理のスレッドに頼み（{@link #requestFrame}）、確定したフレームを {@code backend} に描く（{@link #draw}）。
     *
     * @return 描いたか（新しく確定したフレームが無いか見えないビューで、{@code force} でもなければ描かない）
     */
    public boolean frame(double nowMs, RenderBackend backend, boolean force) {
        noticeImages();
        requestFrame(nowMs, force);
        return (force || !hidden()) && draw(backend, nowMs, force);
    }

    /**
     * 取得中の画像が取れた・画像のアニメーションが動いている間は描き直す（描画の側。窓のホストと {@code View} が同じ合図で動く）。
     * 取れた画像は取得のスレッドで復号まで済んでいて（BX-290）、論理の側へ知らせて画像の要素の固有の大きさを引き直す。
     */
    public void noticeImages() {
        DrawSide.Notice n = drawing.noticeImages();
        if (n != DrawSide.Notice.NONE) invalidate();
        if (n == DrawSide.Notice.ARRIVED) tell(Notice.IMAGES, ui::imagesArrived);
    }

    /**
     * 引かれた画像のうち取得を待たないもの（ローカル・ホスト）が済むまで待ち、届いていれば描き直しを求める（描画の側。BX-396）。大きさが新しく
     * 分かったなら、前のフレームの時刻のまま組み直して確定する（タイマーと {@code requestAnimationFrame} は動かさない）。
     *
     * @return 届いたか（描き直すと、また別の画像を引くことがある。偽になるまで繰り返せば、描いた絵に全ての画像がある）
     */
    public boolean settleImages() {
        DrawSide.Notice n = drawing.settleImages();
        if (n != DrawSide.Notice.NONE) drawing.redrawn();
        return loads.settle(n == DrawSide.Notice.ARRIVED, () -> {
            page.redraw = true;
            if (framed && !closing.get() && ui.visible()) commit(lastNow, lastNow, false);
        }) || n != DrawSide.Notice.NONE;
    }

    /** ビューの描画器が最後に描いたもの（描画の側）。 */
    public DrawTarget drawn() {
        return drawing.main();
    }

    /**
     * 論理のスレッドに時刻 {@code nowMs} のフレームを頼む（ホストの描画の合図。Chrome の BeginFrame）。まだ組んでいない頼みがあれば時刻だけを
     * 進めて 1 回にまとめる。{@code force} なら変化が無くてもフレームを確定し直す。
     */
    public void requestFrame(double nowMs, boolean force) {
        tickAt = nowMs;
        if (force) tickForced = true;
        if (tickQueued.compareAndSet(false, true)) loop.postFrame(tickTask);
    }

    /** 頼んだフレームを、呼び手方式なら確定するまで待つ（{@link LogicLoop#awaitCaller}）。 */
    public void awaitFrame() { loop.awaitCaller(); }

    /** フレームを組む直前に、論理の側で組む時刻を渡す口（手動の時計のビューが時計を進める。BX-374）。 */
    public void beforeTick(java.util.function.DoubleConsumer hook) { beforeTick = hook; }

    /** フレームを組むたびに {@code next} を呼ぶ（null ならやめる。論理の側。BX-222A）。 */
    public void follow(FrameFollower next) { follower = next; }

    /** 論理の側の 1 フレーム: {@code requestAnimationFrame} / タイマー → 補間 → 必要な分の再スタイル・再レイアウト・シーン → 確定。 */
    private void tick() {
        tickQueued.set(false);
        if (closing.get()) return; // 閉じた後はタイマー・rAF・観測者・補間を動かさない（BX-360）
        double nowMs = tickAt;
        beforeTick.accept(nowMs);
        boolean force = tickForced;
        tickForced = false;
        double prevNow = lastNow;
        lastNow = nowMs;
        framed = true;
        ui.interactionState().setAnimationTime(nowMs);
        // 前の仕事の外（ホストのスレッドが直に）で入れたマイクロタスクを、このフレームのコールバックより先に動かす（BX-361B）
        if (ui.document() != null && ui.document().root instanceof io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument d) d.window().performMicrotaskCheckpoint();
        loads.deliver();
        if (!ui.visible()) { // 見えない文書に描画の機会は無い（HTML §8.1.7.3）: rAF・補間・組み立て・観測者・確定は、見えるまで待つ
            ui.timers().runDueTimers(HIDDEN_TIMER_GAP_MS);
            page.publishFacts(ui);
            ui.tellUnusedImages();
            return;
        }
        ui.timers().runAnimationFrames((double) nowMs);
        ui.timers().runDueTimers(0); // ホイール・アンカー・scroll-behavior: smooth の減速は flushInvalidation がビューの時刻で進める
        commit(nowMs, prevNow, force);
    }

    /** 溜まった変化を組み、見た目が変わっていればフレームを確定する（{@code prevNow} は前のフレームの時刻）。論理の側。 */
    private void commit(double nowMs, double prevNow, boolean force) {
        build(nowMs, prevNow, force);
        if (follower != null) follower.framed();
        ui.tellUnusedImages();
    }

    private void build(double nowMs, double prevNow, boolean force) {
        long t0 = Clock.SYSTEM.nanos();
        ui.flushInvalidation();
        HostedDocument p = page;
        int paintVersion = ui.paintVersion(); // シーン・スクロール量・利用者の平行移動のどれかが変わったら進む
        boolean changed = paintVersion != p.paintVersion;
        if (changed) {
            lastWorkMs = (Clock.SYSTEM.nanos() - t0) / 1_000_000;
            lastWorkWasLoad = false;
        }
        boolean wasAnimating = p.animating;
        p.animating = ui.interactionState().motionTable().runningAt(nowMs); // 確定したフレームが公開した補間の表（BX-329 ③ の 1）
        boolean wasRedraw = p.router.takeRedraw() | p.redraw;
        p.redraw = false;
        p.publishFacts(ui); // 見た目の変わらない変化（何も描かない欄からのフォーカスの移り）も、フレームを確定しないまま答えに出す
        if (!changed && !force && !wasRedraw && p.committed && !wasAnimating && prevNow >= p.compositorUntil) {
            return; // 窓を抜けた最初の 1 枚は最終値のために確定する
        }
        p.paintVersion = paintVersion;
        OverlayOps overlays = new OverlayOps(); // シーンの外の重ね描き（キャレット・選択・一覧・インスペクタ）。描画器はシーンの後ろに描く
        p.router.overlay(overlays, width(), height());
        ui.commitFrame(overlays, null, nowMs);
        Object sceneRoot = ui.scene() != null ? ui.scene().root : null;
        if (sceneRoot != p.sceneRoot) { // 組み直したシーン: 補間を描き続ける時刻を求め直す
            p.sceneRoot = sceneRoot;
            p.compositorUntil = SceneAnimations.until(ui.scene(), nowMs);
        }
        p.committed = true;
    }

    /** 入力の状態（論理の側の今の値か、論理が塞がっていれば公開した値。BX-362B）。 */
    public InputFacts inputFacts() {
        return loop.read(() -> InputFacts.of(ui, page.router), () -> page.facts);
    }

    /**
     * 公開の入力 1 つ（BX-362B）: 論理の側で {@code action} を動かし、結果のビット（{@link InputRouter#PREVENTED}・{@link InputRouter#CONSUMED}）を
     * {@code done} へ渡す（閉じた後に動いたら 0。失敗しても渡してから投げ直す）。
     */
    public void dispatch(Consumer<InputRouter> action, java.util.function.IntConsumer done) {
        loop.post(() -> {
            if (closing.get()) {
                done.accept(0);
                return;
            }
            InputRouter router = page.router;
            router.beginInput();
            int out = 0;
            try {
                action.accept(router);
                out = router.endInput();
            } finally {
                publishAnswers();
                done.accept(out);
            }
        });
    }

    /**
     * 描画の側の 1 フレーム: 論理の側が最後に確定したフレームを時刻 {@code nowMs} で {@code backend} に描く（論理の側の状態は読まない。BX-273）。
     * 確定したフレームの補間（property tree の曲線 {@code MotionFrame}・シーンの {@code @keyframes}）は描画の側が自分の時刻で引くので、論理の
     * スレッドが重い再レイアウトで次のフレームをまだ確定していなくても、補間は描くたびに進む（BX-287。Chrome の合成スレッドの補間。MOD の
     * {@code SurfaceRenderer} と同じ {@link RenderFrame#at}）。確定したフレームが前に描いたものと同じ実体で、その補間も止まっていて、
     * {@code force} でも外の事情の描き直しでもなければ描かない。まだ確定したフレームが無ければ地の色だけを描く。
     *
     * @param nowMs 描く時刻（ミリ秒。確定したフレームの時刻より前なら確定したフレームの時刻で描く）
     * @return 描いたか
     */
    public boolean draw(RenderBackend backend, double nowMs, boolean force) {
        return drawFrame(backend, null, null, nowMs, force) != null;
    }

    /** 論理の側が最後に確定したフレーム（まだ無ければ地の色だけのフレーム）。描画の側が描くもの。 */
    public RenderFrame latestFrame() {
        RenderFrame f = ui.committedFrame();
        return f != null ? f : blank;
    }

    /**
     * 確定したフレーム {@code f}（null なら最後に確定したもの）を、要素 {@code exclude} の塗りを除いて（null なら除かない。公開の {@code View#render} の引数。BX-365B）時刻
     * {@code nowMs} で描く（{@link #draw} と公開の {@code View#render} の 1 つの経路。BX-362）。描いたら描いた準備（描いた時刻の値
     * {@link PreparedFrame#frame} と描き直した範囲）、描かなかったら null。
     */
    public PreparedFrame drawFrame(RenderBackend backend, RenderFrame f, ExcludedNodes exclude, double nowMs, boolean force) {
        return drawFrame(backend, null, f, exclude, nowMs, force);
    }

    /** {@link #drawFrame} を描画先 {@code target}（追加の出力。null ならビューの描画器。BX-365B）へ。描いたフレームの写しはビューの描画器の分だけ残す。 */
    public PreparedFrame drawFrame(RenderBackend backend, DrawTarget target, RenderFrame f, ExcludedNodes exclude, double nowMs, boolean force) {
        RenderFrame of = f != null ? f : latestFrame();
        while (!of.retain()) { // 3D の写しは、描く間ずっと同じ時点のものを読む
            if (f != null) return null; // 呼び手の持つ古いフレームは、もう読めない: 前の絵のままにする
            of = latestFrame();
        }
        try {
            return drawing.draw(ui, backend, target, of, exclude, nowMs, force);
        } finally {
            of.release();
        }
    }

    /** 今描いている（最後に描いた）フレームの文書の世代。 */
    public long drawingDocument() {
        return drawing.document();
    }

    /** ビューの描画器の大きさを変えた（描画の側）: 前に描いたものを忘れ、同じフレームでも次の描画で全面を描く。 */
    public void targetReplaced() {
        drawing.targetReplaced();
    }

    /** 追加の出力が増えた・減った・大きさが変わった（描画の側）。 */
    public void targetsChanged() {
        drawing.targetsChanged();
    }

    /** 描かずに動画の音だけを進める（公開の {@code View#stepMedia}）。文書から外れた動画は描いたときと同じく先に閉じる。 */
    public void stepMedia() {
        drawing.stepMedia(latestFrame());
    }

    // ------------------------------------------------------------------
    // 窓の入力（CSS px にして入力の振り分けへ渡すだけ。規則は InputRouter。入れた順に論理のスレッドで動く）
    // ------------------------------------------------------------------

    /** ポインタの移動（{@link InputRouter#mouseMove}）。 */
    public void mouseMove(double x, double y) {
        input(() -> page.router.mouseMove(x, y));
    }

    /** ポインタが窓の外へ出た。 */
    public void mouseLeave() {
        input(() -> page.router.mouseLeave());
    }

    /** ボタン（GLFW の番号: 0=左・1=右・2=中）の押下と解放（{@link InputRouter#mouseButton}）。 */
    public void mouseButton(boolean down, int hostButton) {
        input(() -> page.router.mouseButton(down, hostButton));
    }

    /**
     * ホイール（上・左に回すと正。{@link InputRouter#scroll}）。使ったか。論理のスレッドがまだ答えていなければ、確定したフレームでポインタの
     * 下にスクロールする箱があるかで答える。
     */
    public boolean scroll(double notchesX, double notchesY) {
        return loop.answer(() -> !closing.get() && page.router.scroll(notchesX, notchesY), () -> {
            RenderFrame f = ui.drawnFrame();
            return f != null && f.scene() != null
                    && !SceneHitTest.scrollContainersAt(f.scene().scene(), f.hitContext(), page.router.pointerX(), page.router.pointerY()).isEmpty();
        });
    }

    /** キーの押下（{@link InputRouter#keyDown}）。 */
    public void keyDown(int key, int mods) {
        input(() -> page.router.keyDown(key, mods));
    }

    public void keyUp(int key, int mods) {
        input(() -> page.router.keyUp(key, mods));
    }

    /** 文字の入力（Unicode のコードポイント）。フォーカス中のテキスト欄に入ったか（まだ答えが無ければ、確定したフレームでテキスト欄にフォーカスがあるか）。 */
    public boolean charTyped(int codePoint) {
        return loop.answer(() -> !closing.get() && page.router.charTyped(codePoint), () -> page.facts.caret() != null);
    }

    public void compositionStart() {
        input(() -> page.router.compositionStart());
    }

    public void compositionUpdate(String data, int cursor) {
        input(() -> page.router.compositionUpdate(data, cursor));
    }

    public void compositionEnd(String data) {
        input(() -> page.router.compositionEnd(data));
    }

    /** 窓からの外部ドラッグ入出力（BX-361G）。 */
    public DropEffect dragEnter(double x, double y, int mods, DragData data) {
        return loop.answer(() -> !closing.get() ? page.router.dragEnter(x, y, mods, data) : DropEffect.NONE, () -> DropEffect.NONE);
    }

    public DropEffect dragOver(double x, double y, int mods, DragData data) {
        return loop.answer(() -> !closing.get() ? page.router.dragOver(x, y, mods, data) : DropEffect.NONE, () -> DropEffect.NONE);
    }

    public void dragLeave() {
        input(() -> page.router.dragLeave());
    }

    public DropEffect dragDrop(double x, double y, int mods, DragData data) {
        return loop.answer(() -> !closing.get() ? page.router.dragDrop(x, y, mods, data) : DropEffect.NONE, () -> DropEffect.NONE);
    }

    public void completeExternalDrag(DropEffect effect) {
        input(() -> page.router.completeExternalDrag(effect));
    }

    public void setExternalDragHandler(java.util.function.Predicate<DragData> handler) {
        loop.post(() -> device.externalDrag(handler));
    }

    public void attachWindowDrag(boolean attached) {
        loop.post(() -> device.windowDrag(attached));
    }

    public DragData takeOutgoingDrag() {
        return page.router.drag().takeOutgoingDrag();
    }

    public void rejectOutgoingDrag() {
        loop.post(() -> page.router.drag().rejectOutgoingDrag());
    }

    /** フォーカス中のテキスト欄のキャレットの矩形 {x, y, w, h}（CSS px。IME の候補窓の配置用。{@link InputRouter#imeCursorRect}）。 */
    public float[] imeCursorRect() {
        return loop.read(() -> page.router.imeCursorRect(), () -> {
            InputFacts f = page.facts;
            return f.caret() == null || f.imeStranded() || f.hints().password() ? null : f.caret().clone();
        });
    }

    /** {@code #id} へ、その要素を囲むスクロールする箱を減速して寄せる。論理のスレッドがまだ答えていなければ、頼みを渡したかを返す。 */
    public boolean scrollToAnchor(String id) {
        return loop.answer(() -> page.router.scrollToAnchor(id), () -> id != null && !id.isEmpty());
    }

    /** ナビゲーション（{@code href} が {@code #id} 以外）の受け皿。既定は何もしない。論理のスレッドで呼ばれる。 */
    public void onNavigate(Consumer<String> handler) {
        loop.post(() -> device.onNavigate(handler));
    }

    /** 入力を論理のスレッドへ入れる（閉じた後に動く入力は捨てる。BX-360）。 */
    private void input(Runnable task) {
        loop.post(() -> {
            if (!closing.get()) task.run();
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
        failures.addFrom(done);
        failures.attempt(this::finishClose);
        failures.throwIfAny();
    }

    /**
     * 閉じ始める（BX-367A。どのスレッドからでもよく、2 度目からは同じ結果を返す）: 以後に動く頼みのフレームと入力は何もしない（閉じた後に
     * タイマー・{@code requestAnimationFrame}・イベントのハンドラを呼ばない。BX-360）。論理の側の実行列の終わりに文書を外す仕事を入れ、
     * 外し終えたら完了する結果を返す。今動いている仕事は止めない（外す仕事はその後に動く）。呼び手方式で入れた呼び手がそのまま片付けた
     * 別の仕事の失敗は {@code failures} へ渡す（外す仕事は実行列に残り、待つ呼び手が片付ける）。
     */
    public synchronized CompletableFuture<Void> beginClose(Consumer<Throwable> failures) {
        if (closed != null) return closed;
        CompletableFuture<Void> done = new CompletableFuture<>();
        closed = done;
        closing.set(true);
        waker = () -> { };
        drawing.unhookImages();
        try {
            loop.post(() -> {
                try {
                    ui.close(); // 文書の寿命の知らせ（onDocumentDetached）はここで 1 度
                    device = new InputDevice(); // ホストが差し込んだ口（クリップボード・遷移の受け皿ほか）も手放す
                    page = new HostedDocument(ui, device);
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

    /**
     * 閉じ終える（{@link #beginClose} の結果が出た後に、描画の側から）: 描画の側の物と書体を手放し、自分で作ったワーカーを止める（残った仕事は動かしても
     * 何もしない）。
     */
    public void finishClose() {
        drawing = new DrawSide();
        fonts = FontResolver.FALLBACK;
        windowControls.viewClosed();
        loop.close(1000);
    }
}
