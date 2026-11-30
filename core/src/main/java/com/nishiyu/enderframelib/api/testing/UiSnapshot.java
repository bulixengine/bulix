package com.nishiyu.enderframelib.api.testing;

import com.nishiyu.enderframelib.api.WebViewSurface;
import com.nishiyu.enderframelib.api.dom.CSSStyleDeclaration;
import com.nishiyu.enderframelib.api.dom.DOMRect;
import com.nishiyu.enderframelib.api.dom.Document;
import com.nishiyu.enderframelib.api.dom.Element;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 1 つの標本の写し: 要素の並び（DOM の形）・要素ごとの計算済みスタイルと位置・画素。公開 API の読み口（{@code getComputedStyle}・
 * {@code getBoundingClientRect}・{@code pixels}）だけで採る。要素の名前は {@code #id}、無ければ親からの道（{@code tag:nth-of-type(k)}）。
 */
final class UiSnapshot {

    final List<String> labels = new ArrayList<>();
    /** 要素ごとの、列挙された（宣言のある）プロパティの算出値。 */
    final Map<String, Map<String, String>> styles = new HashMap<>();
    /** 要素（片方にしか列挙されないプロパティの算出値を、比べる時点で問い合わせる）。 */
    private final Map<String, Element> elements = new HashMap<>();
    private Document dom;
    final Map<String, DOMRect> rects = new HashMap<>();
    /** 子要素を持たない要素の文字（{@code textContent}。{@code style}・{@code script} は除く）。 */
    final Map<String, String> texts = new HashMap<>();
    final int[] pixels;
    final int pixelWidth;
    final int pixelHeight;

    private UiSnapshot(int[] pixels, int pixelWidth, int pixelHeight) {
        this.pixels = pixels;
        this.pixelWidth = pixelWidth;
        this.pixelHeight = pixelHeight;
    }

    static UiSnapshot capture(WebViewSurface s) {
        UiSnapshot snap = new UiSnapshot(s.pixels().clone(), s.pixelWidth(), s.pixelHeight());
        Document dom = s.dom();
        snap.dom = dom;
        if (dom != null && dom.getDocumentElement() != null) snap.walk(dom, dom.getDocumentElement(), "");
        return snap;
    }

    private void walk(Document dom, Element el, String label) {
        if (label.isEmpty()) label = name(el, "", 1, 1);
        labels.add(label);
        elements.put(label, el);
        CSSStyleDeclaration cs = dom.getComputedStyle(el);
        Map<String, String> style = new LinkedHashMap<>();
        for (int i = 0, n = cs.getLength(); i < n; i++) {
            String prop = cs.item(i);
            style.put(prop, cs.getPropertyValue(prop));
        }
        styles.put(label, style);
        rects.put(label, el.getBoundingClientRect());
        String tag = tag(el); // style・script の中身は文字ではない（CSS の違いは計算済みスタイルの層が見る）
        if (el.getChildElementCount() == 0 && !"style".equals(tag) && !"script".equals(tag)) texts.put(label, el.getTextContent());
        Map<String, Integer> sameTag = new HashMap<>();
        for (Element c = el.getFirstElementChild(); c != null; c = c.getNextElementSibling()) sameTag.merge(tag(c), 1, Integer::sum);
        Map<String, Integer> seen = new HashMap<>();
        for (Element c = el.getFirstElementChild(); c != null; c = c.getNextElementSibling()) {
            int k = seen.merge(tag(c), 1, Integer::sum);
            walk(dom, c, name(c, label, k, sameTag.get(tag(c))));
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

    /**
     * 両方にある要素の、値の違う計算済みスタイル。片方にしか列挙されないプロパティは、もう片方の面へその名前の算出値を問い合わせる
     * （比べるのは両方の標本を採った直後で、面はまだ同じ時刻にある）。
     */
    static List<String> styleDiff(UiSnapshot a, UiSnapshot b) {
        List<String> out = new ArrayList<>();
        for (String l : a.labels) {
            Map<String, String> sa = a.styles.get(l), sb = b.styles.get(l);
            if (sb == null || sa.equals(sb)) continue;
            Set<String> props = new LinkedHashSet<>(sa.keySet());
            props.addAll(sb.keySet());
            for (String p : props) {
                String va = sa.containsKey(p) ? sa.get(p) : a.valueOf(l, p), vb = sb.containsKey(p) ? sb.get(p) : b.valueOf(l, p);
                if (!Objects.equals(va, vb)) out.add(l + " " + p + ": " + show(va) + " → " + show(vb));
            }
        }
        return out;
    }

    private String valueOf(String label, String prop) {
        Element el = elements.get(label);
        return el == null || dom == null ? null : dom.getComputedStyle(el).getPropertyValue(prop);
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

    /** 違う画素の数と、それを囲む矩形（大きさが違えばその旨だけ）。 */
    static List<String> pixelDiff(UiSnapshot a, UiSnapshot b) {
        if (a.pixelWidth != b.pixelWidth || a.pixelHeight != b.pixelHeight) {
            return List.of("面の大きさ " + a.pixelWidth + "×" + a.pixelHeight + " → " + b.pixelWidth + "×" + b.pixelHeight);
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
        return String.format(Locale.ROOT, "(%s, %s, %s×%s)", num(r.x()), num(r.y()), num(r.width()), num(r.height()));
    }

    private static String num(float v) {
        return v == Math.rint(v) ? Long.toString((long) v) : String.format(Locale.ROOT, "%.2f", v);
    }
}
