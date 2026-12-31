package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l1_base.kernel.style.KeywordMatch;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * キーワードの照合（{@link KeywordMatch#is}: 前後の空白を除き ASCII の大小文字を区別しない。新しい文字列を作らない）と、
 * CSS 全体のキーワード（CSS Cascade 5 §7.3）の読み取り。値ごとの読み取り（white-space など）は {@code StyleFactsTest} が見る。
 */
class KeywordMatchTest {
    private static final String[] WORDS = {"rtl", "RTL", " Rtl ", "ltr", "none", "NONE", "normal", "nowrap", "NoWrap", "pre", "PRE",
            "pre-wrap", "pre-line", "break-all", "KEEP-ALL", "keep-all", "horizontal-tb", " horizontal-tb", "Horizontal-tb",
            "vertical-rl", "", "  ", "\tpre\n", "pre ", "prex", "xpre", "auto"};

    @Test
    void isMatchesTrimEqualsIgnoreCase() {
        for (String v : WORDS) for (String k : WORDS) {
            if (!k.equals(k.toLowerCase(Locale.ROOT)) || !k.equals(k.trim())) continue;
            assertEquals(v.trim().equalsIgnoreCase(k), KeywordMatch.is(v, k), "'" + v + "' vs '" + k + "'");
        }
        assertFalse(KeywordMatch.is(null, "rtl"));
    }

    @Test
    void cssWideKeywords() {
        Object[][] cases = {
                {"inherit", ValueComputer.CssWideKeyword.INHERIT}, {"INHERIT", ValueComputer.CssWideKeyword.INHERIT},
                {" Initial ", ValueComputer.CssWideKeyword.INITIAL}, {"unset", ValueComputer.CssWideKeyword.UNSET},
                {"revert", ValueComputer.CssWideKeyword.REVERT}, {"REVERT-LAYER", ValueComputer.CssWideKeyword.REVERT_LAYER},
                {"revert-layer", ValueComputer.CssWideKeyword.REVERT_LAYER},
                {"revert-layers", null}, {"inheri", null}, {"", null}, {" ", null}, {"red", null}, {null, null},
        };
        for (Object[] c : cases) assertEquals(c[1], ValueComputer.CssWideKeyword.of((String) c[0]), String.valueOf(c[0]));
    }
}
