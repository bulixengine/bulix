package com.nishiyu.enderframelib.core.media.os;

import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.media.VideoFeed;
import com.nishiyu.enderframelib.core.media.VideoSource;
import com.nishiyu.enderframelib.core.media.demux.Demuxer;
import com.nishiyu.enderframelib.core.media.demux.Demuxers;
import com.nishiyu.enderframelib.core.media.demux.HttpByteSource;
import com.nishiyu.enderframelib.core.media.demux.MediaReader;

import java.io.IOException;
import java.util.Objects;

/**
 * Java の分離器と OS のデコーダで動画を流す復号の口（計画書 §3.8 M6i ③）。{@code src} を HTTP の範囲取得
 * （{@code SafeHttpClient#streamRange}。1 MiB の塊を 8 つまで覚える）で読み、{@link Demuxers} で分け、圧縮されたフレームだけを
 * OS のデコーダ（Windows は Media Foundation・Linux は GStreamer）に解かせる。OS を呼ぶ口 {@link NativeCall} と時計はホストが渡す
 * （MOD は JNA 版。FFM 版はデスクトップのモジュール〈M6c ② の後〉）。
 */
public final class OsVideoSource implements VideoSource {
    static final int CHUNK_BYTES = 1 << 20, CHUNKS = 8;

    private final NativeCall nativeCall;
    private final HttpByteSource.RangeStreamer http;
    private final Clock clock;

    /**
     * @param nativeCall OS の関数を呼ぶ口
     * @param http       範囲を指して本文を流す口（本番は {@code SafeHttpClient::streamRange}。許可の判定と公開のアドレスの確かめはそちら）
     * @param clock      再生の時刻を進める時計（ビューの {@code Clock}）
     */
    public OsVideoSource(NativeCall nativeCall, HttpByteSource.RangeStreamer http, Clock clock) {
        this.nativeCall = Objects.requireNonNull(nativeCall);
        this.http = Objects.requireNonNull(http);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public VideoFeed open(String src) throws IOException {
        Demuxer demux = Demuxers.open(new MediaReader(new HttpByteSource(src, http), CHUNK_BYTES, CHUNKS));
        return DemuxFeed.open(demux, track -> OsDecoders.open(nativeCall, track), clock);
    }

    @Override
    public boolean supported() {
        return OsDecoders.osSupported();
    }
}
