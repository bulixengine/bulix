package com.nishiyu.enderframelib.common;

/**
 * 窓の出来事（計画書 §3.8 M6c ①）。窓の実装（{@link PlatformWindow}）が OS の出来事をこの形に写し、窓を開いたスレッドで呼ぶ。
 * 座標と大きさは窓の画素（CSS px にするのは受け手の {@link WindowedView}。倍率は {@link PlatformWindow#contentScale()}）。
 */
public interface WindowEvents {
    /** ポインタの移動（窓の中の画素。窓の外へ出たまま押している間は負や大きさを越える値もある）。 */
    default void mouseMoved(double x, double y) {}

    /** ポインタが窓の外へ出た。 */
    default void mouseLeft() {}

    /** ボタンの押下と解放（{@code button} は GLFW の番号: 0 左・1 右・2 中）。 */
    default void mouseButton(int button, boolean down) {}

    /** ホイール（上・左へ回すと正。1 ノッチが 1）。 */
    default void wheel(double dx, double dy) {}

    /** キーの押下（押しっぱなしの繰り返しを含む）と解放。{@code key} は {@link com.nishiyu.enderframelib.common.Keys} の値。 */
    default void key(int key, int mods, boolean down) {}

    /** 文字（Unicode のコードポイント。制御文字は送らない）。 */
    default void character(int codePoint) {}

    /** 窓の中の画素の大きさが変わった（最小化の 0 は送らない）。 */
    default void resized(int width, int height) {}

    /** 窓の倍率（1 CSS px が何画素か）が変わった（窓が別の DPI の画面へ移った）。 */
    default void scaleChanged(float scale) {}

    /** OS が描き直しを求めた（窓の移動・大きさの変更の間は OS がメッセージの回しを握るので、受け手はこの中で 1 フレーム描いてよい）。 */
    default void refresh() {}

    /**
     * OS がメッセージの回しを握っている間（題の棒を押している・窓を動かしている・大きさを変えている・窓のメニューを開いている間）の
     * 一定間隔の拍。主ループが回らないので、受け手はこの中で主ループの 1 回り分のフレームを進めてよい（変わった物が無ければ描かない）。
     * 握っていない間は送らない。
     */
    default void pulse() {}
}
