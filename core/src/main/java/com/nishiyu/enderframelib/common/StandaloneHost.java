package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.EngineContext;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.paint.OverlayOps;
import com.nishiyu.enderframelib.core.paint.PreparedFrame;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.RenderFrame;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.paint.scene.SceneAnimations;
import com.nishiyu.enderframelib.core.paint.software.AlphaMasks;
import com.nishiyu.enderframelib.core.paint.software.ImageSizes;
import com.nishiyu.enderframelib.core.text.font.SystemFonts;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

import java.util.function.Consumer;

/**
 * Minecraft なしで HTML/CSS を「生きた画面」として動かす窓のホスト（M4-4b。以前の {@code StandaloneView}）。1 画面の核 {@link EngineView}
 * と入力の部品 {@link UiInput} を持ち、ここが持つのは表示領域の大きさ・クリップボードの接続・描画ループだけ。窓の入力
 * （{@link #mouseMove} / {@link #mouseButton} / {@link #scroll} / {@link #keyDown} / {@link #charTyped} ほか）は、窓の座標を CSS px
 * （文書の左上が原点）にして入力の振り分け {@link InputRouter}（{@link UiInput#router()}）へそのまま渡す。キーは GLFW のキーコード（{@link Keys}）。
 *
 * <p>{@link #frame} を毎フレーム呼ぶと、{@code requestAnimationFrame} / タイマー → トランジション／アニメーション → 必要な分の再スタイル・
 * 再レイアウトの順に進めて {@link RenderBackend} に描く。時刻はビューの時計（既定は実時計。{@link #clock} で差し替える）。スレッドセーフではない。</p>
 */
public final class StandaloneHost implements AutoCloseable {

    /**
     * 窓のためのビューのフック: フォントと、アニメーションの時刻（フレームの時刻）だけを差し込む。最初のフレームの前はフレームの時刻が無いので
     * ビューの時計の時刻を答える（窓はフレームに同じ壁時計の時刻を渡す）。以前は 0 を答え、最初のフレームの前にスタイルを読むと〔配線が
     * {@code getComputedStyle} を読むなど〕、読み込んだ時点からあるアニメーションが時刻 0 から始まっていた。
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
    }

    private int width;
    private int height;
    private final FontResolver fonts;
    private final EngineView ui;
    private final UiInput input;
    private final InputRouter router;

    /** 前に描いたフレームのシーンの根（変わったら補間の続く時刻を求め直す）。 */
    private Object lastSceneRoot;
    private RenderFrame lastFrame;
    private boolean drawn;
    private boolean redraw = true;
    private boolean animating;
    private long compositorUntil;
    private int lastPaintVersion = -1;
    private long lastNow;
    /** 1 度でもフレームを描いたか（それまでは {@link #lastNow} がフレームの時刻でない）。 */
    private boolean framed;
    /** 直近のフレームで見た 3D ワールドの変更回数の合計（変わっていれば描き直す）。 */
    private long sceneSignature;
    private String timings = "";
    private long lastFlushNs = -1;

    /** HTML なしで空の文書（{@code <html><head/><body/>}）から始める。 */
    public StandaloneHost(int width, int height) {
        this("", width, height);
    }

    public StandaloneHost(String html, int width, int height) {
        this(html, width, height, SystemFonts.system());
    }

    public StandaloneHost(String html, int width, int height, FontResolver fonts) {
        this.width = width;
        this.height = height;
        this.fonts = fonts;
        EngineContext.current().updateHost(h -> h.withPixelSizeFallback(ImageSizes.STANDARD));
        this.ui = new EngineView("standalone", new Hooks());
        this.ui.alphaMaskProvider(AlphaMasks.from(ImageProvider.standard()));
        this.input = new UiInput(ui);
        this.router = input.router();
        long t0 = Clock.SYSTEM.nanos();
        ui.loadLocalHtml(html, width, height);
        timings = "load=" + (Clock.SYSTEM.nanos() - t0) / 1_000_000 + "ms";
    }

    /** 文書を別の HTML に差し替える（入力中の編集・一覧・スクロール先は捨てる）。 */
    public void load(String html) {
        router.documentReplaced();
        ui.loadLocalHtml(html, width, height);
        lastPaintVersion = -1;
        lastSceneRoot = null;
        redraw = true;
        drawn = false;
    }

    /** 1 画面の核（DOM・タイマー・状態を直接触りたいとき）。 */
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

    /** 文書の DOM（公開 {@link com.nishiyu.enderframelib.api.dom.Document} ビュー）。文書が無ければ null。 */
    public com.nishiyu.enderframelib.api.dom.Document document() {
        return ui.domDocument();
    }

    /** フォーカス中の要素の id。無ければ空。 */
    public String focusedId() {
        HtmlNode f = ui.interactionState().focusedNode();
        return f != null ? f.key() : "";
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** 直近の再レイアウトの内訳（調べる用）。 */
    public String lastTimings() {
        if (lastFlushNs >= 0) {
            timings = "flush=" + (lastFlushNs / 1_000_000) + "ms";
            lastFlushNs = -1;
        }
        return timings;
    }

    /** 直近のフレームの、別のスレッドへ渡せる不変の写し（ビューのフレームの値。{@link RenderFrame#snapshot}）。 */
    public RenderFrame frameSnapshot() {
        RenderFrame f = lastFrame, now = ui.renderFrame(null, null, lastNow); // 平行移動・シーンは不変なので、写しは同じ実体を持つ
        if (f != null && f.offsets() == now.offsets() && f.scene() == now.scene()) return f;
        return lastFrame = now.snapshot();
    }

    // ------------------------------------------------------------------
    // 窓の接続（大きさ・クリップボード・画像・書体・時計）
    // ------------------------------------------------------------------

    /** クリップボードの実体（窓では GLFW のクリップボードにつなぐ）。既定はこのビューの中だけのメモリ。 */
    public void setClipboard(TextEditing.Clipboard clipboard) {
        input.textEdit().clipboard(clipboard);
    }

    /** 描画側と同じ画像の読み方を、透過ヒットテスト（{@code <img data-hit-alpha>}）にも使う。既定は {@link ImageProvider#standard()}。 */
    public StandaloneHost images(ImageProvider provider) {
        ui.alphaMaskProvider(AlphaMasks.from(provider));
        return this;
    }

    /** 書体の登録が変わった（{@code @font-face} の取得完了など）。文字の幅が変わりうるので測り直して再レイアウトする。描画スレッドから呼ぶ。 */
    public void fontsChanged() {
        ui.markInvalidation(EngineView.InvalidationLevel.RELAYOUT);
        redraw = true;
    }

    /** 外の事情（画像の取得完了など）で描き直したいとき。 */
    public void invalidate() {
        redraw = true;
    }

    /** このビューの時計を差し替える（間引き・アニメーション・ダブルクリック・タイマー。テストは {@link Clock.Manual} を渡して実時間を待たない）。 */
    public void clock(Clock c) {
        ui.clock(c); // テキスト欄の多重クリックの判定も、既定でビューの時計を読む（TextEditController）
    }

    /**
     * 表示領域の大きさ（CSS px）が変わった。次の {@link #frame} で再レイアウトする（連続したリサイズは {@link EngineView} が間引く）。
     * 描画先のバックエンドは呼び出し側が同じ大きさで作り直す。
     */
    public void resize(int newWidth, int newHeight) {
        if (newWidth <= 0 || newHeight <= 0 || (newWidth == width && newHeight == height)) return;
        width = newWidth;
        height = newHeight;
        router.resized();
        ui.requestResize(newWidth, newHeight);
    }

    /** 点が対話要素の上にあるか（CSS px）。ゲームが、クリックを UI に渡すか自分で処理するかを決めるのに使う。 */
    public boolean isPointerOverUi(double x, double y) {
        return ui.isPointerOverUi(x, y);
    }

    // ------------------------------------------------------------------
    // 描画ループ
    // ------------------------------------------------------------------

    /** 見た目が変わりうる状態か（入力の反映待ち・アニメーション・タイマー）。false なら描き直さなくてよい。 */
    public boolean needsFrame() {
        return redraw || router.redrawPending() || animating || lastNow < compositorUntil || !ui.smoothScrolls().isEmpty()
                || ui.invalidationLevel() != EngineView.InvalidationLevel.NONE || ui.interactionState().changeLedger().hasPending()
                || !ui.timers().isEmpty() || ui.scene3d().changeSignature() != sceneSignature;
    }

    /**
     * 時刻 {@code nowMs} まで進めて {@code backend} に描く。
     *
     * @return 描いたか（変化が無く {@code force} でもなければ描かない）
     */
    public boolean frame(long nowMs, RenderBackend backend, boolean force) {
        long prevNow = lastNow;
        lastNow = nowMs;
        framed = true;
        ui.interactionState().setAnimationTime(nowMs);
        ui.timers().runAnimationFrames((double) nowMs);
        ui.timers().runDueTimers(); // ホイール・アンカー・scroll-behavior: smooth の減速は flushInvalidation がビューの時刻で進める
        long t0 = Clock.SYSTEM.nanos();
        ui.flushInvalidation();
        int paintVersion = ui.paintVersion(); // シーン・スクロール量・利用者の平行移動のどれかが変わったら進む
        boolean changed = paintVersion != lastPaintVersion;
        Object sceneRoot = ui.scene() != null ? ui.scene().root : null;
        boolean running = ui.interactionState().animator().isRunning(nowMs);
        if (changed) lastFlushNs = Clock.SYSTEM.nanos() - t0;
        long sceneSig = ui.scene3d().changeSignature();
        if (sceneSig != sceneSignature) { // 3D のノード・カメラ・ライトなどが変わった（DOM は変わらないので、ここで拾う）
            sceneSignature = sceneSig;
            redraw = true;
        }
        boolean wasAnimating = animating;
        animating = running;
        boolean wasRedraw = router.takeRedraw() | redraw;
        redraw = false;
        if (!changed && !force && !wasRedraw && drawn && !wasAnimating && prevNow >= compositorUntil) {
            return false; // 窓を抜けた最初の1枚は最終値のために描く
        }
        lastPaintVersion = paintVersion;
        OverlayOps overlays = new OverlayOps(); // シーンの外の重ね描き（キャレット・選択・一覧・インスペクタ）。描画器はシーンの後ろに描く
        router.overlay(overlays, width, height);
        PreparedFrame prepared = backend.prepare(ui.renderFrame(overlays.build(), null, nowMs));
        backend.render(prepared);
        if (sceneRoot != lastSceneRoot) { // 組み直したシーン: 補間（opacity・transform・色は描画側が補間する）を描き続ける時刻を求め直す
            lastSceneRoot = sceneRoot;
            compositorUntil = SceneAnimations.until(ui.scene(), nowMs);
        }
        // 描画自身が世界を更新することがある（初回にビューポートの縦横比をカメラへ入れる）。それは描いた絵に含まれるので、
        // 次のフレームで「3D が変わった」と数えて一度余計に描かないよう、ここで署名を取り直す
        sceneSignature = ui.scene3d().changeSignature();
        drawn = true;
        return true;
    }

    // ------------------------------------------------------------------
    // 窓の入力（CSS px にして入力の振り分けへ渡すだけ。規則は InputRouter）
    // ------------------------------------------------------------------

    /** ポインタの移動（{@link InputRouter#mouseMove}）。 */
    public void mouseMove(double x, double y) {
        router.mouseMove(x, y);
    }

    /** ポインタが窓の外へ出た。 */
    public void mouseLeave() {
        router.mouseLeave();
    }

    /** 左ボタンの押下と解放。 */
    public void mouseButton(boolean down) {
        router.mouseButton(down, 0);
    }

    /** ボタン（GLFW の番号: 0=左・1=右・2=中）の押下と解放（{@link InputRouter#mouseButton}）。 */
    public void mouseButton(boolean down, int hostButton) {
        router.mouseButton(down, hostButton);
    }

    /** ホイール（上・左に回すと正。{@link InputRouter#scroll}）。使ったか。 */
    public boolean scroll(double notchesX, double notchesY) {
        return router.scroll(notchesX, notchesY);
    }

    /** キーの押下（{@link InputRouter#keyDown}）。 */
    public void keyDown(int key, int mods) {
        router.keyDown(key, mods);
    }

    public void keyUp(int key, int mods) {
        router.keyUp(key, mods);
    }

    /** 文字の入力（Unicode のコードポイント）。フォーカス中のテキスト欄に入ったか。 */
    public boolean charTyped(int codePoint) {
        return router.charTyped(codePoint);
    }

    public void compositionStart() {
        router.compositionStart();
    }

    public void compositionUpdate(String data, int cursor) {
        router.compositionUpdate(data, cursor);
    }

    public void compositionEnd(String data) {
        router.compositionEnd(data);
    }

    /** フォーカス中のテキスト欄のキャレットの矩形 {x, y, w, h}（CSS px。IME の候補窓の配置用）。 */
    public float[] imeCursorRect() {
        return router.imeCursorRect();
    }

    /** {@code #id} へ、その要素を囲むスクロールする箱を減速して寄せる。 */
    public boolean scrollToAnchor(String id) {
        return router.scrollToAnchor(id);
    }

    /** ナビゲーション（{@code href} が {@code #id} 以外）の受け皿。既定は何もしない。 */
    public void onNavigate(Consumer<String> handler) {
        router.onNavigate(handler);
    }

    @Override
    public void close() {
        ui.close();
    }
}
