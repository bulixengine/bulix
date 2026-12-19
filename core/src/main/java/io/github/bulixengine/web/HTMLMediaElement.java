package io.github.bulixengine.web;

import java.util.concurrent.CompletionStage;
import org.jetbrains.annotations.ApiStatus;

/**
 * 再生する要素（HTML §4.8.11 HTMLMediaElement）。{@link HTMLVideoElement}・{@link HTMLAudioElement} の上位。同じ {@code src} の要素は
 * 1 つの再生を分け合う。
 */
@ApiStatus.AvailableSince("2.0")
public interface HTMLMediaElement extends HTMLElement {

    /**
     * 再生を始める・続ける（{@code play()}）。終わっていた再生は先頭から始める。戻り値は再生を始めると完了する（{@code src} が無ければ
     * {@code NotSupportedError} の {@link DOMException} で失敗する）。
     */
    CompletionStage<Void> play();

    /** 止める（{@code pause()}）。映像と音はその位置で止まる。 */
    void pause();

    /** 止まっているか（{@code paused}）。再生の要素は止めるまで自動で再生する。 */
    boolean isPaused();

    /** 終わりまで再生したか（{@code ended}。{@code loop} の無いとき）。 */
    boolean isEnded();

    /** 今の再生位置（秒。{@code currentTime}）。{@link #setCurrentTime} の直後はその位置。 */
    double getCurrentTime();

    /** 先頭から {@code seconds} 秒へ移る。負の値は先頭。映像は直前のキーフレームから復号し、最初に見せるのは指定の時刻のフレーム。 */
    void setCurrentTime(double seconds);

    /** 長さ（秒。{@code duration}）。分からない間は {@link Double#NaN}。 */
    double getDuration();

    /** 再生の速さ（{@code playbackRate}。1 が通常）。 */
    double getPlaybackRate();

    /** 再生の速さを決める。再生は 0.25〜4 に丸め、音の高さは保つ。正でない・有限でない値は無視する。 */
    void setPlaybackRate(double rate);
}
