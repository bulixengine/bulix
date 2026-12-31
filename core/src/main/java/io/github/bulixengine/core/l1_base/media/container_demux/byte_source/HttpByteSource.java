package io.github.bulixengine.core.l1_base.media.container_demux.byte_source;

import io.github.bulixengine.core.l1_base.resource_access.SafeHttpClient;

import java.io.IOException;
import java.io.InputStream;

/**
 * HTTP の範囲取得で読む入力（計画書 §3.8 BX-216 ②）。取得は {@code SafeHttpClient#streamRange}（許可の判定・公開のアドレスだけ・
 * リダイレクトの先を覚える）に任せ、ここは応答の読み方だけを持つ: 206 は {@code Content-Range} の位置と全体の長さを確かめて読む。
 * 200（範囲を無視するサーバー）は先頭から読み飛ばして読む。416 は終わり。塊の大きさは {@link MediaReader} が決める（1 回の読みが 1 回の要求）。
 * 読みは何本のスレッドから重ねてもよい（{@link ReadAheadSource}）。
 */
public final class HttpByteSource implements ByteSource {

    /** 範囲を指して本文を流す口（本番は {@code SafeHttpClient::streamRange}〔BX-216 ③ で繋ぐ。塊は 1 MiB × 8〕。テストは偽の応答）。 */
    @FunctionalInterface
    public interface RangeStreamer {
        void streamRange(String url, long maxBytes, String rangeHeader, io.github.bulixengine.host.HttpFetcher.StreamConsumer consumer) throws IOException;
    }

    private final String url;
    private final RangeStreamer streamer;
    private final long maxBytes;
    private volatile long length = UNKNOWN;
    private volatile boolean rangesIgnored;

    public HttpByteSource(String url, RangeStreamer streamer) {
        this(url, streamer, Long.MAX_VALUE);
    }

    /** @param maxBytes 読む位置の上限（先頭からのバイト数。越えた先は終わりとして扱う。ホストの設定の上限） */
    public HttpByteSource(String url, RangeStreamer streamer, long maxBytes) {
        this.url = url;
        this.streamer = streamer;
        this.maxBytes = maxBytes;
    }

    @Override
    public long length() {
        return length;
    }

    /** サーバーが範囲を無視して全体を返したことがあるか（遅い。診断に使う）。 */
    public boolean rangesIgnored() {
        return rangesIgnored;
    }

    @Override
    public int read(long pos, byte[] dst, int off, int len) throws IOException {
        if (pos < 0 || len <= 0) throw new IllegalArgumentException("pos " + pos + " len " + len);
        if (length != UNKNOWN && pos >= length || pos >= maxBytes) return -1;
        int want = (int) Math.min(len, maxBytes - pos);
        int[] got = {-1};
        streamer.streamRange(url, pos + want, "bytes=" + pos + "-" + (pos + want - 1), (head, body) -> {
            switch (head.status()) {
                case 206 -> {
                    long[] range = parseContentRange(head.contentRange());
                    if (range == null || range[0] != pos) throw new IOException("Content-Range が要求と違う: " + head.contentRange());
                    if (range[2] >= 0) length = range[2];
                    got[0] = readUpTo(body, dst, off, (int) Math.min(want, range[1] - range[0] + 1));
                }
                case 200 -> {
                    rangesIgnored = true;
                    if (head.contentLength() >= 0) length = head.contentLength();
                    body.skipNBytes(Math.min(pos, length == UNKNOWN ? pos : length));
                    got[0] = readUpTo(body, dst, off, want);
                }
                case 416 -> {
                    long[] range = parseContentRange(head.contentRange());
                    if (range != null && range[2] >= 0) length = range[2];
                    else if (length == UNKNOWN) length = pos;
                }
                default -> throw new IOException("HTTP " + head.status());
            }
        });
        return got[0] <= 0 ? -1 : got[0];
    }

    private static int readUpTo(InputStream body, byte[] dst, int off, int len) throws IOException {
        int n = body.readNBytes(dst, off, len);
        return n == 0 ? -1 : n;
    }

    /** {@code bytes a-b/total}・{@code bytes *}{@code /total} を {a, b, total} に（total が {@code *} なら -1、a・b が {@code *} なら -1）。読めなければ null。 */
    static long[] parseContentRange(String v) {
        if (v == null) return null;
        String s = v.trim();
        if (!s.regionMatches(true, 0, "bytes ", 0, 6)) return null;
        s = s.substring(6).trim();
        int slash = s.indexOf('/');
        if (slash < 0) return null;
        try {
            String totalPart = s.substring(slash + 1).trim();
            long total = totalPart.equals("*") ? -1 : Long.parseLong(totalPart);
            String r = s.substring(0, slash).trim();
            if (r.equals("*")) return new long[]{-1, -1, total};
            int dash = r.indexOf('-');
            if (dash < 0) return null;
            long a = Long.parseLong(r.substring(0, dash).trim()), b = Long.parseLong(r.substring(dash + 1).trim());
            if (a < 0 || b < a || total >= 0 && b >= total) return null;
            return new long[]{a, b, total};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
