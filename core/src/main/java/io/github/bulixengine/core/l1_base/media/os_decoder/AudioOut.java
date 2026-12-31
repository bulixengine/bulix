package io.github.bulixengine.core.l1_base.media.os_decoder;

import java.nio.ByteBuffer;

/**
 * 溜まった音（{@link AudioQueue}）を再生の時刻に合わせてホストへ渡す口（計画書 §3.8 BX-216 ③⑤）。時刻より {@link DemuxFeed#LEAD_MICROS} 先までを
 * 渡し、読まれないまま {@link DemuxFeed#LATE_AUDIO_MICROS} 遅れた音は捨てる。速さが 1 倍でなければ {@link TimeStretch} で実時間の長さにし、
 * 伸ばす前に溜まっている分だけ先の音まで渡して、ホストの列の深さ（実時間）を 1 倍のときと同じにする。
 * 呼ぶのは音を読む側だけ（{@code VideoPlayer} のロックで直列）。
 */
final class AudioOut {
    private TimeStretch stretch;
    private ByteBuffer stretchIn;
    private int epoch;

    /**
     * @param nowMicros 再生の時刻
     * @param speed     再生の速さ
     * @param seekEpoch 位置の移動の数（変わったら伸ばしかけの音を捨てる）
     * @return {@code dst} の位置 0 から書いたバイト数
     */
    int read(AudioQueue q, ByteBuffer dst, int maxBytes, long nowMicros, double speed, int seekEpoch) {
        if (seekEpoch != epoch) {
            epoch = seekEpoch; // 位置が動いた: 伸ばしかけの音は前の位置のもの
            if (stretch != null) stretch.clear();
        }
        long rate = q.rate();
        q.dropBefore(Math.floorDiv((nowMicros - (long) (DemuxFeed.LATE_AUDIO_MICROS * speed)) * rate, 1_000_000L));
        if (speed == 1 && (stretch == null || !stretch.busy())) {
            return q.read(dst, maxBytes, Math.floorDiv((nowMicros + DemuxFeed.LEAD_MICROS) * rate, 1_000_000L));
        }
        if (stretch == null) {
            stretch = new TimeStretch(q.rate(), q.channels());
            stretchIn = ByteBuffer.allocate(16384);
        }
        stretch.setSpeed(speed);
        long until = Math.floorDiv((nowMicros + (long) (DemuxFeed.LEAD_MICROS * speed)) * rate, 1_000_000L) + stretch.pendingInput();
        while (stretch.pendingOutput() * 2L * q.channels() < maxBytes) {
            int n = q.read(stretchIn, stretchIn.capacity(), until);
            if (n <= 0) break;
            stretch.put(stretchIn, n);
        }
        return stretch.take(dst, maxBytes);
    }

    void clear() {
        if (stretch != null) stretch.clear();
    }
}
