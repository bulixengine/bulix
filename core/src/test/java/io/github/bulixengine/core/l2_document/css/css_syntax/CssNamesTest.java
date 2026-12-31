package io.github.bulixengine.core.l2_document.css.css_syntax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.net.URI;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** BX-409: CSS の中の名前を、その CSS の名前から数える（{@link CssNames}）。Chrome との照合は {@code StylesheetsChromeParityTest}。 */
class CssNamesTest {

    private static String resolve(String sheet, String name) {
        return CssNames.resolve(CssNames.base(sheet), name);
    }

    @Test
    void namesCountFromTheFolderOfTheSheet() {
        assertEquals("css/img/bg.png", resolve("css/a.css", "img/bg.png"));
        assertEquals("img/bg.png", resolve("css/a.css", "../img/bg.png"));
        assertEquals("../bg.png", resolve("css/a.css", "../../bg.png"), "頁より上へ出る分は残す");
        assertEquals("../../bg.png", resolve("../css/a.css", "../../bg.png"));
        assertEquals("bg.png", resolve("a.css", "./bg.png"));
        assertEquals("/css/bg.png", resolve("/css/a.css", "bg.png"));
        assertEquals("/bg.png", resolve("/css/a.css", "../../bg.png"), "根より上は無い");
        assertEquals("css/", resolve("css/deep/a.css", ".."), "置き場を指す名前");
        assertEquals("css/bg.png?v=../2#a/b", resolve("css/a.css?x=1/2#y/z", "bg.png?v=../2#a/b"));
        assertEquals("css/a.css?z", resolve("css/a.css?x", "?z"));
    }

    @Test
    void namesWithTheirOwnStartStay() {
        for (String name : new String[] {"#clip", "", " ", "/bg.png", "//host/bg.png", "https://host/bg.png", "data:image/png;base64,AA/../BB", "minecraft:gui/a.png", "file:/x.png"}) {
            assertEquals(name, resolve("css/a.css", name));
        }
        assertEquals("a:b.png", resolve("css/a.css", "a:b.png"));
        assertEquals("css/x/a:b.png", resolve("css/a.css", "x/a:b.png"), "/ の後の : は名前空間でない");
        for (String page : new String[] {null, "", " ", "data:text/css,a{}"}) assertEquals("img/../bg.png", resolve(page, "img/../bg.png"), "頁から数える CSS では書いたまま");
    }

    @Test
    void namesInSheetsWithAnOriginOrANamespace() {
        assertEquals("https://host/css/bg.png", resolve("https://host/css/a.css", "bg.png"));
        assertEquals("https://host/bg.png", resolve("https://host/css/a.css", "/bg.png"));
        assertEquals("https://other/bg.png", resolve("https://host/css/a.css", "//other/bg.png"));
        assertEquals("https://host/bg.png", resolve("https://host", "bg.png"));
        assertEquals("mymod:css/bg.png", resolve("mymod:css/a.css", "bg.png"));
        assertEquals("mymod:bg.png", resolve("mymod:css/a.css", "../bg.png"));
        assertEquals("mymod:bg.png", resolve("mymod:a.css", "bg.png"));
    }

    /** 出所のある名前は、{@code URI#resolve} と同じ答え。 */
    @Test
    void sameAsUriForNamesWithAnOrigin() {
        Random random = new Random(74);
        String[] parts = {"a", "b", "..", ".", "c.d", "..e"};
        for (int i = 0; i < 4000; i++) {
            String base = "http://h/" + path(random, new String[] {"a", "b", "c"}) + "/s.css", name = path(random, parts);
            String want = URI.create(base).resolve(name).toString();
            while (want.startsWith("http://h/../")) want = "http://h/" + want.substring("http://h/../".length()); // Java は根より上を残す
            if (want.equals("http://h/..")) want = "http://h/";
            assertEquals(want, resolve(base, name), base + " + " + name);
        }
    }

    private static String path(Random random, String[] parts) {
        StringBuilder out = new StringBuilder(parts[random.nextInt(parts.length)]);
        for (int n = random.nextInt(5); n > 0; n--) out.append('/').append(parts[random.nextInt(parts.length)]);
        return out.toString();
    }

    @Test
    void onlyNamesInAValueChange() {
        assertEquals("url(css/a.png), linear-gradient(red, blue)", CssNames.rebase("css/x.css", "url(a.png), linear-gradient(red, blue)"));
        assertEquals("url(\"css/a b.png\") \"c.png\"", CssNames.rebase("css/x.css", "url('a b.png') \"c.png\""), "content の文字列は名前でない");
        assertEquals("image-set(\"css/a.png\" 1x, url(css/b.png) 2x type(\"image/png\"))",
                CssNames.rebase("css/x.css", "image-set('a.png' 1x, url(b.png) 2x type(\"image/png\"))"));
        assertEquals("url(\"css/a)b.png\")", CssNames.rebase("css/x.css", "url(a\\)b.png)"), "囲みの字を持つ名前は引用符に入れる");
        String plain = "drop-shadow(0 0 1px red) url(#f)";
        assertSame(plain, CssNames.rebase("css/x.css", plain));
        assertNull(CssNames.rebase("css/x.css", (String) null));
    }
}
