package io.github.bulixengine.core.l1_base.text;

import io.github.bulixengine.core.l1_base.text.text_types.LineBreak;
import io.github.bulixengine.core.l1_base.text.text_types.WordBreak;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * UAX #14（Line Breaking Algorithm）の折り返し候補。期待値は規則（LB 番号）と Chrome（ICU）の挙動に合わせてある。
 *
 * 何が壊れていたか: 候補が空白・ハイフン・和文だけだったので、{@code /} の後ろや {@code —} の前後など
 * Chrome が折り返す位置で折り返せず、長い URL やパスがはみ出していた。
 */
public class LineBreakerTest {

    private static List<String> seg(String text) {
        return segments(text, WordBreak.NORMAL);
    }

    /** 折り返し候補（{@link LineBreaker#canBreakBefore}）で区切った断片。末尾の空白は直前の断片に付く（旧 {@code TextShaper.segments}）。 */
    static List<String> segments(String text, WordBreak wordBreak) {
        return segments(text, wordBreak, LineBreak.AUTO);
    }

    /** {@code line-break} の値 {@code lineBreak} での断片。 */
    static List<String> segments(String text, WordBreak wordBreak, LineBreak lineBreak) {
        List<String> out = new java.util.ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        int start = 0;
        for (int i = text.offsetByCodePoints(0, 1); i < text.length(); i = text.offsetByCodePoints(i, 1)) {
            if (LineBreaker.canBreakBefore(text, i, wordBreak, lineBreak)) {
                out.add(text.substring(start, i));
                start = i;
            }
        }
        out.add(text.substring(start));
        return out;
    }

    @Test
    void breaksAfterSpacesAndKeepsThemWithThePreviousWord() {
        assertEquals(List.of("hello ", "world"), seg("hello world"));
        assertEquals(List.of("a  ", "b"), seg("a  b"));
    }

    @Test
    void breaksAfterHyphenButNotBeforeNumbers() {
        assertEquals(List.of("two-", "viewers"), seg("two-viewers"));
        // LB25: HY × NU（マイナス・ハイフンで始まる数）
        assertEquals(List.of("a-1"), seg("a-1"));
    }

    @Test
    void breaksAfterSlashInPaths() {
        // LB13: × SY の後は LB31 で折り返せる。URL やパスはスラッシュの後で折り返す
        assertEquals(List.of("usr/", "local/", "bin"), seg("usr/local/bin"));
        // LB25: SY × NU（日付や分数）
        assertEquals(List.of("1/2"), seg("1/2"));
        assertEquals(List.of("2026/10/26"), seg("2026/10/26"));
    }

    @Test
    void doesNotBreakBeforeClosingPunctuationOrInsideNumbers() {
        assertEquals(List.of("Hello, ", "world!"), seg("Hello, world!"));
        assertEquals(List.of("3.14159"), seg("3.14159"));
        assertEquals(List.of("1,000,000"), seg("1,000,000"));
        // LB13: × EX / × IS
        assertEquals(List.of("what?!"), seg("what?!"));
    }

    @Test
    void currencyAndPercentStickToNumbers() {
        assertEquals(List.of("$100"), seg("$100"));
        assertEquals(List.of("50%"), seg("50%"));
        assertEquals(List.of("(50%)"), seg("(50%)"));
        assertEquals(List.of("up ", "to ", "$100 ", "off"), seg("up to $100 off"));
    }

    @Test
    void parenthesesAndQuotes() {
        // LB14: OP SP* ×
        assertEquals(List.of("( x)"), seg("( x)"));
        // LB30: AL × OP、CP × AL
        assertEquals(List.of("foo(bar)"), seg("foo(bar)"));
        // LB19: 引用符の前後では折り返さない。ただし空白の後ろは LB18 が先に折り返す
        assertEquals(List.of("say ", "\"hi\" ", "now"), seg("say \"hi\" now"));
        assertEquals(List.of("a\"b\"c"), seg("a\"b\"c"));
    }

    @Test
    void emDashBreaksOnBothSidesButNotBetweenTwo() {
        assertEquals(List.of("wait", "—", "what"), seg("wait—what"));
        // LB17: B2 SP* × B2（2 つ続いた間は折り返さない）
        assertEquals(List.of("wait", "——", "what"), seg("wait——what"));
    }

    @Test
    void noBreakSpaceAndWordJoinerGlue() {
        assertEquals(List.of("10 km"), seg("10 km"));
        assertEquals(List.of("a⁠b"), seg("a⁠b"));
        // ZWSP の後ろは折り返せる（LB8）
        assertEquals(List.of("ab​", "cd"), seg("ab​cd"));
    }

    @Test
    void combiningMarksStayWithTheirBase() {
        String text = "é́a";
        assertEquals(List.of(text), seg(text));
        // 絵文字の結合（ZWJ）の間では折り返さない
        String family = "👨‍👩‍👧";
        assertEquals(List.of(family), seg(family));
    }

    @Test
    void regionalIndicatorsBreakBetweenPairsOnly() {
        String flags = "🇯🇵🇺🇸"; // 🇯🇵🇺🇸
        assertEquals(List.of("🇯🇵", "🇺🇸"), seg(flags));
    }

    @Test
    void japaneseKinsoku() {
        // 行頭禁則: 句読点・閉じ括弧・小書きの仮名・長音は行頭に来ない
        for (String s : seg("あいう、えお。かき」くけ")) {
            assertFalse(s.startsWith("、") || s.startsWith("。") || s.startsWith("」"), s);
        }
        for (String s : seg("きゃっちゃー")) {
            assertFalse(s.startsWith("ゃ") || s.startsWith("っ") || s.startsWith("ー"), s);
        }
        // 行末禁則: 開き括弧は行末に来ない
        List<String> open = seg("あ「い」う");
        for (String s : open) assertFalse(s.endsWith("「"), open.toString());
        // 漢字・かなの間はどこでも折り返せる
        assertEquals(List.of("日", "本", "語"), seg("日本語"));
    }

    @Test
    void hangulBreaksBetweenSyllablesLikeIdeographs() {
        assertEquals(List.of("한", "국", "어"), seg("한국어"));
        assertEquals(List.of("한국어"), segments("한국어", WordBreak.KEEP_ALL));
    }

    @Test
    void keepAllKeepsCjkTogetherButStillBreaksAtSpaces() {
        assertEquals(List.of("日本語"), segments("日本語", WordBreak.KEEP_ALL));
        assertEquals(List.of("日本語 ", "text"), segments("日本語 text", WordBreak.KEEP_ALL));
        assertEquals(List.of("a-", "b"), segments("a-b", WordBreak.KEEP_ALL));
    }

    @Test
    void breakAllBreaksBetweenAnyLettersAndDigits() {
        assertEquals(List.of("a", "b", "c", "1", "2"), segments("abc12", WordBreak.BREAK_ALL));
        // 閉じ括弧や句読点の前、結合文字の前は break-all でも折り返さない
        assertEquals(List.of("a", "b)"), segments("ab)", WordBreak.BREAK_ALL));
        assertEquals(List.of("é", "a"), segments("éa", WordBreak.BREAK_ALL));
    }

    @Test
    void surrogatePairsAreNeverSplit() {
        String text = "𠮷𠮷"; // 𠮷𠮷
        for (String s : segments(text, WordBreak.NORMAL)) {
            assertTrue(s.codePointCount(0, s.length()) >= 1);
            assertFalse(Character.isLowSurrogate(s.charAt(0)), "代用対の後半から始まる断片がある");
        }
        assertEquals(2, seg(text).size());
    }

    @Test
    void segmentsAlwaysConcatenateBackToTheInput() {
        String[] samples = {
                "The quick (brown) fox—jumps/over \"the\" lazy dog, 3.14 or 1,000 at $5/50%.",
                "日本語とEnglishの混在、「括弧」と（全角）。",
                "path/to/file-name_v1.2.3.tar.gz https://example.com/a/b?c=d&e=f#g",
        };
        for (String sample : samples) {
            for (WordBreak wb : WordBreak.values()) {
                assertEquals(sample, String.join("", segments(sample, wb)), wb + ": " + sample);
            }
        }
    }

    /**
     * 和文の括弧と約物は手で並べた数十字の外も UAX #14 のクラスで扱う（BX-345。WPT css-text/i18n の line-break-opclns）。以前は表に無い括弧を
     * 英字として扱い、開き括弧の後ろ・閉じ括弧の手前で折り返した。期待値は LineBreak.txt のクラスと LB13・LB14・LB21 から決めた。
     */
    @Test
    void everyOpeningAndClosingPunctuationClassComesFromTheUnicodeTable() {
        // OP（LB14: 後ろで割らない）: 数学の山括弧・二重の丸括弧・縦書きの小さな括弧・半角の鉤括弧
        for (String op : List.of("\u27E8", "\u2985", "\uFE59", "\uFF62", "\u0F3A", "\u301D")) {
            assertEquals(List.of("中", "中", op + "文"), seg("中中" + op + "文"), "U+" + Integer.toHexString(op.codePointAt(0)));
        }
        // CL・NS・EX・IS（LB13・LB21: 手前で割らない）: 閉じの山括弧・半角の句点・中点・濁点・二重ハイフン・波ダッシュ・小さな句読点
        for (String cl : List.of("\u27E9", "\u2986", "\uFF61", "\uFF63", "\uFF64", "\uFF65", "\uFF9E", "\u30A0", "\u301C", "\uFE50",
                "\uFE56", "\u17D4", "\u0E5A")) {
            assertEquals(List.of("中", "中" + cl, "文"), seg("中中" + cl + "文"), "U+" + Integer.toHexString(cl.codePointAt(0)));
        }
    }

    /** LB30 は東アジア幅の狭い括弧だけ: 英字の直後の幅の広い開き括弧（U+FF08。U+2329 も）の手前は割れる。狭い括弧は英字に付く。 */
    @Test
    void wideBracketsAreExcludedFromTheAlphabeticParenthesisRule() {
        assertEquals(List.of("a(b)c"), seg("a(b)c"));
        assertEquals(List.of("a", "\uFF08b\uFF09", "c"), seg("a\uFF08b\uFF09c"));
        assertEquals(List.of("a", "\u2329b"), seg("a\u2329b"));
        assertEquals(List.of("a\uFD3Fb"), seg("a\uFD3Fb")); // U+FD3F は 2E80 より上でも幅が狭い
    }

    @Test
    void classesBeyondAsciiAreLookedUpInTheGeneratedTable() {
        assertEquals(LineBreaker.Cls.OP, LineBreakClasses.of(0x27E8));
        assertEquals(LineBreaker.Cls.CL, LineBreakClasses.of(0xFF61));
        assertEquals(LineBreaker.Cls.BA, LineBreakClasses.of(0x3000));
        assertEquals(LineBreaker.Cls.ID, LineBreakClasses.of(0x4E00));
        assertEquals(LineBreaker.Cls.ID, LineBreakClasses.of(0x2A6E0)); // 表に無い拡張の表意文字の領域は既定の ID
        assertEquals(LineBreaker.Cls.CJ, LineBreakClasses.of(0x3041));  // 小書きの仮名は line-break で決めるので CJ のまま
        assertEquals(LineBreaker.Cls.SA, LineBreakClasses.of(0x0E01));  // SA は畳まない（BX-345 ⑰）
        assertEquals(LineBreaker.Cls.CM, LineBreakClasses.of(0x0E34));  // SA の Mn は結合文字（LB1）
        assertEquals(LineBreaker.Cls.GL, LineBreakClasses.of(0x00A0));
        assertEquals(LineBreaker.Cls.AL, LineBreakClasses.of(0x10FFFF));
    }

    /**
     * 複雑な文脈の字（SA。タイ語・クメール語ほか）は辞書を持たない代わりに字のまとまりの間で割る（BX-345 ⑰。CSS Text 3 §5.1。以前は英字と
     * 同じで、WPT line-breaking-023〜027 の段落が 1 語のまま行からはみ出した）。結合文字は前の字から離さず、英字・数字との間は英字と同じ。
     */
    @Test
    void complexContextScriptsBreakBetweenClustersWithoutADictionary() {
        assertEquals(List.of("\u0E01", "\u0E01\u0E34", "\u0E02"), seg("\u0E01\u0E01\u0E34\u0E02")); // ก กิ ข（U+0E34 は Mn）
        assertEquals(List.of("\u0E01 ", "\u0E02"), seg("\u0E01 \u0E02"));
        assertEquals(List.of("a\u0E01"), seg("a\u0E01"));   // 英字との間は AL × AL
        assertEquals(List.of("1\u0E01"), seg("1\u0E01"));   // 数字との間も AL と同じ（LB23）
    }

    private static List<String> seg(String text, LineBreak lineBreak) {
        return segments(text, WordBreak.NORMAL, lineBreak);
    }

    /**
     * {@code line-break}（CSS Text 3 §5.3。BX-345）: 小書きの仮名と長音（CJ）・和文のハイフンの手前は auto と strict で割らず、normal と loose で
     * 割れる。踊り字・中点の約物・リーダーの間・幅の広い接尾と接頭の記号は loose だけが割る。以前はプロパティを読まず、いつも auto だった。
     */
    @Test
    void lineBreakStrictnessDecidesTheJapaneseRules() {
        for (LineBreak lb : List.of(LineBreak.AUTO, LineBreak.STRICT)) {
            assertEquals(List.of("文ぁ", "文"), seg("文ぁ文", lb), lb.name());
            assertEquals(List.of("文ー", "文"), seg("文ー文", lb), lb.name());
            assertEquals(List.of("文〜", "文"), seg("文〜文", lb), lb.name());
        }
        for (LineBreak lb : List.of(LineBreak.NORMAL, LineBreak.LOOSE)) {
            assertEquals(List.of("文", "ぁ", "文"), seg("文ぁ文", lb), lb.name());
            assertEquals(List.of("文", "ー", "文"), seg("文ー文", lb), lb.name());
            assertEquals(List.of("文", "〜", "文"), seg("文〜文", lb), lb.name());
            assertEquals(List.of("文", "゠", "文"), seg("文゠文", lb), lb.name());
        }
        // loose だけ: 踊り字・中黒・リーダーの間・幅の広い接尾（％）と接頭（＄）
        assertEquals(List.of("文々", "文"), seg("文々文", LineBreak.NORMAL));
        assertEquals(List.of("文", "々", "文"), seg("文々文", LineBreak.LOOSE));
        assertEquals(List.of("文・", "文"), seg("文・文", LineBreak.NORMAL));
        assertEquals(List.of("文", "・", "文"), seg("文・文", LineBreak.LOOSE));
        assertEquals(List.of("文……", "文"), seg("文……文", LineBreak.NORMAL));
        assertEquals(List.of("文…", "…", "文"), seg("文……文", LineBreak.LOOSE));
        assertEquals(List.of("文％", "文"), seg("文％文", LineBreak.NORMAL));
        assertEquals(List.of("文", "％", "文"), seg("文％文", LineBreak.LOOSE));
        assertEquals(List.of("＄1"), seg("＄1", LineBreak.NORMAL));
        assertEquals(List.of("＄", "1"), seg("＄1", LineBreak.LOOSE));
        // ハイフン ‐・– の手前は loose で ID の後ろだけ（WPT line-break-normal-hyphens・loose-hyphens）
        assertEquals(List.of("文‐", "文"), seg("文‐文", LineBreak.NORMAL));
        assertEquals(List.of("文", "–", "文"), seg("文–文", LineBreak.LOOSE));
        assertEquals(List.of("a‐", "b"), seg("a‐b", LineBreak.LOOSE));
        assertEquals(List.of("a", "‐", "b"), segments("a‐b", WordBreak.BREAK_ALL, LineBreak.LOOSE));
        assertEquals(List.of("a‐", "b"), segments("a‐b", WordBreak.BREAK_ALL, LineBreak.NORMAL));
    }

    /** {@code line-break: anywhere} は書記素のまとまりごとに割れ、GL・空白・{@code word-break: keep-all} も妨げない（結合文字は前の字に付く）。 */
    @Test
    void anywhereBreaksBetweenEveryGraphemeCluster() {
        assertEquals(List.of("a", "b", "-", "c"), seg("ab-c", LineBreak.ANYWHERE));
        assertEquals(List.of("a", "\u00A0", "b"), seg("a\u00A0b", LineBreak.ANYWHERE));
        assertEquals(List.of("a", " ", "b"), seg("a b", LineBreak.ANYWHERE));
        assertEquals(List.of("e\u0301", "x"), seg("e\u0301x", LineBreak.ANYWHERE));
        assertEquals(List.of("日", "本"), segments("日本", WordBreak.KEEP_ALL, LineBreak.ANYWHERE));
    }
}
