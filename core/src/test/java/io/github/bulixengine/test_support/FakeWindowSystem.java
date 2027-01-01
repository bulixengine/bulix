package io.github.bulixengine.test_support;

import io.github.bulixengine.api.frame.WindowRegion;
import io.github.bulixengine.api.input.Clipboard;

import io.github.bulixengine.api.input.CursorShape;
import io.github.bulixengine.api.input.DragData;
import io.github.bulixengine.api.input.DropEffect;
import io.github.bulixengine.spi.window.GpuUpgrade;
import io.github.bulixengine.spi.window.PlatformWindow;
import io.github.bulixengine.spi.window.PresentTarget;
import io.github.bulixengine.spi.window.WindowEvents;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.spi.window.WindowState;
import io.github.bulixengine.spi.window.WindowSystem;

import io.github.bulixengine.core.l1_base.primitives.Clock;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.IntFunction;

/**
 * 試験の窓の系（計画書 §3.8 BX-259 ①）: OS の窓の代わりに、積んだ出来事を {@link #pollEvents()} で配り、{@link #waitEvents} は待たずに
 * 時計 {@link Clock.Manual} を進める。描画先は CPU（{@link PresentTarget#software}）で、出した画素を窓ごとに覚える。窓は画面の倍率
 * {@link #screenScale} を掛けた画素で開く（OS が窓を倍率で拡げて開くのと同じ）。
 */
public final class FakeWindowSystem implements WindowSystem {
    public final Clock.Manual clock;
    public final List<FakeWindow> opened = new ArrayList<>();
    public final List<Long> waits = new ArrayList<>();
    private final ArrayDeque<Runnable> queue = new ArrayDeque<>();
    public float screenScale = 1f;
    public IntFunction<String> keyNames = code -> null;
    /** 眠るたびに呼ぶ（試験が利用者の操作を差し込む）。 */
    public Runnable onWait = () -> {};
    /** 窓が画素を出すたびに呼ぶ（BX-365I。出した画素を全て見る試験）。 */
    public Consumer<FakeWindow> onPresent = w -> {};

    /** 窓を開き始めたときに呼ぶ。 */
    public Runnable onOpen = () -> { };

    /** これから開く窓を後から GPU に替える口の作り方（null なら替えられない系。BX-407C）。 */
    public Supplier<GpuUpgrade> upgrade;

    @Override
    public GpuUpgrade gpuUpgrade() {
        return upgrade == null ? null : upgrade.get();
    }

    public FakeWindowSystem(Clock.Manual clock) {
        this.clock = clock;
    }

    @Override
    public String name() {
        return "fake";
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public FakeWindow open(WindowSpec spec, WindowEvents events) {
        onOpen.run();
        FakeWindow w = new FakeWindow(spec, events, screenScale, keyNames);
        opened.add(w);
        events.resized(w.pixelW, w.pixelH); // Win32 と同じく、窓を作る途中にも大きさの出来事が届く
        return w;
    }

    @Override
    public void pollEvents() {
        Runnable r;
        while ((r = queue.poll()) != null) r.run();
    }

    /** {@link #wakeUp} が呼ばれた回数（論理のスレッド・取得のスレッドから呼ばれる）。 */
    public final java.util.concurrent.atomic.AtomicInteger wakes = new java.util.concurrent.atomic.AtomicInteger();

    @Override
    public void wakeUp() {
        wakes.incrementAndGet();
    }

    @Override
    public void waitEvents(long timeoutMs) {
        waits.add(timeoutMs);
        clock.advanceMillis(timeoutMs);
        onWait.run();
    }

    /** 試験の窓 1 つ。OS の操作を真似る口は出来事を積み、{@link #pollEvents()} で届く。 */
    public final class FakeWindow implements PlatformWindow {
        final WindowEvents events;
        final IntFunction<String> names;
        final Clipboard clipboard = Clipboard.inMemory();
        PresentTarget target;
        /** 窓を開いた求め。 */
        public final WindowSpec spec;
        int pixelW, pixelH;
        float scale;
        boolean closeRequested, closed;

        public boolean closed() { return closed; }
        int presents;

        public int presents() { return presents; }
        int[] lastPixels;
        int lastW, lastH;

        public int lastH() { return lastH; }

        public int lastW() { return lastW; }
        /** 窓へ渡されたポインタの形と、その回数（BX-259 ②）。 */
        CursorShape cursor;

        public CursorShape cursor() { return cursor; }
        int cursorCalls;

        public int cursorCalls() { return cursorCalls; }
        /** ポインタの捕捉（BX-213J）: 捕捉できる窓か、捕捉しているか。 */
        boolean canLock = true, locked;

        public void canLock(boolean v) { canLock = v; }

        public boolean locked() { return locked; }
        /** 窓へ渡された IME のキャレットの矩形（画素。null は IME を切った）と、その回数。 */
        float[] caret;

        public float[] caret() { return caret; }
        int caretCalls;
        /** 頁から窓への求め（BX-259 ②）と、それを行ったスレッド。 */
        public final List<Command> performed = new ArrayList<>();
        public final List<Thread> performedOn = new ArrayList<>();
        /** ドラッグ入出力の記録（BX-361G）。 */
        boolean supportOutgoingDrag = true;

        public void supportOutgoingDrag(boolean v) { supportOutgoingDrag = v; }
        DragData startedDrag;

        public DragData startedDrag() { return startedDrag; }
        int startDragCount;

        public int startDragCount() { return startDragCount; }
        Consumer<DropEffect> dragCallback;
        final List<DropEffect> dragResponses = new ArrayList<>();

        FakeWindow(WindowSpec spec, WindowEvents events, float scale, IntFunction<String> names) {
            this.spec = spec;
            this.events = events;
            this.names = names;
            this.scale = scale;
            this.pixelW = Math.round(spec.width() * scale);
            this.pixelH = Math.round(spec.height() * scale);
            // 描画器はエンジンが作り、受け手が開いた後に窓の倍率へ合わせる（BX-365A）
            this.target = PresentTarget.software((argb, w, h) -> {
                presents++;
                lastPixels = argb.clone();
                lastW = w;
                lastH = h;
                onPresent.accept(this);
            });
        }

        private void post(Consumer<WindowEvents> e) {
            queue.add(() -> e.accept(events));
        }

        /** 窓の画素 {@code (x, y)} の色（0xRRGGBB）。 */
        public int pixel(int x, int y) {
            return lastPixels[y * lastW + x] & 0xFFFFFF;
        }

        /** 押している修飾キー（{@code KeyCodes} のビット。以後のポインタの出来事が運ぶ）。 */
        int mods;

        public void mods(int v) { mods = v; }

        @Override
        public boolean pointerLock(boolean on) {
            return locked = on && canLock;
        }

        /** 窓の系（コンポジタ）が捕捉を解いた。 */
        public void loseLock() { post(WindowEvents::pointerLockLost); }

        /** 捕捉しているポインタの相対の移動（窓の画素）。 */
        public void moveBy(double dx, double dy) {
            int held = mods;
            post(e -> e.mouseMovedBy(dx, dy, held));
        }

        public void wheel(double dx, double dy) {
            int held = mods;
            post(e -> e.wheel(dx, dy, held));
        }

        public void move(double x, double y) {
            int held = mods;
            post(e -> e.mouseMoved(x, y, held));
        }

        public void leave() {
            post(WindowEvents::mouseLeft);
        }

        public void button(int button, boolean down) {
            int held = mods;
            post(e -> e.mouseButton(button, down, held));
        }

        /** IME の未確定の文字列（入力の始まりも送る）。 */
        public void compose(String text, int cursor) {
            post(WindowEvents::compositionStart);
            post(e -> e.compositionUpdate(text, cursor));
        }

        /** IME の確定（取り消しは空）。 */
        public void commit(String text) {
            post(e -> e.compositionEnd(text));
        }

        /** 前に出した絵が画面に出たか（偽なら、窓の系が次の拍をまだ返していない）。 */
        boolean ready = true;

        public void ready(boolean v) { ready = v; }

        @Override
        public boolean frameReady() {
            return ready;
        }

        /** OS の当たり判定の問い（窓の系が同期で聞く）。 */
        public WindowRegion regionAt(double x, double y) {
            return events.regionAt(x, y);
        }

        public boolean dragAt(double x, double y) {
            return regionAt(x, y) == WindowRegion.CAPTION;
        }

        /** OS が窓の表示の状態を変えた（利用者が OS のボタンで最小化した・最大化した）。 */
        public void osDisplayState(WindowState.DisplayState s) {
            post(e -> e.displayStateChanged(s));
        }

        /** OS が窓を前面にした・外した。 */
        public void osFocus(boolean on) {
            post(e -> e.focusChanged(on));
        }

        public void click(double x, double y) {
            move(x, y);
            button(0, true);
            button(0, false);
        }

        public void type(String text) {
            text.codePoints().forEach(cp -> post(e -> e.character(cp)));
        }

        public void key(int key, boolean down) {
            post(e -> e.key(key, 0, down));
        }

        /** 利用者が窓の大きさを変えた。 */
        public void resizeTo(int w, int h) {
            queue.add(() -> {
                pixelW = w;
                pixelH = h;
                events.resized(w, h);
            });
        }

        /** 窓を倍率 {@code s} の画面へ移した（OS は窓を倍率に合わせて拡げ、倍率と大きさの出来事を続けて送る）。 */
        public void moveToScreen(float s) {
            queue.add(() -> {
                int w = Math.round(pixelW / scale * s), h = Math.round(pixelH / scale * s);
                scale = s;
                pixelW = w;
                pixelH = h;
                events.scaleChanged(s);
                events.resized(w, h);
            });
        }

        /** OS が描き直しを求めた（窓の移動の間）。 */
        public void osRefresh() {
            post(WindowEvents::refresh);
        }

        public DropEffect osDragEnter(double x, double y, int mods, DragData data) {
            DropEffect eff = events.dragEnter(x, y, mods, data);
            dragResponses.add(eff);
            return eff;
        }

        public DropEffect osDragOver(double x, double y, int mods, DragData data) {
            DropEffect eff = events.dragOver(x, y, mods, data);
            dragResponses.add(eff);
            return eff;
        }

        public void osDragLeave() {
            events.dragLeave();
        }

        public DropEffect osDragDrop(double x, double y, int mods, DragData data) {
            DropEffect eff = events.dragDrop(x, y, mods, data);
            dragResponses.add(eff);
            return eff;
        }

        public void finishOsDrag(DropEffect effect) {
            Consumer<DropEffect> cb = dragCallback;
            dragCallback = null;
            if (cb != null) cb.accept(effect);
        }

        @Override
        public boolean startDrag(DragData data, Consumer<DropEffect> onComplete) {
            if (!supportOutgoingDrag) return false;
            startDragCount++;
            startedDrag = data;
            dragCallback = onComplete;
            return true;
        }

        /** OS がメッセージの回しを握っている間の拍（窓を動かしている・題の棒を押している間）。 */
        public void osPulse() {
            post(WindowEvents::pulse);
        }

        public void requestClose() {
            queue.add(() -> closeRequested = true);
        }

        @Override public int pixelWidth() { return pixelW; }
        @Override public int pixelHeight() { return pixelH; }
        @Override public float contentScale() { return scale; }
        @Override public boolean closeRequested() { return closeRequested; }
        @Override public PresentTarget target() { return target; }

        /** この後は {@code next} が描く（{@link GpuUpgrade#attach} の中で呼ぶ）。 */
        public void drawnBy(PresentTarget next) { target = next; }
        @Override public IntFunction<String> keyNames() { return names; }
        @Override public Clipboard clipboard() { return clipboard; }

        @Override
        public void cursor(CursorShape shape) {
            cursor = shape;
            cursorCalls++;
        }

        @Override
        public void textInputRect(float[] r) {
            caret = r;
            caretCalls++;
        }

        /** 求めを覚え、OS の窓と同じく結果を出来事で返す（閉じるは閉じる求め）。 */
        @Override
        public void perform(Command c) {
            performed.add(c);
            performedOn.add(Thread.currentThread());
            switch (c) {
                case CLOSE -> requestClose();
                case MINIMIZE -> osDisplayState(WindowState.DisplayState.MINIMIZED);
                case MAXIMIZE -> osDisplayState(WindowState.DisplayState.MAXIMIZED);
                case RESTORE -> osDisplayState(WindowState.DisplayState.NORMAL);
            }
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            target.close();
        }
    }
}
