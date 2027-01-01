package io.github.bulixengine.api.content_editable;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.Text;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.Clipboard;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.selection.Range;
import io.github.bulixengine.api.selection.Selection;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 行・{@code <br>}・画像・{@code <hr>}・編集できない要素（島）をあらゆる順に並べた {@code contenteditable} で、編集が関係の無い中身を消さないこと（BX-367）。
 * Chrome の表（{@link ContentEditableNavigationTest}）に無い並びも、性質だけで見張る。
 */
class ContentEditableNothingLostTest {
    private static final String[] PIECES = {
            "<div>%s</div>", "%s", "<br>", "<img>", "<span contenteditable=\"false\">%s</span>", "<div contenteditable=\"false\">%s</div>", "<div><img></div>", "<b>%s</b>", "<hr>", "<div><br></div>", "<div>%s<br>%s</div>"};

    /** 1 回の Backspace・Delete で減るのは、1 文字か、1 つの物（画像・島・{@code <hr>}）か、行の境目だけで、残りの順は変わらない。 */
    @Test
    void oneKeyRemovesAtMostOneThing() {
        List<String> bad = new ArrayList<>();
        try (Editor e = new Editor()) {
            for (String html : documents()) for (int[] at : e.carets(html)) for (String key : new String[] {"Backspace", "Delete"}) {
                e.put(html, at, at);
                String before = lines(html);
                e.key(key, 0);
                String after = lines(e.host.getInnerHTML());
                // 行を占める物（<hr>・ブロックの島）は、その前後の境目ごと消える
                boolean object = before.chars().filter(c -> c == '#' || c == '-').count() > after.chars().filter(c -> c == '#' || c == '-').count();
                if (before.length() - after.length() > (object ? 3 : 1) || !isSubsequence(after, before)) bad.add(key + " " + e.where(at) + " " + html + " → " + e.host.getInnerHTML());
            }
        }
        assertEquals(0, bad.size(), bad.size() + " 通り:\n" + String.join("\n", bad.subList(0, Math.min(40, bad.size()))));
    }

    /** 左右の矢印は、どの並びでも途中で止まらずに進み、全ての文字の隣を通る。 */
    @Test
    void theArrowsReachEveryLetter() {
        List<String> bad = new ArrayList<>();
        try (Editor e = new Editor()) {
            for (String html : documents()) for (String key : new String[] {"ArrowRight", "ArrowLeft"}) {
                List<int[]> carets = e.carets(html);
                int[] from = key.equals("ArrowRight") ? carets.getFirst() : carets.getLast();
                e.put(html, from, from);
                StringBuilder seen = new StringBuilder();
                Range last = null;
                for (int i = 0; i < 40; i++) {
                    Range now = e.selection.getRangeAt(0).cloneRange();
                    if (last != null && now.compareBoundaryPoints(Range.START_TO_START, last) == 0) break;
                    if (now.getStartContainer() instanceof Text t) {
                        if (now.getStartOffset() > 0) seen.append(t.getData().charAt(now.getStartOffset() - 1));
                        if (now.getStartOffset() < t.getLength()) seen.append(t.getData().charAt(now.getStartOffset()));
                    }
                    last = now;
                    e.key(key, 0);
                }
                for (char c : units(html).toCharArray()) if (Character.isLetter(c) && seen.indexOf(String.valueOf(c)) < 0) {
                    bad.add(key + " " + html + " は " + c + " に届かない");
                    break;
                }
            }
        }
        assertEquals(0, bad.size(), bad.size() + " 通り:\n" + String.join("\n", bad.subList(0, Math.min(40, bad.size()))));
    }

    /** 切り取った文字と残った文字を合わせると元の文字になり（写しただけで残る・写さずに消える、のどちらも無い）、残りの順は変わらない。 */
    @Test
    void cuttingMovesExactlyTheSelectedText() {
        List<String> bad = new ArrayList<>();
        try (Editor e = new Editor()) {
            for (String html : documents()) {
                List<int[]> all = e.points(html);
                for (int a = 0; a < all.size(); a++) for (int b = a + 1; b < all.size(); b++) {
                    e.put(html, all.get(a), all.get(b));
                    if (e.inIsland(all.get(a))) continue; // 島から始めた選択は、何も切り取らない
                    String before = letters(html), selected = letters(e.selection.toString());
                    e.clip.set("");
                    e.key("x", KeyMods.CONTROL);
                    String left = letters(e.host.getInnerHTML()), cut = letters(e.clip.get());
                    int i = before.indexOf(selected);
                    boolean ordered = isSubsequence(units(e.host.getInnerHTML()), units(html));
                    if (!ordered || !cut.equals(selected) || !left.equals(before.substring(0, i) + before.substring(i + selected.length()))) {
                        bad.add(e.where(all.get(a)) + "->" + e.where(all.get(b)) + " " + html + " 選択=" + selected + " 切り取り=" + cut + " 残り=" + e.host.getInnerHTML());
                    }
                }
            }
        }
        assertEquals(0, bad.size(), bad.size() + " 通り:\n" + String.join("\n", bad.subList(0, Math.min(40, bad.size()))));
    }

    /** 3 つの部品の全ての並びと、報告のあった並び。文字はどれも 1 度しか出ない。 */
    private static List<String> documents() {
        List<String> out = new ArrayList<>();
        for (String a : PIECES) for (String b : PIECES) for (String c : PIECES) out.add(fill(a + b + c));
        for (String b : new String[] {"<img>", PIECES[4]}) out.add(fill("<div>%s</div><br>" + b + "<div>%s</div>"));
        out.add(fill("%s" + PIECES[4] + PIECES[4] + "%s"));
        return out;
    }

    private static String fill(String pattern) {
        StringBuilder out = new StringBuilder();
        char next = 'a';
        for (int i = 0; i < pattern.length(); i++) {
            if (pattern.startsWith("%s", i)) {
                out.append(next++).append(next++);
                i++;
            } else {
                out.append(pattern.charAt(i));
            }
        }
        return out.toString();
    }

    /** 文字 1 つ・画像 1 つ・島 1 つを 1 字にした並び（要素と改行は数えない）。 */
    private static String units(String html) {
        return html.replaceAll("<(span|div) contenteditable=\"false\">([^<]*)</\\1>", "#").replace("<img>", "*").replace("<hr>", "-").replaceAll("<[^>]*>", "").replace("\u00A0", "");
    }

    /** {@link #units} に行の境目（{@code \n}）を加えたもの。 */
    private static String lines(String html) {
        StringBuilder out = new StringBuilder();
        boolean edge = false, br = false, any = false; // ブロックの端に来た・直前が <br>・何か出した
        String s = html.replaceAll("<span contenteditable=\"false\">[^<]*</span>", "#").replaceAll("<div contenteditable=\"false\">[^<]*</div>", "<div>#</div>")
                .replace("<img>", "*").replace("<hr>", "<div>-</div>").replaceAll("</?b>", "").replace("<br>", "\n").replaceAll("</?div>", "|");
        for (char c : s.toCharArray()) {
            if (c == '|') {
                edge = true;
                continue;
            }
            if (any && (edge || br)) out.append('\n'); // 後ろに何か続いた: ブロックの境目か、直前の <br> が行を割る
            edge = false;
            any = true;
            br = c == '\n';
            if (!br && c != '\u00A0') out.append(c);
        }
        return out.toString();
    }

    private static String letters(String s) {
        return s.replaceAll("<[^>]*>", "").replaceAll("[\\n\u00A0]", "");
    }

    private static boolean isSubsequence(String part, String whole) {
        int i = 0;
        for (int k = 0; k < whole.length() && i < part.length(); k++) if (whole.charAt(k) == part.charAt(i)) i++;
        return i == part.length();
    }

    private static final class Editor implements AutoCloseable {
        final View view = BulixEngine.html("<!DOCTYPE html><body><div id=host contenteditable></div>").size(400, 300).manualTime().build();
        final Clipboard clip = Clipboard.inMemory();
        final HTMLElement host;
        final Selection selection;

        Editor() {
            view.frame(0, true);
            view.input().setClipboard(clip);
            host = (HTMLElement) view.window().getDocument().getElementById("host");
            host.focus();
            selection = view.window().getDocument().getSelection();
        }

        /** 節の番号（文書順。0 が根）と中の位置で表した、全ての境界点。 */
        List<int[]> points(String html) {
            host.setInnerHTML(html);
            List<int[]> out = new ArrayList<>();
            List<Node> nodes = nodes();
            for (int n = 0; n < nodes.size(); n++) {
                Node node = nodes.get(n);
                if (node.getNodeName().equals("BR")) continue;
                int length = node instanceof Text t ? t.getLength() : node.getChildNodes().getLength();
                for (int i = 0; i <= length; i++) out.add(new int[] {n, i});
            }
            List<Range> ranges = new ArrayList<>();
            for (int[] p : out) {
                Range r = view.window().getDocument().createRange();
                r.setStart(nodes.get(p[0]), p[1]);
                ranges.add(r);
            }
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < out.size(); i++) order.add(i);
            order.sort((x, y) -> ranges.get(x).compareBoundaryPoints(Range.START_TO_START, ranges.get(y)));
            return order.stream().map(out::get).toList();
        }

        List<int[]> carets(String html) {
            return points(html).stream().filter(p -> !inIsland(p)).toList();
        }

        boolean inIsland(int[] p) {
            for (Node n = nodes().get(p[0]); n != host; n = n.getParentNode()) if (n instanceof Element el && el.hasAttribute("contenteditable")) return true;
            return false;
        }

        void put(String html, int[] a, int[] b) {
            host.setInnerHTML(html);
            List<Node> nodes = nodes();
            selection.setBaseAndExtent(nodes.get(a[0]), a[1], nodes.get(b[0]), b[1]);
        }

        void key(String key, int mods) {
            String code = key.length() == 1 ? "Key" + key.toUpperCase(java.util.Locale.ROOT) : key;
            view.input().dispatch(HostInput.keyDown(key, code, mods));
            view.input().dispatch(HostInput.keyUp(key, code, mods));
        }

        String where(int[] p) { return "節" + p[0] + ":" + p[1]; }

        private List<Node> nodes() {
            List<Node> out = new ArrayList<>();
            add(host, out);
            return out;
        }

        private static void add(Node n, List<Node> out) {
            out.add(n);
            for (int i = 0; i < n.getChildNodes().getLength(); i++) add(n.getChildNodes().item(i), out);
        }

        @Override
        public void close() { view.close(); }
    }
}
