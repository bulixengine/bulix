package com.nishiyu.enderframelib.api.testing;

import com.nishiyu.enderframelib.api.MouseButton;
import com.nishiyu.enderframelib.api.WebViewSurface;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.ApiStatus;

/**
 * 時刻つきの入力の台本（変わらない値）。{@link UiDiff} が、各入力を {@code atMs} 以後の最初のフレームを出した直後
 * （標本の時刻なら標本を採った後）に面へ渡す。同じ時刻の入力は足した順に渡る。時刻は面の時刻
 * （{@code EnderEngine.Builder#manualTime} の {@code frame(nowMs)}。0 から）。
 *
 * <pre>{@code
 * InputScript script = InputScript.empty()
 *         .move(200, 140, 100)        // 200 ms に hover
 *         .click(700, 100, 240)       // 700 ms にボタンを押す
 *         .wheel(1600, 190, 400, -5); // 1600 ms にホイールで下へ
 * }</pre>
 */
@ApiStatus.Experimental
public final class InputScript {

    /** 1 件の入力: 時刻・報告に出す名前・面への操作。 */
    public record Step(long atMs, String label, Consumer<WebViewSurface> action) {
        public Step {
            if (atMs < 0) throw new IllegalArgumentException("atMs must be >= 0");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(action, "action");
        }
    }

    private final List<Step> steps;

    private InputScript(List<Step> steps) {
        this.steps = steps;
    }

    /** 入力の無い台本。 */
    public static InputScript empty() {
        return new InputScript(List.of());
    }

    /** ポインタを動かす。 */
    public InputScript move(long atMs, double x, double y) {
        return then(atMs, "move(" + fmt(x) + "," + fmt(y) + ")", s -> s.mouseMove(x, y));
    }

    /** その位置へ動かして左ボタンを押して離す。 */
    public InputScript click(long atMs, double x, double y) {
        return then(atMs, "click(" + fmt(x) + "," + fmt(y) + ")", s -> {
            s.mouseMove(x, y);
            s.mouseButton(MouseButton.LEFT, true);
            s.mouseButton(MouseButton.LEFT, false);
        });
    }

    /** その位置でホイールを回す（{@code notchesY} が負なら下へ）。 */
    public InputScript wheel(long atMs, double x, double y, double notchesY) {
        return then(atMs, "wheel(" + fmt(x) + "," + fmt(y) + "," + fmt(notchesY) + ")", s -> {
            s.mouseMove(x, y);
            s.scroll(0, notchesY);
        });
    }

    /** キーを押して離す（GLFW のキーコード）。 */
    public InputScript key(long atMs, int glfwKey, int mods) {
        return then(atMs, "key(" + glfwKey + ")", s -> {
            s.keyDown(glfwKey, mods);
            s.keyUp(glfwKey, mods);
        });
    }

    /** 文字を 1 つずつ入力する（フォーカスのある欄へ）。 */
    public InputScript type(long atMs, String text) {
        Objects.requireNonNull(text, "text");
        return then(atMs, "type(\"" + text + "\")", s -> text.codePoints().forEach(s::charTyped));
    }

    /** 任意の操作（DOM の書き換え・面の大きさの変更など）。 */
    public InputScript then(long atMs, String label, Consumer<WebViewSurface> action) {
        List<Step> next = new ArrayList<>(steps.size() + 1);
        next.addAll(steps);
        next.add(new Step(atMs, label, action));
        next.sort(Comparator.comparingLong(Step::atMs)); // 安定な並べ替え: 同じ時刻は足した順
        return new InputScript(List.copyOf(next));
    }

    /** 時刻の順の入力。 */
    public List<Step> steps() {
        return steps;
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v);
    }
}
