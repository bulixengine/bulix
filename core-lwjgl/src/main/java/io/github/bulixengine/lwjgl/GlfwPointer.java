package io.github.bulixengine.lwjgl;

import io.github.bulixengine.platform.window.WindowEvents;

/**
 * GLFW の窓のポインタの出入り。GLFW は前と同じ位置への移動を知らせないので、窓の外へ出たポインタが同じ位置へ戻ったとき（窓の上に出た
 * 通知が消えたときなど）は、覚えておいた位置を送り直す。受け手（{@code WindowedView}）は {@link WindowEvents#mouseLeft} で位置を忘れる。
 * 位置は窓の座標のまま持ち、画素にするのは {@code moves}。
 */
final class GlfwPointer {
    /** 窓の座標での移動の送り先。 */
    @FunctionalInterface
    interface Moves {
        void to(double x, double y);
    }

    private final WindowEvents events;
    private final Moves moves;
    /** 窓へ入った知らせの後に位置の知らせが無ければ、位置は前と同じ、と言えるか（Wayland の GLFW は入った位置を伝えないので言えない）。 */
    private final boolean remembered;
    private double x = Double.NaN, y = Double.NaN;
    /** 窓へ戻ったが、その後の位置をまだ送っていない。 */
    private boolean returned;

    GlfwPointer(WindowEvents events, Moves moves, boolean remembered) {
        this.events = events;
        this.moves = moves;
        this.remembered = remembered;
    }

    void moved(double x, double y) {
        this.x = x;
        this.y = y;
        returned = false;
        moves.to(x, y);
    }

    /** 窓へ入った。{@code (nowX, nowY)} は OS に聞いた今の位置で、前と違えば GLFW がこの後に知らせる。 */
    void entered(double nowX, double nowY) {
        returned = remembered && !Double.isNaN(x);
        if (nowX == x && nowY == y) settle();
    }

    /** 捕捉を始めた・放した: 捕捉の間の座標は画面の端で止まらない仮の値なので、覚えた位置を使わない。 */
    void captureChanged() {
        x = y = Double.NaN;
        returned = false;
    }

    void left() {
        returned = false;
        events.mouseLeft();
    }

    void button(int button, boolean down, int mods) {
        settle();
        events.mouseButton(button, down, mods);
    }

    void wheel(double dx, double dy, int mods) {
        settle();
        events.wheel(dx, dy, mods);
    }

    private void settle() {
        if (returned) moved(x, y);
    }
}
