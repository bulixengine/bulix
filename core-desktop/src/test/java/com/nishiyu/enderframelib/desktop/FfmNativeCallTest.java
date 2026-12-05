package com.nishiyu.enderframelib.desktop;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FFM 版の {@link FfmNativeCall} を C の実行時ライブラリの関数で確かめる（M6i）: ライブラリと関数の引き方・形の文字ごとの引数と戻り値
 * （32 ビットの戻り値の符号の広げ方を含む）・確保が 0 で埋まること・位置を指した読み書き。OS のデコーダの通しの試験は
 * {@code FfmOsDecoderTest}・{@code FfmOsVideoSourceTest}。
 */
class FfmNativeCallTest {
    private final FfmNativeCall n = new FfmNativeCall();

    private long libc() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        long lib = n.open(windows ? "ucrtbase.dll" : "libc.so.6");
        assertNotEquals(0, lib, "C の実行時ライブラリが開ける");
        return lib;
    }

    @Test
    void librariesAndFunctionsAreFoundOrZero() {
        long lib = libc();
        assertEquals(lib, n.open(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows") ? "ucrtbase.dll" : "libc.so.6"),
                "同じ名前は同じ番号を使い回す");
        assertEquals(0, n.open("no-such-library-efl-test"), "無いライブラリは 0");
        assertNotEquals(0, n.find(lib, "strlen"));
        assertEquals(0, n.find(lib, "no_such_function_efl_test"), "無い関数は 0");
        assertEquals(0, n.find(12345, "strlen"), "開いていない番号は 0");
    }

    @Test
    void argumentsAndReturnValuesFollowTheSignature() {
        long lib = libc();
        long s = n.cString("héllo, 世界");
        try {
            assertEquals("héllo, 世界".getBytes(StandardCharsets.UTF_8).length, n.call(n.find(lib, "strlen"), "j:p", s), "p の引数と j の戻り値");
            assertEquals("héllo, 世界", n.readCString(s, 64));
            assertEquals("hé", n.readCString(s, 3), "max バイトで止める");
        } finally {
            n.free(s);
        }
        long minus = n.cString("-7");
        try {
            assertEquals(-7, n.call(n.find(lib, "atoi"), "i:p", minus), "i の戻り値は符号つきで広げる");
        } finally {
            n.free(minus);
        }
        assertEquals(5, n.call(n.find(lib, "abs"), "i:i", -5), "i の引数は下位 32 ビット");
        assertEquals(1L << 40, n.call(n.find(lib, "llabs"), "j:j", -(1L << 40)), "j の引数");
        assertThrows(IllegalArgumentException.class, () -> n.call(n.find(lib, "abs"), "i:ii", 1), "形と引数の数が違う");
        assertThrows(IllegalArgumentException.class, () -> n.call(n.find(lib, "abs"), "i:f", 1), "知らない形の文字");
        assertThrows(IllegalArgumentException.class, () -> n.call(0, "v:"), "位置 0 は呼ばない");
    }

    @Test
    void memoryIsZeroedAndAddressable() {
        long p = n.malloc(64);
        assertNotEquals(0, p);
        try {
            byte[] zero = new byte[64];
            byte[] got = new byte[64];
            n.read(p, got, 0, 64);
            assertArrayEquals(zero, got, "確保は 0 で埋まる");
            n.putInt(p + 1, 0x8000_0001); // 揃っていない位置も読み書きできる
            assertEquals(0x8000_0001, n.getInt(p + 1));
            n.putLong(p + 8, 0x0123_4567_89AB_CDEFL);
            assertEquals(0x0123_4567_89AB_CDEFL, n.getLong(p + 8));
            assertEquals(0x0123_4567_89AB_CDEFL, n.getAddress(p + 8));
            assertEquals((short) 0xCDEF, n.getShort(p + 8), "下位の 2 バイト（リトルエンディアン）");
            byte[] src = {1, 2, 3, 4, 5};
            n.write(p + 32, src, 1, 3);
            byte[] back = new byte[5];
            n.read(p + 31, back, 0, 5);
            assertArrayEquals(new byte[]{0, 2, 3, 4, 0}, back, "範囲だけを書く");
        } finally {
            n.free(p);
        }
        n.free(0); // 0 は何もしない
        assertThrows(IllegalArgumentException.class, () -> n.malloc(0));
    }
}
