package io.github.bulixengine.core.l1_base.resource_access;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * {@code data:} の URI の唯一の復号の口（BX-263 ⑤・決定 BO）。復号は WHATWG Fetch の {@code data:} URL の処理に合わせ、上限は復号の前に
 * 数えて断る（巨大な本文でメモリを確保しない）。
 */
class DataUriTest {

    private static String b64(byte[] bytes) {
        return "data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(bytes);
    }

    @Test
    void base64MatchesTheJdkDecoderForEveryLength() {
        Random r = new Random(42);
        for (int len = 0; len < 64; len++) {
            byte[] bytes = new byte[len];
            r.nextBytes(bytes);
            assertArrayEquals(bytes, DataUri.decode(b64(bytes)), "長さ " + len);
            String unpadded = b64(bytes).replace("=", "");
            assertArrayEquals(bytes, DataUri.decode(unpadded), "末尾の = を省いた長さ " + len);
            String mime = "data:;base64," + Base64.getMimeEncoder(8, "\r\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(bytes);
            assertArrayEquals(bytes, DataUri.decode(mime), "改行で折った長さ " + len);
        }
    }

    @Test
    void malformedBase64IsRejectedLikeBrowsers() {
        assertNull(DataUri.decode("data:;base64,QQ=A"), "= の後ろに文字");
        assertNull(DataUri.decode("data:;base64,QUJ*"), "字母の外の文字");
        assertNull(DataUri.decode("data:;base64,QUJDR"), "4 で割って 1 余る長さ");
        assertNull(DataUri.decode("data:;base64,QQ==="), "= が 3 つ");
        assertNull(DataUri.decode("data:;base64,QUJD="), "長さが 4 の倍数でない = つき");
        assertNull(DataUri.decode("data:;base64QUJD"), ", が無い");
        assertNull(DataUri.decode("http://example.com/a.png"), "data: でない");
        assertNull(DataUri.decode(null));
    }

    @Test
    void headerVariantsSelectBase64() {
        assertArrayEquals("A".getBytes(StandardCharsets.US_ASCII), DataUri.decode("DATA:image/png;BASE64,QQ=="));
        assertArrayEquals("A".getBytes(StandardCharsets.US_ASCII), DataUri.decode("data:text/plain; base64 ,QQ=="), "; の後と末尾の空白");
        assertTrue(DataUri.isBase64("data:;base64,"));
        assertFalse(DataUri.isBase64("data:text/plain;charset=base64,QQ=="), "引数の値が base64 なだけ");
        assertFalse(DataUri.isBase64("data:base64,QQ=="), "; が無い");
        assertArrayEquals("QQ==".getBytes(StandardCharsets.US_ASCII), DataUri.decode("data:base64,QQ=="), "base64 でなければ本文のまま");
    }

    @Test
    void percentDecodingWorksOnUtf8BytesAndKeepsPlus() throws Exception {
        ByteArrayOutputStream want = new ByteArrayOutputStream();
        want.write("a b+c".getBytes(StandardCharsets.US_ASCII));
        want.write(new byte[] {(byte) 0xE3, (byte) 0x81, (byte) 0x82, (byte) 0xFF}); // %E3%81%82 と、UTF-8 として不正な %FF もそのまま 1 バイト
        want.write("あ😀%zz".getBytes(StandardCharsets.UTF_8));
        assertArrayEquals(want.toByteArray(), DataUri.decode("data:,a%20b+c%E3%81%82%ffあ😀%zz"));
        assertArrayEquals("?".getBytes(StandardCharsets.US_ASCII), DataUri.decode("data:,\uD800"), "対の無いサロゲート");
        assertArrayEquals(new byte[0], DataUri.decode("data:,"));
    }

    @Test
    void limitIsTheDecodedSize() {
        assertArrayEquals("ABC".getBytes(StandardCharsets.US_ASCII), DataUri.decode("data:;base64,QUJD", 3));
        assertNull(DataUri.decode("data:;base64,QUJD", 2));
        assertArrayEquals(new byte[] {(byte) 0xE3}, DataUri.decode("data:,%E3", 1), "百分率の符号は 1 バイト");
        assertNull(DataUri.decode("data:,あ", 2), "本文の文字は UTF-8 のバイト数");
    }

    /** 上限を越える本文は、復号した後の大きさの配列も本文の写しも作らずに断る。 */
    @Test
    void oversizedBodyIsRejectedWithoutAllocatingIt() {
        String huge = "data:;base64," + "A".repeat(16 * 1024 * 1024); // 復号すると 12 MiB
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long before = mx.getCurrentThreadAllocatedBytes();
        assertNull(DataUri.decode(huge, 1024 * 1024));
        long allocated = mx.getCurrentThreadAllocatedBytes() - before;
        assertTrue(allocated < 64 * 1024, "上限で断るのに " + allocated + " バイト確保した");
        assertEquals(12 * 1024 * 1024, DataUri.decode(huge).length, "既定の上限（20 MiB）の内なら復号する");
    }
}
