package io.github.bulixengine.core.l1_base.text;

import io.github.bulixengine.core.l1_base.text.text_types.LineBreak;
import io.github.bulixengine.core.l1_base.text.text_types.WordBreak;

/**
 * 折り返しの候補（Unicode Standard Annex #14 の Line Breaking Algorithm）。
 *
 * 文字を行分割クラスに分け、LB7〜LB31 の規則で「この 2 文字の間で折り返してよいか」を決める。
 * 以前は空白・ハイフン・和文だけを候補にしていたので、{@code /} や {@code —}、{@code (} の手前など
 * Chrome が折り返す位置で折り返せなかった。クラスは ASCII をこのクラスの表、それより上を Unicode の全表
 * {@link LineBreakClasses}（LineBreak.txt から生成。BX-345）で引く。
 *
 * 実装した規則: LB7 / 8 / 8a / 9（結合文字）/ 11〜19 / 21 / 23〜25 / 28〜30a / 31。
 * タイ語・ラオ語・クメール語・ビルマ語などの複雑な文脈の字（LB1 の SA）は辞書による分かち書きを持たない代わりに、SA の字どうしの間
 * （結合文字の手前を除く）を機会にする（CSS Text 3 §5.1 の「解析できないなら何らかの代わりの割り方」。以前は英字と同じに扱い、
 * 長い段落が行からはみ出した。BX-345 ⑰）。他のクラスとの間は英字（AL）として扱う。
 * LIMITATION: ハングルの音節の連結（LB26 / 27）は持たない（字母は英字と同じ扱いで語の内側では折り返さない）。
 *
 * {@code word-break: keep-all} では表意文字・仮名・ハングルを英字として扱い、語の内側で折り返さない。
 *
 * {@code line-break}（{@link LineBreak}。CSS Text 3 §5.3）は小書きの仮名・長音（CJ）を {@code auto}・{@code strict} で NS、{@code normal}・
 * {@code loose} で ID にし、{@code normal}・{@code loose} は和文のハイフン（〜・゠）、{@code loose} は踊り字・中点の約物・リーダーの間・
 * 幅の広い接尾と接頭の記号と、ID の後ろのハイフン（‐・–）でも割れる。{@code anywhere} は書記素のまとまりの間ならどこでも割れる（GL・WJ・{@code word-break} も無視する）。
 * LIMITATION: 仕様が「和文・中文なら」とする規則も、内容の言語を見ずに当てる。
 */
public final class LineBreaker {

    /** 行分割クラス（UAX #14 Table 1 のうち、使い分けるもの）。 */
    enum Cls {
        AL, ID, SP, ZW, WJ, GL, BA, HY, B2, SY, IS, NU, PR, PO, OP, CL, CP, QU, EX, NS, CM, RI,
        /** 複雑な文脈の字（タイ語ほか。Mn・Mc は CM）。SA どうしの間で割れ、他のクラスとの間は AL と同じ。 */
        SA,
        /** 小書きの仮名・長音（{@code line-break} で NS か ID に決まる。{@link #classify} は返さない）。 */
        CJ,
        /** リーダー（{@code ‥}・{@code …} ほか。手前で割らない。{@code loose} では IN どうしの間で割れる）。 */
        IN
    }

    private LineBreaker() {}

    /** {@code index} の手前で折り返してよいか（{@code 0 < index < text.length()}、コードポイントの境目）。 */
    public static boolean canBreakBefore(String text, int index, WordBreak wordBreak, LineBreak lineBreak) {
        int cur = text.codePointAt(index);
        int prev = text.codePointBefore(index);
        if (cur == '\n') return false;
        if (lineBreak == LineBreak.ANYWHERE) return !continuesCluster(prev, cur);

        Cls curCls = classify(cur, wordBreak, lineBreak);
        Cls prevCls = classify(prev, wordBreak, lineBreak);
        // loose: リーダー（IN）どうしの間と、ID（break-all で ID にした字を含む）の後ろのハイフン ‐・– の手前で割れる（CSS Text 3 §5.3）
        if (lineBreak == LineBreak.LOOSE && (curCls == Cls.IN && prevCls == Cls.IN
                || (cur == 0x2010 || cur == 0x2013) && prevCls == Cls.ID)) return true;
        // 語の内側（英字どうし）が圧倒的に多い。LB28 より前の規則で true を返すものは無いので先に答える
        if (prevCls == Cls.AL && curCls == Cls.AL) return false;

        // LB7: 空白と ZW の手前では折り返さない。LB9 / LB8a: 結合文字と ZWJ の手前も
        if (curCls == Cls.SP || curCls == Cls.ZW) return false;
        if (curCls == Cls.CM || prev == 0x200D) return false;

        // 空白・結合文字を飛ばした「実質の直前の文字」（LB8 / 14 / 15 / 16 / 17 の SP* 部分）
        int spaceCount = 0;
        Cls base;
        int scan = index;
        while (true) {
            if (scan <= 0) {
                // 文字の頭（sot）まで空白だけ: LB2 が止めるのは頭そのものだけで、空白の後ろは LB18 で割れる（保った空白の文字の頭。
                // BX-345 ⑬。以前は割らず、pre-wrap の "   X" が 1 語になってはみ出した）。結合文字だけなら割らない
                if (spaceCount == 0) return false;
                base = null;
                break;
            }
            int c = text.codePointBefore(scan);
            Cls k = classify(c, wordBreak, lineBreak);
            int start = scan - Character.charCount(c);
            if (k == Cls.SP) {
                spaceCount++;
                scan = start;
                continue;
            }
            if (k == Cls.CM && start > 0) {
                // 結合文字は直前の文字のクラスを引き継ぐ（LB9）
                scan = start;
                continue;
            }
            base = k;
            break;
        }

        // LB9: 結合文字は直前の文字と同じクラスとして扱う
        if (prevCls == Cls.CM && spaceCount == 0) prevCls = base;
        // SA の代わりの割り方（辞書を持たない）: SA の字のまとまりの間で割れる。他の規則では AL
        if (prevCls == Cls.SA && curCls == Cls.SA) return true;
        if (prevCls == Cls.SA) prevCls = Cls.AL;
        if (curCls == Cls.SA) curCls = Cls.AL;

        // LB8: ZW SP* ÷
        if (base == Cls.ZW) return true;
        // LB11: WJ の前後
        if (curCls == Cls.WJ || base == Cls.WJ) return false;
        // LB12: GL の後。LB12a: GL の前（空白・BA・HY の後を除く）
        if (spaceCount == 0 && prevCls == Cls.GL) return false;
        if (curCls == Cls.GL) return spaceCount > 0 || prevCls == Cls.BA || prevCls == Cls.HY;
        // LB13: CL / CP / EX / IS / SY の手前
        if (curCls == Cls.CL || curCls == Cls.CP || curCls == Cls.EX || curCls == Cls.IS || curCls == Cls.SY) return false;
        // LB14: OP SP* ×
        if (base == Cls.OP) return false;
        // LB15: QU SP* × OP
        if (base == Cls.QU && curCls == Cls.OP) return false;
        // LB16: (CL | CP) SP* × NS
        if ((base == Cls.CL || base == Cls.CP) && curCls == Cls.NS) return false;
        // LB17: B2 SP* × B2
        if (base == Cls.B2 && curCls == Cls.B2) return false;
        // LB18: SP ÷
        if (spaceCount > 0) return true;
        // LB19: QU の前後
        if (curCls == Cls.QU || prevCls == Cls.QU) return false;
        // LB21: BA / HY / NS の手前。LB22: IN の手前
        if (curCls == Cls.BA || curCls == Cls.HY || curCls == Cls.NS || curCls == Cls.IN) return false;

        // LB23: AL × NU、NU × AL
        if (prevCls == Cls.AL && curCls == Cls.NU) return false;
        if (prevCls == Cls.NU && curCls == Cls.AL) return false;
        // LB23a: PR × ID、ID × PO
        if (prevCls == Cls.PR && curCls == Cls.ID) return false;
        if (prevCls == Cls.ID && curCls == Cls.PO) return false;
        // LB24: (PR | PO) × AL、AL × (PR | PO)
        if ((prevCls == Cls.PR || prevCls == Cls.PO) && curCls == Cls.AL) return false;
        if (prevCls == Cls.AL && (curCls == Cls.PR || curCls == Cls.PO)) return false;
        // LB25: 数と通貨・パーセントなど
        if ((prevCls == Cls.CL || prevCls == Cls.CP || prevCls == Cls.NU) && (curCls == Cls.PO || curCls == Cls.PR)) return false;
        if ((prevCls == Cls.PO || prevCls == Cls.PR) && (curCls == Cls.OP || curCls == Cls.NU)) return false;
        if ((prevCls == Cls.HY || prevCls == Cls.IS || prevCls == Cls.NU || prevCls == Cls.SY) && curCls == Cls.NU) return false;
        // LB28: AL × AL。LB29: IS × AL
        if (prevCls == Cls.AL && curCls == Cls.AL) return false;
        if (prevCls == Cls.IS && curCls == Cls.AL) return false;
        // LB30: (AL | NU) × OP、CP × (AL | NU)
        if ((prevCls == Cls.AL || prevCls == Cls.NU) && curCls == Cls.OP && !eastAsianWide(cur)) return false;
        if (prevCls == Cls.CP && (curCls == Cls.AL || curCls == Cls.NU) && !eastAsianWide(prev)) return false;
        // LB30a: 地域指示記号は 2 つで 1 組
        if (prevCls == Cls.RI && curCls == Cls.RI) return riCountBefore(text, index) % 2 == 0;

        // LB31: それ以外は折り返してよい（break-all はここに来る語の内側も含めて折り返せる）
        return true;
    }

    /**
     * 開き・閉じ括弧（OP・CP）の東アジア幅が F・W・H か（LB30 は幅の広い括弧を除く）。Unicode 15.0 の EastAsianWidth.txt で
     * OP・CP のうち幅の広いものは U+2329 と U+2E80〜U+FFFF（U+FD3F を除く）で、補助面の OP・CP は全て狭い。
     */
    private static boolean eastAsianWide(int cp) {
        return cp == 0x2329 || (cp >= 0x2E80 && cp <= 0xFFFF && cp != 0xFD3F);
    }

    private static int riCountBefore(String text, int index) {
        int n = 0;
        int i = index;
        while (i > 0) {
            int c = text.codePointBefore(i);
            if (!isRegionalIndicator(c)) break;
            n++;
            i -= Character.charCount(c);
        }
        return n;
    }

    private static boolean isRegionalIndicator(int cp) {
        return cp >= 0x1F1E6 && cp <= 0x1F1FF;
    }

    /**
     * {@code line-break: anywhere} で {@code cur} が {@code prev} と同じ書記素のまとまりか（結合文字・ZWJ・異体字の選択子。ZWJ の後ろは
     * 絵文字だけが続く〔UAX #29 GB11〕。{@code X&zwj;X} の ZWJ の後ろは割れる。BX-345 ⑰）。
     */
    private static boolean continuesCluster(int prev, int cur) {
        if (prev == 0x200D) return Character.isExtendedPictographic(cur);
        return Character.isLowSurrogate((char) cur) || Graphemes.continuesCluster(cur);
    }

    static Cls classify(int cp, WordBreak wordBreak, LineBreak lineBreak) {
        Cls cls = classifyBase(cp, wordBreak == WordBreak.KEEP_ALL);
        if (cls == Cls.CJ) cls = lineBreak == LineBreak.NORMAL || lineBreak == LineBreak.LOOSE ? Cls.ID : Cls.NS;
        if (lineBreak == LineBreak.NORMAL || lineBreak == LineBreak.LOOSE) {
            // 和文のハイフン（〜・゠）の手前で割れる（CSS Text 3 §5.3。strict と auto は割らない）
            if (cp == 0x301C || cp == 0x30A0) return Cls.ID;
            if (lineBreak == LineBreak.LOOSE && looseBreaksAround(cp)) return Cls.ID;
        }
        // break-all: 英字・数字も表意文字と同じく、どの 2 字の間でも折り返してよい
        if (wordBreak == WordBreak.BREAK_ALL && (cls == Cls.AL || cls == Cls.NU)) return Cls.ID;
        return cls;
    }

    /**
     * {@code line-break: loose} が前後で割れる文字（CSS Text 3 §5.3）: 踊り字、中点の約物、東アジア幅が F・W・A の接尾（PO）と接頭（PR）の記号
     * （Unicode 15.0 の LineBreak.txt と EastAsianWidth.txt から数えた）。
     */
    private static boolean looseBreaksAround(int cp) {
        return switch (cp) {
            case 0x3005, 0x303B, 0x309D, 0x309E, 0x30FD, 0x30FE,                                   // 踊り字
                 0x30FB, 0xFF1A, 0xFF1B, 0xFF65, 0x203C, 0x2047, 0x2048, 0x2049, 0xFF01, 0xFF1F,   // 中点の約物
                 0x00B0, 0x2030, 0x2032, 0x2033, 0x2035, 0x2103, 0x2109, 0xFE6A, 0xFF05, 0xFFE0,   // 接尾（PO）
                 0x00A4, 0x00B1, 0x20AC, 0x2116, 0xFE69, 0xFF04, 0xFFE1, 0xFFE5, 0xFFE6 -> true;  // 接頭（PR）
            default -> false;
        };
    }

    private static Cls classifyBase(int cp, boolean keepAll) {
        if (cp < 0x80) return ASCII[cp];
        Cls cls = LineBreakClasses.of(cp);
        if (keepAll) {
            // keep-all: 表意文字・仮名・ハングルは語の文字（AL）。小書きの仮名・長音・踊り字も NS のままだと「ょ|う」の間で割れる（約物の・：は NS のまま）
            if (cls == Cls.ID && isIdeographic(cp)) return Cls.AL;
            if ((cls == Cls.NS || cls == Cls.CJ) && Character.isLetter(cp) && isIdeographic(cp)) return Cls.AL;
        }
        return cls;
    }

    private static final Cls[] ASCII = new Cls[128];

    static {
        for (int cp = 0; cp < 128; cp++) ASCII[cp] = ascii(cp);
    }

    private static Cls ascii(int cp) {
        switch (cp) {
            case ' ', '\t', '\n', '\r' -> { return Cls.SP; }
            case '-' -> { return Cls.HY; }
            case '/' -> { return Cls.SY; }
            case ',', '.', ':', ';' -> { return Cls.IS; }
            case '!', '?' -> { return Cls.EX; }
            case '(', '[', '{' -> { return Cls.OP; }
            case ')', ']' -> { return Cls.CP; }
            case '}' -> { return Cls.CL; }
            case '"', '\'' -> { return Cls.QU; }
            case '$', '+', '\\' -> { return Cls.PR; }
            case '%' -> { return Cls.PO; }
            case '|' -> { return Cls.BA; }
            default -> {
                if (cp >= '0' && cp <= '9') return Cls.NU;
                if (cp < 0x20 || cp == 0x7F) return Cls.CM;
                return Cls.AL;
            }
        }
    }

    /** 表意文字・仮名・ハングル・全角記号。語の内側でも分割できる文字。 */
    static boolean isIdeographic(int cp) {
        return (cp >= 0x3000 && cp <= 0x30FF)     // CJK 記号・ひらがな・カタカナ
                || (cp >= 0x3100 && cp <= 0x312F) // 注音
                || (cp >= 0x3130 && cp <= 0x318F) // ハングル互換字母
                || (cp >= 0x31F0 && cp <= 0x31FF) // カタカナ拡張
                || (cp >= 0x3200 && cp <= 0x4DBF) // 囲み文字・CJK 部首・拡張 A
                || (cp >= 0x4E00 && cp <= 0x9FFF) // CJK 統合漢字
                || (cp >= 0xA960 && cp <= 0xA97F)
                || (cp >= 0xAC00 && cp <= 0xD7AF) // ハングル音節
                || (cp >= 0xF900 && cp <= 0xFAFF)
                || (cp >= 0xFE30 && cp <= 0xFE4F)
                || (cp >= 0xFF00 && cp <= 0xFF60) // 全角英数・記号
                || (cp >= 0xFFE0 && cp <= 0xFFE6)
                || (cp >= 0x20000 && cp <= 0x3FFFD);
    }
}
