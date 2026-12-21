package io.github.bulixengine.host;

import io.github.bulixengine.platform.media.NativeCall;
import io.github.bulixengine.platform.media.VideoDecoder;
import java.util.Objects;
import java.util.function.LongSupplier;
import org.jetbrains.annotations.ApiStatus;

/**
 * エンジンに付いてくる公式の復号の口（M6f-7G-4）。ホストは OS の関数を呼ぶ口（{@link NativeCall}。デスクトップのモジュールは FFM 版、
 * MOD は JNA 版）と取得の口（{@link HttpFetcher}）だけを渡し、分離と OS のデコーダの呼び方はエンジンが持つ。できた口は
 * {@code BulixEngine.Builder#videoDecoder} に渡すか、ホストの復号の口（取得の前に URL を直すなど）の中で使う。
 */
@ApiStatus.AvailableSince("2.0")
public final class OfficialDecoders {

    /** 1 本の動画で読む位置の既定の上限（バイト）。 */
    public static final long DEFAULT_MAX_VIDEO_BYTES = 512L << 20;

    private OfficialDecoders() {}

    /**
     * Java の分離器（MP4・WebM・MP3）と OS のデコーダ（Windows は Media Foundation・Linux は GStreamer）で動画を復号する口。
     * {@code http(s)://} は {@code http} の範囲取得（1 MiB の塊を 8 つまで覚える）で読み、{@code file:} はそのファイルを読む。
     * 入れ物の形式が分からない・どのトラックもこの OS で解けなければ {@link io.github.bulixengine.platform.media.UnsupportedVideoException}。
     * 再生の時刻はエンジンの単調な時計で進む。
     *
     * @param maxBytes 1 本の動画で読む位置の上限（開くたびに読むので、設定で変わってよい。越えた先は終わりとして扱う）
     */
    public static VideoDecoder osVideo(NativeCall nativeCall, HttpFetcher http, LongSupplier maxBytes) {
        return BulixEngine.platform().osVideoDecoder(Objects.requireNonNull(nativeCall, "nativeCall"),
                Objects.requireNonNull(http, "http"), Objects.requireNonNull(maxBytes, "maxBytes"));
    }
}
