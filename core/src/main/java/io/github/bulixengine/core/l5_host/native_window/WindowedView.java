package io.github.bulixengine.core.l5_host.native_window;

import io.github.bulixengine.api.frame.WindowRegion;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.input.PointerState;
import io.github.bulixengine.spi.gpu.GpuSurface;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.api.input.CursorShape;
import io.github.bulixengine.api.input.DragData;
import io.github.bulixengine.api.input.DropEffect;
import io.github.bulixengine.spi.window.GpuUpgrade;
import io.github.bulixengine.spi.window.PlatformWindow;
import io.github.bulixengine.spi.window.WindowEvents;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.spi.window.WindowState;
import io.github.bulixengine.spi.window.WindowSystem;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l1_base.text.font.FontFaceRules;
import io.github.bulixengine.core.l1_base.text.font.FontSources;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

/**
 * 1 つのビューを 1 つの窓に出す（計画書 §3.8 BX-259 ①）: 窓の出来事を CSS px にしてビューの入力へ渡し（{@link StandaloneHost} の口。
 * 規則は {@code InputRouter}）、確定したフレームを窓の描画先に描いて出す。窓の大きさと倍率の変化では描画先とビューを追わせ、
 * その場で 1 フレーム描く（窓の大きさの変更の間は OS がメッセージの回しを握る。握る間の拍 {@link #pulse()} でもフレームを進める）。
 * ポインタの形（CSS の {@code cursor}）と IME の候補の位置（フォーカス中の欄のキャレット）は、描いたフレームとポインタの移動のたびに確定した
 * フレームから求めて窓へ渡し、窓の系が OS の当たり判定の中で聞くドラッグ領域（{@code app-region}）と最大化のボタンも確定したフレームから答える（BX-259 ②）。
 * 頁の Java が {@code WindowControls} に出した求め（閉じる・最小化・最大化・元に戻す）は {@link #tick} で窓に行わせ、窓の状態の知らせは
 * {@code WindowControls} へ渡す（受け手は論理のスレッドで呼ばれる）。
 * 窓の種類（Win32・GLFW・試験の偽物）に依らない。
 *
 * <p>窓は中身を待たずに開ける（BX-407B）: 中身が出来るまでは地の色を出し、届いた入力を預かって、出来たら順に渡す。描き方を選ばない窓は、後から GPU に
 * 替えられる系なら CPU で描き始め、窓を開くのと同時に別のスレッドが用意し始めた GPU の描画器が出来たら替える（BX-407C）。CPU で描きかけていた 1 枚は
 * やめ、替える回に続けて描いて出すので、重い頁も遅れず、間に空白も出ない。GPU を用意できなければ CPU で描き続ける。</p>
 *
 * <p>窓を開いたスレッドだけが触る。ビュー・窓・画像の読み方・書体の出所を受け取って持ち、{@link #close()} で全て閉じる。</p>
 */
public final class WindowedView implements WindowEvents, AutoCloseable {
    /** OS の描き直しの求め（{@link #refresh()}）を間引く間隔（ms）。 */
    private static final long REFRESH_INTERVAL_MS = 8;
    private static final Logger LOGGER = LoggerFactory.getLogger(WindowedView.class);

    /** 出すビューと書体の出所（中身を待っている間は null）。 */
    private StandaloneHost view;
    private FontSources fonts;
    private WindowContent content;
    /** 待っている中身（まだなら null を返す。出したら null）と、その間に届いた入力。 */
    private Supplier<WindowContent> awaited;
    private List<Runnable> held;
    /** 最後に預かった入力がポインタの移動か（続く移動は 1 つにまとめる）。 */
    private boolean heldMove;
    /** 中身を待つ間に始まったドラッグ（ビューは入ったことを知らない）。 */
    private boolean dragUnseen;
    /** 中身・GPU の用意・窓と描画器（作った順に入れ、逆順に閉じる。開く途中の失敗も普通の終わりも同じ道）。 */
    private final OwnedResources mine = new OwnedResources();
    /** 中身の、受け取った物と付けた結び（窓より後に閉じる）。 */
    private final OwnedResources shown = new OwnedResources();
    /** 窓の描画先に載せたエンジンの描画器（BX-365A。窓を開いた後に作る）。 */
    private final WindowRenderer renderer;
    /** 別のスレッドで用意している GPU の描画器と、窓につなぐ口（替えない窓は null）。つなぐか諦めたら {@link #settled}。 */
    private Preparation<GpuRenderBackend> gpu;
    private GpuUpgrade upgrade;
    private boolean settled = true;
    private final Clock clock;
    private final WindowSpec spec;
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
    /** 窓の系が最後に知らせた状態（{@code WindowControls} へ渡す）。 */
    private WindowState state = WindowState.INITIAL;
    /** 眠っている窓の系を起こす口（資源の予算の求めにも渡す。BX-313J）。 */
    private final Runnable wake;

    /** 窓を開いたスレッド（窓の系を回すスレッド。ここから来た知らせでは窓の系を起こさない）。 */
    private final Thread windowThread = Thread.currentThread();

    /**
     * {@code system} に窓 {@code spec} を開き、中身 {@code now}（ビューの大きさは {@code spec} の CSS px で作ってあること）を出す。中身がまだ無ければ
     * {@code now} は null で、回るたびに {@code later} に聞いて、出来たら出す。画像の読み方は {@code view} に渡したもの（{@link StandaloneHost#images}）を
     * 描画器にも使う（取れた画像での描き直しは {@link StandaloneHost} が見る）。キーの名前とクリップボードをこの窓のものにする。持ち主でない中身
     * （{@link WindowContent#owned}）は、窓を閉じるときに結びを外すだけ。開けなければ受け取った物を閉じて投げる。
     */
    WindowedView(WindowSystem system, WindowSpec spec, Clock clock, WindowContent now, Supplier<WindowContent> later) {
        this.clock = clock;
        this.spec = spec;
        this.cssW = spec.width();
        this.cssH = spec.height();
        this.scale = now != null ? now.view().devicePixelRatio() : 1f;
        this.wake = () -> { // 論理のスレッド・画像と書体の取得のスレッド・資源の予算から: 眠っている窓の系を起こす（BX-338・BX-313J）
            if (Thread.currentThread() != windowThread) system.wakeUp();
        };
        try {
            mine.own(shown);
            if (now != null) accept(now);
            else {
                awaited = later;
                held = new ArrayList<>();
            }
            mine.own(() -> { // 窓を消してから、用意が終わるのを待つ
                if (gpu != null) gpu.close();
            });
            if (spec.render() == WindowSpec.Render.AUTO) prepareGpu(system, cssW, cssH, scale); // 窓を開く間に始める
            PlatformWindow w = mine.own(system.open(upgrade != null ? spec.render(WindowSpec.Render.SOFTWARE) : spec, this));
            this.window = w;
            // 描画器は窓の今の大きさと倍率で作る（下の sync はビューへ写すだけになる。分からなければ求めた大きさとビューの倍率）
            int pxW = w.pixelWidth(), pxH = w.pixelHeight();
            float s0 = w.contentScale();
            boolean known = pxW > 0 && pxH > 0 && s0 > 0f;
            int rw = known ? Math.max(1, Math.round(pxW / s0)) : cssW, rh = known ? Math.max(1, Math.round(pxH / s0)) : cssH;
            float rs = known ? s0 : scale;
            this.renderer = mine.own(new WindowRenderer(w.target(), rw, rh, rs, spec.clearColor(), null, null));
            if (gpu != null) renderer.giveUpWhen(gpu::isMade);
            if (now != null) show();
            else {
                sync(pxW, pxH, s0);
                renderer.blank();
            }
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /** 中身 {@code c} の物と結びを受け取る（閉じるのは窓の後）。 */
    private void accept(WindowContent c) {
        StandaloneHost v = c.view();
        FontSources f = c.fonts();
        if (c.owned()) {
            if (f != null) shown.own(f::close);
            ImageProvider.Web images = v.webImages();
            if (images != null) shown.own(images::close);
            shown.own(v); // 文書を閉じ、論理のワーカーを止める
        }
        if (f != null) shown.own(() -> f.onLoaded(null));
        shown.own(() -> v.onWake(null));
        shown.own(() -> v.windowControls().attach(false));
        shown.own(() -> v.attachWindowDrag(false));
        content = c;
        fonts = f;
        view = v;
    }

    /** 受け取った中身を開いた窓に結び、大きさと倍率を写す。 */
    private void show() {
        renderer.resources(view.paintImages(), view.fontResolver());
        view.clock(clock);
        view.device().keyNames(window.keyNames());
        view.setClipboard(window.clipboard());
        view.attachWindowDrag(true);
        view.windowControls().attach(true);
        view.onWake(wake);
        if (fonts != null) fonts.onLoaded(wake);
        cssW = spec.width(); // ビューが知る大きさと倍率から始め、窓との違いをビューへ渡す（BX-351）
        cssH = spec.height();
        scale = view.devicePixelRatio();
        sync(window.pixelWidth(), window.pixelHeight(), window.contentScale()); // OS が画面に合わせて縮めた窓・倍率の掛かった窓はその大きさで描く
    }

    /** 待っていた中身が出来ていれば出し、預かった入力を渡して、そのまま 1 フレーム進める。描いたか。 */
    private boolean showAwaited(double nowMs) {
        WindowContent c = awaited.get();
        if (c == null) return false;
        awaited = null;
        boolean[] drew = new boolean[1];
        c.scope().accept(() -> {
            accept(c);
            show();
            if (!state.equals(WindowState.INITIAL)) displayStateChanged(state.displayState());
            c.shown().run();
            List<Runnable> inputs = held;
            held = null;
            inputs.forEach(Runnable::run);
            drew[0] = tick(nowMs);
        });
        return drew[0];
    }

    /** GPU の描画器を別のスレッドで作り始める（BX-407C。窓の系が替える口を渡さなければ、何もしない）。大きさは、つなぐときに窓へ合わせる。 */
    private void prepareGpu(WindowSystem system, int w, int h, float s) {
        GpuUpgrade up = system.gpuUpgrade();
        if (up == null) return;
        upgrade = up;
        settled = false;
        gpu = Preparation.start("bulix-gpu", handOver -> up.prepare((GpuSurface surface) -> {
            GpuRenderBackend made = GpuBackends.renderer(surface, w, h, s);
            if (!handOver.test(made)) made.close();
        }), system::wakeUp);
    }

    /**
     * 用意できた GPU の描画器を窓につなぎ、CPU の描画器と替える。用意できなかった・つなげなかったら、CPU で描き続ける。
     */
    private void switchToGpu() {
        settled = true;
        renderer.giveUpWhen(null);
        try {
            gpu.value();
            upgrade.attach(window);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("GPU で描けないので CPU で描く: {}", e.toString());
            gpu.refuse();
            return;
        }
        renderer.switchTo(gpu.take());
        view.targetReplaced();
        drawn = false; // この回で必ず描いて出す
    }

    /** GPU の描画器で描いているか。 */
    boolean onGpu() {
        return renderer.backend() instanceof GpuRenderBackend;
    }

    /** GPU に替えるか CPU のまま描くかが決まったか（初めから決まっている窓は真）。 */
    boolean settled() {
        return settled;
    }

    /** 中身を出した窓のビュー（待っている間は null）。 */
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
        if (view != null) view.resize(w, h, s); // 倍率は DPR としてビューへも渡す（@media (resolution)・srcset。BX-351）
        return true;
    }

    /**
     * 1 フレーム進める: 取れた書体があれば測り直しを頼み、フレームが要れば（{@link StandaloneHost#needsFrame}）ビューのフレームを描いて窓へ
     * 出す（取れた画像はビューが見る）。描いたか。最初のフレームは描けるまで必ず描く。窓が次の拍を待っている間
     * （{@link PlatformWindow#frameReady()} が偽）は描かない。要らなければ論理のスレッドに頼まない（静止した画面を起こさない。BX-338）。
     */
    public boolean tick(double nowMs) {
        if (view == null) return showAwaited(nowMs);
        if (!settled && gpu.isDone() && !view.hidden()) switchToGpu();
        drainOutgoingDrag();
        view.windowControls().drain(window::perform); // 頁の求めは窓のスレッドで行う（論理のスレッドは窓の系を呼ばない）
        if (fonts != null && fonts.consumeLoaded()) {
            view.post(FontFaceRules::reloadOutlineFonts); // 書体の登録はレイアウトが読むので論理のスレッドで替える
            view.fontsChanged();
        }
        reclaim();
        boolean due = !drawn || view.needsFrame();
        if (due && (!drawn || view.hidden() || window.frameReady()) && frame(nowMs, !drawn)) return true; // 前の絵が画面に出るまで次を描かない（見えない窓は描かず、タイマーだけ進める）
        updateCursor(); // 見た目の変わらない変化（何も描かない欄からのフォーカスの移り・形だけの :hover）も窓へ出す
        updateTextInput();
        return false;
    }

    /**
     * 次にこの窓を回すまでのミリ秒（読むだけ。BX-338）: 0 は今（中身を待っている・まだ出していない・取れた書体・ビューのフレームが要る）、ビューのタイマーの
     * 期限まで、何も無ければ {@code Double#POSITIVE_INFINITY}（出来事か知らせ〈{@link WindowSystem#wakeUp}〉が来るまで）。
     */
    public double untilWakeMs() {
        if (view == null || (!settled && gpu.isDone() && !view.hidden()) || (fonts != null && fonts.hasLoaded())) return 0;
        var a = renderer.backend().account();
        if (a != null && a.pending()) return 0;
        return !drawn && view.committedFrame() != null ? 0 : view.untilWakeMs();
    }

    /**
     * 資源の予算が返すよう求めていれば、描かずに返す（BX-313J。描画器は大きさを変えると作り直すので、起こす口も毎回今の描画器の勘定へ渡す）。
     */
    private void reclaim() {
        io.github.bulixengine.core.l4_paint.RenderBackend b = renderer.backend();
        var a = b.account();
        if (a == null) return;
        a.onPending(wake);
        b.reclaim(!view.hidden());
    }

    /**
     * ビューのフレームを描いて窓へ出す。描いたか。論理の側がまだ 1 度も確定していなければ、頼むだけで描かない（窓には開いたときの地の色が出ていて、
     * 確定すると窓の系が起こされる）。{@code force} なら、変わっていなくても見えなくても描く。
     */
    private boolean frame(double nowMs, boolean force) {
        view.noticeImages();
        view.requestFrame(nowMs, force && drawn); // まだ出していない窓は、確定したフレームがあればそれを描く（組み直しは頼まない）
        if (view.committedFrame() == null || (!force && view.hidden()) || !draw(nowMs, force)) return false;
        renderer.present();
        drawn = true;
        updateCursor();
        updateTextInput();
        return true;
    }

    /** 確定したフレームを描く。CPU で描いている間に GPU の用意が済んだら、描きかけをやめて GPU で描く（重い頁の最初の 1 枚は、CPU では数百 ms かかる）。 */
    private boolean draw(double nowMs, boolean force) {
        try {
            return view.draw(renderer.backend(), nowMs, force);
        } catch (CancellationException e) {
            if (settled || !gpu.isMade()) throw e;
            switchToGpu();
            return view.draw(renderer.backend(), nowMs, true);
        }
    }

    /** 変わっていなくても今すぐ描いて出す（大きさの変更と OS の描き直しの求め）。中身がまだ無ければ地の色を出す。 */
    private void redraw(double nowMs) {
        if (view == null) renderer.blank();
        else content.scope().accept(() -> {
            if (!frame(nowMs, true) && !drawn) renderer.blank();
        });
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

    // ------------------------------------------------------------------ 窓の出来事（開く途中と、閉じ始めた後に届いたものは捨てる。中身を待つ間の入力は預かる）

    private boolean live() {
        return window != null && view != null && !mine.isClosed();
    }

    /** ビューに渡せない入力: 中身を待っている間なら預かる（{@link #showAwaited} が順に渡す）。 */
    private void hold(Runnable input) {
        if (held == null || mine.isClosed()) return;
        held.add(input);
        heldMove = false;
    }

    @Override
    public void mouseMoved(double x, double y, int mods) {
        if (!live()) {
            if (heldMove) held.removeLast();
            hold(() -> mouseMoved(x, y, mods));
            heldMove = held != null;
            return;
        }
        pointerX = x;
        pointerY = y;
        double cssX = x / scale, cssY = y / scale;
        view.dispatch(r -> r.mouseMove(cssX, cssY, held(mods)), done -> { });
        drainOutgoingDrag();
        updateCursor();
    }

    @Override
    public void mouseMovedBy(double dx, double dy, int mods) {
        if (!live()) return; // 捕捉は頁が始めるので、中身の前には来ない
        double cssX = dx / scale, cssY = dy / scale;
        view.dispatch(r -> r.mouseMoveBy(cssX, cssY, held(mods)), done -> { });
    }

    @Override
    public void pointerLockLost() { if (live()) view.dispatch(r -> r.releasePointerLock(false), done -> { }); }

    @Override
    public void mouseLeft() {
        if (!live()) {
            hold(this::mouseLeft);
            return;
        }
        pointerX = pointerY = Double.NaN;
        shownCursor = null; // 戻ってきたら形を渡し直す（外では OS の形）
        view.mouseLeave();
        drainOutgoingDrag();
    }

    @Override
    public void mouseButton(int button, boolean down, int mods) {
        if (live()) view.dispatch(r -> r.mouseButton(down, button, held(mods)), done -> { });
        else hold(() -> mouseButton(button, down, mods));
    }

    @Override
    public void wheel(double dx, double dy, int mods) {
        if (live()) view.dispatch(r -> r.scroll(dx, dy, held(mods)), done -> { });
        else hold(() -> wheel(dx, dy, mods));
    }

    /** 修飾キー {@code mods}（{@link io.github.bulixengine.api.input.KeyCodes} のビット。{@code KeyMods} と同じ値）を押した状態。 */
    private static PointerState held(int mods) {
        return PointerState.builder().modifiers(mods).build();
    }

    @Override
    public void key(int key, int mods, boolean down) {
        if (!live()) hold(() -> key(key, mods, down));
        else if (down) view.keyDown(key, mods);
        else view.keyUp(key, mods);
    }

    @Override
    public void character(int codePoint) {
        if (live()) view.charTyped(codePoint);
        else hold(() -> character(codePoint));
    }

    @Override
    public void compositionStart() {
        if (live()) view.compositionStart();
        else hold(this::compositionStart);
    }

    @Override
    public void compositionUpdate(String text, int cursor) {
        if (live()) view.compositionUpdate(text, cursor);
        else hold(() -> compositionUpdate(text, cursor));
    }

    @Override
    public void compositionEnd(String committed) {
        if (live()) view.compositionEnd(committed);
        else hold(() -> compositionEnd(committed));
    }

    @Override
    public DropEffect dragEnter(double x, double y, int mods, DragData data) {
        if (!live()) dragUnseen = true;
        return live() ? view.dragEnter(x / scale, y / scale, mods, data) : DropEffect.NONE;
    }

    @Override
    public DropEffect dragOver(double x, double y, int mods, DragData data) {
        if (live() && dragUnseen) enterUnseen(x, y, mods, data);
        return live() ? view.dragOver(x / scale, y / scale, mods, data) : DropEffect.NONE;
    }

    @Override
    public void dragLeave() {
        dragUnseen = false;
        if (live()) view.dragLeave();
    }

    @Override
    public DropEffect dragDrop(double x, double y, int mods, DragData data) {
        if (live() && dragUnseen) enterUnseen(x, y, mods, data);
        return live() ? view.dragDrop(x / scale, y / scale, mods, data) : DropEffect.NONE;
    }

    /** 中身を待つ間に窓へ入っていたドラッグを、ビューにも入らせる。 */
    private void enterUnseen(double x, double y, int mods, DragData data) {
        dragUnseen = false;
        view.dragEnter(x / scale, y / scale, mods, data);
    }

    private void drainOutgoingDrag() {
        if (!live()) return;
        DragData out = view.takeOutgoingDrag();
        if (out == null) return;
        if (!window.startDrag(out, view::completeExternalDrag)) {
            view.rejectOutgoingDrag();
        }
    }

    @Override
    public WindowRegion regionAt(double x, double y) {
        return live() ? view.regionAt(x / scale, y / scale) : WindowRegion.CLIENT;
    }

    @Override
    public void displayStateChanged(WindowState.DisplayState s) {
        state = state.withDisplayState(s);
        if (view == null) return; // 中身を出すときに渡す
        view.setVisible(s != WindowState.DisplayState.MINIMIZED); // 頁の document.hidden（BX-376）
        view.windowControls().update(state); // 開く途中の知らせも受ける（最大化して開く窓）
    }

    @Override
    public void focusChanged(boolean focused) {
        state = state.withFocused(focused);
        if (view == null) return;
        view.windowControls().update(state);
        if (!focused && locked) view.dispatch(r -> r.releasePointerLock(false), done -> { });
    }

    @Override
    public void resized(int width, int height) {
        // 倍率は窓に聞く（別の DPI の画面へ移るとき、窓の系は倍率の知らせより先に新しい大きさを送ることがある）
        fit(width, height, window != null ? window.contentScale() : 0f);
    }

    @Override
    public void scaleChanged(float s) {
        if (window != null) fit(window.pixelWidth(), window.pixelHeight(), s); // 窓の今の大きさで
    }

    /** 窓の大きさか倍率が変わった: 描画先とビューに写し、その場で描く（中身を待っている間は地の色）。 */
    private void fit(int pxW, int pxH, float s) {
        if (renderer == null || mine.isClosed() || !sync(pxW, pxH, s)) return;
        redraw(clock.now());
    }

    @Override
    public void refresh() {
        if (renderer == null || mine.isClosed()) return;
        double now = clock.now();
        if (lastRefresh != Double.NEGATIVE_INFINITY && now - lastRefresh < REFRESH_INTERVAL_MS) return;
        lastRefresh = now;
        redraw(now);
    }

    @Override
    public void pulse() {
        // OS がループを握る間も主ループと同じく、動いている物だけを進めて描く（待っていた中身も出す）
        if (live()) content.scope().accept(() -> tick(clock.now()));
        else if (awaited != null && renderer != null && !mine.isClosed()) tick(clock.now());
    }

    /** 描画器（GPU なら窓の面も）・窓・結び・受け取った物の順に閉じる（1 つが失敗しても残りを閉じる）。2 度目からは何もしない。 */
    @Override
    public void close() {
        mine.close();
    }

    /** 窓の描画先に載せた描画器（開く途中は {@code null}）。 */
    WindowRenderer renderer() {
        return renderer;
    }
}
