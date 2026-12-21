package io.github.bulixengine.core.media.os;

import io.github.bulixengine.platform.media.NativeCall;

import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.media.GifFeed;
import io.github.bulixengine.platform.media.UnsupportedVideoException;
import io.github.bulixengine.core.media.VideoFeed;
import io.github.bulixengine.core.media.VideoSource;
import io.github.bulixengine.core.media.demux.ByteSource;
import io.github.bulixengine.core.media.demux.Demuxer;
import io.github.bulixengine.core.media.demux.Demuxers;
import io.github.bulixengine.core.media.demux.FileByteSource;
import io.github.bulixengine.core.media.demux.HttpByteSource;
import io.github.bulixengine.core.media.demux.MediaFormatException;
import io.github.bulixengine.core.media.demux.MediaReader;
import io.github.bulixengine.core.media.demux.MediaTrack;
import io.github.bulixengine.core.media.demux.ReadAheadSource;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Java の分離器と OS のデコーダで動画を流す復号の口（計画書 §3.8 M6i ③）。{@code src} を HTTP の範囲取得
 * （{@code SafeHttpClient#streamRange}。1 MiB の塊を 8 つまで覚え、続きを裏で先に取る）で読み、{@link Demuxers} で分け、圧縮されたフレームだけを
 * OS のデコーダ（Windows は Media Foundation・Linux は GStreamer）に解かせる。OS を呼ぶ口 {@link NativeCall} と時計はホストが渡す
 * （MOD は JNA 版。FFM 版はデスクトップのモジュール〈M6c ② の後〉）。
 */
public final class OsVideoSource implements VideoSource {
    static final int CHUNK_BYTES = 1 << 20, CHUNKS = 8;
    /** 途中の取得の失敗を取り直す前に待つ時間（ms）。 */
    private static final long RETRY_FIRST_MS = 250, RETRY_SECOND_MS = 1000;

    private final NativeCall nativeCall;
    private final HttpByteSource.RangeStreamer http;
    private final Clock clock;
    private final LongSupplier maxBytes;

    /**
     * @param nativeCall OS の関数を呼ぶ口
     * @param http       範囲を指して本文を流す口（本番は {@code SafeHttpClient::streamRange}。許可の判定と公開のアドレスの確かめはそちら）
     * @param clock      再生の時刻を進める時計（ビューの {@code Clock}）
     */
    public OsVideoSource(NativeCall nativeCall, HttpByteSource.RangeStreamer http, Clock clock) {
        this(nativeCall, http, clock, () -> Long.MAX_VALUE);
    }

    /** @param maxBytes 1 本の動画で読む位置の上限（開くたびに読む。越えた先は終わりとして扱う） */
    public OsVideoSource(NativeCall nativeCall, HttpByteSource.RangeStreamer http, Clock clock, LongSupplier maxBytes) {
        this.nativeCall = Objects.requireNonNull(nativeCall);
        this.http = Objects.requireNonNull(http);
        this.clock = Objects.requireNonNull(clock);
        this.maxBytes = Objects.requireNonNull(maxBytes);
    }

    /**
     * {@code src} は {@code http(s)://} か、ホストが読んでよいと決めたローカルのファイルの {@code file:} の URI（単体アプリ。
     * {@code ImageProvider} は基準のディレクトリの下の実在のファイルだけを渡す）。入れ物の形式が分からない・どのトラックもこの OS で
     * 解けなければ {@link UnsupportedVideoException}（取得の失敗と分ける）。先頭が GIF なら OS のデコーダを呼ばず {@link GifFeed} で流す
     * （取得をホストに任せた面では遠くの GIF もここへ来る。M6f-7H-7）。
     */
    @Override
    public VideoFeed open(String src) throws IOException {
        // 読むのは http(s) とローカルのファイルだけ（ホストの資源の名前などは取得へ回さない。ホストが自分の口で開く）
        if (!isFile(src) && !io.github.bulixengine.core.net.MediaUrls.isSupportedExternalVideoUrl(src)) return null;
        Demuxer demux;
        ByteSource input = isFile(src) ? new FileByteSource(Path.of(URI.create(src)))
                : overHttp(src, http, maxBytes.getAsLong());
        try {
            MediaReader reader = new MediaReader(input, CHUNK_BYTES, CHUNKS);
            if (GifFeed.isGif(reader)) {
                try {
                    return GifFeed.open(reader, clock); // 全体を読んで復号したので、流れはもう要らない
                } finally {
                    input.close();
                }
            }
            demux = Demuxers.open(reader);
        } catch (MediaFormatException e) {
            input.close();
            throw new UnsupportedVideoException("解けない入れ物: " + e.getMessage(), e);
        } catch (IOException | RuntimeException e) {
            input.close();
            throw e;
        }
        StringBuilder codecs = new StringBuilder();
        for (MediaTrack t : demux.tracks()) codecs.append(codecs.isEmpty() ? "" : "・").append(t.codec());
        VideoFeed feed = DemuxFeed.open(demux, track -> OsDecoders.open(nativeCall, track), clock);
        if (feed == null) throw new UnsupportedVideoException("この環境の OS のデコーダで解けない形式: " + codecs);
        return feed;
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
