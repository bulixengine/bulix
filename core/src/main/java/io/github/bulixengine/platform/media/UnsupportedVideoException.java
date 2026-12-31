package io.github.bulixengine.platform.media;

import java.io.IOException;
import org.jetbrains.annotations.ApiStatus;

/**
 * 動画を取得できたが、この環境では解けない（入れ物の形式が分からない・OS にその形式のデコーダが無い。計画書 §3.8 BX-216 ④）。
 * {@link VideoDecoder#open} がこれを投げると、{@code <video>} には取得の失敗（何も描かない）と分けて「この環境では再生できない」の画を描く
 * （BX-366D で内部の型から公開の装置の契約へ移した。ホストの復号の口も同じ区別を伝えられる）。
 */
@ApiStatus.AvailableSince("2.0")
public final class UnsupportedVideoException extends IOException {
    public UnsupportedVideoException(String message) {
        super(message);
    }

    public UnsupportedVideoException(String message, Throwable cause) {
        super(message, cause);
    }
}
