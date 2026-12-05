package com.nishiyu.enderframelib.core.media;

import java.io.IOException;

/**
 * 動画を取得できたが、この環境では解けない（入れ物の形式が分からない・OS にその形式のデコーダが無い。計画書 §3.8 M6i ④）。
 * {@link VideoSource#open} がこれを投げると、{@code <video>} には取得の失敗（何も描かない）と分けて「この環境では再生できない」の画を描く。
 */
public final class UnsupportedVideoException extends IOException {
    public UnsupportedVideoException(String message) {
        super(message);
    }

    public UnsupportedVideoException(String message, Throwable cause) {
        super(message, cause);
    }
}
