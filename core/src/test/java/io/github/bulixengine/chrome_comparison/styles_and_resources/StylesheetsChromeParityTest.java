package io.github.bulixengine.chrome_comparison.styles_and_resources;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.cssom.CSSStyleRule;
import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.spi.image.EncodedImage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 頁の CSS を 1 枚ずつ読む規則を、実機の Chrome で測った表（{@code chrome_comparison/stylesheet/chrome.txt}。{@code scripts/chrome-recordings/stylesheets.mjs} が書く）と照合する
 * （BX-409・不具合 74）。組と問いは {@code cases.txt}（書き方はその頭）。算出値・CSSOM の答えと、ホストへ聞いた名前を比べる。
 */
class StylesheetsChromeParityTest {
    private static final Path DIR = Path.of("core/src/test/resources/chrome_comparison/stylesheet");
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

    /** Chrome と違う所（「組 / 問い」→ このエンジンの答え）。 */
    private static final Map<String, String> DIFFERENT = Map.ofEntries(
            // 候補は 1 つだけ描くが、画像は全て聞く
            Map.entry("image-set / names", "css/a.css css/one.png css/three.png css/two.png"),
            // @keyframes は background-image を動かさない（§1.4 の「動き」）
            Map.entry("names in keyframes / ask #t background-image", "none"),
            Map.entry("names in keyframes / names", "css/a.css"),
            Map.entry("variable in keyframes / ask #t background-image", "none"),
            Map.entry("variable in keyframes / names", "css/a.css other/b.css"),
            // border-image の画像は、ビューの画像の出所から読まない（不具合 78）
            Map.entry("shorthands and other properties / names", "css/a.css css/bg.png css/dot.png css/mark.png css/mask.png"),
            // media の合わない CSS の、名前つきの規則も効く（不具合 79）
            Map.entry("named rules of a sheet that does not match / ask #t left", "2px"),
            Map.entry("named rules of a sheet that does not match / ask #t --p", "2"),
            // 登録した <url> の変数も、使った CSS から数える（§1.4 の「CSS の中の名前」）
            Map.entry("registered variable of urls / ask #t background-image", "url(other/x.png)"),
            Map.entry("registered variable of urls / names", "css/a.css other/b.css other/x.png"),
            // Chrome は、字句の同じ CSS に替わると、前の CSS から数えた名前のまま
            Map.entry("same sheet under another folder with a variable / ask #t background-image", "url(other/x.png)"),
            Map.entry("same sheet under another folder with a variable / names", "css/a.css css/x.png other/a.css other/x.png")
    );

    private static final class Case {
        final String name;
        String head = "", body = "<p id=t>t</p><p id=u>u</p>";
        final Map<String, String> files = new LinkedHashMap<>();
        final List<String> steps = new ArrayList<>(), asks = new ArrayList<>();

        Case(String name) {
            this.name = name;
        }
    }

    @Test
    void everyAnswerMatchesChrome() throws IOException {
        Map<String, String> chrome = new LinkedHashMap<>();
        String at = "";
        for (String line : Files.readAllLines(DIR.resolve("chrome.txt"))) {
            if (line.startsWith("= ")) at = line.substring(2);
            else if (!line.startsWith("#") && !line.isEmpty()) chrome.put(at + " / " + line.substring(0, line.indexOf('\t')), line.substring(line.indexOf('\t') + 1));
        }
        Map<String, String> here = new LinkedHashMap<>();
        for (Case c : cases()) run(c, here);
        assertEquals(chrome.keySet(), here.keySet(), "表と組が違う（node scripts/chrome-recordings/stylesheets.mjs で測り直す）");
        List<String> failures = new ArrayList<>();
        here.forEach((question, got) -> {
            String want = plain(chrome.get(question)), known = DIFFERENT.get(question);
            if (known != null) assertFalse(got.equals(want), "Chrome と同じになった。DIFFERENT から外す: " + question);
            if (!got.equals(known != null ? known : want)) failures.add(question + "\n    Chrome: " + want + "\n    here:   " + got);
        });
        assertEquals(List.of(), failures, here.size() + " 問のうち " + failures.size() + " 問が違う\n" + String.join("\n", failures));
        assertEquals(Set.of(), new TreeSet<>(DIFFERENT.keySet()).stream().filter(q -> !here.containsKey(q)).collect(java.util.stream.Collectors.toSet()));
    }

    /** {@code url()} の引用符の有無と、コンマの後の空白だけの違いをそろえ、書体のファイルの名前（{@code SheetAssemblyTest} が見る）を除く。 */
    private static String plain(String value) {
        return value.replaceAll("url\\(\"([^\"]*)\"\\)", "url($1)").replace(", ", ",").replaceAll(" [^ ]+\\.(woff2|ttf)", "");
    }

    private static List<Case> cases() throws IOException {
        List<Case> out = new ArrayList<>();
        for (String line : Files.readAllLines(DIR.resolve("cases.txt"))) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("= ")) {
                out.add(new Case(line.substring(2)));
                continue;
            }
            Case c = out.getLast();
            int sp = line.indexOf(' ');
            String kind = sp < 0 ? line : line.substring(0, sp), rest = sp < 0 ? "" : line.substring(sp + 1);
            switch (kind) {
                case "head" -> c.head = rest.replace("\\n", "\n");
                case "body" -> c.body = rest.replace("\\n", "\n");
                case "file" -> c.files.put(rest.substring(0, rest.indexOf(' ')), rest.substring(rest.indexOf(' ') + 1));
                case "do" -> c.steps.add(rest);
                default -> c.asks.add(line);
            }
        }
        return out;
    }

    private static void run(Case c, Map<String, String> answers) {
        Set<String> names = new ConcurrentSkipListSet<>();
        try (BulixEngine engine = BulixEngine.builder().build();
             View view = engine.createView().size(300, 200).manualTime()
                     .resources(name -> {
                         names.add(asked(name));
                         return c.files.get(asked(name).replaceFirst("\\?.*", ""));
                     })
                     .images(src -> {
                         if (src.startsWith("data:")) return null;
                         names.add(asked(src));
                         return new EncodedImage(PNG);
                     })
                     .html("<!DOCTYPE html><html><head>" + c.head + "</head><body>" + c.body + "</body></html>").build()) {
            long now = 0;
            view.frame(now, true);
            for (String step : c.steps) {
                step(view.window(), step);
                view.frame(now += 16, true);
            }
            view.frame(now + 16, true);
            for (String ask : c.asks) answers.put(c.name + " / " + ask, plain(answer(view.window(), ask)));
        }
        answers.put(c.name + " / names", String.join(" ", names));
    }

    /** 聞かれた名前を、取りに行く名前（断片と頭の {@code ./} の無い名前）にする。 */
    private static String asked(String name) {
        return name.replaceFirst("#.*", "").replaceFirst("^\\./", "");
    }

    private static void step(Window window, String step) {
        Document doc = window.getDocument();
        String[] w = step.split(" ", 4);
        String rest = step.substring(Math.min(step.length(), w[0].length() + w[1].length() + 2));
        switch (w[0]) {
            case "text" -> doc.querySelector(w[1]).setTextContent(rest);
            case "attr" -> doc.querySelector(w[1]).setAttribute(w[2], w[3]);
            case "remove" -> doc.querySelector(w[1]).remove();
            case "before" -> {
                Element box = doc.createElement("div"), at = doc.querySelector(w[1]);
                box.setInnerHTML(rest);
                at.getParentNode().insertBefore(box.getFirstChild(), at);
            }
            case "off" -> doc.getStyleSheets().item(Integer.parseInt(w[1])).setDisabled(true);
            case "on" -> doc.getStyleSheets().item(Integer.parseInt(w[1])).setDisabled(false);
            case "insert" -> doc.getStyleSheets().item(Integer.parseInt(w[1])).insertRule(w[3], Integer.parseInt(w[2]));
            case "delete" -> doc.getStyleSheets().item(Integer.parseInt(w[1])).deleteRule(Integer.parseInt(w[2]));
            case "adopt" -> {
                CSSStyleSheet sheet = window.newCSSStyleSheet();
                sheet.replaceSync(step.substring("adopt ".length()));
                doc.setAdoptedStyleSheets(List.of(sheet));
            }
            default -> throw new IllegalArgumentException(step);
        }
    }

    private static String answer(Window window, String ask) {
        Document doc = window.getDocument();
        String[] w = ask.split(" ");
        return switch (w[0]) {
            case "sheets" -> String.valueOf(doc.getStyleSheets().getLength());
            case "written" -> ((CSSStyleRule) doc.getStyleSheets().item(Integer.parseInt(w[1])).getCssRules().item(Integer.parseInt(w[2])))
                    .getStyle().getPropertyValue(w[3]);
            default -> window.getComputedStyle(doc.querySelector(w[1])).getPropertyValue(w[2]);
        };
    }
}
