package io.github.bulixengine.api.html;

import org.jetbrains.annotations.ApiStatus;

/** 動画・音が再生できなかった理由（HTML §4.8.11.1 MediaError。{@link HTMLMediaElement#getError}）。このエンジンが答えるのは、開けなかったこと（4）だけ。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface MediaError {
    /** 利用者が取得をやめた。 */
    int MEDIA_ERR_ABORTED = 1;
    /** 途中で取得できなくなった。 */
    int MEDIA_ERR_NETWORK = 2;
    /** 開いた後に復号できなくなった。 */
    int MEDIA_ERR_DECODE = 3;
    /** 開けなかった: 無い・取得できない・壊れている・この環境では解けない形式・ビューが動画を再生しない。 */
    int MEDIA_ERR_SRC_NOT_SUPPORTED = 4;

    /** 理由の種類（{@code MEDIA_ERR_} の値）。 */
    int getCode();

    /** 理由の説明（開発者のための文。無ければ空。形は決めていない）。 */
    String getMessage();
}
