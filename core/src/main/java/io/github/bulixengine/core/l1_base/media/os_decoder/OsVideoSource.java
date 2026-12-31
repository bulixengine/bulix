package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.platform.media.NativeCall;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.media.video_frames.GifFeed;
import io.github.bulixengine.platform.media.UnsupportedVideoException;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoFeed;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ChannelByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.Demuxers;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.HttpByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ReadAheadSource;
import io.github.bulixengine.core.l1_base.resource_access.MediaUrls;
import io.github.bulixengine.core.l1_base.resource_access.ResourceUrls;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Java の分離器と OS のデコーダで動画を流す復号の口（計画書 §3.8 BX-216 ③）。{@code src} を HTTP の範囲取得
 * （{@code SafeHttpClient#streamRange}。1 MiB の塊を 8 つまで覚え、続きを裏で先に取る）で読み、{@link Demuxers} で分け、圧縮されたフレームだけを
 * OS のデコーダ（Windows は Media Foundation・Linux は GStreamer）に解かせる。OS を呼ぶ口 {@link NativeCall} と時計はホストが渡す
 * （MOD は JNA 版。FFM 版はデスクトップのモジュール〈BX-259 ② の後〉）。ホストの資源（圧縮された JAR の中など）の中身も、同じ塊だけを覚えて読む
 * （{@link Resources}。BX-404）。
 */
public final class OsVideoSource implements VideoSource {
    static final int CHUNK_BYTES = 1 << 20, CHUNKS = 8;
    /** 途中の取得の失敗を取り直す前に待つ時間（ms）。 */
    private static final long RETRY_FIRST_MS = 250, RETRY_SECOND_MS = 1000;

    /** ホストの資源の中身を開く口（BX-404）。 */
    @FunctionalInterface
    public interface Resources {
        /** 名前 {@code name} の中身を、位置 {@code maxBytes} までの入力にする。無ければ null。 */
        @Nullable ByteSource open(String name, long maxBytes) throws IOException;
    }

    /** ホストの資源の動画を開かない。 */
    public static final Resources NO_RESOURCES = (name, maxBytes) -> null;

    private final NativeCall nativeCall;
    private final HttpByteSource.RangeStreamer http;
    private final Clock clock;
    private final LongSupplier maxBytes;
    private final Resources resources;

    /**
     * @param nativeCall OS の関数を呼ぶ口
     * @param http       範囲を指して本文を流す口（本番は {@code SafeHttpClient::streamRange}。許可の判定と公開のアドレスの確かめはそちら）
     * @param clock      再生の時刻を進める時計（ビューの {@code Clock}）
     */
    public OsVideoSource(NativeCall nativeCall, HttpByteSource.RangeStreamer http, Clock clock) {
        this(nativeCall, http, clock, () -> Long.MAX_VALUE, NO_RESOURCES);
    }

    /**
     * @param maxBytes  1 本の動画で読む位置の上限（開くたびに読む。越えた先は終わりとして扱う）
     * @param resources {@code http(s)} でも {@code file:} でもない名前の中身を開く口
     */
    public OsVideoSource(NativeCall nativeCall, HttpByteSource.RangeStreamer http, Clock clock, LongSupplier maxBytes, Resources resources) {
        this.nativeCall = Objects.requireNonNull(nativeCall);
        this.http = Objects.requireNonNull(http);
        this.clock = Objects.requireNonNull(clock);
        this.maxBytes = Objects.requireNonNull(maxBytes);
        this.resources = Objects.requireNonNull(resources);
    }

    /**
     * {@code src} は {@code http(s)://} か、ホストが読んでよいと決めたローカルのファイルの {@code file:} の URI（単体アプリ。
     * {@code ImageProvider} は基準のディレクトリの下の実在のファイルだけを渡す）か、ホストの資源の名前（{@link Resources}。無ければ null）。入れ物の形式が分からない・どのトラックもこの OS で
     * 解けなければ {@link UnsupportedVideoException}（取得の失敗と分ける）。先頭が GIF なら OS のデコーダを呼ばず {@link GifFeed} で流す
     * （取得をホストに任せた面では遠くの GIF もここへ来る。BX-368）。
     */
    @Override
    public VideoFeed open(String src) throws IOException {
        ByteSource input = input(src);
        return input == null ? null : open(input);
    }

    /** {@code src} の中身を読む入力。ホストの資源の名前は取得へ回さず、取得する URL はホストの資源として聞かない。 */
    @Nullable
    private ByteSource input(String src) throws IOException {
        if (isFile(src)) return ChannelByteSource.file(Path.of(URI.create(src)));
        if (MediaUrls.isSupportedExternalVideoUrl(src)) return overHttp(src, http, maxBytes.getAsLong());
        return ResourceUrls.isHttp(src) ? null : resources.open(src, maxBytes.getAsLong());
    }

    /** {@code input} の動画（{@code input} はこの呼び出しから流れのもの。失敗しても閉じる）。 */
    VideoFeed open(ByteSource input) throws IOException {
        Demuxer demux = null;
        try {
            MediaReader reader = new MediaReader(input, CHUNK_BYTES, CHUNKS);
            if (GifFeed.isGif(reader)) return GifFeed.open(reader, clock); // 全体を読んで復号したので、入力はもう要らない
            demux = Demuxers.open(reader);
        } catch (MediaFormatException e) {
            throw new UnsupportedVideoException("解けない入れ物: " + e.getMessage(), e);
        } finally {
            if (demux == null) input.close(); // 分離器を開けたら、入力は分離器が閉じる
        }
        VideoFeed feed = DemuxFeed.open(demux, track -> OsDecoders.open(nativeCall, track), clock);
        if (feed != null) return feed;
        StringBuilder codecs = new StringBuilder();
        for (MediaTrack t : demux.tracks()) codecs.append(codecs.isEmpty() ? "" : "・").append(t.codec());
        throw new UnsupportedVideoException("この環境の OS のデコーダで解けない形式: " + codecs);
    }

    /** HTTP の動画の入力: 範囲取得に、続きの塊の先読みと途中の失敗の取り直しを足す。 */
    static ByteSource overHttp(String src, HttpByteSource.RangeStreamer http, long maxBytes) {
        return new ReadAheadSource(new HttpByteSource(src, http, maxBytes), task -> {
            Thread t = new Thread(task, "bulix-video-read-ahead");
            t.setDaemon(true);
            t.start();
        }, RETRY_FIRST_MS, RETRY_SECOND_MS);
    }

    private static boolean isFile(String src) {
        return src.regionMatches(true, 0, "file:", 0, 5);
    }

    @Override
    public boolean supported() {
        return OsDecoders.osSupported();
    }
}
