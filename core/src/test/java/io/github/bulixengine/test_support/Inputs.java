package io.github.bulixengine.test_support;

import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.InputResult;
import io.github.bulixengine.api.input.MouseButton;

/**
 * 試験の短い書き方: 公開の {@code view.input().dispatch} に入力を入れる。結果を返す口（{@link #wheel}・{@link #type}・{@link #result}）
 * だけが結果を待ち、ほかは待たない（ワーカー方式で論理の側を止めたまま入力を積む試験がある）。入力の口そのものの試験は {@code ViewInputTest}。
 */
public final class Inputs {
    private Inputs() {}

    /** 入れるだけ（結果を待たない）。 */
    public static java.util.concurrent.CompletionStage<InputResult> send(View v, HostInput e) {
        return v.input().dispatch(e);
    }

    /** 入れて、論理の側が処理し終えた結果を待つ。 */
    public static InputResult result(View v, HostInput e) {
        return send(v, e).toCompletableFuture().join();
    }

    public static java.util.concurrent.CompletionStage<InputResult> move(View v, double x, double y) {
        return send(v, HostInput.pointerMove(x, y));
    }

    public static java.util.concurrent.CompletionStage<InputResult> button(View v, MouseButton b, boolean down) {
        return send(v, HostInput.pointerButton(b, down));
    }

    /** 主ボタン（左）の押下・解放。 */
    public static java.util.concurrent.CompletionStage<InputResult> button(View v, boolean down) {
        return button(v, MouseButton.LEFT, down);
    }

    public static java.util.concurrent.CompletionStage<InputResult> leave(View v) {
        return send(v, HostInput.pointerLeave());
    }

    /** ホイール。ビューが使ったか。 */
    public static boolean wheel(View v, double notchesX, double notchesY) {
        return result(v, HostInput.wheel(notchesX, notchesY)).consumed();
    }

    public static java.util.concurrent.CompletionStage<InputResult> keyDown(View v, String key, String code, int modifiers) {
        return send(v, HostInput.keyDown(key, code, modifiers));
    }

    public static java.util.concurrent.CompletionStage<InputResult> keyUp(View v, String key, String code, int modifiers) {
        return send(v, HostInput.keyUp(key, code, modifiers));
    }

    /** 文字の入力。テキスト欄が受けたか。 */
    public static boolean type(View v, String text) {
        return result(v, HostInput.text(text)).consumed();
    }

    /** フォーカスのある要素の id（無ければ null。論理の側から呼ぶ）。 */
    public static String focusedId(View v) {
        return v.input().focus().flatMap(f -> v.elements().resolve(f.element())).map(Element::getId).filter(id -> !id.isEmpty()).orElse(null);
    }
}
