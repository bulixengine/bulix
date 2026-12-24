package io.github.bulixengine.common.host;

import io.github.bulixengine.host.PointerState;
import io.github.bulixengine.platform.window.CursorShape;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.PlatformWindow;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowState;
import io.github.bulixengine.platform.window.WindowSystem;

import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.paint.resource.ImageProvider;
import io.github.bulixengine.core.text.font.FontFaceRules;
import io.github.bulixengine.core.text.font.FontSources;

/**
 * 1 つのビューを 1 つの窓に出す（計画書 §3.8 M6c ①）: 窓の出来事を CSS px にしてビューの入力へ渡し（{@link StandaloneHost} の口。
 * 規則は {@code InputRouter}）、確定したフレームを窓の描画先に描いて出す。窓の大きさと倍率の変化では描画先とビューを追わせ、
 * その場で 1 フレーム描く（窓の大きさの変更の間は OS がメッセージの回しを握る。握る間の拍 {@link #pulse()} でもフレームを進める）。
 * ポインタの形（CSS の {@code cursor}）と IME の候補の位置（フォーカス中の欄のキャレット）は、描いたフレームとポインタの移動のたびに確定した
 * フレームから求めて窓へ渡し、窓の系が OS の当たり判定の中で聞くドラッグ領域（{@code app-region}）と最大化のボタンも確定したフレームから答える（M6c ②）。
 * 頁の Java が {@link WindowControls} に出した求め（閉じる・最小化・最大化・元に戻す）は {@link #tick} で窓に行わせ、窓の状態の知らせは
 * {@link WindowControls} へ渡す（受け手は論理のスレッドで呼ばれる）。
 * 窓の種類（Win32・GLFW・試験の偽物）に依らない。
 *
 * <p>窓を開いたスレッドだけが触る。ビュー・窓・画像の読み方・書体の出所を受け取って持ち、{@link #close()} で全て閉じる。</p>
 */
public final class WindowedView implements WindowEvents, AutoCloseable {
    /** OS の描き直しの求め（{@link #refresh()}）を間引く間隔（ms）。 */
    private static final long REFRESH_INTERVAL_MS = 8;

    private final StandaloneHost view;
    /**
     * ビューと画像の読み方と書体の出所を窓と一緒に閉じるか（単体のビューア）。公開の {@code View} を窓に出すとき（{@link ViewWindow}。M6f-7W）は
     * ビューが自分の物を閉じるので、窓は結びを外すだけ。
     */
    private final boolean ownsView;
    private final ImageProvider.Web images;
    /** 窓の描画先に載せたエンジンの描画器（M6f-7A。窓を開いた後に作る）。 */
    private WindowRenderer renderer;
    private final FontSources fonts;
    private final Clock clock;
    private final PlatformWindow window;
    private int cssW, cssH;
    private float scale;
    private boolean drawn;
    private double lastRefresh = Double.NEGATIVE_INFINITY;
    /** 窓の中のポインタの位置（画素。窓の外なら NaN）。 */
    private double pointerX = Double.NaN, pointerY = Double.NaN;
    /** 窓へ最後に渡したポインタの形と IME のキャレットの矩形（画素。同じなら渡さない）。 */
    /** 窓がポインタを捕捉しているか。 */
    private boolean locked;
    private CursorShape shownCursor;
    private float[] shownCaret;
    /** 窓の系が最後に知らせた状態（{@link WindowControls} へ渡す）。 */
    private WindowState state = WindowState.INITIAL;
    /** 眠っている窓の系を起こす口（資源の予算の求めにも渡す。M9-2J）。 */
    private final Runnable wake;

    /** 窓を開いたスレッド（窓の系を回すスレッド。ここから来た知らせでは窓の系を起こさない）。 */
    private final Thread windowThread = Thread.currentThread();

    /**
     * {@code system} に窓 {@code spec} を開き、{@code view}（大きさは {@code spec} の CSS px で作ってあること）を出す。{@code fonts}
     * （{@code null} 可）は {@code @font-face} の取れた書体を見て測り直すのに使う。画像の読み方は {@code view} に渡したもの（{@link StandaloneHost#images}）を描画器にも使い、窓と一緒に閉じる
     * （取れた画像での描き直しは {@link StandaloneHost} が見る）。
     * キーの名前とクリップボードをこの窓のものにする。開けなければ受け取った物を閉じて投げる。
     */
    public WindowedView(WindowSystem system, WindowSpec spec, StandaloneHost view, FontSources fonts, Clock clock) {
        this(system, spec, view, fonts, clock, true);
    }

    /** {@code ownsView} が偽なら、窓を閉じてもビュー・画像の読み方・書体の出所は閉じない（{@link #ownsView}）。 */
    WindowedView(WindowSystem system, WindowSpec spec, StandaloneHost view, FontSources fonts, Clock clock, boolean ownsView) {
        this.view = view;
        this.ownsView = ownsView;
        this.images = view.webImages();
        this.fonts = fonts;
        this.clock = clock;
        this.cssW = spec.width();
        this.cssH = spec.height();
        PlatformWindow w;
        try {
            w = system.open(spec, this);
        } catch (RuntimeException | Error e) {
            closeResources();
            throw e;
        }
        this.window = w;
        try {
            // 描画器は窓の今の大きさと倍率で作る（下の sync はビューへ写すだけになる。分からなければ求めた大きさとビューの倍率）
            int pxW = w.pixelWidth(), pxH = w.pixelHeight();
            float s0 = w.contentScale();
            boolean known = pxW > 0 && pxH > 0 && s0 > 0f;
            this.renderer = new WindowRenderer(w.target(), known ? Math.max(1, Math.round(pxW / s0)) : cssW,
                    known ? Math.max(1, Math.round(pxH / s0)) : cssH, known ? s0 : view.devicePixelRatio(), spec.clearColor(), view.paintImages(),
                    view.fontResolver());
        } catch (RuntimeException | Error e) {
            w.close();
            closeResources();
            throw e;
        }
        this.scale = view.devicePixelRatio(); // ビューが知る倍率から始め、下の sync が窓の倍率との違いを描画先とビューへ渡す（M6a-6）
        view.clock(clock);
        view.device().keyNames(w.keyNames());
        view.setClipboard(w.clipboard());
        view.attachWindowDrag(true);
        view.windowControls().attach(true);
        Runnable wake = () -> { // 論理のスレッド・画像と書体の取得のスレッド・資源の予算から: 眠っている窓の系を起こす（M6a-1・M9-2J）
            if (Thread.currentThread() != windowThread) system.wakeUp();
        };
        this.wake = wake;
        view.onWake(wake);
        if (fonts != null) fonts.onLoaded(wake);
        sync(w.pixelWidth(), w.pixelHeight(), w.contentScale()); // OS が画面に合わせて縮めた窓・倍率の掛かった窓はその大きさで描く
    }

    public StandaloneHost view() {
        return view;
    }

    public PlatformWindow window() {
        return window;
    }

    /** 今の表示領域の CSS px の幅・高さと倍率（試験と診断用）。 */
    public int cssWidth() {
        return cssW;
    }

    public int cssHeight() {
        return cssH;
    }

    public float scale() {
        return scale;
    }

    /** 閉じるよう求められたか。 */
    public boolean closeRequested() {
        return window.closeRequested();
    }

    /**
     * 窓の画素の大きさ・倍率を描画先とビューへ写す。変わったか。CSS px は画素を倍率で割って丸める（描画先の画素は CSS px × 倍率なので、
     * 窓と 1 画素ずれることがある。ずれた分は描かない）。
     */
    private boolean sync(int pxW, int pxH, float s) {
        if (pxW <= 0 || pxH <= 0 || !(s > 0f)) return false;
        int w = Math.max(1, Math.round(pxW / s)), h = Math.max(1, Math.round(pxH / s));
        boolean same = w == cssW && h == cssH && s == scale;
        cssW = w;
        cssH = h;
        scale = s;
        renderer.resize(w, h, s); // 描画器は自分の大きさと比べて、同じなら作り直さない
        if (same) return false;
        view.resize(w, h, s); // 倍率は DPR としてビューへも渡す（@media (resolution)・srcset。M6a-6）
        return true;
    }

    /**
     * 1 フレーム進める: 取れた書体があれば測り直しを頼み、フレームが要れば（{@link StandaloneHost#needsFrame}）ビューのフレームを描いて窓へ
     * 出す（取れた画像はビューが見る）。描いたか。最初のフレームは描けるまで必ず描く。窓が次の拍を待っている間
     * （{@link PlatformWindow#frameReady()} が偽）は描かない。要らなければ論理のスレッドに頼まない（静止した画面を起こさない。M6a-1）。
     */
    public boolean tick(double nowMs) {
        drainOutgoingDrag();
        view.windowControls().drain(window::perform); // 頁の求めは窓のスレッドで行う（論理のスレッドは窓の系を呼ばない）
        if (fonts != null && fonts.consumeLoaded()) {
            view.post(FontFaceRules::reloadOutlineFonts); // 書体の登録はレイアウトが読むので論理のスレッドで替える
            view.fontsChanged();
        }
        reclaim();
        boolean due = !drawn || view.needsFrame();
        if (due && (!drawn || window.frameReady()) && frame(nowMs, !drawn)) return true; // 前の絵が画面に出るまで次を描かない
        updateCursor(); // 見た目の変わらない変化（何も描かない欄からのフォーカスの移り・形だけの :hover）も窓へ出す
        updateTextInput();
        return false;
    }

    /**
     * 次にこの窓を回すまでのミリ秒（読むだけ。M6a-1）: 0 は今（まだ描いていない・取れた書体・ビューのフレームが要る）、ビューのタイマーの
     * 期限まで、何も無ければ {@link Double#POSITIVE_INFINITY}（出来事か知らせ〈{@link WindowSystem#wakeUp}〉が来るまで）。
     */
    public double untilWakeMs() {
        if (!drawn || (fonts != null && fonts.hasLoaded())) return 0;
        var a = renderer.backend().account();
        if (a != null && a.pending()) return 0;
        return view.untilWakeMs();
    }

    /**
     * 資源の予算が返すよう求めていれば、描かずに返す（M9-2J。描画器は大きさを変えると作り直すので、起こす口も毎回今の描画器の勘定へ渡す）。
     */
    private void reclaim() {
        io.github.bulixengine.core.paint.RenderBackend b = renderer.backend();
        var a = b.account();
        if (a == null) return;
        a.onPending(wake);
        b.reclaim();
    }

    /** ビューのフレームを描いて窓へ出す。描いたか。 */
    public boolean frame(double nowMs, boolean force) {
        if (!view.frame(nowMs, renderer.backend(), force)) return false;
        renderer.present();
        drawn = true;
        updateCursor();
        updateTextInput();
        return true;
    }

    /** 頁がポインタを捕捉した・放したら窓へ渡す（窓が捕捉できなければ頁へ返す）。 */
    private void updatePointerLock() {
        boolean on = view.inputFacts().pointerLock() != null;
        if (on == locked) return;
        locked = window.pointerLock(on) && on;
        shownCursor = null; // 放した後は形を渡し直す
        if (on && !locked) view.dispatch(r -> r.releasePointerLock(true), done -> { });
    }

    /** 確定したフレームでポインタの下の形を求め、変わっていれば窓へ渡す（ポインタが窓の外なら何もしない）。 */
    private void updateCursor() {
        updatePointerLock();
        if (Double.isNaN(pointerX) || locked) return;
        CursorShape c = view.cursorAt(pointerX / scale, pointerY / scale);
        if (c == shownCursor) return;
        shownCursor = c;
        window.cursor(c);
    }

    /** フォーカス中の欄のキャレットを窓の画素にして、変わっていれば窓へ渡す（欄が無ければ null で IME を切る）。 */
    private void updateTextInput() {
        float[] css = view.imeCursorRect();
        float[] px = css == null ? null : new float[] {css[0] * scale, css[1] * scale, css[2] * scale, css[3] * scale};
        if (java.util.Arrays.equals(px, shownCaret)) return;
        shownCaret = px;
        window.textInputRect(px == null ? null : px.clone());
    }

    // ------------------------------------------------------------------ 窓の出来事（開く途中に届いたものは捨てる）

    @Override
    public void mouseMoved(double x, double y, int mods) {
        if (window == null) return;
        pointerX = x;
        pointerY = y;
        double cssX = x / scale, cssY = y / scale;
        view.dispatch(r -> r.mouseMove(cssX, cssY, held(mods)), done -> { });
        drainOutgoingDrag();
        updateCursor();
    }

    @Override
    public void mouseMovedBy(double dx, double dy, int mods) {
        if (window == null) return;
        double cssX = dx / scale, cssY = dy / scale;
        view.dispatch(r -> r.mouseMoveBy(cssX, cssY, held(mods)), done -> { });
    }

    @Override
    public void pointerLockLost() { if (window != null) view.dispatch(r -> r.releasePointerLock(false), done -> { }); }

    @Override
    public void mouseLeft() {
        if (window == null) return;
        pointerX = pointerY = Double.NaN;
        shownCursor = null; // 戻ってきたら形を渡し直す（外では OS の形）
        view.mouseLeave();
        drainOutgoingDrag();
    }

    @Override
    public void mouseButton(int button, boolean down, int mods) {
        if (window != null) view.dispatch(r -> r.mouseButton(down, button, held(mods)), done -> { });
    }

    @Override
    public void wheel(double dx, double dy, int mods) {
        if (window != null) view.dispatch(r -> r.scroll(dx, dy, held(mods)), done -> { });
    }

    /** 修飾キー {@code mods}（{@link io.github.bulixengine.platform.window.KeyCodes} のビット。{@code KeyMods} と同じ値）を押した状態。 */
    private static PointerState held(int mods) {
        return PointerState.builder().modifiers(mods).build();
    }

    @Override
    public void key(int key, int mods, boolean down) {
        if (window == null) return;
        if (down) view.keyDown(key, mods);
        else view.keyUp(key, mods);
    }

    @Override
    public void character(int codePoint) {
        if (window != null) view.charTyped(codePoint);
    }

    @Override
    public void compositionStart() {
        if (window != null) view.compositionStart();
    }

    @Override
    public void compositionUpdate(String text, int cursor) {
        if (window != null) view.compositionUpdate(text, cursor);
    }

    @Override
    public void compositionEnd(String committed) {
        if (window != null) view.compositionEnd(committed);
    }

    @Override
    public DropEffect dragEnter(double x, double y, int mods, DragData data) {
        return window != null ? view.dragEnter(x / scale, y / scale, mods, data) : DropEffect.NONE;
    }

    @Override
    public DropEffect dragOver(double x, double y, int mods, DragData data) {
        return window != null ? view.dragOver(x / scale, y / scale, mods, data) : DropEffect.NONE;
    }

    @Override
    public void dragLeave() {
        if (window != null) view.dragLeave();
    }

    @Override
    public DropEffect dragDrop(double x, double y, int mods, DragData data) {
        return window != null ? view.dragDrop(x / scale, y / scale, mods, data) : DropEffect.NONE;
    }

    private void drainOutgoingDrag() {
        if (window == null) return;
        DragData out = view.takeOutgoingDrag();
        if (out == null) return;
        if (!window.startDrag(out, view::completeExternalDrag)) {
            view.rejectOutgoingDrag();
        }
    }

    @Override
    public Region regionAt(double x, double y) {
        return window != null ? view.regionAt(x / scale, y / scale) : Region.CLIENT;
    }

    @Override
    public void displayStateChanged(WindowState.DisplayState s) {
        state = state.withDisplayState(s);
        view.windowControls().update(state); // 開く途中の知らせも受ける（最大化して開く窓）
    }

    @Override
    public void focusChanged(boolean focused) {
        state = state.withFocused(focused);
        view.windowControls().update(state);
        if (!focused && locked) view.dispatch(r -> r.releasePointerLock(false), done -> { });
    }

    @Override
    public void resized(int width, int height) {
        // 倍率は窓に聞く（別の DPI の画面へ移るとき、窓の系は倍率の知らせより先に新しい大きさを送ることがある）
        if (window != null && sync(width, height, window.contentScale())) frame(clock.now(), true);
    }

    @Override
    public void scaleChanged(float s) {
        if (window != null && sync(window.pixelWidth(), window.pixelHeight(), s)) frame(clock.now(), true); // 窓の今の大きさで
    }

    @Override
    public void refresh() {
        if (window == null) return;
        double now = clock.now();
        if (lastRefresh != Double.NEGATIVE_INFINITY && now - lastRefresh < REFRESH_INTERVAL_MS) return;
        lastRefresh = now;
        frame(now, true);
    }

    @Override
    public void pulse() {
        if (window != null) tick(clock.now()); // OS がループを握る間も主ループと同じく、動いている物だけを進めて描く
    }

    @Override
    public void close() {
        try {
            try {
                if (renderer != null) renderer.close(); // 描画器（GPU なら窓の面も）を窓より先に閉じる
            } finally {
                if (window != null) window.close();
            }
        } finally {
            closeResources();
        }
    }

    /** 窓の描画先に載せた描画器（開く途中は {@code null}）。 */
    WindowRenderer renderer() {
        return renderer;
    }

    private void closeResources() {
        view.attachWindowDrag(false);
        view.windowControls().attach(false);
        view.onWake(null);
        if (fonts != null) fonts.onLoaded(null);
        if (!ownsView) return; // 公開の View はビューが自分で閉じる（M6f-7W）
        try {
            view.close(); // 文書を閉じ、論理のワーカーを止める
        } finally {
            if (images != null) images.close();
            if (fonts != null) fonts.close();
        }
    }
}
