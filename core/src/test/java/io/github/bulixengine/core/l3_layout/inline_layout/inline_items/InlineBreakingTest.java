package io.github.bulixengine.core.l3_layout.inline_layout.inline_items;

import io.github.bulixengine.core.l1_base.text.Graphemes;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l1_base.text.text_types.ZeroWidth;
import io.github.bulixengine.core.l3_layout.FormattingEngines;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineItemsBuilder;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineTextTest;
import io.github.bulixengine.core.l3_layout.inline_layout.TextRun;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-308 ②: IFC の項目の列（{@link InlineItems}）・書記素クラスタ・{@code overflow-wrap}・{@code hyphens}・{@code ch} の書体の指標・揃えの部分木
 * （{@code vertical-align: top | bottom}）。前の版は {@code overflow-wrap} と {@code hyphens} を行の組みに渡さず（語がはみ出し、{@code &shy;} は
 * いつも割れてハイフンを描かず、描画は {@code &shy;} の字形を描いた）、{@code ch} は書体を渡さないホストでいつも 0.5em、top / bottom の要素の中の
 * 項目は 1 つずつ行の上端・下端へ寄せていた。
 *
 * <p>書体は代替のビットマップ書体（{@code FontResolver.FALLBACK}。字ごとの幅を書体から測り、期待値は {@code ch} の倍数で書く）。</p>
 */
public class InlineBreakingTest {
    private static SpikeView view(String body) {
        return new SpikeView("<html><body style='margin:0;font:20px/1 monospace'>" + body + "</body></html>", 800, 600);
    }

    private static LayoutFragment frag(SpikeView v, String id) {
        LayoutFragment f = InlineTextTest.frag(v.frame(), id);
        assertNotNull(f, id);
        return f;
    }

    /** 行ごとの、片を左から描く順でつないだ文字列（ハイフンを含む。{@code &shy;} は除く）。 */
    public static List<String> lines(LayoutFragment p) {
        List<String> out = new ArrayList<>();
        for (LineFragment l : p.lines) {
            StringBuilder sb = new StringBuilder();
            LinePiece[] ps = l.pieces();
            for (int i = 0; i < ps.length; i++) sb.append(l.visual(i, ps[i].string()));
            out.add(sb.toString().replace("\u00AD", ""));
        }
        return out;
    }

    // ---- 項目の列 ----

    /** 項目の列は文書の順に、開始・終了の対・原子・改行・流れの外の箱・割る箱を平らに並べ、display: contents は項目を作らない。 */
    @Test
    void itemsFlattenTheInlineContentOnce() {
        SpikeView v = view("<div id=p>a<span>b<em>c</em></span><span style='display:contents'>d</span><br>"
                + "<i style='display:inline-block'>e</i><b style='position:absolute'>f</b><wbr></div>");
        LayoutFragment p = frag(v, "p");
        InlineItems items = InlineItemsBuilder.build(p.box.flow.toList(), p.box.style.facts.whiteSpace);
        byte[] kinds = new byte[items.size];
        for (int i = 0; i < items.size; i++) kinds[i] = items.kind(i);
        assertArrayEquals(new byte[]{InlineItems.TEXT, InlineItems.OPEN, InlineItems.TEXT, InlineItems.OPEN, InlineItems.TEXT,
                InlineItems.CLOSE, InlineItems.CLOSE, InlineItems.TEXT, InlineItems.BREAK, InlineItems.ATOM, InlineItems.OOF,
                InlineItems.WBR}, kinds, Arrays.toString(kinds));
        assertEquals(2, items.closingAfter(4), "c の後ろで em と span が続けて閉じる");
        assertEquals(items.size, items.segmentEnd(0), "割る箱が無ければ区間は 1 つ");
    }

    /** インラインの中のブロックで割った区間の頭では、ブロックを囲むインライン要素が開いたまま（続きとして開く）。 */
    @Test
    void segmentsAfterABlockReopenTheEnclosingInlines() {
        SpikeView v = view("<div id=p><span id=s>a<b>b<div>blk</div>c</b>d</span>e</div>");
        LayoutFragment p = frag(v, "p");
        InlineItems items = InlineItemsBuilder.build(p.box.flow.toList(), p.box.style.facts.whiteSpace);
        int from = items.segmentStart(1);
        assertEquals(InlineItems.SPLIT, items.kind(from - 1));
        int[] open = items.openIn(1);
        assertEquals(2, open.length, "span と b が開いたまま");
        assertEquals("span", items.box(open[0]).node.tag);
        assertEquals("b", items.box(open[1]).node.tag);
        assertEquals(items.size, items.segmentEnd(1));
    }

    // ---- 書記素クラスタ ----

    @Test
    void graphemeBoundariesKeepClustersWhole() {
        String s = "e\u0301x👍🏽y🇯🇵";
        // e+結合アクセント / x / 👍+肌の色 / y / 国旗（地域指示子の対）
        assertArrayEquals(new int[]{2, 3, 7, 8, 12}, Graphemes.boundaries(s, 0, s.length()));
        assertEquals(2, Graphemes.next(s, 0, s.length()));
        assertEquals(7, Graphemes.next(s, 3, s.length()));
        assertArrayEquals(new int[]{1, 2, 3}, Graphemes.boundaries("abc", 0, 3));
    }

    // ---- overflow-wrap ----

    /** overflow-wrap: anywhere / break-word は入らない語を書記素クラスタの境目で割る。normal ははみ出す。 */
    @Test
    void overflowWrapBreaksAnUnbreakableWord() {
        SpikeView v = view("<div id=n style='width:4ch'>abcdefghij</div><div id=a style='width:4ch;overflow-wrap:anywhere'>abcdefghij</div>"
                + "<div id=b style='width:4ch;overflow-wrap:break-word'>ab abcdefghij</div>"
                + "<div id=w style='width:4ch;word-break:break-word'>abcdefghij</div>");
        assertEquals(List.of("abcdefghij"), lines(frag(v, "n")));
        assertEquals(List.of("abcd", "efgh", "ij"), lines(frag(v, "a")));
        assertEquals(List.of("ab", "abcd", "efgh", "ij"), lines(frag(v, "b")), "前に機会があれば先にそこで割る");
        assertEquals(List.of("abcd", "efgh", "ij"), lines(frag(v, "w")), "word-break: break-word は overflow-wrap: anywhere");
    }

    /**
     * 割れない語の各行は、入る最も長い頭（書記素クラスタの境目まで）になる（BX-369）: 長さ・幅・端の余白・字の幅の差・字間を無作為に組み、行の
     * 中身が幅に入ることと、次のクラスタまで足すと入らないことを確かめる。字の並びは割った後もつながる。
     */
    @Test
    void everyLineOfALongWordTakesAsMuchAsFits() {
        LayoutSession s = FormattingEngines.session(FontResolver.FALLBACK);
        String[] units = {"a", "i", "W", "m", ".", "e\u0301", "n\u0303\u0301", "Q", "l"};
        for (int seed = 0; seed < 200; seed++) {
            java.util.Random r = new java.util.Random(seed);
            StringBuilder w = new StringBuilder();
            for (int i = 1 + r.nextInt(300); i > 0; i--) w.append(units[r.nextInt(units.length)]);
            int width = r.nextInt(5) == 0 ? 3 : 20 + r.nextInt(400), pad = r.nextInt(3) * 7;
            String before = r.nextInt(3) == 0 ? "ab " : "";
            LayoutFragment p = frag(view("<div id=p style='width:" + width + "px;overflow-wrap:anywhere;letter-spacing:" + r.nextInt(3) + "px'>" + before
                    + "<span style='padding-right:" + pad + "px'>" + w + "</span></div>"), "p");
            StringBuilder all = new StringBuilder();
            LinePiece last = null;
            for (int k = 0; k < p.lines.length; k++) {
                for (LinePiece piece : p.lines[k].pieces()) {
                    if (piece.text().text.length() != w.length()) continue; // 語の前の文字
                    all.append(piece.string());
                    last = piece;
                }
                if (last == null || k + 1 == p.lines.length) continue;
                TextRun.Metrics m = TextRun.Metrics.of(last.text(), last.text().style, null, -1, s);
                int next = Graphemes.next(w.toString(), last.end(), w.length());
                boolean one = Graphemes.next(w.toString(), last.start(), w.length()) == last.end();
                String what = "種 " + seed + " の行 " + k + "（幅 " + width + "）";
                assertTrue(one || last.x() + m.advance(last.start(), last.end()) <= width + 0.1f, what + " がはみ出す");
                assertTrue(last.x() + m.advance(last.start(), next) + (next == w.length() ? pad : 0) > width - 0.1f, what + " に次の字が入る");
            }
            assertEquals(w.toString(), all.toString(), "種 " + seed);
        }
    }

    /** 語の中で割っても、サロゲートの対・結合文字は割らない。 */
    @Test
    void overflowWrapDoesNotSplitAGraphemeCluster() {
        SpikeView v = view("<div id=p style='width:1ch;overflow-wrap:anywhere'>e\u0301e\u0301</div>");
        List<String> l = lines(frag(v, "p"));
        for (String s : l) assertFalse(s.startsWith("\u0301"), "結合文字が行の頭に来た: " + l);
    }

    /** anywhere は割れる所を min-content に数え（最も広いクラスタ）、break-word は数えない（CSS Text 3 §5.5）。 */
    @Test
    void overflowWrapAnywhereShrinksMinContent() {
        SpikeView v = view("<span id=n style='display:inline-block;width:min-content'>abcdef</span><br>"
                + "<span id=a style='display:inline-block;width:min-content;overflow-wrap:anywhere'>abcdef</span><br>"
                + "<span id=b style='display:inline-block;width:min-content;overflow-wrap:break-word'>abcdef</span>");
        float n = frag(v, "n").width, a = frag(v, "a").width, b = frag(v, "b").width;
        assertEquals(n, b, 0.01f);
        assertEquals(n / 6, a, 0.5f);
    }

    // ---- hyphens ----

    /** 参照の span（inline-block）の幅。 */
    private static float width(String text) {
        return frag(view("<span id=r style='display:inline-block'>" + text + "</span>"), "r").width;
    }

    /** hyphens: manual は &shy; の後ろで割り、行の末にハイフン（既定は U+2010 か U+002D）を描く。割らない &shy; は描かない。 */
    @Test
    void manualHyphensBreakAtSoftHyphensAndShowAHyphen() {
        float w = Math.max(width("abcdef\u2010"), width("abcdef-")) + 1;
        SpikeView v = view("<div id=p style='width:" + w + "px'>ab\u00ADcd\u00ADef\u00ADgh</div>");
        LayoutFragment p = frag(v, "p");
        List<String> l = lines(p);
        assertEquals(2, l.size(), l.toString());
        assertTrue(l.get(0).equals("abcdef\u2010") || l.get(0).equals("abcdef-"), l.toString());
        assertEquals("gh", l.get(1));
        LinePiece[] first = p.lines[0].pieces();
        assertNotNull(p.lines[0].hyphen(first.length - 1), "ハイフンは行の印として最後の片に付く");
        assertNull(p.lines[1].marks(), "最後の行は印を持たない（片も行も欄を増やさない）");
    }

    /** hyphens: none は &shy; で割らない（1 語のままはみ出す）。 */
    @Test
    void hyphensNoneDoesNotBreakAtSoftHyphens() {
        SpikeView v = view("<div id=p style='width:3ch;hyphens:none'>ab\u00ADcd\u00ADef</div>");
        assertEquals(List.of("abcdef"), lines(frag(v, "p")));
    }

    /** hyphenate-character の文字列を描き、その幅も行に入る。空の文字列なら割るがハイフンは描かない。 */
    @Test
    void hyphenateCharacterIsDrawnAndMeasured() {
        float w = width("abc=+") + 1;
        SpikeView v = view("<div id=p style='width:" + w + "px;hyphenate-character:\"=+\"'>abc\u00ADdef</div>"
                + "<div id=e style='width:" + w + "px;hyphenate-character:\"\"'>abc\u00ADdef</div>");
        assertEquals(List.of("abc=+", "def"), lines(frag(v, "p")));
        assertEquals(List.of("abc", "def"), lines(frag(v, "e")));
    }

    /** min-content は割ったときに行の末に入るハイフンを含む。 */
    @Test
    void minContentIncludesTheHyphen() {
        SpikeView v = view("<span id=h style='display:inline-block;width:min-content;hyphenate-character:\"--\"'>abc\u00ADd</span>");
        assertEquals(width("abc--"), frag(v, "h").width, 0.5f, "abc と --（d より広い）");
    }

    /** 幅 0 の字（&shy;・ZWSP・ZWJ・書式文字）は書体の幅の計算と描画が同じ判定で飛ばす。 */
    @Test
    void zeroWidthCharactersAreOnePredicate() {
        for (int cp : new int[]{0xAD, 0x200B, 0x200D, 0x200E, 0x2066, 0xFEFF}) assertTrue(ZeroWidth.is(cp), Integer.toHexString(cp));
        for (int cp : new int[]{'a', ' ', 0x2010, 0x3000}) assertFalse(ZeroWidth.is(cp), Integer.toHexString(cp));
    }

    // ---- ch ----

    /** ch はビューの書体の「0」の送り幅（以前は書体を入れないホストでいつも 0.5em）。 */
    @Test
    void chUsesTheViewFont() {
        SpikeView v = view("<div id=c style='width:10ch'>x</div><span id=z style='display:inline-block'>0000000000</span>");
        assertEquals(frag(v, "z").width, frag(v, "c").width, 0.5f);
    }

    // ---- 揃えの部分木 ----

    /**
     * vertical-align: top の要素の中の大きさの違う字は、要素のベースラインに揃ったまま、まとめて行の上端へ寄る（CSS 2.2 §10.8.1。以前は字ごとに
     * 上端へ寄せ、小さい字が大きい字のベースラインから浮いた）。
     */
    @Test
    void topAlignsTheSubtreeAsAWhole() {
        SpikeView v = view("<div id=p style='line-height:normal'>x<span style='vertical-align:top'><span style='font-size:60px'>A</span>"
                + "<span>b</span></span></div>");
        LineFragment l = frag(v, "p").lines[0];
        LinePiece big = null, small = null;
        for (LinePiece pc : l.pieces()) {
            if (pc.string().equals("A")) big = pc;
            if (pc.string().equals("b")) small = pc;
        }
        assertNotNull(big);
        assertNotNull(small);
        assertEquals(big.top() + big.base(), small.top() + small.base(), 0.51f, "部分木の中は同じベースライン");
        assertEquals(0, big.top(), 0.51f, "部分木の上端（最も高い字の並び）が行の上端");
    }

    /** bottom も同じく部分木ごと行の下端へ寄る。 */
    @Test
    void bottomAlignsTheSubtreeAsAWhole() {
        SpikeView v = view("<div id=p>x<span style='vertical-align:bottom'><span style='font-size:60px'>A</span><span>b</span></span>"
                + "<span style='display:inline-block;height:200px;width:1px'></span></div>");
        LineFragment l = frag(v, "p").lines[0];
        LinePiece big = null, small = null;
        for (LinePiece pc : l.pieces()) {
            if (pc.string().equals("A")) big = pc;
            if (pc.string().equals("b")) small = pc;
        }
        assertNotNull(big);
        assertNotNull(small);
        assertEquals(big.top() + big.base(), small.top() + small.base(), 0.51f, "部分木の中は同じベースライン");
        assertEquals(l.height(), big.top() + big.height(), 0.51f, "部分木の下端が行の下端");
    }

    /**
     * 行より高い bottom の部分木は行を上へ伸ばし、ベースラインに揃えた中身は行の下に残る。top は下へ伸ばす（Blink・Gecko と同じ。BX-345 ⑭。
     * 以前は bottom も下へ伸ばし、中身が行の上端に寄った。WPT CSS2/linebox の vertical-align-121）。
     */
    @Test
    void aTallBottomSubtreeGrowsTheLineUpward() {
        SpikeView v = view("<div id=b style='font-size:20px;line-height:1'>x<span style='vertical-align:bottom;font-size:60px'>X</span></div>"
                + "<div id=t style='font-size:20px;line-height:1'>x<span style='vertical-align:top;font-size:60px'>X</span></div>");
        for (String id : new String[] {"b", "t"}) {
            LineFragment l = frag(v, id).lines[0];
            LinePiece small = null, big = null;
            for (LinePiece pc : l.pieces()) {
                if (pc.string().equals("x")) small = pc;
                if (pc.string().equals("X")) big = pc;
            }
            assertNotNull(small);
            assertNotNull(big);
            assertEquals(60, l.height(), 0.51f);
            if (id.equals("b")) {
                assertEquals(l.height(), small.top() + small.height(), 0.51f, "bottom: ベースラインの中身は行の下端に");
                assertEquals(l.height(), big.top() + big.height(), 0.51f);
            } else {
                assertEquals(0, small.top(), 0.51f, "top: ベースラインの中身は行の上端に");
                assertEquals(0, big.top(), 0.51f);
            }
        }
    }

    /**
     * 空のインライン要素も自分の line-height の箱で行を広げる（CSS 2 §10.8。BX-345 ⑭。以前は中身の無い箱を数えず、行が親の strut の
     * 高さのまま。WPT CSS2/linebox の empty-inline-003）。中身の無い行は行にならない。
     */
    @Test
    void anEmptyInlineElementGrowsTheLineByItsLineHeight() {
        SpikeView v = view("<div id=a style='font-size:16px;line-height:1'><span style='line-height:5'></span>X</div>"
                + "<div id=b style='font-size:16px;line-height:1'>X</div>"
                + "<div id=c style='font-size:16px;line-height:1'><span style='line-height:5'></span></div>");
        LineFragment a = frag(v, "a").lines[0], b = frag(v, "b").lines[0];
        assertEquals(80, a.height(), 0.51f, "空の span の line-height: 5（80px）が行の高さ");
        assertEquals(b.baseline() + 32, a.baseline(), 0.51f, "半分の行間の分だけベースラインが下がる");
        assertEquals(0, frag(v, "c").height, 0.01f, "空の span だけの行は行にならない");
    }

    /** 最初の行の支柱は ::first-line の書体（空の行でも。BX-345 ⑭。WPT css/selectors/old-tests の css3-modsel-179a）。 */
    @Test
    void theFirstLineStrutUsesTheFirstLineFont() {
        SpikeView v = view("<style>#a::first-line{font-size:64px}</style><p id=a style='margin:0;line-height:1'><br>x</p>");
        LayoutFragment a = frag(v, "a");
        assertEquals(64, a.lines[0].height(), 0.51f);
        assertEquals(20, a.lines[1].height(), 0.51f, "2 行目は要素の支柱");
    }

    /** 部分木の項目は行の高さに部分木の高さとして入る（項目ごとの高さの最大ではない）。 */
    @Test
    void subtreeHeightGrowsTheLine() {
        SpikeView v = view("<div id=p style='font-size:10px;line-height:10px'>x<span style='vertical-align:top;line-height:normal'>"
                + "<span style='font-size:40px'>A</span><span style='vertical-align:-30px'>b</span></span></div>");
        LineFragment l = frag(v, "p").lines[0];
        LinePiece big = null, small = null;
        for (LinePiece pc : l.pieces()) {
            if (pc.string().equals("A")) big = pc;
            if (pc.string().equals("b")) small = pc;
        }
        assertNotNull(big);
        assertNotNull(small);
        assertTrue(small.top() + small.height() <= l.height() + 0.51f, "下げた字も行に入る: " + l.height());
        assertTrue(l.height() > big.height() + 1, "行は部分木の高さ（大きい字の並びより高い）");
    }
}
