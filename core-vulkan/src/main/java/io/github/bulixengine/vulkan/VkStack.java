package io.github.bulixengine.vulkan;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;

/**
 * Vulkan の呼び出しに渡す構造体・配列・文字列を置く、使い回す作業領域（計画書 §3.8 BX-259 ⑤。LWJGL の {@code MemoryStack} の代わり）。
 * 1 つのデバイス（{@link VkDevice}）が 1 つ持ち、そのデバイスを使うスレッドからだけ使う。{@link #push} で今の位置を覚え、
 * {@link #close}（try-with-resources）で戻す。取った領域は 0 で埋める。描くフレームの中で物を作らない（確保は最初の 1 度だけ）。
 */
final class VkStack implements AutoCloseable {
    private static final int MAX_DEPTH = 32;

    private final Arena arena;
    private final MemorySegment memory;
    private final long base;
    private final long[] marks = new long[MAX_DEPTH];
    private int depth;
    private long top;

    VkStack(long bytes) {
        this.arena = Arena.ofShared();
        this.memory = arena.allocate(bytes, 16);
        this.base = memory.address();
    }

    /** 今の位置を覚える（対の {@link #close} で戻す）。 */
    VkStack push() {
        if (depth == MAX_DEPTH) throw new IllegalStateException("VkStack の入れ子が深すぎる");
        marks[depth++] = top;
        return this;
    }

    /** 対の {@link #push} の位置へ戻す。 */
    @Override
    public void close() {
        if (depth == 0) throw new IllegalStateException("push していない VkStack を戻した");
        top = marks[--depth];
    }

    /** {@code bytes} バイトを取り、領域の頭からの位置を返す（16 バイトに揃える）。 */
    private long take(long bytes) {
        long at = (top + 15) & ~15L;
        long end = at + Math.max(bytes, 1);
        if (end > memory.byteSize()) throw new IllegalStateException("VkStack があふれた: " + end + " > " + memory.byteSize());
        top = end;
        return at;
    }

    /** 値 1 つを置いた番地（描く命令ごとに呼ぶので、区間の物を作らない）。 */
    long longAt(long value) {
        long at = take(8);
        memory.set(JAVA_LONG, at, value);
        return base + at;
    }

    /** {@link #longAt} の int。 */
    long intAt(int value) {
        long at = take(4);
        memory.set(JAVA_INT, at, value);
        return base + at;
    }

    /** 0 で埋めた {@code bytes} バイト（16 バイトに揃える）。 */
    MemorySegment calloc(long bytes) {
        long at = take(bytes);
        MemorySegment s = memory.asSlice(at, Math.max(bytes, 1));
        s.fill((byte) 0);
        return s;
    }

    /** 構造体 {@code count} 個（1 個 {@code sizeof} バイト）の配列。 */
    MemorySegment calloc(long sizeof, int count) {
        return calloc(sizeof * count);
    }

    MemorySegment ints(int... values) {
        MemorySegment s = calloc(4L * values.length);
        for (int i = 0; i < values.length; i++) s.setAtIndex(JAVA_INT, i, values[i]);
        return s;
    }

    MemorySegment longs(long... values) {
        MemorySegment s = calloc(8L * values.length);
        for (int i = 0; i < values.length; i++) s.setAtIndex(JAVA_LONG, i, values[i]);
        return s;
    }

    MemorySegment floats(float... values) {
        MemorySegment s = calloc(4L * values.length);
        for (int i = 0; i < values.length; i++) s.setAtIndex(JAVA_FLOAT, i, values[i]);
        return s;
    }

    /** 0 で終わる UTF-8 の文字列。 */
    MemorySegment utf8(String text) {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        MemorySegment s = calloc(b.length + 1L);
        MemorySegment.copy(b, 0, s, JAVA_BYTE, 0, b.length);
        return s;
    }

    /** 領域を返す（デバイスを閉じるとき。以後使わない）。 */
    void free() {
        arena.close();
    }

    // ---- 構造体の欄へ書く・読む（欄の位置は VkStructs） ----

    static void putInt(MemorySegment s, long offset, int v) {
        s.set(JAVA_INT, offset, v);
    }

    static void putLong(MemorySegment s, long offset, long v) {
        s.set(JAVA_LONG, offset, v);
    }

    static void putFloat(MemorySegment s, long offset, float v) {
        s.set(JAVA_FLOAT, offset, v);
    }

    /** ポインタの欄に {@code target} の番地（null なら 0）を書く。 */
    static void putPtr(MemorySegment s, long offset, MemorySegment target) {
        s.set(JAVA_LONG, offset, target == null ? 0L : target.address());
    }

    static int getInt(MemorySegment s, long offset) {
        return s.get(JAVA_INT, offset);
    }

    static long getLong(MemorySegment s, long offset) {
        return s.get(JAVA_LONG, offset);
    }

    static float getFloat(MemorySegment s, long offset) {
        return s.get(JAVA_FLOAT, offset);
    }

    /** 構造体の中の固定長の文字の配列（0 で終わる）を読む。 */
    static String getString(MemorySegment s, long offset, long maxBytes) {
        return s.asSlice(offset, maxBytes).getString(0, StandardCharsets.UTF_8);
    }
}
