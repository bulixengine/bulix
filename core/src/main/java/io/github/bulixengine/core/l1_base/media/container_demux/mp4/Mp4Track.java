package io.github.bulixengine.core.l1_base.media.container_demux.mp4;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;

/**
 * MP4 の 1 本のトラックの読む状態（計画書 §3.8 BX-216 ②）。標本の表は primitive の配列で持つ（標本ごとにオブジェクトを作らない）。
 * 普通の MP4 は全ての標本が 1 つの表、断片の MP4（fMP4）は今の断片の標本だけが表にある（読み終えた断片は捨てる）。
 */
final class Mp4Track {
    /** MP4 の track_ID（断片の traf が指す）。 */
    final int trackId;
    final MediaTrack info;
    /** edit list の分だけ時刻をずらす量（トラックの単位。表示の時刻・復号の時刻の両方から引く）。 */
    final long shift;
    /** 断片の既定値（mvex の trex）。 */
    long defaultDuration, defaultFlags;
    int defaultSize;

    int count;
    long[] offset = new long[0];
    int[] size = new int[0];
    /** 入れ物の復号の時刻（ずらす前）。 */
    long[] dts = new long[0];
    int[] cts = new int[0];
    boolean[] sync = new boolean[0];
    /** 次に読む標本。 */
    int next;
    /** 断片を読み継ぐときの、次の断片の復号の時刻（tfdt が無いとき）。 */
    long fragmentDts;

    Mp4Track(int trackId, MediaTrack info, long shift) {
        this.trackId = trackId;
        this.info = info;
        this.shift = shift;
    }

    /** 表を {@code n} 個の標本の分だけ用意する（前の中身は捨てる）。 */
    void reset(int n) {
        if (offset.length < n) {
            offset = new long[n];
            size = new int[n];
            dts = new long[n];
            cts = new int[n];
            sync = new boolean[n];
        }
        count = n;
        next = 0;
    }

    /** 表を {@code n} 個まで足せるように広げる（今の中身は残す。断片の trun を足していくとき）。 */
    void ensureCapacity(int n) {
        if (offset.length >= n) return;
        int cap = Math.max(n, offset.length + (offset.length >> 1));
        offset = java.util.Arrays.copyOf(offset, cap);
        size = java.util.Arrays.copyOf(size, cap);
        dts = java.util.Arrays.copyOf(dts, cap);
        cts = java.util.Arrays.copyOf(cts, cap);
        sync = java.util.Arrays.copyOf(sync, cap);
    }

    boolean hasNext() {
        return next < count;
    }

    /** 次の標本の復号の時刻（µs。ずらした後）。 */
    long nextDtsMicros() {
        return info.toMicros(dts[next] - shift);
    }

    /** {@code micros} 以前で最後の標本の番号（ずらした後の復号の時刻で比べる。全て後なら 0）。 */
    int indexAtOrBefore(long micros) {
        long t = info.fromMicros(micros) + shift;
        int lo = 0, hi = count - 1, found = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (dts[mid] <= t) {
                found = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return found;
    }

    /** 標本 {@code i} の表示の時刻（µs。ずらした後）。 */
    long ptsMicros(int i) {
        return info.toMicros(dts[i] + cts[i] - shift);
    }

    /** {@code index} 以前で最後のキーフレームの番号（無ければ 0）。 */
    int syncAtOrBefore(int index) {
        for (int i = Math.min(index, count - 1); i >= 0; i--) if (sync[i]) return i;
        return 0;
    }

    /** 表の最初の標本の復号の時刻（µs。ずらした後）。表が空なら {@code Long#MAX_VALUE}。 */
    long firstDtsMicros() {
        return count == 0 ? Long.MAX_VALUE : info.toMicros(dts[0] - shift);
    }
}
