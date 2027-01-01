package io.github.bulixengine.api.testing;

import io.github.bulixengine.api.View;
import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.dom.Element;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * 1 つの標本の写し（面に依らないデータ）: 要素の並び（DOM の形）と親・スタイルシートの規則・要素ごとの計算済みスタイル・境界の矩形・文字と、画素。
 * 公開 API の読み口（{@code getComputedStyle}・{@code getBoundingClientRect}・{@code pixels}・{@code <style>} の文字）だけで採る。要素の名前は {@code #id}、
 * 無ければ親からの道（{@code tag:nth-of-type(k)}）。基準のファイル（{@link UiBaseline}）から読んだ写しは画素を持たず、ハッシュだけを持つ。
 */
final class UiSnapshot {

    final List<String> labels = new ArrayList<>();
    /** 要素 → 親の要素（根は空文字）。 */
    final Map<String, String> parents = new HashMap<>();
    /** 要素ごとの計算済みスタイル（対応する全部のロングハンドとカスタムプロパティ）。 */
    final Map<String, Map<String, String>> styles = new HashMap<>();
    final Map<String, DOMRect> rects = new HashMap<>();
    /** 子要素を持たない要素の文字（{@code textContent}。{@code style}・{@code script} は除く）。 */
    final Map<String, String> texts = new HashMap<>();
    /** スタイルシートの規則（{@link UiRules#parse}。文書の {@code <style>} を文書の順につないだもの）。古い基準のファイルから読んだ写しは null。 */
    @Nullable
    Map<String, List<String>> rules;
    /** 画素（基準のファイルから読んだ写しは null）。 */
    @Nullable
    final int[] pixels;
    final int pixelWidth;
    final int pixelHeight;
    final long pixelHash;

    UiSnapshot(@Nullable int[] pixels, int pixelWidth, int pixelHeight, long pixelHash) {
        this.pixels = pixels;
        this.pixelWidth = pixelWidth;
        this.pixelHeight = pixelHeight;
        this.pixelHash = pixelHash;
    }

    /** 面の今の標本を採る。{@code keepPixels} が false なら画素はハッシュだけを持つ（基準の記録）。 */
    static UiSnapshot capture(View s, boolean keepPixels) {
        int[] px = s.pixels();
        UiSnapshot snap = new UiSnapshot(keepPixels ? px.clone() : null, s.pixelWidth(), s.pixelHeight(), hash(px));
        Window window = s.window();
        Document dom = window.getDocument();
        StringBuilder css = new StringBuilder();
        if (dom.getDocumentElement() != null) snap.walk(window, dom.getDocumentElement(), "", "", css);
        snap.rules = UiRules.parse(css.toString());
        return snap;
    }

    /** 画素の列の 64 bit の FNV-1a（基準のファイルに書く値）。 */
    static long hash(int[] px) {
        long h = 0xcbf29ce484222325L;
        for (int p : px) {
            h ^= p;
            h *= 0x100000001b3L;
        }
        return h;
    }

    private void walk(Window dom, Element el, String label, String parent, StringBuilder css) {
        if (label.isEmpty()) label = name(el, "", 1, 1);
        labels.add(label);
        parents.put(label, parent);
        CSSStyleDeclaration cs = dom.getComputedStyle(el);
        Map<String, String> style = new LinkedHashMap<>();
        for (int i = 0, n = cs.getLength(); i < n; i++) {
            String prop = cs.item(i);
            style.put(prop, cs.getPropertyValue(prop));
        }
        styles.put(label, style);
        rects.put(label, el.getBoundingClientRect());
        String tag = tag(el); // style・script の中身は文字ではない（CSS の違いは規則と計算済みスタイルの層が見る）
        if ("style".equals(tag)) css.append(el.getTextContent()).append('\n');
        else if (el.getChildElementCount() == 0 && !"script".equals(tag)) texts.put(label, el.getTextContent());
        Map<String, Integer> sameTag = new HashMap<>();
        for (Element c = el.getFirstElementChild(); c != null; c = c.getNextElementSibling()) sameTag.merge(tag(c), 1, Integer::sum);
        Map<String, Integer> seen = new HashMap<>();
        for (Element c = el.getFirstElementChild(); c != null; c = c.getNextElementSibling()) {
            int k = seen.merge(tag(c), 1, Integer::sum);
            walk(dom, c, name(c, label, k, sameTag.get(tag(c))), label, css);
        }
    }

    private static String name(Element el, String parent, int nth, int ofTag) {
        String id = el.getId();
        if (id != null && !id.isEmpty()) return "#" + id;
        String self = tag(el) + (ofTag > 1 ? ":nth-of-type(" + nth + ")" : "");
        return parent.isEmpty() ? self : parent + " > " + self;
    }

    private static String tag(Element el) {
        return el.getTagName().toLowerCase(Locale.ROOT);
    }

    // ---- 層ごとの差（読める 1 行ずつ。順序は文書の順） ----

    /** 片方にだけある要素と、子要素を持たない要素の文字の違い。 */
    static List<String> domDiff(UiSnapshot a, UiSnapshot b) {
        List<String> out = new ArrayList<>();
        Set<String> inB = new LinkedHashSet<>(b.labels), inA = new LinkedHashSet<>(a.labels);
        for (String l : a.labels) if (!inB.contains(l)) out.add("− " + l);
        for (String l : b.labels) if (!inA.contains(l)) out.add("+ " + l);
        for (String l : a.labels) {
            if (!inB.contains(l) || Objects.equals(a.texts.get(l), b.texts.get(l))) continue;
            out.add(l + " の文字: " + quote(a.texts.get(l)) + " → " + quote(b.texts.get(l)));
        }
        return out;
    }

    private static String quote(String v) {
        return v == null ? "（子要素あり）" : "\"" + v + "\"";
    }

    /** 両方にある要素の、値の違う計算済みスタイル（片方にしか無いのは、片方にだけあるカスタムプロパティ）。 */
    static List<String> styleDiff(UiSnapshot a, UiSnapshot b) {
        List<String> out = new ArrayList<>();
        for (String l : a.labels) {
            Map<String, String> sa = a.styles.get(l), sb = b.styles.get(l);
            if (sb == null || sa.equals(sb)) continue;
            Set<String> props = new LinkedHashSet<>(sa.keySet());
            props.addAll(sb.keySet());
            for (String p : props) {
                String va = sa.get(p), vb = sb.get(p);
                if (!Objects.equals(va, vb)) out.add(l + " " + p + ": " + show(va) + " → " + show(vb));
            }
        }
        return out;
    }

    /** 両方にある要素の、違う境界の矩形（{@code getBoundingClientRect}）。 */
    static List<String> geometryDiff(UiSnapshot a, UiSnapshot b) {
        List<String> out = new ArrayList<>();
        for (String l : a.labels) {
            DOMRect ra = a.rects.get(l), rb = b.rects.get(l);
            if (rb != null && !ra.equals(rb)) out.add(l + " " + rect(ra) + " → " + rect(rb));
        }
        return out;
    }

    /** 違う画素の数と、それを囲む矩形。片方が画素を持たない（基準のファイル）ならハッシュだけで比べる。 */
    static List<String> pixelDiff(UiSnapshot a, UiSnapshot b) {
        if (a.pixelWidth != b.pixelWidth || a.pixelHeight != b.pixelHeight) {
            return List.of("面の大きさ " + a.pixelWidth + "×" + a.pixelHeight + " → " + b.pixelWidth + "×" + b.pixelHeight);
        }
        if (a.pixels == null || b.pixels == null) {
            return a.pixelHash == b.pixelHash ? List.of()
                    : List.of(String.format(Locale.ROOT, "画素のハッシュが違う（%016x → %016x。基準のファイルは画素を持たない）", a.pixelHash, b.pixelHash));
        }
        int n = 0, x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = -1, y1 = -1, w = a.pixelWidth;
        for (int i = 0; i < a.pixels.length; i++) {
            if (a.pixels[i] == b.pixels[i]) continue;
            n++;
            int x = i % w, y = i / w;
            x0 = Math.min(x0, x);
            y0 = Math.min(y0, y);
            x1 = Math.max(x1, x);
            y1 = Math.max(y1, y);
        }
        if (n == 0) return List.of();
        return List.of(String.format(Locale.ROOT, "%,d 画素（x %d〜%d・y %d〜%d）", n, x0, x1, y0, y1));
    }

    private static String show(String v) {
        return v == null ? "（無し）" : v.isEmpty() ? "\"\"" : v;
    }

    private static String rect(DOMRect r) {
        return String.format(Locale.ROOT, "(%s, %s, %s×%s)", num((float) r.getX()), num((float) r.getY()), num((float) r.getWidth()), num((float) r.getHeight()));
    }

    private static String num(float v) {
        return v == Math.rint(v) ? Long.toString((long) v) : String.format(Locale.ROOT, "%.2f", v);
    }
}
