package io.github.bulixengine.api.html;

import java.util.concurrent.CompletionStage;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 再生する要素（HTML §4.8.11 HTMLMediaElement）。{@link HTMLVideoElement}・{@link HTMLAudioElement} の上位。
 *
 * <p>再生は要素ごとに独立する。{@code src} は取得元を示すだけで、同じ {@code src} の要素どうし（同じ文書・別の文書・別のビュー）は再生を
 * 分け合わない: 一時停止・位置・速さ・{@code muted}・削除は他の要素の映像と音を変えない。{@code src} を替えると古い再生を終え、新しい
 * 再生は止めていない・先頭・等速の状態から始まる（古い {@code src} を開き終えるのが遅れても、その結果は使わない）。文書を替えると古い文書の
 * 再生は全て終わる。文書から外した要素の再生は終わり、戻すとその位置から続く。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface HTMLMediaElement extends HTMLElement {

    /**
     * 再生を始める・続ける（{@code play()}）。終わっていた再生は先頭から始める。戻り値は再生を始めると完了する（{@code src} が無ければ
     * {@code NotSupportedError} の {@link io.github.bulixengine.api.dom.DOMException DOMException} で失敗する）。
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

    /**
     * 今の {@code src} が再生できなかった理由（{@code error}。失敗していなければ null）。{@code src} を書き直すと null に戻る。
     *
     * <p>開けると {@code loadeddata}、開けないと {@code error} が、この要素だけに届く（伝播しない）。標準との違い: 開くのは文書の中で描かれるときなので、
     * 表示していない要素・木の外の要素にはどちらも届かない。同時に開ける数を超えて待っている間は、まだ何も届かない。</p>
     */
    @Nullable
    @ApiStatus.AvailableSince("2.0")
    MediaError getError();

    /** 再生の速さ（{@code playbackRate}。1 が通常）。 */
    double getPlaybackRate();

    /** 再生の速さを決める。再生は 0.25〜4 に丸め、音の高さは保つ。正でない・有限でない値は無視する。 */
    void setPlaybackRate(double rate);
}
