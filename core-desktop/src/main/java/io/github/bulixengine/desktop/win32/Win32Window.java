package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.api.input.Clipboard;
import io.github.bulixengine.api.input.CursorShape;
import io.github.bulixengine.api.input.DragData;
import io.github.bulixengine.api.input.DropEffect;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.window.GpuUpgrade;
import io.github.bulixengine.spi.window.PlatformWindow;
import io.github.bulixengine.spi.window.PresentTarget;
import io.github.bulixengine.spi.window.WindowEvents;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.spi.window.WindowState;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.function.IntFunction;

/**
 * Win32 の窓 1 つ（FFM。計画書 §3.8 BX-259 ①②③）: 窓の手続きを upcall で受け、マウス・ホイール・キー・文字・大きさ・描き直しの求めを
 * 窓の口の {@link WindowEvents} へ写す（座標は窓の中の画素、キーは {@link Win32Keys}）。描画先は {@link WindowSpec#render()} で選ぶ:
 * GPU は窓の DC に作る WGL のコンテキストの GL の描画器（{@link Win32GlTarget}）、VULKAN は窓の {@code VkSurfaceKHR} の
 * スワップチェーンへ出す Vulkan の描画器（{@link Win32VkTarget}。BX-259 ⑤）、CPU は描画器の画素を {@code SetDIBitsToDevice} で
 * 窓へ出す（{@code WM_PAINT}・{@code WM_PRINTCLIENT} は最後に出した画素で描き直す。GPU は {@code WM_PAINT} で描き直しを求める）。
 * {@link WindowSpec.Render#AUTO} は GPU の描画先を作れなければ CPU で描く。OS がメッセージの回しを握る間（題の棒の押下・窓の移動・
 * 大きさの変更・窓のメニュー）は窓にタイマーを立て、その拍で窓の系の全ての窓へ {@link WindowEvents#pulse} を送る（主ループが止まっても
 * 動きを続ける）。大きさの変更は {@link WindowEvents#resized} の中でも描ける。
 *
 * <p>BX-259 ②: 窓は Per-Monitor DPI v2 で作り（窓を作るスレッドの設定。プロセスの設定は変えない）、倍率は窓のある画面の DPI ÷ 96。
 * 別の DPI の画面へ移ると OS の勧める大きさへ合わせて {@link WindowEvents#scaleChanged} を送る（{@code WM_GETDPISCALEDSIZE} で窓の中の
 * CSS px が変わらない大きさを答える）。{@code WM_NCHITTEST} は窓の口の {@link WindowEvents#regionAt}（頁の {@code app-region} と Java から
 * 示した最大化のボタン）で題の棒と {@code HTMAXBUTTON} として答え、枠なし（{@link WindowSpec#decorated()} が偽）は窓の全面を中にして（{@code WM_NCCALCSIZE}）縁で大きさを変えさせる。枠と DPI は
 * {@link Win32Frame}、ポインタの形は {@link Win32Cursors}、IME は {@link Win32Ime}。</p>
 *
 * <p>頁の求め（{@link #perform}）は {@code WM_SYSCOMMAND} を窓へ積み、OS のボタンと同じ道で行う（閉じるは {@code WM_CLOSE} の閉じる求めに
 * なる）。表示の状態は {@code WM_SIZE} の種類、前面かは {@code WM_ACTIVATE} で知らせる。{@code HTMAXBUTTON} の上のポインタは OS が窓の外の
 * 出来事（{@code WM_NC*}）で送るので、頁の移動・押下へ写し（押下でポインタを捕まえ、離すのは窓の中の出来事で届く）、OS の既定の
 * ボタンの処理には渡さない（最大化するのは頁の処理だけ）。</p>
 *
 * <p>作ったスレッドだけが触る（窓・メッセージ・upcall の面はそのスレッドのもの）。メッセージは {@link Win32WindowSystem} が配る。upcall の
 * 中の例外は JVM を落とすので、受けて {@link Win32WindowSystem#pollEvents()} が投げ直す。</p>
 */
public final class Win32Window implements PlatformWindow {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(Win32Window.class);

    /** GPU（OpenGL）の描画先の作り方（作れなければ投げる）。 */
    @FunctionalInterface
    interface GpuTargets {
        PresentTarget open(Win32Window window);

        /** CPU で開く窓を、後から GPU の描画先に替える口（BX-407C）。 */
        default GpuUpgrade later(Win32Handles handles) {
            return new Win32GlUpgrade(handles);
        }
    }

    private final Win32Handles handles;
    /** この窓の物（区画・画素・窓の種類と窓・描画先・ドロップの受け手）。逆順に消す。 */
    private final OwnedResources mine = new OwnedResources();
    private final WindowEvents events;
    private final Win32WindowSystem system;
    private final MemorySegment paint, rect, track;
    private final Win32PointerLock lock;
    private final Win32Pixels pixels;
    private final long instance;
    private long hwnd;
    /** まだ画素を受けていない（地の色を塗ってある）か。 */
    private boolean blank;
    private boolean tracking;
    /** ポインタが最大化のボタン（{@code HTMAXBUTTON}）の上にあり、頁へ写しているか。 */
    private boolean overMaxButton;
    private WindowState.DisplayState displayState = WindowState.DisplayState.NORMAL;
    /** 窓が前面か（{@code WM_ACTIVATE}。変わったときだけ知らせる）。 */
    private boolean active;
    private final int[] ncPoint = new int[2];
    private int buttonsDown;
    private char highSurrogate;
    private boolean closeRequested;
    private Throwable failure;
    private PresentTarget target;
    private Win32Clipboard clipboard;
    private final IntFunction<String> keyNames;
    private final Win32Cursors cursors = new Win32Cursors();
    private final Win32Ime ime;
    private final Win32Frame frame;
    private Win32DropTarget dropTarget;
    /** OS がメッセージの回しを握っている入れ子の深さ（0 でなければ拍のタイマーが立っている）。 */
    private int modalDepth;

    /** OS がループを握る間の拍のタイマーの番号。 */
    static final long PULSE_TIMER = 0x45465055L;

    /** この OS で Win32 の窓を開けるか（64 ビットの Windows）。ネイティブを引かないので、どの OS でも呼べる。 */
    public static boolean available() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows")
                && "64".equals(System.getProperty("sun.arch.data.model", "64"));
    }

    /**
     * 窓の中が {@code spec} の CSS px に画面の倍率を掛けた画素の窓を作る（{@code spec.visible()} なら見せる）。{@link Win32WindowSystem#open}
     * が呼ぶ。
     */
    Win32Window(Win32WindowSystem system, WindowSpec spec, WindowEvents events) {
        if (!available()) throw new UnsupportedOperationException("Win32 の窓は 64 ビットの Windows だけ");
        this.system = system;
        this.handles = system.handles();
        this.events = events;
        try {
            Arena arena = mine.own(handles.arena());
            this.paint = arena.allocate(Win32.PAINTSTRUCT_SIZE, 8);
            this.rect = arena.allocate(Win32.RECT_SIZE, 8);
            this.track = arena.allocate(Win32.TRACKMOUSEEVENT_SIZE, 8);
            this.lock = new Win32PointerLock(handles, arena);
            this.pixels = mine.own(new Win32Pixels(handles));
            this.frame = new Win32Frame(spec.decorated(), spec.resizable(), events, arena);
            this.ime = new Win32Ime(events, arena);
            this.keyNames = Win32Keys.printableNames();
            Win32WindowClass type = mine.own(new Win32WindowClass(handles, this::windowProc));
            this.instance = type.instance;
            Win32Frame.awareThread();
            hwnd = type.open(spec.title() == null ? "Bulix" : spec.title(), frame.style(), Math.max(1, spec.width()), Math.max(1, spec.height()));
            mine.own(this::leaveWindow);
            frame.fit(hwnd, spec.width(), spec.height());
            int[] size = clientSize();
            this.target = mine.own(openTarget(spec, Math.max(1, size[0]), Math.max(1, size[1])));
            this.clipboard = new Win32Clipboard(handles, hwnd);
            this.dropTarget = mine.own(new Win32DropTarget(handles, hwnd, events, t -> { if (failure == null) failure = t; }));
            if (!dropTarget.isRegistered()) LOGGER.warn("RegisterDragDrop failed for hwnd={}", hwnd);
            if (spec.visible()) {
                if (target.kind() == PresentTarget.Kind.SOFTWARE) { // 見せた瞬間から地の色（塗らないと、最初の画素まで黒く出る。BX-407B）
                    pixels.fill(spec.clearColor(), Math.max(1, size[0]), Math.max(1, size[1]));
                    blank = true;
                }
                int shown = (int) Win32.ShowWindow.invokeExact(hwnd, Win32.SW_SHOW);
            }
            rethrowFailure();
            system.opened(this, mine);
        } catch (Throwable t) {
            mine.closeAfter(t);
            throw Win32.rethrow(t);
        }
    }

    /** 窓を消す前: ポインタの捕捉をやめ、この後のメッセージが消えていく窓を使わないようにする。 */
    private void leaveWindow() {
        long h = hwnd;
        hwnd = 0L;
        lock.set(h, new int[2], false);
    }

    /** {@code spec} の描き方の描画先を作る（{@link WindowSpec.Render#AUTO} は GPU を作れなければ CPU。大きさは窓の中の画素）。 */
    private PresentTarget openTarget(WindowSpec spec, int widthPx, int heightPx) {
        if (spec.render() == WindowSpec.Render.SOFTWARE) return PresentTarget.software(this::present);
        if (spec.render() == WindowSpec.Render.VULKAN) return Win32VkTarget.open(this, widthPx, heightPx); // 作れなければ開かない
        try {
            return system.gpuTargets().open(this);
        } catch (RuntimeException | LinkageError e) {
            if (spec.render() == WindowSpec.Render.GPU) throw e;
            LOGGER.warn("GPU（OpenGL 3.2）で描けないので CPU で描く: {}", e.toString());
            return PresentTarget.software(this::present);
        }
    }

    /** 窓を作ったモジュールの番号（{@code HINSTANCE}。Vulkan の窓の面を作るときに渡す）。 */
    long moduleHandle() {
        return instance;
    }

    Win32Handles handles() {
        return handles;
    }

    /** 窓の番号（{@code HWND}）。 */
    public long handle() {
        return hwnd;
    }

    private int[] clientSize() {
        int[] size = new int[2];
        clientSize(size);
        return size;
    }

    /** 窓の中の画素の大きさ（{@code out[0]} 幅・{@code out[1]} 高さ）。 */
    public void clientSize(int[] out) {
        try {
            int ok = (int) Win32.GetClientRect.invokeExact(hwnd, rect.address());
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
        out[0] = rect.get(JAVA_INT, 8) - rect.get(JAVA_INT, 0);
        out[1] = rect.get(JAVA_INT, 12) - rect.get(JAVA_INT, 4);
    }

    @Override
    public int pixelWidth() {
        int[] size = clientSize();
        return size[0];
    }

    @Override
    public int pixelHeight() {
        int[] size = clientSize();
        return size[1];
    }

    @Override
    public float contentScale() {
        return frame.scale();
    }

    private boolean foreground() {
        try {
            return hwnd != 0L && (long) Win32.GetForegroundWindow.invokeExact() == hwnd;
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    @Override
    public void cursor(CursorShape shape) {
        cursors.set(shape, tracking);
    }

    /** 前面でない窓は、利用者のカーソルを奪わないように捕捉しない。 */
    @Override
    public boolean pointerLock(boolean on) {
        if (hwnd == 0L || on && !foreground()) return false; // 閉じるときに放してある
        int[] size = clientSize();
        boolean was = lock.on(), locked = lock.set(hwnd, size, on);
        if (locked != was) cursors.set(locked ? CursorShape.NONE : CursorShape.DEFAULT, locked || tracking); // 放したら見えるように
        return locked;
    }

    @Override
    public void textInputRect(float[] caret) {
        ime.area(hwnd, caret);
    }

    Win32Ime ime() { return ime; }
    Win32DropTarget dropTarget() { return dropTarget; }

    @Override
    public boolean startDrag(DragData data, java.util.function.Consumer<DropEffect> onComplete) {
        if (hwnd == 0L) return false;
        try {
            if (buttonsDown > 0) { buttonsDown = 0; int r = (int) Win32.ReleaseCapture.invokeExact(); }
            onComplete.accept(Win32DragSource.doDragDrop(data));
            return true;
        } catch (Throwable t) { throw Win32.rethrow(t); }
    }

    long send(int message, long wParam, long lParam) {
        try { return (long) Win32.SendMessageW.invokeExact(hwnd, message, wParam, lParam); }
        catch (Throwable t) { throw Win32.rethrow(t); }
    }
    @Override public boolean closeRequested() { return closeRequested; }
    @Override public PresentTarget target() { return target; }

    /** この後は GPU の描画先 {@code next} が描く（{@link Win32GlUpgrade}）。 */
    void drawnBy(PresentTarget next) {
        target = mine.own(next);
    }

    /** GPU の絵を窓へ出した: CPU で描いた画素を手放す（窓の描き直しには、もう使わない）。 */
    void drewOnGpu() {
        pixels.drop();
    }
    @Override public IntFunction<String> keyNames() { return keyNames; }
    @Override public Clipboard clipboard() { return clipboard; }

    /** 頁の求めを {@code WM_SYSCOMMAND} で積む（OS のボタンと同じ道。大きさを変えられない窓は最大化しない）。 */
    @Override
    public void perform(Command command) {
        if (hwnd == 0L || (command == Command.MAXIMIZE && !frame.resizable())) return;
        int sc = switch (command) {
            case CLOSE -> Win32.SC_CLOSE;
            case MINIMIZE -> Win32.SC_MINIMIZE;
            case MAXIMIZE -> Win32.SC_MAXIMIZE;
            case RESTORE -> Win32.SC_RESTORE;
        };
        post(Win32.WM_SYSCOMMAND, sc, 0);
    }

    /** 窓へメッセージを積む（試験と、他の部品から窓のスレッドを起こすため）。 */
    public void post(int message, long wParam, long lParam) {
        try {
            int ok = (int) Win32.PostMessageW.invokeExact(hwnd, message, wParam, lParam);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /**
     * 事前乗算の ARGB の画素（{@code width × height}。行は上から）を窓の左上へ出す。不透明の背景で描いた画素を前提にする
     * （GDI は 32 ビットの画素のアルファを読まない）。窓の描き直しは最後に出した画素で行う。
     */
    public void present(int[] argb, int width, int height) {
        pixels.set(argb, width, height);
        blank = false;
        long dc = handles.getDC(hwnd);
        if (dc == 0L) return;
        try {
            pixels.blit(dc);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        } finally {
            handles.releaseDC(hwnd, dc);
        }
    }

    /** 窓の手続き（upcall）。 */
    private long windowProc(long hWnd, int message, long wParam, long lParam) {
        try {
            switch (message) {
                case Win32.WM_CLOSE -> {
                    closeRequested = true;
                    return 0;
                }
                case Win32.WM_NCMOUSEMOVE -> {
                    if (pageMaxButton(hWnd, wParam, lParam)) maxButtonPointer(hWnd, lParam);
                    else leaveMaxButton();
                    break; // OS にも渡す（スナップの配置）
                }
                case Win32.WM_NCMOUSELEAVE -> leaveMaxButton();
                case Win32.WM_NCLBUTTONDOWN, Win32.WM_NCLBUTTONDBLCLK, Win32.WM_NCLBUTTONUP -> {
                    if (!pageMaxButton(hWnd, wParam, lParam)) { // 枠つきの窓の OS のボタンも OS の既定の処理が押す
                        if (message == Win32.WM_NCLBUTTONDOWN) return modal(hWnd, message, wParam, lParam);
                        break;
                    }
                    boolean down = message != Win32.WM_NCLBUTTONUP;
                    maxButtonPointer(hWnd, lParam);
                    capture(hWnd, down); // 捕まえている間の移動と離すのは窓の中の出来事で届く
                    events.mouseButton(0, down, Win32Keys.mods());
                    return 0; // OS の既定のボタンの処理（自分で最大化する）に渡さない
                }
                case Win32.WM_SYSCOMMAND -> {
                    return modal(hWnd, message, wParam, lParam);
                }
                case Win32.WM_ACTIVATE -> { // 既定の処理（フォーカスを置く）にも渡す。同じ活性が続けて届くことがあるので変化だけ知らせる
                    boolean on = (wParam & 0xFFFF) != 0;
                    if (on != active) events.focusChanged(active = on);
                }
                case Win32.WM_ENTERSIZEMOVE, Win32.WM_ENTERMENULOOP -> enterModal(hWnd); // 上の外から入るループ（試験が積む求めほか）
                case Win32.WM_EXITSIZEMOVE, Win32.WM_EXITMENULOOP -> exitModal(hWnd);
                case Win32.WM_TIMER -> {
                    if (wParam != PULSE_TIMER) break;
                    system.pulse();
                    return 0;
                }
                case Win32.WM_NCCALCSIZE -> {
                    long r = frame.calcSize(hWnd, wParam, lParam);
                    if (r >= 0) return r;
                }
                case Win32.WM_NCHITTEST -> {
                    int[] size = clientSize();
                    return frame.hitTest(hWnd, message, wParam, lParam, size);
                }
                case Win32.WM_SETCURSOR -> {
                    long at = lParam & 0xFFFF;
                    if (at != Win32.HTCLIENT && at != Win32.HTMAXBUTTON) break; // 縁と題の棒は OS の形
                    cursors.apply();
                    return 1;
                }
                case Win32.WM_GETDPISCALEDSIZE -> {
                    int[] size = clientSize();
                    return frame.scaledSize((int) wParam, lParam, size);
                }
                case Win32.WM_DPICHANGED -> {
                    frame.dpiChanged(hWnd, wParam, lParam);
                    return 0;
                }
                case Win32.WM_IME_SETCONTEXT -> {
                    return ime.setContext(hWnd, wParam, lParam);
                }
                case Win32.WM_IME_STARTCOMPOSITION -> {
                    ime.start();
                    return 0;
                }
                case Win32.WM_IME_COMPOSITION -> {
                    ime.composition(hWnd, lParam);
                    return 0;
                }
                case Win32.WM_IME_ENDCOMPOSITION -> {
                    ime.end();
                    return 0;
                }
                case Win32.WM_ERASEBKGND -> {
                    if (blank) pixels.blit(wParam); // 見せるときの最初の求め。この後の背景は画素で塗るので消さない（ちらつかない）
                    return 1;
                }
                case Win32.WM_PAINT -> {
                    boolean gpu = target != null && target.kind() == PresentTarget.Kind.GPU;
                    long dc = (long) Win32.BeginPaint.invokeExact(hWnd, paint.address());
                    try {
                        if (!gpu) pixels.blit(dc);
                    } finally {
                        int r = (int) Win32.EndPaint.invokeExact(hWnd, paint.address());
                    }
                    if (gpu) events.refresh(); // GL の面は描画器が描き直す
                    return 0;
                }
                case Win32.WM_PRINTCLIENT -> {
                    pixels.blit(wParam);
                    return 0;
                }
                case Win32.WM_MOVE -> lock.confine(hWnd, clientSize());
                case Win32.WM_SIZE -> {
                    WindowState.DisplayState state = switch ((int) wParam) {
                        case Win32.SIZE_MINIMIZED -> WindowState.DisplayState.MINIMIZED;
                        case Win32.SIZE_MAXIMIZED -> WindowState.DisplayState.MAXIMIZED;
                        case Win32.SIZE_RESTORED -> WindowState.DisplayState.NORMAL;
                        default -> displayState; // 他の窓の最大化の知らせ
                    };
                    if (state != displayState) events.displayStateChanged(displayState = state);
                    int w = (int) (lParam & 0xFFFF), h = (int) ((lParam >>> 16) & 0xFFFF);
                    if (w > 0 && h > 0) {
                        lock.confine(hWnd, new int[]{w, h});
                        events.resized(w, h);
                    }
                    return 0;
                }
                case Win32.WM_MOUSEMOVE -> {
                    if (!tracking) {
                        track.set(JAVA_INT, 0, Win32.TRACKMOUSEEVENT_SIZE);
                        track.set(JAVA_INT, 4, Win32.TME_LEAVE);
                        track.set(JAVA_LONG, 8, hWnd);
                        tracking = (int) Win32.TrackMouseEvent.invokeExact(track.address()) != 0;
                    }
                    int x = (short) (lParam & 0xFFFF), y = (short) ((lParam >>> 16) & 0xFFFF), mods = Win32Keys.pointerMods(wParam);
                    if (!lock.moved(x, y, mods, events)) events.mouseMoved(x, y, mods);
                    return 0;
                }
                case Win32.WM_MOUSELEAVE -> {
                    tracking = false;
                    events.mouseLeft();
                    return 0;
                }
                case Win32.WM_LBUTTONDOWN, Win32.WM_LBUTTONUP, Win32.WM_RBUTTONDOWN, Win32.WM_RBUTTONUP,
                     Win32.WM_MBUTTONDOWN, Win32.WM_MBUTTONUP -> {
                    boolean down = message == Win32.WM_LBUTTONDOWN || message == Win32.WM_RBUTTONDOWN || message == Win32.WM_MBUTTONDOWN;
                    int button = message <= Win32.WM_LBUTTONUP ? 0 : message <= Win32.WM_RBUTTONUP ? 1 : 2;
                    capture(hWnd, down);
                    events.mouseButton(button, down, Win32Keys.pointerMods(wParam));
                    return 0;
                }
                case Win32.WM_MOUSEWHEEL -> {
                    events.wheel(0, (short) ((wParam >>> 16) & 0xFFFF) / 120.0, Win32Keys.pointerMods(wParam));
                    return 0;
                }
                case Win32.WM_MOUSEHWHEEL -> {
                    events.wheel(-(short) ((wParam >>> 16) & 0xFFFF) / 120.0, 0, Win32Keys.pointerMods(wParam)); // 横は右へ傾けると正で届く
                    return 0;
                }
                case Win32.WM_KEYDOWN, Win32.WM_SYSKEYDOWN, Win32.WM_KEYUP, Win32.WM_SYSKEYUP -> {
                    int key = Win32Keys.toKey((int) wParam, ((lParam >>> 24) & 1) != 0);
                    if (key >= 0) events.key(key, Win32Keys.mods(), message == Win32.WM_KEYDOWN || message == Win32.WM_SYSKEYDOWN);
                    if (message == Win32.WM_SYSKEYDOWN || message == Win32.WM_SYSKEYUP) break; // Alt+F4 ほかは OS に任せる
                    return 0;
                }
                case Win32.WM_CHAR -> {
                    character((char) wParam);
                    return 0;
                }
                default -> {
                }
            }
        } catch (Throwable t) {
            if (failure == null) failure = t;
        }
        try {
            return (long) Win32.DefWindowProcW.invokeExact(hWnd, message, wParam, lParam);
        } catch (Throwable t) {
            if (failure == null) failure = t;
            return 0;
        }
    }

    /** 題の棒の押下・窓の移動・大きさの変更・窓のメニューは DefWindowProc がこの中でメッセージを回す（押したまま止めている間も）。 */
    private long modal(long hWnd, int message, long wParam, long lParam) throws Throwable {
        enterModal(hWnd);
        try {
            return (long) Win32.DefWindowProcW.invokeExact(hWnd, message, wParam, lParam);
        } finally {
            exitModal(hWnd);
        }
    }

    /**
     * 窓の外の出来事 {@code (hit, lParam)} が頁の示した最大化のボタンの上か: {@code HTMAXBUTTON} で、点が窓の中にある（枠つきの窓の
     * 題の棒にある OS のボタンも {@code HTMAXBUTTON} で届くが、それは窓の中の外）。
     */
    private boolean pageMaxButton(long hWnd, long hit, long lParam) throws Throwable {
        if (hit != Win32.HTMAXBUTTON) return false;
        frame.screenToClient(hWnd, lParam, ncPoint);
        int[] size = clientSize();
        return ncPoint[0] >= 0 && ncPoint[1] >= 0 && ncPoint[0] < size[0] && ncPoint[1] < size[1];
    }

    /**
     * 最大化のボタンの上のポインタ（画面の点）を頁の移動にする。窓の外の離れる知らせは毎回頼み直す（ポインタを捕まえている間に OS が
     * 頼みを捨てても、次の移動で戻る）。
     */
    private void maxButtonPointer(long hWnd, long lParam) throws Throwable {
        track.set(JAVA_INT, 0, Win32.TRACKMOUSEEVENT_SIZE);
        track.set(JAVA_INT, 4, Win32.TME_LEAVE | Win32.TME_NONCLIENT);
        track.set(JAVA_LONG, 8, hWnd);
        int ok = (int) Win32.TrackMouseEvent.invokeExact(track.address());
        overMaxButton = true;
        frame.screenToClient(hWnd, lParam, ncPoint);
        events.mouseMoved(ncPoint[0], ncPoint[1], Win32Keys.mods());
    }

    /** ポインタが最大化のボタンから外へ出た（窓の中へ戻ったなら、続く窓の中の移動で頁へ戻る）。 */
    private void leaveMaxButton() {
        if (!overMaxButton) return;
        overMaxButton = false;
        events.mouseLeft();
    }

    /** OS がメッセージの回しを握るループに入った（入れ子は数える）。最初の 1 つで拍のタイマーを立てる。 */
    private void enterModal(long hWnd) throws Throwable {
        if (modalDepth++ == 0) {
            long id = (long) Win32.SetTimer.invokeExact(hWnd, PULSE_TIMER, Win32.USER_TIMER_MINIMUM, 0L);
        }
    }

    /** OS が握るループを出た。最後の 1 つで拍のタイマーを止める。 */
    private void exitModal(long hWnd) throws Throwable {
        if (modalDepth > 0 && --modalDepth == 0) {
            int ok = (int) Win32.KillTimer.invokeExact(hWnd, PULSE_TIMER);
        }
    }

    /** OS がループを握る間の拍をこの窓の受け手へ送る（{@link Win32WindowSystem#pulse()}。受け手の例外は受けて後で投げ直す）。 */
    void pulse() {
        try {
            events.pulse();
        } catch (Throwable t) {
            if (failure == null) failure = t;
        }
    }

    private void capture(long hWnd, boolean down) throws Throwable {
        if (down) {
            if (buttonsDown++ == 0) {
                long prev = (long) Win32.SetCapture.invokeExact(hWnd);
            }
        } else if (buttonsDown > 0 && --buttonsDown == 0) {
            int r = (int) Win32.ReleaseCapture.invokeExact();
        }
    }

    /** UTF-16 の単位を組んで送る（サロゲートの組は 2 つ目で 1 つのコードポイントにする）。 */
    private void character(char c) {
        if (Character.isHighSurrogate(c)) {
            highSurrogate = c;
            return;
        }
        int cp = c;
        if (Character.isLowSurrogate(c)) {
            if (highSurrogate == 0) return;
            cp = Character.toCodePoint(highSurrogate, c);
        }
        highSurrogate = 0;
        if (cp < 0x20 || cp == 0x7F) return; // 制御文字（Enter・Tab・Backspace はキーで届く）
        events.character(cp);
    }

    /** upcall の中で受けた例外を 1 度だけ投げ直す。 */
    void rethrowFailure() {
        Throwable t = failure;
        if (t == null) return;
        failure = null;
        throw Win32.rethrow(t);
    }

    /** 窓の物を消す（作ったスレッドだけ。ほかのスレッドからでは OS が窓を消せないので、何も始めずに投げる）。 */
    @Override
    public void close() {
        if (!rect.isAccessibleBy(Thread.currentThread())) throw new WrongThreadException("窓は、開いたスレッドで閉じる");
        system.closed(this, mine);
        mine.close();
    }
}
