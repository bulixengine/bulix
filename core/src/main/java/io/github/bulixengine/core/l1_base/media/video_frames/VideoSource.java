package io.github.bulixengine.core.l1_base.media.video_frames;

import io.github.bulixengine.platform.media.UnsupportedVideoException;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * エンジンの内側の動画の復号の口（計画書 §3.8 BX-261）。{@code core} は公開 SPI（{@code platform.media.VideoDecoder}）を知らないので、
 * ホストの実装は {@code core.l5_host.host_media.VideoDecoderBridge} がこの形へ写す（BX-103 と同じ層の向き）。
 */
public interface VideoSource {

    /** 動画を再生できない環境（既定）。{@code <video>} には「再生できない」の画を描く。 */
    VideoSource NONE = new VideoSource() {
        @Override
        public VideoFeed open(String src) {
            return null;
        }

        @Override
        public boolean supported() {
            return false;
        }
    };

    /**
     * {@code src}（{@code http(s)://} と、ホストが線引きしたローカルのファイルの {@code file:} の URI と、ホストの資源の名前だけ）を開く。ネットワークの I/O を含むので、描画と論理のスレッドの外で呼ぶ。開けなければ null。
     * 取得できたがこの環境で解けない形式なら {@code UnsupportedVideoException}（要素に「再生できない」の画を描く）。
     */
    @Nullable VideoFeed open(String src) throws IOException;

    /** この環境で動画を再生できるか。 */
    boolean supported();
}
