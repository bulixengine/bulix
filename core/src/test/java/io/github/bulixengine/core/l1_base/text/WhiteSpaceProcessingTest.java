package io.github.bulixengine.core.l1_base.text;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.text.text_types.WhiteSpace;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * {@link WhiteSpaceProcessing#normalize}（CSS Text 3 §4.1 の空白の処理のうち、行に組む前の段）: CR LF・CR は LF、改行を保たない値では改行の並びが
 * 空白 1 つ、空白を畳む値ではタブを空白にして空白とタブの並びを 1 つに畳む。改行しない空白（U+00A0）は畳まない。
 */
class WhiteSpaceProcessingTest {

    @Test
    void knownInputs() {
        Object[][] cases = {
                {WhiteSpace.NORMAL, "a  b", "a b"}, {WhiteSpace.NORMAL, "a\tb", "a b"}, {WhiteSpace.NORMAL, "a\n\nb", "a b"},
                {WhiteSpace.NORMAL, "a \n b", "a b"}, {WhiteSpace.NORMAL, "a\r\nb", "a b"}, {WhiteSpace.NORMAL, "a\u00a0 \u00a0b", "a\u00a0 \u00a0b"},
                {WhiteSpace.NOWRAP, " \t a \t ", " a "},
                {WhiteSpace.PRE, "a  \tb\r\nc\rd", "a  \tb\nc\nd"}, {WhiteSpace.PRE_WRAP, "a  \tb\r\n", "a  \tb\n"},
                {WhiteSpace.BREAK_SPACES, "a  b\r\n", "a  b\n"},
                {WhiteSpace.PRE_LINE, "a  b\nc\td\r\ne", "a b\nc d\ne"},
        };
        for (Object[] c : cases) {
            WhiteSpace ws = (WhiteSpace) c[0];
            assertEquals(c[2], WhiteSpaceProcessing.normalize((String) c[1], ws), ws + ": " + escape((String) c[1]));
        }
    }

    @Test
    void randomInputsFollowTheRules() {
        char[] alphabet = {' ', ' ', ' ', '\t', '\n', '\r', 'a', 'b', '日', '\u00a0'};
        Random rnd = new Random(11);
        for (int i = 0; i < 60_000; i++) {
            int len = rnd.nextInt(14);
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < len; k++) sb.append(alphabet[rnd.nextInt(alphabet.length)]);
            String s = sb.toString();
            for (WhiteSpace ws : WhiteSpace.values()) {
                String out = WhiteSpaceProcessing.normalize(s, ws);
                String at = ws + ": " + escape(s) + " -> " + escape(out);
                assertEquals(-1, out.indexOf('\r'), at);
                assertEquals(visible(s), visible(out), at); // 空白でない文字（U+00A0 を含む）は順も数も変えない
                if (!ws.preservesNewlines()) assertEquals(-1, out.indexOf('\n'), at);
                else assertEquals(s.replace("\r\n", "\n").chars().filter(ch -> ch == '\n' || ch == '\r').count(),
                        out.chars().filter(ch -> ch == '\n').count(), at);
                if (ws.collapses()) {
                    assertEquals(-1, out.indexOf('\t'), at);
                    assertFalse(out.contains("  "), at);
                } else {
                    assertEquals(s.replace("\r\n", "\n").replace('\r', '\n'), out, at); // 畳まない値は改行の正規化だけ
                }
            }
        }
    }

    /** 元の位置は、整えた文字列の各文字を元の文字列へ切れ目なく対応させる: まとめた空白は元の並びの全体、ほかの文字は 1 字（CR LF だけ 2 字）。 */
    @Test
    void sourcesCutTheOriginalIntoTheCharactersOfTheResult() {
        char[] alphabet = {' ', ' ', '\t', '\n', '\r', 'a', 'b', '\u00a0'};
        Random rnd = new Random(12);
        for (int i = 0; i < 40_000; i++) {
            StringBuilder sb = new StringBuilder();
            for (int k = rnd.nextInt(14); k > 0; k--) sb.append(alphabet[rnd.nextInt(alphabet.length)]);
            String s = sb.toString();
            for (WhiteSpace ws : WhiteSpace.values()) {
                String out = WhiteSpaceProcessing.normalize(s, ws), at = ws + ": " + escape(s) + " -> " + escape(out);
                int[] from = WhiteSpaceProcessing.sources(s, ws);
                if (from == null) {
                    assertEquals(s, out, at); // 書き換えない文字列は、同じ位置
                    continue;
                }
                assertEquals(out.length() + 1, from.length, at);
                assertEquals(0, from[0], at);
                assertEquals(s.length(), from[out.length()], at);
                for (int k = 0; k < out.length(); k++) {
                    String part = s.substring(from[k], from[k + 1]);
                    boolean same = switch (out.charAt(k)) {
                        case '\n' -> part.equals("\n") || part.equals("\r") || part.equals("\r\n");
                        case ' ' -> !part.isEmpty() && part.isBlank() && (ws.collapses() || part.equals(" ") || part.matches("[\r\n]+"));
                        default -> part.equals(out.substring(k, k + 1));
                    };
                    assertTrue(same, at + " の " + k + " 番目は " + escape(part));
                }
            }
        }
    }

    private static String visible(String s) {
        return s.replaceAll("[ \\t\\r\\n]", "");
    }

    private static String escape(String s) {
        return s.replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    @Test
    void unchangedStringsAreReturnedAsTheSameInstance() {
        String s = "hello world";
        assertSame(s, WhiteSpaceProcessing.normalize(s, WhiteSpace.NORMAL));
        assertEquals("", WhiteSpaceProcessing.normalize("", WhiteSpace.NORMAL));
        assertEquals("", WhiteSpaceProcessing.normalize(null, WhiteSpace.NORMAL));
    }

    @Test
    void allocatesOnlyTheResult() {
        String text = "line one\n    line two\n\t\tline three  ";
        long bytes = allocPerCall(() -> WhiteSpaceProcessing.normalize(text, WhiteSpace.NORMAL));
        long unchanged = allocPerCall(() -> WhiteSpaceProcessing.normalize("hello world", WhiteSpace.NORMAL));
        System.out.println("NORMALIZE alloc/call changed=" + bytes + " B unchanged=" + unchanged + " B");
        assertEquals(0, unchanged, "変えない文字列は確保しない");
        assertTrue(bytes <= 640, "1 回の確保の上限（2026-12-16 の実測 488 B）: " + bytes + " B");
    }

    private static long allocPerCall(Runnable r) {
        for (int i = 0; i < 20_000; i++) r.run();
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().threadId();
        long before = mx.getThreadAllocatedBytes(id);
        int n = 100_000;
        for (int i = 0; i < n; i++) r.run();
        return (mx.getThreadAllocatedBytes(id) - before) / n;
    }
}
