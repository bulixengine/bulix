package io.github.bulixengine.spi.window;

import io.github.bulixengine.api.input.Clipboard;
import io.github.bulixengine.api.input.CursorShape;
import io.github.bulixengine.api.input.DragData;
import io.github.bulixengine.api.input.DropEffect;
import org.jetbrains.annotations.ApiStatus;

import java.util.function.Consumer;
import java.util.function.IntFunction;

/**
 * OS の窓 1 つ（計画書 §3.8 BX-259 ①）。{@link WindowSystem#open} が作り、出来事を {@link WindowEvents} へ写し、描いたフレームを
 * {@link #target()} で出す。窓を開いたスレッドだけが触る。キーの名前とクリップボードは窓ごと（プロセスの static に置かない）。
 */
@ApiStatus.AvailableSince("2.0")
public interface PlatformWindow extends AutoCloseable {
    /** 窓の中の画素の幅。 */
    int pixelWidth();

    /** 窓の中の画素の高さ。 */
    int pixelHeight();

    /** 1 CSS px が何画素か（窓のある画面の DPI。変わったら {@link WindowEvents#scaleChanged}）。 */
    float contentScale();

    /** 閉じるよう求められたか（窓は {@link #close()} まで残る）。 */
    boolean closeRequested();

    /** この窓の描画先（窓が持ち、窓と一緒に閉じる）。{@link GpuUpgrade#attach} でつなぐと GPU の描画先に替わる。 */
    PresentTarget target();

    /** 印字キーの表示名（今のキーボードの配列。不変の表で、論理のスレッドから読んでよい）。 */
    IntFunction<String> keyNames();

    /** この窓のクリップボード。 */
    Clipboard clipboard();

    /** ポインタが窓の中にある間の形（BX-259 ②。窓の系が出せない形は近いものか矢印にする）。 */
    default void cursor(CursorShape shape) {}

    /**
     * ポインタを捕捉する・放す（頁の {@code requestPointerLock()}。BX-213J）: 捕捉の間はカーソルを隠して窓に閉じ込め、移動を
     * {@link WindowEvents#mouseMovedBy} で送る。放したらカーソルは捕捉を始めた所に戻る。捕捉できない窓の系は偽を返す（頁には
     * {@code pointerlockerror} が届く）。
     */
    default boolean pointerLock(boolean on) {
        return false;
    }

    /**
     * 文字を打てる欄にフォーカスがある間、そのキャレットの矩形 {x, y, w, h}（窓の中の画素。IME の候補の窓をその下に出す）。null なら
     * 打てる欄が無いので IME を切る（BX-259 ②）。
     */
    default void textInputRect(float[] caret) {}

    /**
     * 頁の求め（{@code WindowControls}）を窓に行わせる（BX-259 ②。窓を開いたスレッドで呼ぶ）。閉じるは OS の閉じる求めと同じ道を通し
     * （{@link #closeRequested()} が真になる）、最小化・最大化・元に戻すの結果は {@link WindowEvents#displayStateChanged} で届く。
     * 大きさを変えられない窓は最大化しない。窓の系にできないことは何もしない。
     */
    default void perform(Command command) {}

    /**
     * 次のフレームを描いてよいか（描く拍。BX-258 ③）: 前に出した絵がまだ画面に出ていなければ偽（Wayland の {@code wl_surface.frame} の
     * 知らせを待つ。隠れた窓には知らせが来ないので描かない）。偽の間、主ループは動いている物のフレームを描かずに待つ（大きさの変更と
     * 描き直しの求めは待たずに描く）。拍を表へ出す呼び出しが合わせる窓の系（垂直同期の {@code SwapBuffers}・CPU の写し）は常に真。
     */
    default boolean frameReady() {
        return true;
    }

    /** 頁から窓への求め。 */
    enum Command { CLOSE, MINIMIZE, MAXIMIZE, RESTORE }

    /**
     * ビューから OS へのドラッグを始める（BX-361G）。始めたら真を返し、OS のドラッグが終わったときに（取り消しは
     * {@link DropEffect#NONE}）{@code onComplete} を呼ぶ。外へのドラッグを持たない窓の系（GLFW など）は偽を返す。
     */
    default boolean startDrag(DragData data, Consumer<DropEffect> onComplete) {
        return false;
    }

    /** 窓と描画先を消す。 */
    @Override
    void close();
}
