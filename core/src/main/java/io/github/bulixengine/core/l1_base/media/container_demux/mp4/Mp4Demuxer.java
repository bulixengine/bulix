package io.github.bulixengine.core.l1_base.media.container_demux.mp4;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.DemuxLimits;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaPacket;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * MP4（ISO BMFF）の分離器（計画書 §3.8 BX-216 ②）。moov がファイルの後ろにあっても（範囲取得で飛ぶ）、断片の MP4 でも読む。
 * 包みはトラックをまたいで復号の時刻の順に返し（同じ時刻ならファイルの前の方から）、時刻は edit list の分だけずらす
 * （ffmpeg と同じく、表示の時刻と復号の時刻の両方から最初の media_time を引く。B フレームのある映像は復号の時刻が負から始まる）。
 */
public final class Mp4Demuxer implements Demuxer {
    private final MediaReader r;
    private final Mp4Header header;
    private final List<MediaTrack> infos;
    /** 断片を探し始める位置（moov の後ろ）と、次に探す位置。 */
    private final long fragmentsFrom;
    private long fragmentPos;
    private boolean fragmentsDone;
    /** 基準のトラックの索引。無ければ null（位置の移動は断片を先頭から辿る）。 */
    private final Mp4SegmentIndex index;

    private Mp4Demuxer(MediaReader r, Mp4Header header, long fragmentsFrom) throws IOException {
        this.r = r;
        this.header = header;
        List<MediaTrack> list = new ArrayList<>();
        for (Mp4Track t : header.tracks) list.add(t.info);
        this.infos = Collections.unmodifiableList(list);
        this.fragmentsFrom = fragmentsFrom;
        this.fragmentPos = fragmentsFrom;
        this.fragmentsDone = !header.fragmented;
        Mp4Track ref = reference();
        this.index = header.fragmented && ref != null ? Mp4SegmentIndex.read(r, fragmentsFrom, ref) : null;
    }

    /** トップの箱を moov まで辿って開く。moov が無ければ {@link MediaFormatException}。 */
    public static Mp4Demuxer open(MediaReader r) throws IOException {
        Mp4Box b = new Mp4Box();
        long pos = 0;
        for (int n = 0; b.read(r, pos, Long.MAX_VALUE, true); n++) {
            if (n >= DemuxLimits.MAX_CHILDREN) throw new MediaFormatException("トップの箱が多すぎる");
            if (b.type == Mp4Box.MOOV) {
                if (b.end > r.length() && r.length() != ByteSource.UNKNOWN) throw new MediaFormatException("moov が途中で切れている");
                return new Mp4Demuxer(r, header(r, b), b.end);
            }
            pos = b.end;
        }
        throw new MediaFormatException("moov が無い");
    }

    /** moov の中身。長さの分からない入力（開き直せる流れ）では、切れているかは読んで初めて分かる。 */
    private static Mp4Header header(MediaReader r, Mp4Box moov) throws IOException {
        Mp4Header h = null;
        try {
            h = Mp4Header.parse(r, moov);
        } catch (EOFException truncated) {
            // 下で断る
        }
        if (h == null || !r.has(moov.end - 1)) throw new MediaFormatException("moov が途中で切れている");
        return h;
    }

    @Override
    public List<MediaTrack> tracks() {
        return infos;
    }

    @Override
    public long durationMicros() {
        long best = -1;
        for (MediaTrack t : infos) if (t.duration() > 0) best = Math.max(best, t.toMicros(t.duration()));
        if (best < 0 && header.movieDuration > 0) best = header.movieDuration * 1_000_000L / header.movieTimescale;
        return best;
    }

    @Override
    public boolean next(MediaPacket into) throws IOException {
        while (true) {
            Mp4Track pick = null;
            long best = Long.MAX_VALUE, bestOffset = Long.MAX_VALUE;
            for (Mp4Track t : header.tracks) {
                if (!t.hasNext()) continue;
                long d = t.nextDtsMicros(), o = t.offset[t.next];
                if (d < best || d == best && o < bestOffset) {
                    pick = t;
                    best = d;
                    bestOffset = o;
                }
            }
            if (pick != null) {
                int i = pick.next++;
                try {
                    r.readFully(pick.offset[i], into.reserve(pick.size[i]), 0, pick.size[i]);
                } catch (EOFException e) {
                    // 途中で切れたファイルは、切れた所で終わる
                    for (Mp4Track t : header.tracks) t.next = t.count;
                    fragmentsDone = true;
                    return false;
                }
                into.track(pick.info.id());
                into.dts(pick.dts[i] - pick.shift);
                into.pts(pick.dts[i] + pick.cts[i] - pick.shift);
                into.duration(i + 1 < pick.count ? pick.dts[i + 1] - pick.dts[i] : 0);
                into.key(pick.sync[i]);
                return true;
            }
            if (fragmentsDone || !loadNextFragment(Long.MAX_VALUE)) return false;
        }
    }

    /** {@code limit} より前で始まる次の moof を探して読む。無ければ false。 */
    private boolean loadNextFragment(long limit) throws IOException {
        Mp4Box b = new Mp4Box();
        for (int n = 0; fragmentPos < limit && b.read(r, fragmentPos, Long.MAX_VALUE, true); n++) {
            if (n >= DemuxLimits.MAX_CHILDREN) throw new MediaFormatException("トップの箱が多すぎる");
            fragmentPos = b.end;
            if (b.type == Mp4Box.MOOF) {
                Mp4Fragment.load(r, b, header.tracks);
                return true;
            }
        }
        fragmentsDone = true;
        return false;
    }

    @Override
    public void seek(long micros) throws IOException {
        if (header.fragmented) {
            seekFragments(micros);
            return;
        }
        positionWithin(micros);
    }

    /** 今の表の中で、基準のトラック（映像があれば映像）のキーフレームへ移り、ほかのトラックをその時刻へ合わせる。 */
    private void positionWithin(long micros) {
        Mp4Track ref = reference();
        if (ref == null || ref.count == 0) {
            for (Mp4Track t : header.tracks) t.next = t.count == 0 ? 0 : t.indexAtOrBefore(micros);
            return;
        }
        int k = ref.syncAtOrBefore(ref.indexAtOrBefore(micros));
        // B フレームのある流れは復号の時刻が表示の時刻より先に進む: 表示の時刻が目当てを越えるキーフレームは 1 つ前へ戻る
        while (k > 0 && ref.ptsMicros(k) > micros) k = ref.syncAtOrBefore(k - 1);
        ref.next = k;
        long at = ref.info.toMicros(ref.dts[k] - ref.shift);
        for (Mp4Track t : header.tracks) if (t != ref) t.next = t.count == 0 ? 0 : t.indexAtOrBefore(at);
    }

    /** 索引があれば目当ての区画だけを、無ければ（指す先が違えば）断片を先頭から辿って移る。 */
    private void seekFragments(long micros) throws IOException {
        Mp4Track ref = reference();
        if (index != null && seekByIndex(ref, micros)) return;
        for (Mp4Track t : header.tracks) t.fragmentDts = 0;
        if (seekBetween(ref, micros, fragmentsFrom, Long.MAX_VALUE)) return;
        // 断片が無い（moov だけ）か、基準のトラックが断片に無い: 先頭へ
        fragmentPos = fragmentsFrom;
        for (Mp4Track t : header.tracks) t.reset(0);
    }

    private boolean seekByIndex(Mp4Track ref, long micros) throws IOException {
        int i = index.segmentAt(micros);
        for (Mp4Track t : header.tracks) t.fragmentDts = t.info.fromMicros(index.startMicros()[i]) + t.shift; // tfdt を書かない断片のため
        try {
            return seekBetween(ref, micros, index.offset()[i], index.offset()[i + 1]) && (i == 0 || ref.firstDtsMicros() <= micros);
        } catch (MediaFormatException e) {
            return false; // 索引の指す先が箱の始まりでない
        }
    }

    /**
     * {@code from} から {@code to} までの断片を辿り、基準のトラックの先頭の時刻が {@code micros} 以前で最後の断片（無ければ最初の断片）を
     * 読み直してから、その中で移る。基準のトラックの断片が無ければ false。
     */
    private boolean seekBetween(Mp4Track ref, long micros, long from, long to) throws IOException {
        long candidate = -1;
        long[] snapshot = null;
        fragmentPos = from;
        while (true) {
            long at = fragmentPos;
            long[] before = fragmentTimes();
            if (!loadNextFragment(to)) break;
            if (ref != null && ref.count > 0) {
                if (ref.firstDtsMicros() > micros && candidate >= 0) break;
                candidate = at;
                snapshot = before;
            }
        }
        fragmentsDone = false;
        if (candidate < 0) return false;
        fragmentPos = candidate;
        for (int i = 0; i < header.tracks.size(); i++) header.tracks.get(i).fragmentDts = snapshot[i];
        loadNextFragment(to);
        positionWithin(micros);
        return true;
    }

    private long[] fragmentTimes() {
        long[] out = new long[header.tracks.size()];
        for (int i = 0; i < out.length; i++) out[i] = header.tracks.get(i).fragmentDts;
        return out;
    }

    private Mp4Track reference() {
        for (Mp4Track t : header.tracks) if (t.info.video()) return t;
        return header.tracks.isEmpty() ? null : header.tracks.get(0);
    }

    @Override
    public void close() throws IOException {
        r.close(); // 入力（ファイルの口ほか）は分離器と一緒に閉じる
    }
}
