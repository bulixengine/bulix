package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l1_base.text.text_types.FallbackFontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 割れない並びが要素の境目をまたぐとき、並び全体が一緒に次の行へ移る（CSS Text 3 §5.1。BX-345）。以前は前の節の最後の語を置いてから
 * 次の節の頭が入らないと分かっても戻せず、次の節の頭が行からはみ出した（WPT css-text/line-break の line-break-strict-011〜018 ほか）。
 * 期待値は同じ書体の送り幅から決めた行の中身。
 */
class LineContinuationTest {

    private static List<String> lines(String body) {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0;font-size:16px}</style></head><body>" + body + "</body></html>", 800, 600);
        LayoutFragment f = InlineTextTest.frag(v.frame(), "t");
        assertNotNull(f);
        List<String> out = new ArrayList<>();
        for (LineFragment l : f.lines) {
            StringBuilder sb = new StringBuilder();
            for (LinePiece p : l.pieces()) sb.append(p.string());
            out.add(sb.toString().strip());
        }
        return out;
    }

    private static float adv(String s) {
        FontStyle fs = FontStyle.DEFAULT.withSize(16);
        return FallbackFontFace.INSTANCE.advance(s, fs);
    }

    @Test
    void aWordSplitByAnInlineElementMovesToTheNextLineAsAWhole() {
        // 「aaaa bbb」は入り、「aaaa bbbccc」は入らない幅: bbb と ccc の間は割れないので bbbccc が次の行へ
        float w = (adv("aaaa bbb") + adv("aaaa bbbccc")) / 2;
        assertEquals(List.of("aaaa", "bbbccc"), lines("<div id=t style=\"width:" + w + "px\">aaaa bbb<span>ccc</span></div>"));
        // 境目に空白があれば従来どおり ccc だけが次の行へ
        assertEquals(List.of("aaaa bbb", "ccc"), lines("<div id=t style=\"width:" + w + "px\">aaaa bbb <span>ccc</span></div>"));
    }

    @Test
    void aSmallKanaInItsOwnElementTakesThePreviousCharacterAlongUnderStrict() {
        float w = adv("文文文文") + 1;
        // strict: ぁ の手前で割れないので、行に入る 4 字目の「文」も ぁ と一緒に次の行へ
        assertEquals(List.of("文文文", "文ぁ文"),
                lines("<div id=t style=\"width:" + w + "px;line-break:strict\">文文文文<span>ぁ</span>文</div>"));
        // normal: ぁ の手前で割れる
        assertEquals(List.of("文文文文", "ぁ文"),
                lines("<div id=t style=\"width:" + w + "px;line-break:normal\">文文文文<span>ぁ</span>文</div>"));
    }

    @Test
    void theContinuationRunsThroughSeveralElementsUntilABreakOpportunity() {
        float w = (adv("aaaa bb") + adv("aaaa bbcc")) / 2;
        // 節の頭の畳まれた空白は片の外（片の間の空き）なので、片の文字をつないだ行は「bbccddee」
        assertEquals(List.of("aaaa", "bbccddee"),
                lines("<div id=t style=\"width:" + (adv("bbccdd ee") + 1) + "px\">aaaa bb<span>cc</span><span>dd</span> ee</div>"));
        // 一語でも入らない並び（行の頭）は割らずにはみ出す
        assertEquals(List.of("bbccdd"), lines("<div id=t style=\"width:" + w / 4 + "px\">bb<span>cc</span><span>dd</span></div>"));
    }

    /** 続く分は保った改行（強制の改行）で止まる: 改行の後ろは次の行なので、前の語を押し出さない（WPT white-space-pre-034 で見つけた）。 */
    @Test
    void theContinuationStopsAtAPreservedNewline() {
        float w = adv("aaaa bbcc") + 1;
        assertEquals(List.of("aaaa bbcc", "dddddddddd"),
                lines("<div id=t style=\"width:" + w + "px\">aaaa bb<span style=\"white-space:pre\">cc\ndddddddddd</span></div>"));
    }

    /** 間で閉じる箱の終了端（負の margin を含む）も続く分に数える（WPT CSS2 c5502-imrgn-r-004 で見つけた）。 */
    @Test
    void theEdgesOfBoxesInTheContinuationCount() {
        float w = adv("aaaa bbcc") + 1;
        float pull = adv("dd") + 2;
        assertEquals(List.of("aaaa bbccdd"),
                lines("<div id=t style=\"width:" + w + "px\">aaaa bb<span style=\"margin-right:-" + pull + "px\">cc</span>dd</div>"));
    }

    /** pre-wrap の続く分の末の空白（U+3000 を含む他の空白区切り）は行末にぶら下がり、入るかに数えない（WPT trailing-ideographic-space-003）。 */
    @Test
    void trailingSpacesOfTheContinuationHang() {
        float w = adv("ああ") + adv("あ") / 2;
        assertEquals(List.of("ああ", "ああ"),
                lines("<div id=t style=\"width:" + w + "px;white-space:pre-wrap\">ああ<span>\u3000</span>ああ</div>"));
    }

    /** overflow-wrap で語の中を割る位置は、続く分を入れずに決める（続く分も後で割れる。WPT overflow-wrap-anywhere-010）。 */
    @Test
    void overflowWrapSplitsTheWordWithoutTheContinuation() {
        float w = adv("XXXX") + 1;
        assertEquals(List.of("XXXX", "XXXX"),
                lines("<div id=t style=\"width:" + w + "px;overflow-wrap:anywhere\">XX<span>XXXX</span>XX</div>"));
    }
}
