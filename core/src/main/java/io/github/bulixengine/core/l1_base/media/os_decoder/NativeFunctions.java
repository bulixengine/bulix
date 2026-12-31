package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.platform.media.NativeCall;

/**
 * 復号器が使う OS の関数の番地を集める（BX-389）。1 つでも無ければ {@link #missing} がその名前になり、復号器は何も開かずに「この OS では
 * 解けない」と答える（0 番地を呼ばない）。ネイティブのメモリの確保も、失敗を 1 か所で投げる（0 番地へ書かない）。
 */
final class NativeFunctions {
    private final NativeCall n;
    private String missing;

    NativeFunctions(NativeCall n) {
        this.n = n;
    }

    /** {@code library} の関数 {@code name} の番地。 */
    long need(long library, String name) {
        long f = n.find(library, name);
        if (f == 0 && missing == null) missing = name;
        return f;
    }

    /** 無かった最初の関数（全てあれば null）。 */
    String missing() {
        return missing;
    }

    /** {@code bytes} バイトを確保する。 */
    static long alloc(NativeCall n, long bytes) {
        long p = n.malloc(bytes);
        if (p == 0) throw new OutOfMemoryError("native " + bytes);
        return p;
    }
}
