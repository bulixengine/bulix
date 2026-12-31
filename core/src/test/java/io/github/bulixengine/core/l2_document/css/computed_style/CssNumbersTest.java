package io.github.bulixengine.core.l2_document.css.computed_style;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssNumbers;
import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 数を CSS の字句へ書き出す規則: 整数に近い値（差が 1e-4 未満）は整数、それ以外は小数 4 桁（{@code trimmed(v, 6)} は 6 桁）まで丸めて
 * 末尾の 0 と小数点を落とす。{@code px} は {@code -0} を書かない。期待値は手で確かめた表と、乱数の入力に対する規則そのもの（字句の形・読み戻した誤差）で見る。
 */
class CssNumbersTest {
    private static final Pattern PX = Pattern.compile("-?(0|[1-9]\\d*)(\\.\\d{0,3}[1-9])?px");

    @Test
    void pxWritesKnownValues() {
        Object[][] cases = {
                {0f, "0px"}, {1f, "1px"}, {-1f, "-1px"}, {0.5f, "0.5px"}, {-7.25f, "-7.25px"}, {12.34567f, "12.3457px"},
                {0.005f, "0.005px"}, {0.1f, "0.1px"}, {33.3333f, "33.3333px"}, {1234567.5f, "1234567.5px"},
                {100.00005f, "100px"}, // 整数との差が 1e-4 未満
                {1e-5f, "0px"}, {-1e-5f, "0px"}, // -0 は書かない
                {99999.9999f, "100000px"}, // float では 100000 そのもの
        };
        for (Object[] c : cases) assertEquals(c[1], CssNumbers.px((float) c[0]), "px(" + c[0] + ")");
    }

    @Test
    void pxFollowsTheRuleOnRandomValues() {
        Random r = new Random(42);
        for (int i = 0; i < 200_000; i++) {
            float f = (r.nextFloat() - 0.5f) * (float) Math.pow(10, r.nextInt(7) - 2);
            String s = CssNumbers.px(f);
            String at = "px(" + f + ") = " + s;
            assertTrue(PX.matcher(s).matches(), at);
            double back = Double.parseDouble(s.substring(0, s.length() - 2));
            if (Math.abs(f - Math.round(f)) < 1e-4f) assertEquals(Math.round(f), back, 0.0, at);
            else assertEquals(f, back, 5e-5 + Math.ulp(f), at);
        }
    }

    @Test
    void trimmedWritesFourAndSixDigits() {
        assertEquals("0.3333", CssNumbers.trimmed4(1.0 / 3));
        assertEquals("-2.5", CssNumbers.trimmed4(-2.5));
        assertEquals("0.0001", CssNumbers.trimmed4(0.00012));
        assertEquals("0.333333", CssNumbers.trimmed(1.0 / 3, 6));
        assertEquals("1.000001", CssNumbers.trimmed(1.0000012, 6));
        Random r = new Random(7);
        for (int i = 0; i < 200_000; i++) {
            double d = (r.nextDouble() - 0.5) * Math.pow(10, r.nextInt(8) - 3);
            if (d == Math.rint(d)) continue;
            checkTrimmed(d, CssNumbers.trimmed4(d), 4);
            checkTrimmed(d, CssNumbers.trimmed(d, 6), 6);
        }
    }

    private static void checkTrimmed(double d, String s, int digits) {
        String at = digits + " 桁(" + d + ") = " + s;
        if (s.equals("-0")) s = "0"; // 0 へ丸まる負の数は "-0"（呼び手が整数の道で 0 を書く。px は上の表で見る）
        int dot = s.indexOf('.');
        if (dot >= 0) {
            assertTrue(s.length() - dot - 1 <= digits, at);
            assertNotEquals('0', s.charAt(s.length() - 1), at);
            assertNotEquals('.', s.charAt(s.length() - 1), at);
        }
        assertEquals(d, Double.parseDouble(s), 0.5 * Math.pow(10, -digits) + Math.ulp(d), at);
    }

    @Test
    void valueComputerAndInterpolatorUseIt() {
        assertEquals("12.5px", ValueComputer.px(12.5f));
        assertEquals("3px", ValueComputer.px(3.00001f));
        assertEquals("-0.5px", ValueComputer.px(-0.5f));
    }

    @Test
    void colorFormatWritesTheShortestAlphaThatRoundTrips() {
        // CSS Color 4 §15.2: 小数 2 桁で同じ 8 ビットに戻るなら 2 桁、戻らなければ 3 桁（BX-317B。以前は a / 255 を 4 桁で 0.5098）
        assertEquals("rgba(1, 2, 3, 0.5)", ColorParser.format(0x80010203));
        assertEquals("rgba(1, 2, 3, 0.25)", ColorParser.format(0x40010203));
        assertEquals("rgba(1, 2, 3, 0.51)", ColorParser.format(0x82010203));
        for (int a = 1; a < 255; a++) {
            String s = CssNumbers.alpha8(a);
            assertEquals(a, (int) Math.round(Double.parseDouble(s) * 255), "alpha8(" + a + ") = " + s + " は同じ 8 ビットに戻る");
            assertTrue(s.length() <= 5, s);
        }
        Random r = new Random(5);
        for (int i = 0; i < 100_000; i++) {
            int argb = r.nextInt();
            if (r.nextInt(3) == 0) argb |= 0xFF000000;
            int a = argb >>> 24, rr = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
            String expected;
            if (a == 255) expected = String.format(Locale.ROOT, "#%02x%02x%02x", rr, g, b);
            else {
                expected = "rgba(" + rr + ", " + g + ", " + b + ", " + CssNumbers.alpha8(a) + ")";
            }
            assertEquals(expected, ColorParser.format(argb), Integer.toHexString(argb));
        }
    }
}
