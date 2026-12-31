package io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.zip.CRC32;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * BX-308 ③: Brotli（RFC 7932）の展開。資料（{@code core/src/test/resources/fonts/brotli}）は参照実装（Python の brotli 1.2）で縮めた列と元の列で、
 * 品質 0〜11・窓 10〜24・字の文脈の 4 つの型・静的な辞書・縮めないメタブロックを踏む。表の写しは RFC の CRC-32 で確かめる。
 */
class BrotliDecoderTest {
    private static final Path DIR = Path.of("core/src/test/resources/fonts/brotli");

    private static byte[] read(String name) throws IOException {
        return Files.readAllBytes(DIR.resolve(name));
    }

    private static byte[] decode(byte[] br, int size) {
        return BrotliDecoder.decode(br, 0, br.length, size);
    }

    @Test
    void decodesTheReferenceEncoderOutput() throws IOException {
        for (String name : new String[]{"english-q11", "english-q5-w10", "english-q9-w24", "japanese-q11", "noise-q1", "noise-q11",
                "signed-q11", "runs-q0", "runs-q11-w16", "empty", "one"}) {
            byte[] expected = read(name + ".bin");
            assertArrayEquals(expected, decode(read(name + ".br"), expected.length), name);
        }
    }

    /** 表の写しは RFC 7932 の CRC-32 と合う（§7.1 の Lut0〜2・付録 A の辞書・付録 B の変換）。 */
    @Test
    void tablesMatchTheRfcChecksums() {
        assertEquals(0x8e91efb7L, crc(BrotliDecoder.LUT0));
        assertEquals(0xd01a32f4L, crc(BrotliDecoder.LUT1));
        assertEquals(0x0dd7a0d6L, crc(BrotliDecoder.LUT2));
        byte[] t = BrotliDictionary.serializedTransforms();
        assertEquals(648, t.length);
        assertEquals(0x3d965f81L, crc(t));
        assertEquals(122_784, BrotliDictionary.SIZE);
    }

    /** 辞書の語の変換: 0 番の長さ 4 の語 "time" の変換 9（頭を大文字）・44（全部を大文字）・3（頭の 1 字を落とす）・73（前後に字）。 */
    @Test
    void dictionaryWordsAreTransformed() {
        assertEquals("time", word(4, 0));
        assertEquals("Time", word(4, 9 << 10));
        assertEquals("TIME", word(4, 44 << 10));
        assertEquals("ime", word(4, 3 << 10));
        assertEquals(" the time of the ", word(4, 73 << 10));
        assertEquals(-1, BrotliDictionary.write(new byte[64], 0, 4, 121 << 10), "変換の番号の外");
        assertEquals(-1, BrotliDictionary.write(new byte[64], 0, 3, 0), "長さ 3 の語は無い");
    }

    private static String word(int len, int id) {
        byte[] b = new byte[64];
        int n = BrotliDictionary.write(b, 0, len, id);
        return new String(b, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    @Test
    void sizeMismatchAndTruncationAreRejected() throws IOException {
        byte[] br = read("english-q11.br");
        int size = read("english-q11.bin").length;
        assertThrows(MalformedFontException.class, () -> decode(br, size - 1), "出力が長すぎる");
        assertThrows(MalformedFontException.class, () -> decode(br, size + 1), "出力が短すぎる");
        assertThrows(MalformedFontException.class, () -> BrotliDecoder.decode(br, 0, br.length / 2, size), "途中で切れた");
    }

    /** 壊れた列は {@link MalformedFontException} で断り、ほかの例外（配列の外など）を漏らさない。 */
    @Test
    void corruptedStreamsFailCleanly() throws IOException {
        Random r = new Random(7932);
        for (String name : new String[]{"english-q11", "runs-q11-w16", "signed-q11"}) {
            byte[] br = read(name + ".br");
            int size = read(name + ".bin").length;
            for (int i = 0; i < 300; i++) {
                byte[] bad = br.clone();
                for (int k = 0, n = 1 + r.nextInt(3); k < n; k++) bad[r.nextInt(bad.length)] ^= (byte) (1 << r.nextInt(8));
                try {
                    decode(bad, size);
                } catch (MalformedFontException expected) {
                    // 断ってよい
                }
            }
        }
    }

    private static long crc(byte[] b) {
        CRC32 c = new CRC32();
        c.update(b);
        return c.getValue();
    }
}
