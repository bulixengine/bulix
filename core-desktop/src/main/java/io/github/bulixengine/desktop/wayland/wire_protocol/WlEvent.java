package io.github.bulixengine.desktop.wayland.wire_protocol;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.MemorySegment;

/**
 * 届いた出来事 1 つの引数を読むカーソル（計画書 §3.8 BX-258）: {@code union wl_argument} の配列（1 つ 8 バイト）を署名の順に読む。
 * 接続が 1 つ持って出来事ごとに付け替える（受け手の中だけで読み、持ち出さない）。
 */
public final class WlEvent {
    private MemorySegment args = MemorySegment.NULL;
    private WlMessage message;

    public WlEvent at(WlMessage message, long address) {
        this.message = message;
        this.args = address == 0L ? MemorySegment.NULL : MemorySegment.ofAddress(address).reinterpret(8L * message.argCount());
        return this;
    }

    WlMessage message() {
        return message;
    }

    /** 整数（{@code i}）・符号なし（{@code u}。Java の {@code int} のビットのまま）・ファイル記述子（{@code h}）。 */
    public int i(int k) {
        return args.get(JAVA_INT, 8L * k);
    }

    /** 固定小数（{@code f}。24.8）。 */
    public double f(int k) {
        return args.get(JAVA_INT, 8L * k) / 256.0;
    }

    /** 物・新しい物の番地（{@code o}・{@code n}。null は 0）。 */
    public long o(int k) {
        return args.get(JAVA_LONG, 8L * k);
    }

    /** 文字列（{@code s}。null は null）。 */
    public String s(int k) {
        long p = args.get(JAVA_LONG, 8L * k);
        return p == 0L ? null : MemorySegment.ofAddress(p).reinterpret(Integer.MAX_VALUE).getString(0);
    }

    /** 配列（{@code a}。{@code struct wl_array} の中身。受け手の中だけ読める）。 */
    public MemorySegment a(int k) {
        long p = args.get(JAVA_LONG, 8L * k);
        if (p == 0L) return MemorySegment.NULL;
        MemorySegment array = MemorySegment.ofAddress(p).reinterpret(24);
        long size = array.get(JAVA_LONG, 0), data = array.get(JAVA_LONG, 16);
        return size == 0 || data == 0L ? MemorySegment.NULL.reinterpret(0) : MemorySegment.ofAddress(data).reinterpret(size);
    }
}
