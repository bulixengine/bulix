package io.github.bulixengine.core.l1_base.media.os_decoder;

/**
 * 1 つのトラックの、分けたがまだ復号器へ渡していない圧縮された包みの列（計画書 §3.8 BX-216 ③）。入れ物の中で映像と音声が
 * 粗く（1 秒ほどずつ）交互に並んでいても、片方を待たずに両方の復号器へ渡せるよう先読みする。
 * 枠の配列は使い回し、包みごとにオブジェクトを作らない（決定 O）。復号のスレッドだけが使う。
 */
final class PacketQueue {
    private final byte[][] data;
    private final int[] size;
    private final long[] pts, duration;
    private int head, count;
    private long bytes;

    PacketQueue(int capacity) {
        data = new byte[capacity][];
        size = new int[capacity];
        pts = new long[capacity];
        duration = new long[capacity];
    }

    int count() {
        return count;
    }

    long bytes() {
        return bytes;
    }

    boolean full() {
        return count == data.length;
    }

    /** 末尾に写す（満ちていれば呼ばない）。 */
    void push(byte[] src, int len, long ptsMicros, long durationMicros) {
        int i = (head + count) % data.length;
        if (data[i] == null || data[i].length < len) data[i] = new byte[Math.max(len, 4096)];
        System.arraycopy(src, 0, data[i], 0, len);
        size[i] = len;
        pts[i] = ptsMicros;
        duration[i] = durationMicros;
        count++;
        bytes += len;
    }

    // 先頭の包み（count() > 0 のときだけ読む）
    byte[] headData() {
        return data[head];
    }

    int headSize() {
        return size[head];
    }

    long headPts() {
        return pts[head];
    }

    long headDuration() {
        return duration[head];
    }

    void pop() {
        bytes -= size[head];
        head = (head + 1) % data.length;
        count--;
    }

    void clear() {
        head = count = 0;
        bytes = 0;
    }
}
