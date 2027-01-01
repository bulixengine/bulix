package io.github.bulixengine.desktop.wayland;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.desktop.UpgradeSteps;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlProtocol;
import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.spi.gpu.GpuSurface;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.api.input.CursorShape;
import io.github.bulixengine.api.input.DragData;
import io.github.bulixengine.api.input.DropEffect;
import io.github.bulixengine.spi.window.GpuUpgrade;
import io.github.bulixengine.spi.window.PresentTarget;
import io.github.bulixengine.spi.window.WindowEvents;
import io.github.bulixengine.spi.window.WindowSpec;
import org.junit.jupiter.api.Test;

/**
 * Wayland の窓の系・窓・描画先・席の入力・ドラッグを開く・使う・閉じる間の呼び出しを 1 つずつ失敗させる（BX-389。偽のコンポジタ
 * {@link FaultyWayland} なので、どの OS でも動く）。どの位置で失敗しても、残る物 0・壊した回数は各 1 で、物を残して接続を切らず、前の GL の
 * コンテキストへ戻る。
 */
class WaylandFailureInjectionTest {
    private abstract static class Way extends Faults.Scene {
        final FaultyWayland wayland = new FaultyWayland(faults);
        final WaylandWindowSystem system = new WaylandWindowSystem("fake", () -> 0L, wayland);
        final WindowEvents events = new WindowEvents() {
            @Override public DropEffect dragEnter(double x, double y, int mods, DragData data) { return DropEffect.COPY; }
            @Override public DropEffect dragOver(double x, double y, int mods, DragData data) { return DropEffect.COPY; }
            @Override public DropEffect dragDrop(double x, double y, int mods, DragData data) { return DropEffect.COPY; }
        };

        abstract void use();

        final WaylandWindow open(WindowSpec.Render render, boolean decorated) {
            return (WaylandWindow) system.open(WindowSpec.of("wayland-faults", 40, 30).render(render).decorated(decorated), events);
        }

        @Override
        protected void live() {
            try {
                use();
            } catch (IllegalStateException | IllegalArgumentException e) { // 番号で知らせる失敗は、持ち主の言葉で投げ直される
                throw faults.caused(e);
            }
        }

        @Override
        protected void after(String when) {
            system.wakeUp();
            system.close();
            system.close();
            system.wakeUp();
            assertEquals(0, wayland.reading, when + ": 読むと言ったままの回数");
            assertEquals(0L, wayland.currentContext(), when + ": 閉じた後のコンテキスト");
        }
    }

    /** 窓 2 つ（先の窓だけを閉じ、残りは窓の系が閉じる）。 */
    private static final class Windows extends Way {
        private final WindowSpec.Render first, second;
        private final boolean decorated;

        Windows(WindowSpec.Render first, WindowSpec.Render second, boolean decorated) {
            this.first = first;
            this.second = second;
            this.decorated = decorated;
        }

        @Override
        void use() {
            WaylandWindow a = open(first, decorated);
            draw(a);
            wayland.resize(a.surface(), a.toplevel(), 80, 60);
            system.pollEvents();
            draw(a);
            draw(a);
            long current = wayland.currentContext();
            WaylandWindow b = open(second, false);
            if (b.target().kind() == PresentTarget.Kind.SOFTWARE) {
                assertEquals(current, wayland.currentContext(), "CPU で描く窓は GL のコンテキストを替えない");
            }
            draw(b);
            system.waitEvents(5);
            system.wakeUp();
            a.close();
            a.close();
            system.close();
            a.cursor(CursorShape.TEXT); // 閉じた後の呼び出しは何もしない
            assertTrue(!a.pointerLock(true) && !a.startDrag(DragData.builder().build(), e -> { }));
            assertNotNull(a.keyNames());
        }
    }

    /** CPU で描いている窓を、後から GPU に替える（BX-407C。{@code take} が偽なら、用意した面を受け取らない）。替えられなければ CPU で描き続けられる。 */
    private static final class Upgrade extends Way {
        private final boolean take;
        private WaylandWindow window;

        Upgrade(boolean take) {
            this.take = take;
        }

        @Override
        void use() {
            GpuUpgrade upgrade = system.gpuUpgrade();
            window = open(WindowSpec.Render.SOFTWARE, true);
            draw(window);
            UpgradeSteps.run(upgrade, window, take, surface -> {
                surface.enter();
                surface.exit();
            });
            assertEquals(take ? PresentTarget.Kind.GPU : PresentTarget.Kind.SOFTWARE, window.target().kind());
            draw(window);
            wayland.resize(window.surface(), window.toplevel(), 80, 60);
            system.pollEvents();
            draw(window);
            window.close();
            system.close();
        }

        @Override
        protected void after(String when) {
            if (window != null && window.surface() != 0L && window.target().kind() == PresentTarget.Kind.SOFTWARE) {
                assertEquals(0L, wayland.currentContext(), when + ": 替えられなければ、前のコンテキスト（無し）のまま");
            }
            super.after(when);
        }
    }

    /** 窓に 1 枚出す。 */
    private static void draw(WaylandWindow w) {
        int width = w.pixelWidth(), height = w.pixelHeight();
        GpuSurface s = w.target().surface();
        if (s == null) {
            w.target().blit(new int[width * height], width, height);
            return;
        }
        s.enter();
        try {
            s.present(s.device().createTexture(TextureDesc.rgba8(width, height, true)), width, height);
        } finally {
            s.exit();
        }
    }

    /** 席の入力: ポインタの形・捕捉・キーボードの配列・機器の抜き差し。 */
    private static final class Input extends Way {
        private final boolean shapes;

        Input(boolean shapes) {
            this.shapes = wayland.cursorShapes = shapes;
        }

        @Override
        void use() {
            WaylandWindow w = open(WindowSpec.Render.SOFTWARE, false);
            long seat = wayland.last(WlProtocol.WL_SEAT), pointer = wayland.last(WlProtocol.WL_POINTER);
            wayland.emit(pointer, WlProtocol.WL_POINTER_EV_ENTER, 1, w.surface(), 0, 0);
            for (int i = 0; i < 2; i++) {
                wayland.emit(wayland.last(WlProtocol.WL_KEYBOARD), WlProtocol.WL_KEYBOARD_EV_KEYMAP,
                        () -> new long[]{WlProtocol.WL_KEYBOARD_KEYMAP_FORMAT_XKB_V1, wayland.givenDescriptor(), 64});
            }
            system.pollEvents();
            w.cursor(CursorShape.TEXT);
            wayland.emit(w.surface(), WlProtocol.WL_SURFACE_EV_PREFERRED_BUFFER_SCALE, 2);
            system.pollEvents();
            assertTrue(w.pointerLock(true) || faults.failed != null);
            w.pointerLock(false);
            w.pointerLock(true);
            wayland.emit(seat, WlProtocol.WL_SEAT_EV_CAPABILITIES, 0); // 捕捉している間に抜く
            wayland.emit(seat, WlProtocol.WL_SEAT_EV_CAPABILITIES, 3);
            system.pollEvents();
            wayland.emit(wayland.last(WlProtocol.WL_POINTER), WlProtocol.WL_POINTER_EV_ENTER, 2, w.surface(), 0, 0);
            system.pollEvents();
            w.pointerLock(true);
            w.close(); // 捕捉したまま閉じる
            system.close();
        }
    }

    /** ドラッグを受ける（途中で去る・落とす・選択）・始める（受け手へ書く・取り消し・次に替える・終わらないまま閉じる）。 */
    private static final class Drag extends Way {
        private int started, ended;

        private void offer(WaylandWindow w, boolean enters) {
            long device = wayland.last(WlProtocol.WL_DATA_DEVICE);
            long[] offer = new long[1];
            wayland.emit(device, WlProtocol.WL_DATA_DEVICE_EV_DATA_OFFER, () -> new long[]{offer[0] = wayland.given(WlProtocol.WL_DATA_OFFER)});
            system.pollEvents();
            wayland.emit(offer[0], WlProtocol.WL_DATA_OFFER_EV_OFFER, wayland.string("text/plain"));
            if (enters) wayland.emit(device, WlProtocol.WL_DATA_DEVICE_EV_ENTER, 1, w.surface(), 0, 0, offer[0]);
            else wayland.emit(device, WlProtocol.WL_DATA_DEVICE_EV_SELECTION, offer[0]);
            system.pollEvents();
        }

        private void start(WaylandWindow w) {
            DragData data = DragData.builder().string("text/plain", "渡す文字").build();
            if (w.startDrag(data, effect -> ended++)) started++;
        }

        @Override
        void use() {
            WaylandWindow w = open(WindowSpec.Render.SOFTWARE, false);
            long device = wayland.last(WlProtocol.WL_DATA_DEVICE);
            offer(w, false);
            offer(w, true);
            wayland.emit(device, WlProtocol.WL_DATA_DEVICE_EV_LEAVE);
            offer(w, true);
            wayland.emit(device, WlProtocol.WL_DATA_DEVICE_EV_DROP);
            offer(w, true); // 入ったまま窓を閉じる
            start(w);
            wayland.emit(wayland.last(WlProtocol.WL_DATA_SOURCE), WlProtocol.WL_DATA_SOURCE_EV_SEND,
                    () -> new long[]{wayland.string("text/plain"), wayland.givenDescriptor()});
            wayland.emit(wayland.last(WlProtocol.WL_DATA_SOURCE), WlProtocol.WL_DATA_SOURCE_EV_CANCELLED);
            system.pollEvents();
            start(w);
            start(w);
            w.close();
            system.close();
        }

        @Override
        protected void after(String when) {
            super.after(when);
            assertEquals(started, ended, when + ": 始めたドラッグの結果を知らせた回数");
        }
    }

    @Test void everyCallOfGlWindowsMayFail() { Faults.failEveryCall(() -> new Windows(WindowSpec.Render.GPU, WindowSpec.Render.GPU, true)); }

    @Test void everyCallMayFailWhenTheCpuTakesOver() { Faults.failEveryCall(() -> new Windows(WindowSpec.Render.GPU, WindowSpec.Render.AUTO, false)); }

    @Test void everyCallOfSoftwareWindowsMayFail() { Faults.failEveryCall(() -> new Windows(WindowSpec.Render.SOFTWARE, WindowSpec.Render.SOFTWARE, true)); }

    @Test void everyCallOfSwitchingToTheGpuMayFail() { Faults.failEveryCall(() -> new Upgrade(true)); }

    @Test void everyCallOfAnUnwantedGpuMayFail() { Faults.failEveryCall(() -> new Upgrade(false)); }

    @Test void everyCallOfTheSeatMayFail() { Faults.failEveryCall(() -> new Input(false)); }

    @Test void everyCallOfTheSeatMayFailWithCursorShapes() { Faults.failEveryCall(() -> new Input(true)); }

    @Test void everyCallOfDragAndDropMayFail() { Faults.failEveryCall(Drag::new); }
}
