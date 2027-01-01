package io.github.bulixengine.demo.voxel;

import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import java.util.function.Consumer;

/**
 * 決まった操作の台本（15 秒・60 Hz）: 走っては掘って置く → 持ち物 → メニュー → 看板に名前を書く（IME の変換を含む）→ また歩く。フレームの番号と
 * 窓の大きさだけで決まるので、試験・手元の計測器・Minecraft の中の計測で同じ入力を再生できる。
 */
public final class VoxelReplay {
    /** 台本の長さ（フレーム）と、持ち物・メニュー・看板・2 度目の歩きが始まるフレーム。 */
    public static final int FRAMES = 900, BAG = 420, MENU = 510, SIGN = 580, AGAIN = 720;
    /** 看板に書く名前。 */
    public static final String NAME = "Alex 村長";
    /** 看板の前に立ったときの、看板までの距離と 1 単位あたりの画素（{@link VoxelGame} と同じ）。 */
    private static final double SIGN_FAR = 2.4, SIGN_PIXELS = 90;

    private final double width, height;
    private double x, y;

    public VoxelReplay(double width, double height) {
        this.width = width;
        this.height = height;
    }

    /** フレーム {@code n}（0 から）の前に入れる入力を、順に {@code to} へ渡す。 */
    public void at(int n, Consumer<? super HostInput> to) {
        if (n == 20 || n == AGAIN) click(to, width * 0.95, height * 0.3); // 看板の外
        if (n > 20 && n < BAG) walk(n - 20, to);
        if (n > AGAIN) walk(n - AGAIN, to);
        if (n == BAG) {
            press(to, "w", "KeyW", false);
            hold(to, MouseButton.LEFT, false);
            tap(to, "e", "KeyE");
        }
        if (n > BAG && n < BAG + 60) move(to, width * 0.35 + (n - BAG) * width * 0.005, height / 2 + 20); // 持ち物の升をなぞる
        if (n == BAG + 60) tap(to, "e", "KeyE");
        if (n == MENU) tap(to, "Escape", "Escape");
        if (n > MENU && n < MENU + 50) move(to, width / 2, height * 0.4 + (n - MENU) * height * 0.004);
        if (n == SIGN) tap(to, "h", "KeyH");
        if (n == SIGN + 20) click(to, signX(100), signY(52));
        if (n >= SIGN + 30 && n < SIGN + 35) to.accept(HostInput.text(NAME.substring(n - SIGN - 30, n - SIGN - 29)));
        if (n == SIGN + 40) to.accept(HostInput.compositionStart());
        if (n == SIGN + 45) to.accept(HostInput.compositionUpdate("そんちょう", 5));
        if (n == SIGN + 55) to.accept(HostInput.compositionUpdate("村長", 2));
        if (n == SIGN + 60) to.accept(HostInput.compositionEnd("村長"));
        if (n == SIGN + 80) click(to, signX(60), signY(90));
    }

    /** 110 フレームごとに: 走る → 止まって足もとの先を掘る → 置く。 */
    private void walk(int n, Consumer<? super HostInput> to) {
        int k = n % 110;
        if (k == 5) {
            press(to, "Control", "ControlLeft", true);
            press(to, "w", "KeyW", true);
        }
        if (k == 72) {
            press(to, "w", "KeyW", false);
            press(to, "Control", "ControlLeft", false);
        }
        if (n > 5) move(to, x + (n / 110 % 2 == 0 ? 1 : -1.5), y + (n < 60 ? 4 : n % 40 < 20 ? 1 : -1));
        if (k == 74) hold(to, MouseButton.LEFT, true);
        if (k == 106) hold(to, MouseButton.LEFT, false);
        if (k == 108) button(to, MouseButton.RIGHT);
        if (k == 30) tap(to, "8", "Digit8"); // 松明
        if (k == 0) tap(to, "3", "Digit3"); // 板材
    }

    private double signX(double px) { return width / 2 + (px - 120) * perPixel(); }

    private double signY(double px) { return height / 2 + (px - 75) * perPixel(); }

    private double perPixel() { return height / 2 / Math.tan(Math.toRadians(35)) / SIGN_FAR / SIGN_PIXELS; }

    private void move(Consumer<? super HostInput> to, double toX, double toY) {
        x = toX;
        y = toY;
        to.accept(HostInput.pointerMove(x, y));
    }

    private void click(Consumer<? super HostInput> to, double atX, double atY) {
        move(to, atX, atY);
        button(to, MouseButton.LEFT);
    }

    private static void button(Consumer<? super HostInput> to, MouseButton button) {
        hold(to, button, true);
        hold(to, button, false);
    }

    private static void hold(Consumer<? super HostInput> to, MouseButton button, boolean down) { to.accept(HostInput.pointerButton(button, down)); }

    private static void tap(Consumer<? super HostInput> to, String key, String code) {
        press(to, key, code, true);
        press(to, key, code, false);
    }

    private static void press(Consumer<? super HostInput> to, String key, String code, boolean down) {
        to.accept(down ? HostInput.keyDown(key, code, 0) : HostInput.keyUp(key, code, 0));
    }
}
