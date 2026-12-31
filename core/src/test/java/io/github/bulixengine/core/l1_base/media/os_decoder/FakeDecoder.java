package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.core.l1_base.media.video_frames.YuvToArgb;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import java.util.PriorityQueue;
import java.util.function.LongPredicate;

/**
 * 時刻を中身に書く偽の復号器（{@link DemuxFeedTest}）。映像は全ての画素の灰の値が「15 fps のフレームの番号 × 8」（全範囲の BT.601 で
 * Y = R = G = B）、音声は左右とも「時刻 0 からの標本の番号 mod 30000」（包みの時刻が 2 ms 以内でずれても続けて数える）。本物の復号器と同じく、映像は 3 枚ためて表示の順に並べ替えて出す。
 * {@code gate} が false を返す時刻のフレームは出さずに待たせる（復号の遅れの再現）。
 */
final class FakeDecoder implements TrackDecoder {
    private final MediaTrack track;
    private final LongPredicate gate;
    private final PriorityQueue<long[]> pending = new PriorityQueue<>((a, b) -> Long.compare(a[0], b[0]));
    private boolean draining;
    /** 音: 次の標本の番号（本物の復号器と同じく、包みの時刻が 2 ms 以内でずれても続けて数える）。 */
    private long nextSample = Long.MIN_VALUE;
    int flushes;

    FakeDecoder(MediaTrack track, LongPredicate gate) {
        this.track = track;
        this.gate = gate;
    }

    static int frameIndex(long ptsMicros) {
        return (int) Math.round(ptsMicros * 15 / 1e6);
    }

    @Override
    public boolean send(byte[] data, int size, long ptsMicros, long durationMicros) {
        if (pending.size() >= 4) return false; // 本物と同じく、詰まったら受けない
        pending.add(new long[]{ptsMicros, durationMicros});
        return true;
    }

    @Override
    public void drain() {
        draining = true;
    }

    @Override
    public boolean receive(Decoded out) {
        if (pending.isEmpty() || !draining && pending.size() < (track.video() ? 3 : 2)) return false;
        long[] p = pending.peek();
        if (!gate.test(p[0])) return false;
        pending.poll();
        // 音の塊の長さは次の包みの時刻まで（入れ物の長さは WebM で 1 ms に丸めてあるが、本物の復号器は本当の標本の数を出す）
        long length = !track.video() && !pending.isEmpty() ? pending.peek()[0] - p[0] : p[1];
        out.ptsMicros = p[0];
        if (track.video()) {
            int w = track.width(), h = track.height(), cw = (w + 1) / 2, ch = (h + 1) / 2;
            byte[] d = out.reserve(w * h + 2 * cw * ch);
            java.util.Arrays.fill(d, 0, w * h, (byte) (frameIndex(p[0]) * 8));
            java.util.Arrays.fill(d, w * h, d.length, (byte) 128);
            out.planes = YuvToArgb.Planes.i420(w, cw, h);
            out.width = w;
            out.height = h;
            out.matrix = YuvToArgb.Matrix.BT601;
            out.fullRange = true;
        } else {
            int rate = track.sampleRate(), frames = (int) (Math.round((p[0] + length) * rate / 1e6) - Math.round(p[0] * rate / 1e6));
            long stamped = Math.round(p[0] * rate / 1e6);
            long first = nextSample != Long.MIN_VALUE && Math.abs(stamped - nextSample) <= rate / 500 ? nextSample : stamped;
            nextSample = first + frames;
            byte[] d = out.reserve(frames * 4);
            for (int i = 0; i < frames; i++) {
                int v = (int) Math.floorMod(first + i, 30000);
                d[4 * i] = d[4 * i + 2] = (byte) v;
                d[4 * i + 1] = d[4 * i + 3] = (byte) (v >> 8);
            }
            out.channels = 2;
            out.sampleRate = rate;
        }
        return true;
    }

    @Override
    public void flush() {
        pending.clear();
        draining = false;
        nextSample = Long.MIN_VALUE;
        flushes++;
    }

    @Override
    public void close() {}
}
