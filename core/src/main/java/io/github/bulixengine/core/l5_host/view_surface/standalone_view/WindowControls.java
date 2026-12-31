package io.github.bulixengine.core.l5_host.view_surface.standalone_view;

import io.github.bulixengine.platform.window.PlatformWindow;
import io.github.bulixengine.platform.window.WindowState;

import io.github.bulixengine.web.Element;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 頁から窓を操作する Java の口（計画書 §3.8 BX-259 ②）: 枠なしの窓で頁が描く閉じる・最小化・最大化のボタンの処理（論理のスレッドで動く）が
 * 窓を操作し、窓の状態を受け取るための口。HTML と CSS には何も足さない（Web の標準のまま）: どのボタンが何をするか・状態でボタンの絵を
 * どう変えるか・どの要素を最大化のボタンとして OS へ示すかは、利用者が Java から注入する。名前は Web の Additional Windowing Controls
 * （{@code window.maximize()}・{@code minimize()}・{@code restore()}）と {@code window.close()} にそろえた。
 *
 * <p><b>スレッド</b>: 求め（{@link #close()} ほか）はどのスレッドから出してもよく、窓を開いたスレッドが次の回りで窓の系に行わせる
 * （論理のスレッドは窓の系を直に呼ばない。Win32 は {@code WM_SYSCOMMAND}、GLFW は窓の関数）。窓が無い間（窓なしの描画・MOD の面）の
 * 求めは何もしない。状態の受け手（{@link #addStateListener}）は論理のスレッドで、変わったときに呼ぶ。ビュー 1 つが 1 つ持つ。</p>
 */
public final class WindowControls {
    private final Consumer<Runnable> logic;
    private final ConcurrentLinkedQueue<PlatformWindow.Command> pending = new ConcurrentLinkedQueue<>();
    /** 状態の受け手（閉じたビューでは null）。 */
    private volatile List<Consumer<WindowState>> listeners = new CopyOnWriteArrayList<>();
    /** 今の文書の間だけ要る物（最大化のボタンの要素は文書のもの）。 */
    private final Supplier<HostedDocument> page;
    /** 窓に出ているか（窓のスレッドが書く）。 */
    private volatile boolean attached;
    private volatile WindowState state = WindowState.INITIAL;

    /** {@code logic} は論理のスレッドへ仕事を入れる口（{@link StandaloneHost#post}）、{@code page} は今の文書の間だけ要る物の置き場。 */
    WindowControls(Consumer<Runnable> logic, Supplier<HostedDocument> page) {
        this.logic = Objects.requireNonNull(logic, "logic");
        this.page = Objects.requireNonNull(page, "page");
    }

    // ------------------------------------------------------------------ 頁の側（どのスレッドからでもよい）

    /** 窓を閉じるよう求める（OS の閉じるボタンと同じ道を通る。開いた側が閉じる求めを見て閉じる）。 */
    public void close() {
        request(PlatformWindow.Command.CLOSE);
    }

    /** 窓を最小化する。 */
    public void minimize() {
        request(PlatformWindow.Command.MINIMIZE);
    }

    /** 窓を最大化する（大きさを変えられない窓では何もしない）。 */
    public void maximize() {
        request(PlatformWindow.Command.MAXIMIZE);
    }

    /** 最大化・最小化した窓を元の大きさに戻す。 */
    public void restore() {
        request(PlatformWindow.Command.RESTORE);
    }

    /** 窓に出ているか（偽なら求めは何もしない）。 */
    public boolean attached() {
        return attached;
    }

    /** 窓の系が最後に知らせた状態。 */
    public WindowState state() {
        return state;
    }

    /** 状態が変わるたびに論理のスレッドで呼ぶ受け手を足す（頁はここで class を付け替えてボタンの絵を変える）。 */
    public void addStateListener(Consumer<WindowState> listener) {
        Objects.requireNonNull(listener, "listener");
        List<Consumer<WindowState>> to = listeners;
        if (to != null) to.add(listener);
    }

    public void removeStateListener(Consumer<WindowState> listener) {
        List<Consumer<WindowState>> from = listeners;
        if (from != null) from.remove(listener);
    }

    /**
     * {@code button}（{@code null} で外す）を窓の最大化のボタンとして OS へ示す: Windows 11 はその上でスナップの配置を出す（Win32 の
     * {@code WM_NCHITTEST} が {@code HTMAXBUTTON} を答える）。押す・離すは普通のポインタの出来事でその要素へ届くので、押したときの処理
     * （{@link #maximize()} / {@link #restore()}）は利用者が足す。答えは描いた（確定した）フレームの当たり判定で、要素とその中の箱で当てる。文書が
     * 替わると外れる。
     */
    public void setMaximizeButton(Element button) {
        page.get().maximizeButton = button;
    }

    public Element maximizeButton() {
        return page.get().maximizeButton;
    }

    private void request(PlatformWindow.Command c) {
        if (attached) pending.add(c);
    }

    // ------------------------------------------------------------------ 窓の側（窓を開いたスレッド）

    public void attach(boolean on) {
        attached = on;
        if (!on) pending.clear();
    }

    /** 溜まった求めを入れた順に {@code window} へ渡す。 */
    public void drain(Consumer<PlatformWindow.Command> window) {
        PlatformWindow.Command c;
        while ((c = pending.poll()) != null) window.accept(c);
    }

    /** 窓の系の知らせで状態を替え、変わったら受け手を論理のスレッドで呼ぶ。 */
    public void update(WindowState next) {
        if (next.equals(state)) return;
        state = next;
        List<Consumer<WindowState>> to = listeners;
        if (to == null || to.isEmpty()) return;
        logic.accept(() -> {
            for (Consumer<WindowState> l : to) l.accept(next);
        });
    }

    /** ビューを閉じ終えた: 状態の受け手を手放す。 */
    void viewClosed() {
        listeners = null;
    }

    /** 確定したフレームで当たった箱の要素が、最大化のボタンか。 */
    boolean isMaximizeButton(Object node) {
        Element b = maximizeButton();
        return b != null && node == b;
    }
}
