package io.github.bulixengine.spi.window;

import io.github.bulixengine.api.frame.WindowRegion;
import io.github.bulixengine.api.input.DragData;
import io.github.bulixengine.api.input.DropEffect;
import org.jetbrains.annotations.ApiStatus;


/**
 * 窓の出来事（計画書 §3.8 BX-259 ①）。窓の実装（{@link PlatformWindow}）が OS の出来事をこの形に写し、窓を開いたスレッドで呼ぶ。
 * 座標と大きさは窓の画素（CSS px にするのは受け手。倍率は {@link PlatformWindow#contentScale()}）。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface WindowEvents {
    /**
     * ポインタの移動（窓の中の画素。窓の外へ出たまま押している間は負や大きさを越える値もある）。{@code mods} はその時に押している修飾キー
     * （{@link io.github.bulixengine.api.input.KeyCodes KeyCodes} のビット。ほかのポインタの出来事も同じ）。
     */
    default void mouseMoved(double x, double y, int mods) {}

    /** 捕捉しているポインタ（{@link PlatformWindow#pointerLock}）が {@code (dx, dy)} 画素だけ動いた。捕捉の間は {@link #mouseMoved} の代わりに送る。 */
    default void mouseMovedBy(double dx, double dy, int mods) {}

    /** 窓の系（Wayland のコンポジタ）が捕捉を解いた・留められなかった（{@link PlatformWindow#pointerLock} で放した後には送らない）。 */
    default void pointerLockLost() {}

    /** ポインタが窓の外へ出た。 */
    default void mouseLeft() {}

    /** ボタンの押下と解放（{@code button} は GLFW の番号: 0 左・1 右・2 中）。 */
    default void mouseButton(int button, boolean down, int mods) {}

    /** ホイール（上・左へ回すと正。1 ノッチが 1）。 */
    default void wheel(double dx, double dy, int mods) {}

    /** キーの押下（押しっぱなしの繰り返しを含む）と解放。{@code key} は {@link io.github.bulixengine.api.input.KeyCodes KeyCodes} の値。 */
    default void key(int key, int mods, boolean down) {}

    /** 文字（Unicode のコードポイント。制御文字は送らない）。 */
    default void character(int codePoint) {}

    /** IME の未確定の入力が始まった（BX-259 ②）。 */
    default void compositionStart() {}

    /** IME の未確定の文字列が変わった（{@code cursor} は文字列の中のキャレットの位置。UTF-16 の単位）。 */
    default void compositionUpdate(String text, int cursor) {}

    /** IME の入力が終わった（{@code committed} は確定した文字列。取り消しは空）。 */
    default void compositionEnd(String committed) {}

    /** 窓の中の画素の大きさが変わった（最小化の 0 は送らない）。 */
    default void resized(int width, int height) {}

    /** 窓の倍率（1 CSS px が何画素か）が変わった（窓が別の DPI の画面へ移った）。 */
    default void scaleChanged(float scale) {}

    /** OS が描き直しを求めた（窓の移動・大きさの変更の間は OS がメッセージの回しを握るので、受け手はこの中で 1 フレーム描いてよい）。 */
    default void refresh() {}

    /**
     * 窓の中の点（画素）が OS にとって何か（BX-259 ②）: 掴んで窓を動かす所（CSS の {@code app-region: drag}）・最大化のボタン（Java から
     * エンジンの窓の操作の口（{@code WindowControls#setMaximizeButton}） で示した要素。Windows 11 はその上でスナップの配置を出す）・頁の中。窓の系が OS の当たり判定の
     * 中で同期で聞く（受け手は描いている確定したフレームから答え、論理の側を待たない）。
     */
    default WindowRegion regionAt(double x, double y) {
        return WindowRegion.CLIENT;
    }

    /** 窓の表示の状態が変わった（最小化・最大化・元に戻した。BX-259 ②）。 */
    default void displayStateChanged(WindowState.DisplayState state) {}

    /** 窓が前面で入力を受けるようになった・外れた（BX-259 ②）。 */
    default void focusChanged(boolean focused) {}

    /**
     * OS がメッセージの回しを握っている間（題の棒を押している・窓を動かしている・大きさを変えている・窓のメニューを開いている間）の
     * 一定間隔の拍。主ループが回らないので、受け手はこの中で主ループの 1 回り分のフレームを進めてよい（変わった物が無ければ描かない）。
     * 握っていない間は送らない。
     */
    default void pulse() {}

    /**
     * OS から窓へドラッグが入ってきた（BX-361G）。座標は窓の画素、{@code mods} は {@link io.github.bulixengine.api.input.KeyCodes KeyCodes} の修飾ビット。
     * {@code data} は保護段階のメタデータだけを読み、中身はこの呼び出しの中で読まない。返した効果を OS へ返す。
     */
    default DropEffect dragEnter(double x, double y, int mods, DragData data) {
        return DropEffect.NONE;
    }

    /**
     * OS から入ったドラッグが窓の上を動いた（BX-361G）。返した効果を OS へ返す（{@link DropEffect#NONE} なら受けない）。
     */
    default DropEffect dragOver(double x, double y, int mods, DragData data) {
        return DropEffect.NONE;
    }

    /** OS から入ったドラッグが窓から出た（BX-361G）。 */
    default void dragLeave() {}

    /**
     * OS から入ったドラッグが窓の上で落とされた（BX-361G）。受け入れるときだけ {@code data} の中身を読み、実際に適用した効果を返す。
     */
    default DropEffect dragDrop(double x, double y, int mods, DragData data) {
        return DropEffect.NONE;
    }
}
