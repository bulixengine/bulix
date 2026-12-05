package com.nishiyu.enderframelib.desktop;

import com.nishiyu.enderframelib.api.spi.VideoDecoder;
import com.nishiyu.enderframelib.api.spi.VideoStream;
import com.nishiyu.enderframelib.common.VideoDecoderBridge;
import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.media.VideoSource;
import com.nishiyu.enderframelib.core.media.os.OsVideoSource;
import com.nishiyu.enderframelib.core.net.HttpPolicy;
import com.nishiyu.enderframelib.core.net.SafeHttpClient;

import java.io.IOException;

/**
 * 単体アプリと埋め込みの利用者の動画の復号の口（計画書 §3.8 M6i。決定 CF）: エンジンの Java の分離器（MP4・WebM・Ogg・MP3）と
 * OS のデコーダ（Windows は Media Foundation・Linux は GStreamer）を {@link FfmNativeCall} で呼ぶ。LWJGL・JNA・同梱のネイティブを使わない。
 * {@link java.util.ServiceLoader} で出すので、このモジュールがクラスパスにあれば {@code EnderEngine.Builder} と単体ビューアが既定で使う。
 *
 * <p>取得は公開のアドレスだけを読む {@link SafeHttpClient#streamRange}（HTTP の範囲取得）、ローカルのファイルはホストが線引きした
 * {@code file:} の URI だけ。1 本の動画で読む位置の上限は既定 512 MiB（MOD の {@code maxVideoDownloadBytes} の既定と同じ）。
 * macOS と、OS にデコーダが無い形式は「この環境では再生できない」と描く。
 */
public final class DesktopVideoDecoder implements VideoDecoder, VideoDecoderBridge.Backed {
    /** 1 本の動画で読む位置の上限の既定（バイト）。 */
    public static final long DEFAULT_MAX_BYTES = 512L << 20;

    private final VideoSource source;
    private final VideoDecoder published;

    /** {@link java.util.ServiceLoader} が作る既定の口。 */
    public DesktopVideoDecoder() {
        this(new SafeHttpClient(HttpPolicy.publicOnly()), Clock.SYSTEM, DEFAULT_MAX_BYTES);
    }

    /**
     * @param http     取得の口（許可の判定と公開のアドレスの確かめはこちら）
     * @param clock    再生の時刻を進める時計
     * @param maxBytes 1 本の動画で読む位置の上限（バイト）
     */
    public DesktopVideoDecoder(SafeHttpClient http, Clock clock, long maxBytes) {
        this.source = new OsVideoSource(new FfmNativeCall(), http::streamRange, clock, () -> maxBytes);
        this.published = VideoDecoderBridge.publish(source);
    }

    @Override
    public VideoStream open(String src) throws IOException {
        return published.open(src);
    }

    @Override
    public boolean supported() {
        return source.supported();
    }

    @Override
    public VideoSource source() {
        return source;
    }
}
