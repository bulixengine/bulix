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

    /** ポインタが窓の中にある間の形（M6c ②。窓の系が出せない形は近いものか矢印にする）。 */
    default void cursor(CursorShape shape) {}

    /**
     * 文字を打てる欄にフォーカスがある間、そのキャレットの矩形 {x, y, w, h}（窓の中の画素。IME の候補の窓をその下に出す）。null なら
     * 打てる欄が無いので IME を切る（M6c ②）。
     */
    default void textInputRect(float[] caret) {}

    /**
     * 頁の求め（{@link WindowControls}）を窓に行わせる（M6c ②。窓を開いたスレッドで呼ぶ）。閉じるは OS の閉じる求めと同じ道を通し
     * （{@link #closeRequested()} が真になる）、最小化・最大化・元に戻すの結果は {@link WindowEvents#displayStateChanged} で届く。
     * 大きさを変えられない窓は最大化しない。窓の系にできないことは何もしない。
     */
    default void perform(Command command) {}

    /** 頁から窓への求め。 */
    enum Command { CLOSE, MINIMIZE, MAXIMIZE, RESTORE }

    /** 窓と描画先を消す。 */
    @Override
    void close();
}
