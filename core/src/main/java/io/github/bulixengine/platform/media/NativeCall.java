package io.github.bulixengine.platform.media;

import org.jetbrains.annotations.ApiStatus;

import java.nio.charset.StandardCharsets;

/**
 * OS の関数を呼ぶ口（計画書 §3.8 BX-216 ③。決定 CF）。OS のデコーダ（Windows の Media Foundation・Linux の GStreamer）の呼び方は
 * {@code :core} が Java 21 で 1 度だけ書き、この口だけを通す。実装は JNA 版（MOD。Minecraft が同梱する JNA）と FFM 版
 * （デスクトップのモジュール。Java 25）の 2 つで、{@code :core} は JNA も FFM も知らない。
 *
 * <p>位置（ポインタ）は {@code long} で表す（64 ビットの OS だけを扱う）。関数の形は 1 文字ずつの文字列 {@code "戻り:引数…"} で書く:
 * {@code v} 戻り値なし・{@code i} 32 ビットの整数・{@code j} 64 ビットの整数・{@code p} ポインタ。引数は全て {@code long} で渡し、
 * {@code i} は下位 32 ビットを使う。戻り値の {@code i} は符号つきで広げる。呼び戻し（コールバック）は使わない形で書く
 * （GStreamer は取り出しを問い合わせ、Media Foundation は同期の MFT を使う）。
 *
 * <p>実装はスレッド安全にする（復号のスレッドとシークを受けるスレッドが呼ぶ）。
 */
@ApiStatus.AvailableSince("2.0")
public interface NativeCall {

    /** ライブラリを開く（{@code mfplat.dll}・{@code libgstreamer-1.0.so.0} ほか）。無ければ 0。 */
    long open(String library);

    /** {@code library} の関数 {@code name} の位置。無ければ 0。 */
    long find(long library, String name);

    /** 位置 {@code function} の関数を形 {@code signature} で呼ぶ。 */
    long call(long function, String signature, long... args);

    /** {@code bytes} バイトを確保する（0 で埋める）。確保できなければ 0。 */
    long malloc(long bytes);

    void free(long address);

    int getInt(long address);

    long getLong(long address);

    void putInt(long address, int value);

    void putLong(long address, long value);

    /** {@code address} から {@code len} バイトを {@code dst[off…]} へ写す。 */
    void read(long address, byte[] dst, int off, int len);

    /** {@code src[off…]} の {@code len} バイトを {@code address} へ写す。 */
    void write(long address, byte[] src, int off, int len);

    /** 16 ビットの整数（この機械のバイト順）。 */
    default short getShort(long address) {
        byte[] b = new byte[2]; // getInt で読むと、確保した領域の終わりの 2 バイトを読むときに先まで読む
        read(address, b, 0, 2);
        return java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.nativeOrder()).getShort();
    }

    default long getAddress(long address) {
        return getLong(address);
    }

    /** NUL で終わる UTF-8 の文字列を確保して書く（{@link #free} で返す）。 */
    default long cString(String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        long p = malloc(b.length + 1L);
        if (p == 0) throw new OutOfMemoryError("native " + (b.length + 1));
        write(p, b, 0, b.length);
        return p;
    }

    /** NUL で終わる UTF-8 の文字列を読む（{@code max} バイトまで。終わりの先を読まないよう 1 バイトずつ）。0 は空の文字列。 */
    default String readCString(long address, int max) {
        if (address == 0) return "";
        byte[] b = new byte[64];
        byte[] one = new byte[1];
        int n = 0;
        for (; n < max; n++) {
            read(address + n, one, 0, 1);
            if (one[0] == 0) break;
            if (n == b.length) b = java.util.Arrays.copyOf(b, b.length * 2);
            b[n] = one[0];
        }
        return new String(b, 0, n, StandardCharsets.UTF_8);
    }
}
