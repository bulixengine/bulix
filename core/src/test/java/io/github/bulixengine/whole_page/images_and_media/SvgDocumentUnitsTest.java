package io.github.bulixengine.whole_page.images_and_media;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 文書の中の {@code <svg>} が文書から受け取る値（BX-399B・不具合 40・44。{@code SvgContext}）: 継ぐ字の大きさ・書体・単位の基準・カスタムプロパティで
 * 解き、値が変わったフレームも最初から作った面と同じ絵になる。
 */
class SvgDocumentUnitsTest {
    private static final int W = 400, H = 300;
    private static final String RECT = "<svg width=300 height=200><rect width=%s height=20 fill=red /></svg>";

    /** 単位と変数は、要素の字・根の字・ビューポート・コンテナで決まる。 */
    @Test
    void lengthsUseTheBasisOfTheDocument() {
        for (String[] c : new String[][]{{"2em", "60"}, {"2rem", "40"}, {"10vw", "40"}, {"10vh", "30"}, {"10cqw", "25"}, {"2lh", "90"}, {"2rlh", "80"},
                {"var(--w)", "70"}, {"calc(1em + var(--w))", "100"}, {"var(--none, 1rem)", "20"}}) {
            for (String svg : new String[]{RECT.formatted("\"" + c[0] + "\""), "<svg width=300 height=200><rect style='width:" + c[0] + "' height=20 fill=red /></svg>",
                    "<svg width=300 height=200><g style='font-size:5px;--w:1px'></g><rect style='--v:" + c[0] + ";width:var(--v)' height=20 fill=red /></svg>"}) {
                assertArrayEquals(pixels(page("", RECT.formatted(c[1])), null), pixels(page("", svg), null), c[0] + " " + svg);
            }
        }
    }

    /** {@code <use>} の中身は、使った所から継いだ値で解く。 */
    @Test
    void usedContentInheritsFromTheUse() {
        String svg = "<svg width=300 height=200><defs><rect id=r style='width:var(--u);height:1em' fill=red /></defs>"
                + "<use href='#r' style='--u:50px;font-size:10px'/><use href='#r' y=40 style='--u:90px;font-size:25px'/></svg>";
        String px = "<svg width=300 height=200><rect width=50 height=10 fill=red /><rect y=40 width=90 height=25 fill=red /></svg>";
        assertArrayEquals(pixels(page("", px), null), pixels(page("", svg), null));
    }

    /** 固有の大きさ（{@code width}・{@code height} 属性）も、描くときと同じ値で解く。 */
    @Test
    void theIntrinsicSizeUsesTheSameBasis() {
        for (String unit : new String[]{"4em", "6rem", "30vw", "48cqw"}) {
            assertArrayEquals(pixels(page("", "<svg width=120 height=20><rect width=120 height=20 fill=red /></svg>|"), null),
                    pixels(page("", "<svg width=" + unit + " height=20><rect width='" + unit + "' height=20 fill=red /></svg>|"), null), unit);
        }
    }

    /** 文字は文書の書体・大きさ・太さ・斜体を継ぐ（不具合 44。以前は 16px の決まった書体）。 */
    @Test
    void textInheritsTheFontOfTheDocument() {
        String inherited = "<svg width=300 height=100><text y=50>Wgi</text></svg>";
        String own = "<svg width=300 height=100><text y=50 font-size=30 font-weight=%s font-style=%s>Wgi</text></svg>";
        assertArrayEquals(pixels(page("", own.formatted("400", "normal")), null), pixels(page("", inherited), null));
        assertArrayEquals(pixels(page("", own.formatted("700", "normal")), null), pixels(page("#b{font-weight:bold}", inherited), null), "太さ");
        assertArrayEquals(pixels(page("", own.formatted("400", "italic")), null), pixels(page("#b{font-style:italic}", inherited), null), "斜体");
    }

    /** 勾配の {@code stop-color: currentcolor} は {@code color} の色（不具合 44。以前はいつも黒）。 */
    @Test
    void gradientStopsUseTheCurrentColor() {
        String svg = "<svg width=300 height=60><linearGradient id=g><stop stop-color=%s /></linearGradient><rect width=100 height=60 fill='url(#g)'/></svg>";
        assertArrayEquals(pixels(page("#b{color:#0a0}", svg.formatted("#0a0")), null), pixels(page("#b{color:#0a0}", svg.formatted("currentcolor")), null));
    }

    /** 受け取る値のどれが変わっても、最初から作った面と同じ。 */
    @Test
    void everyChangeOfTheBasisReachesThePicture() {
        String body = "<svg width=300 height=200><rect width='2em' height=10 fill=red /><rect y=10 width='2rem' height=10 fill=red /><rect y=20 width='10vw' height=10 fill=red />"
                + "<rect y=30 width='10cqw' height=10 fill=red /><rect y=40 width='var(--w)' height=10 fill=red /><rect y=50 width='2lh' height=10 fill=red /></svg>";
        for (String[] change : new String[][]{{"b", "font-size:12px"}, {"b", "line-height:33px"}, {"b", "--w:22px"}, {"b", "width:100px"}, {"r", "font-size:9px"}}) {
            assertFollows(page("", body), change);
        }
    }

    /** 参照された {@code <clipPath>}・{@code <mask>}（箱を作らない要素）も、祖先の値で解き、変化に付いていく。 */
    @Test
    void referencedElementsFollowTheirAncestors() {
        String defs = "<div id=d style='font-size:20px;--w:80px'><svg width=0 height=0><clipPath id=c><rect width='%s' height=50 /></clipPath>"
                + "<mask id=m maskUnits=userSpaceOnUse maskContentUnits=userSpaceOnUse x=0 y=0 width=300 height=300><rect width='%s' height=50 fill=white /></mask></svg></div>";
        for (String use : new String[]{"clip-path:url(#c)", "mask-image:url(#m)"}) {
            String box = "<div style='width:200px;height:50px;background:red;" + use + "'></div>";
            for (String[] c : new String[][]{{"2em", "40"}, {"2rem", "40"}, {"20vw", "80"}, {"20cqw", "50"}, {"var(--w)", "80"}}) {
                String page = page("", defs.replace("%s", c[0]) + box);
                assertArrayEquals(pixels(page("", defs.replace("%s", c[1]) + box), null), pixels(page, null), use + " " + c[0]);
                for (String[] change : new String[][]{{"d", "font-size:35px;--w:30px"}, {"b", "width:100px"}, {"r", "font-size:9px"}}) assertFollows(page, change);
            }
        }
    }

    /** 画像としての SVG（{@code <img>}・背景）は文書の値を受け取らず、{@code rem} は自分の根の字、{@code vw} は自分の大きさ。 */
    @Test
    void anImageIsItsOwnDocument() {
        String image = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"200\" height=\"100\" font-size=\"10\"><rect width=\"%s\" height=\"20\" fill=\"red\"/></svg>";
        for (String[] c : new String[][]{{"3em", "30"}, {"3rem", "30"}, {"25vw", "50"}, {"50vh", "50"}}) {
            assertArrayEquals(pixels(page("", img(image.formatted(c[1]))), null), pixels(page("", img(image.formatted(c[0]))), null), c[0]);
        }
    }

    private static String img(String svg) {
        return "<img src='data:image/svg+xml;base64," + java.util.Base64.getEncoder().encodeToString(svg.getBytes(java.nio.charset.StandardCharsets.UTF_8)) + "'>";
    }

    private static void assertFollows(String page, String[] change) {
        Consumer<StandaloneHost> set = h -> ((HtmlElement) ((HtmlDocument) h.root().nodeDocument()).getElementById(change[0])).setAttribute("style", change[1]);
        String after = page.replaceAll("id=" + change[0] + "( style='[^']*')?", "id=" + change[0] + " style='" + change[1] + "'");
        assertFalse(after.equals(page));
        assertArrayEquals(pixels(after, null), pixels(page, set), change[0] + " " + change[1] + " " + page);
    }

    /** 根の字 20px・行の高さ 40px、器 250px、字 30px・行の高さ 45px の頁。 */
    private static String page(String css, String body) {
        return "<html id=r><head><style>html{font-size:20px;line-height:40px}body{margin:0}#b{container-type:inline-size;width:250px;font-size:30px;line-height:45px;--w:70px}"
                + "svg{display:block}" + css + "</style></head><body><div id=b>" + body + "</div></body></html>";
    }

    private static int[] pixels(String page, Consumer<StandaloneHost> change) {
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f); StandaloneHost host = new StandaloneHost(page, W, H, FontResolver.FALLBACK)) {
            host.frame(1000, sw, true);
            if (change != null) {
                change.accept(host);
                host.frame(1016, sw, true);
            }
            int[] out = new int[W * H];
            boolean drawn = false;
            for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) drawn |= (out[y * W + x] = sw.pixmap().get(x, y)) != out[0];
            assertEquals(true, drawn, "何も描いていない: " + page);
            return out;
        }
    }
}
