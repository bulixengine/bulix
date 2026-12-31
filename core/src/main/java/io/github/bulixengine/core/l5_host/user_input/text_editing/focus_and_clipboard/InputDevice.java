package io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard;

import io.github.bulixengine.platform.window.Clipboard;
import io.github.bulixengine.platform.window.DragData;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Predicate;

/**
 * 1 つのビューの入力の装置（ポインタの位置・押しているボタン・クリップボード・印字キーの名前・ホイールの刻み）と、ホストが差し込んだ受け皿（遷移・外への
 * ドラッグ）。文書が替わっても続く物だけを置く（BX-382）。
 *
 * <p>入力の部品（{@code UiInput}・{@code InputRouter}）は文書ごとに作り直し、文書に属する途中経過（編集の履歴・押下・一覧・ツールチップ・ドラッグ）は
 * 部品ごと手放す。注釈の無い欄は論理の側だけが読み書きする。</p>
 */
public final class InputDevice {
    /** 窓の IME の変換（始まりの知らせから終わりの知らせまで）: 無い・このビューの編集の対象が受けた・始まった時に受ける対象が無かった。 */
    public enum Converting { NONE, HERE, ELSEWHERE }

    /** ホイール 1 目盛りの既定の量（CSS px）。 */
    private static final float DEFAULT_WHEEL_STEP = 30f;

    /** ポインタの位置（文書の左上が原点の CSS px。窓の外なら -1）。ホイールの答えを急ぐ窓のスレッドも読む。 */
    volatile double pointerX = -1, pointerY = -1;

    public double pointerY() { return pointerY; }

    public void pointerY(double v) { pointerY = v; }

    public double pointerX() { return pointerX; }

    public void pointerX(double v) { pointerX = v; }
    boolean leftDown;

    public boolean leftDown() { return leftDown; }

    public void leftDown(boolean v) { leftDown = v; }
    /** 押している左以外のボタン（GLFW の番号）。無ければ -1。 */
    int otherButton = -1;

    public int otherButton() { return otherButton; }

    public void otherButton(int v) { otherButton = v; }
    /** 窓の IME の変換。始まった時に決まり、フォーカスや文書が替わっても、終わりの知らせまで変わらない（受けている対象は文書の側の {@code ImeInput} が持つ）。 */
    Converting converting = Converting.NONE;

    public Converting converting() { return converting; }

    public void converting(Converting v) { converting = v; }
    /** {@code F12} の要素インスペクタ（ポインタの下の要素の箱モデルと算出スタイルを重ねる）。 */
    boolean inspector;

    public boolean inspector() { return inspector; }

    public void inspector(boolean v) { inspector = v; }

    private final ClipboardContents clipboard = new ClipboardContents();
    /**
     * 印字キーの表示名（{@code KeyboardEvent.key} の既定値用）。キーボードの配列に依るので窓の側が教える（GLFW なら {@code glfwGetKeyName} の表。計画書
     * §3.8 BX-259 ①: ビューごとに持ち、プロセスで 1 つの口にしない）。
     */
    private volatile IntFunction<String> keyNames = code -> null;
    private volatile float wheelStep = DEFAULT_WHEEL_STEP;
    private Consumer<String> navigation = href -> { };
    /** 窓がドラッグを OS へ渡せるか・ホストが外へのドラッグを受け取る口（無ければ null）。 */
    private boolean windowDrag;
    @Nullable
    private Predicate<DragData> externalDrag;

    /** ポインタが窓の中にあるか。 */
    public boolean inside() { return pointerX >= 0 && pointerY >= 0; }

    /** ポインタが窓の外へ出た。 */
    public void leave() { pointerX = pointerY = -1; }

    public ClipboardContents clipboard() { return clipboard; }

    /** 窓のクリップボード（null ならこのビューの中だけのメモリ）。 */
    public void clipboard(@Nullable Clipboard c) { clipboard.window(c); }

    public IntFunction<String> keyNames() { return keyNames; }

    /** 印字キーの表示名の引き方（null なら引かない）。 */
    public void keyNames(@Nullable IntFunction<String> names) { keyNames = names != null ? names : code -> null; }

    public float wheelStep() { return wheelStep; }

    /** ホイール 1 目盛りの量（CSS px。正の有限の数）。 */
    public void wheelStep(float pixelsPerNotch) {
        if (!(pixelsPerNotch > 0) || Float.isInfinite(pixelsPerNotch)) throw new IllegalArgumentException("wheelStep: " + pixelsPerNotch);
        wheelStep = pixelsPerNotch;
    }

    /** ナビゲーション（{@code href} が {@code #id} 以外）の受け皿（null なら何もしない）。 */
    public void onNavigate(@Nullable Consumer<String> handler) { navigation = handler != null ? handler : href -> { }; }

    public void navigate(String href) { navigation.accept(href); }

    /** 窓がドラッグの出入りを受け持つか。 */
    public void windowDrag(boolean attached) { windowDrag = attached; }

    /** 外へのドラッグをホストが受け取る口（null で外す）。 */
    public void externalDrag(@Nullable Predicate<DragData> handler) { externalDrag = handler; }

    @Nullable
    public Predicate<DragData> externalDrag() { return externalDrag; }

    /** ビューの外へドラッグを渡せるか。 */
    public boolean canDragOut() { return windowDrag || externalDrag != null; }
}
