package com.nishiyu.enderframelib.api.spi;

import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * 動画の復号の口。ホストが {@code EnderEngine.Builder#videoDecoder} で渡し、エンジンは {@code <video>} の {@code src} をここで開く
 * （計画書 §3.8 M6e・決定 AW）。渡す {@code src} は {@code http(s)://} だけで、ローカルのパスは渡さない。
 *
 * <p>既定は {@link #UNSUPPORTED}: どの動画も開かず、要素には「この環境では再生できない」と描く。GIF はこの口を通らず、
 * エンジンが純 Java で全ての環境で動かす。
 */
@FunctionalInterface
public interface VideoDecoder {

    /** 動画を再生できない環境。{@link #open} を呼ばず、要素には「再生できない」と描く。 */
    VideoDecoder UNSUPPORTED = new VideoDecoder() {
        @Override
        public VideoStream open(String src) {
            return null;
        }

        @Override
        public boolean supported() {
            return false;
        }
    };

    /**
     * {@code src} を開く。取得と復号の準備（ネットワークの I/O）を含むので、エンジンは描画と論理のスレッドの外で呼ぶ。
     *
     * @return 開いた流れ。開けなければ null（要素は何も描かない）
     * @throws IOException 取得・復号の失敗（null と同じ扱い）
     */
    @Nullable VideoStream open(String src) throws IOException;

    /** この環境で動画を再生できるか。false なら {@link #open} を呼ばず、要素に「再生できない」と描く。 */
    default boolean supported() {
        return true;
    }
}
