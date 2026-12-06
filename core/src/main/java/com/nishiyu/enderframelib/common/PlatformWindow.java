package com.nishiyu.enderframelib.common;


import java.util.function.IntFunction;

/**
 * OS の窓 1 つ（計画書 §3.8 M6c ①）。{@link WindowSystem#open} が作り、出来事を {@link WindowEvents} へ写し、描いたフレームを
 * {@link #target()} で出す。窓を開いたスレッドだけが触る。キーの名前とクリップボードは窓ごと（プロセスの static に置かない）。
 */
public interface PlatformWindow extends AutoCloseable {
    /** 窓の中の画素の幅。 */
    int pixelWidth();

    /** 窓の中の画素の高さ。 */
    int pixelHeight();

    /** 1 CSS px が何画素か（窓のある画面の DPI。変わったら {@link WindowEvents#scaleChanged}）。 */
    float contentScale();

    /** 閉じるよう求められたか（窓は {@link #close()} まで残る）。 */
    boolean closeRequested();

    /** この窓の描画先（窓が持ち、窓と一緒に閉じる）。 */
    PresentTarget target();

    /** 印字キーの表示名（今のキーボードの配列。不変の表で、論理のスレッドから読んでよい）。 */
    IntFunction<String> keyNames();

    /** この窓のクリップボード。 */
    TextEditing.Clipboard clipboard();

    /** 窓と描画先を消す。 */
    @Override
    void close();
}
