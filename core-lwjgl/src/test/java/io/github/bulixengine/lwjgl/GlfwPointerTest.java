package io.github.bulixengine.lwjgl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.platform.window.WindowEvents;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * GLFW の窓へ戻ったポインタの位置（M6f-7H。rc.11 の実窓の検査で見つけた）。GLFW は前と同じ位置への移動を知らせないので、窓の外へ出た
 * ポインタが同じ位置へ戻ると、受け手は位置を知らないままになり、続くクリックが効かなかった。
 */
class GlfwPointerTest {
    private final List<String> log = new ArrayList<>();
    private final WindowEvents events = new WindowEvents() {
        @Override public void mouseLeft() { log.add("left"); }
        @Override public void mouseButton(int button, boolean down, int mods) { log.add((down ? "down" : "up") + button + "/" + mods); }
        @Override public void wheel(double dx, double dy, int mods) { log.add("wheel" + dy); }
    };

    private GlfwPointer pointer(boolean remembered) {
        return new GlfwPointer(events, (x, y) -> log.add("move " + x + "," + y), remembered);
    }

    private List<String> take() {
        List<String> got = List.copyOf(log);
        log.clear();
        return got;
    }

    @Test
    void aClickAfterReturningToTheSamePlaceIsDelivered() {
        GlfwPointer p = pointer(true);
        p.moved(160, 100);
        p.left();
        take();
        p.entered(5, 5); // OS の位置を読めない・違っても、GLFW が位置を知らせなかったなら前と同じ所にいる
        assertEquals(List.of(), take(), "位置が違えば、この後に GLFW が知らせる");
        p.button(0, true, 1);
        p.button(0, false, 1);
        assertEquals(List.of("move 160.0,100.0", "down0/1", "up0/1"), take());
    }

    @Test
    void returningToTheSamePlaceRestoresThePositionAtOnce() {
        GlfwPointer p = pointer(true);
        p.moved(160, 100);
        p.left();
        take();
        p.entered(160, 100);
        assertEquals(List.of("move 160.0,100.0"), take(), "押す前でも、下の要素の見た目とカーソルが戻る");
        p.wheel(0, 1, 0);
        assertEquals(List.of("wheel1.0"), take());
    }

    @Test
    void returningElsewhereSendsOnlyTheNewPosition() {
        GlfwPointer p = pointer(true);
        p.moved(160, 100);
        p.left();
        p.entered(20, 30);
        p.moved(20, 30);
        p.button(0, true, 0);
        assertEquals(List.of("move 160.0,100.0", "left", "move 20.0,30.0", "down0/0"), take());
    }

    @Test
    void nothingIsMadeUpWhileThePointerIsOutside() {
        GlfwPointer p = pointer(true);
        p.entered(0, 0);
        p.button(0, true, 0);
        assertEquals(List.of("down0/0"), take(), "まだ 1 度も位置を知らない");
        p.moved(160, 100);
        p.left();
        take();
        p.wheel(0, 1, 0);
        assertEquals(List.of("wheel1.0"), take(), "外にいる間のホイールで、前にいた所へ戻さない");
    }

    /** 捕捉の間の座標は画面の端で止まらない仮の値なので、放した後に「前にいた所」として送らない。 */
    @Test
    void positionsFromTheCaptureAreForgotten() {
        GlfwPointer p = pointer(true);
        p.captureChanged();
        p.moved(9000, -4000);
        p.left();
        p.captureChanged();
        p.entered(20, 30);
        take();
        p.button(0, true, 0);
        assertEquals(List.of("down0/0"), take());
    }

    @Test
    void aPlatformThatKeepsAStalePositionIsNotTrusted() {
        GlfwPointer p = pointer(false);
        p.moved(160, 100);
        p.left();
        take();
        p.entered(160, 100);
        p.button(0, true, 0);
        assertEquals(List.of("down0/0"), take());
    }
}
