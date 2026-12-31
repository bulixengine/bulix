package io.github.bulixengine.core.l1_base.media.container_demux.mp4;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.DemuxLimits;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.EOFException;
import java.io.IOException;
import java.util.Arrays;

/**
 * 断片の MP4 の索引（sidx。ISO/IEC 14496-12 8.16.3。DASH の配信〈YouTube ほか〉が moov の後ろに書く）: 区画ごとの始まりの時刻と位置。
 * これがあれば位置の移動で断片を先頭から辿らない（HTTP では断片ごとに取得になり、長い動画の中ほどへ移るのに数秒掛かった。BX-368 の実機の操作の  V-6）。
 *
 * @param startMicros 区画の始まりの時刻（µs。edit list の分をずらした後。昇順）
 * @param offset      区画の始まりの位置。最後の要素は最後の区画の終わり
 */
record Mp4SegmentIndex(long[] startMicros, long[] offset) {
    private static final int ENTRY_BYTES = 12;

    /** {@code from}（moov の後ろ）から最初の断片までの間にある、{@code track} の索引を読む。無い・使えない形（索引の索引・壊れた値）なら null。 */
    static Mp4SegmentIndex read(MediaReader r, long from, Mp4Track track) throws IOException {
        Mp4Box b = new Mp4Box();
        try {
            long pos = from;
            for (int n = 0; n < DemuxLimits.MAX_CHILDREN && b.read(r, pos, Long.MAX_VALUE, true); n++) {
                if (b.type == Mp4Box.MOOF || b.type == Mp4Box.MDAT) return null;
                if (b.type == Mp4Box.SIDX && r.u32(b.body + 4) == track.trackId) return parse(r, b, track);
                pos = b.end;
            }
        } catch (MediaFormatException | EOFException e) {
            // 索引は近道なので、壊れていても開くのは止めない（断片は先頭から辿れる）
        }
        return null;
    }

    private static Mp4SegmentIndex parse(MediaReader r, Mp4Box b, Mp4Track track) throws IOException {
        long timescale = r.u32(b.body + 8);
        boolean wide = r.u8(b.body) != 0;
        long p = b.body + 12;
        long time = wide ? r.u64(p) : r.u32(p);
        long offset = b.end + (wide ? r.u64(p + 8) : r.u32(p + 4));
        p += wide ? 16 : 8;
        int n = r.u16(p + 2);
        p += 4;
        if (timescale == 0 || n == 0 || time < 0 || offset < b.end || p + (long) n * ENTRY_BYTES > b.end) return null;
        long shift = track.info.toMicros(track.shift);
        long[] startMicros = new long[n], offsets = new long[n + 1];
        for (int i = 0; i < n; i++, p += ENTRY_BYTES) {
            long size = r.u32(p);
            if (size >>> 31 != 0) return null; // 別の索引を指す（階層の索引）
            startMicros[i] = time / timescale * 1_000_000L + time % timescale * 1_000_000L / timescale - shift;
            offsets[i] = offset;
            offset += size;
            time += r.u32(p + 4);
        }
        offsets[n] = offset;
        return new Mp4SegmentIndex(startMicros, offsets);
    }

    /** {@code micros} を含む区画の番号（先頭より前なら 0）。 */
    int segmentAt(long micros) {
        int i = Arrays.binarySearch(startMicros, micros);
        return i >= 0 ? i : Math.max(0, -i - 2);
    }
}
