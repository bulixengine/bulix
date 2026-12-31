package io.github.bulixengine.core.l2_document.dom.node_tree;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 属性の書き込みの入口（{@link #set} / {@link #remove}）と、その上に作る便利な操作（class の語の一覧・インライン style の宣言・
 * dataset は {@link DatasetMap}）。{@link HtmlNode} から分けた（BX-198）。便利な操作の書き込みも {@link #set} / {@link #remove} を通す
 * （MutationObserver と文書への通知が 1 か所に集まる）。
 */
final class NodeAttributes {
    private static final Pattern WHITESPACE_SPLIT = Pattern.compile("\\s+");

    private NodeAttributes() {}

    /**
     * 属性の名前を ASCII の小文字にする（DOM の {@code setAttribute}・{@code getAttribute} ほか。HTML の文書の要素は名前を小文字にする）。パーサは
     * SVG の要素の属性も小文字で持つ（{@code viewBox} は {@code viewbox}）ので、SVG の要素も同じに読む。大文字が無ければ同じ文字列を返す（確保しない）。
     *
     * <p>何が壊れていたか: 名前をそのまま持ち、{@code setAttribute("preserveAspectRatio", …)} は描き手が読む {@code preserveaspectratio} と別の属性に
     * なって効かず、{@code getAttribute("viewBox")} は読み込んだ文書の {@code viewbox} を引けなかった。</p>
     */
    static String lower(String name) {
        for (int i = 0, n = name.length(); i < n; i++) {
            char c = name.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                char[] cs = name.toCharArray();
                for (int j = i; j < n; j++) if (cs[j] >= 'A' && cs[j] <= 'Z') cs[j] = (char) (cs[j] + ('a' - 'A'));
                return new String(cs);
            }
        }
        return name;
    }

    static void set(HtmlNode n, String name, String value) {
        if (name == null) return;
        name = lower(name);
        String oldVal = n.attrs.get(name);
        String newVal = value != null ? value : "";
        n.attrsForWrite().put(name, newVal);
        if (n instanceof HtmlElement el) written(el, name, newVal);
        MutationObserverManager.queueAttributes(n, name, oldVal);
        DocumentLink.attributeChanged(n, name, oldVal, newVal);
    }

    /** 要素が属性の値から作って持つ物（インライン style・画像の要求・再生の失敗）を合わせる。同じ値を書いたときも呼ぶ。 */
    private static void written(HtmlElement el, String name, @Nullable String value) {
        if ("style".equals(name)) el.syncStyleFromAttribute(value);
        else if (el instanceof ImageElement img) img.attributeWritten(name);
        else if ("src".equals(name)) MediaElementOps.sourceWritten(el, value != null);
    }

    /** {@code id} を書く（空白だけ・null なら消す。前後の空白は落とす）。 */
    static void setId(HtmlNode n, String id) {
        if (id == null || id.trim().isEmpty()) remove(n, "id");
        else set(n, "id", id.trim());
    }

    /**
     * 利用者が欄に入れた値を書く（打った文字・つまみ・選んだ項目）。欄の値は {@code value} 属性とは別のもの（HTML §4.10.18.1）なので、属性の変化としては
     * 知らせない（{@code MutationObserver} の記録・要素の振る舞い）。値を読む規則（{@code :placeholder-shown}・{@code :valid} ほか）と描画は、属性の変化と同じに
     * 直る。スクリプトが値を書く口（{@code HTMLInputElement#setValue}）は {@link #set}。
     */
    static void enterValue(HtmlNode field, String value) {
        String old = field.attrs.get("value");
        field.attrsForWrite().put("value", value);
        HtmlDocument doc = DocumentLink.connected(field);
        if (doc != null) doc.attributeWritten(field, "value", old, value);
    }

    /** {@code force} なら無いときだけ空の値で書き（あれば値を変えない）、そうでなければ消す（DOM §4.9 の {@code toggleAttribute}。名前が null なら何もせず false）。 */
    static boolean toggle(HtmlNode n, String name, boolean force) {
        if (name == null) return false;
        if (force) {
            if (!n.hasAttribute(name)) n.setAttribute(name, "");
        } else n.removeAttribute(name);
        return force;
    }

    static void remove(HtmlNode n, String name) {
        if (name == null) return;
        name = lower(name);
        if (!n.attrs.containsKey(name)) return;
        String oldVal = n.attrs.remove(name);
        if (n instanceof HtmlElement el) written(el, name, null);
        MutationObserverManager.queueAttributes(n, name, oldVal);
        DocumentLink.attributeChanged(n, name, oldVal, null);
    }

    static List<String> classes(HtmlNode n) {
        String classStr = n.attrs.get("class");
        if (classStr == null || classStr.trim().isEmpty()) return new ArrayList<>();
        return new ArrayList<>(Arrays.asList(WHITESPACE_SPLIT.split(classStr.trim())));
    }

    static void addClass(HtmlNode n, String... classNames) {
        List<String> current = classes(n);
        boolean modified = false;
        for (String cn : classNames) {
            if (cn == null) continue;
            for (String part : WHITESPACE_SPLIT.split(cn.trim())) {
                if (!part.isEmpty() && !current.contains(part)) {
                    current.add(part);
                    modified = true;
                }
            }
        }
        if (modified) writeClasses(n, current);
    }

    static void removeClass(HtmlNode n, String... classNames) {
        List<String> current = classes(n);
        boolean modified = false;
        for (String cn : classNames) {
            if (cn == null) continue;
            for (String part : WHITESPACE_SPLIT.split(cn.trim())) {
                if (current.remove(part)) modified = true;
            }
        }
        if (modified) writeClasses(n, current);
    }

    static boolean toggleClass(HtmlNode n, String className) {
        if (className == null || className.trim().isEmpty()) return false;
        String clean = className.trim();
        List<String> current = classes(n);
        boolean add = !current.remove(clean);
        if (add) current.add(clean);
        writeClasses(n, current);
        return add;
    }

    private static void writeClasses(HtmlNode n, List<String> classList) {
        if (classList.isEmpty()) n.removeAttribute("class");
        else n.setAttribute("class", String.join(" ", classList));
    }

    static void setStyleProperty(HtmlNode n, String property, String value) {
        if (property == null || property.trim().isEmpty()) return;
        Map<String, String> styleMap = parseInlineStyle(n);
        String key = property.trim().toLowerCase();
        if (value == null || value.trim().isEmpty()) styleMap.remove(key);
        else styleMap.put(key, value.trim());
        if (styleMap.isEmpty()) {
            n.removeAttribute("style");
        } else {
            n.setAttribute("style", styleMap.entrySet().stream()
                    .map(e -> e.getKey() + ": " + e.getValue() + ";")
                    .collect(Collectors.joining(" ")));
        }
    }

    static String styleProperty(HtmlNode n, String property) {
        if (property == null || property.trim().isEmpty()) return null;
        return parseInlineStyle(n).get(property.trim().toLowerCase());
    }

    private static Map<String, String> parseInlineStyle(HtmlNode n) {
        Map<String, String> map = new LinkedHashMap<>();
        String raw = n.attrs.getOrDefault("style", "");
        if (!raw.isEmpty()) {
            for (String decl : raw.split(";")) {
                int colon = decl.indexOf(':');
                if (colon > 0) {
                    String k = decl.substring(0, colon).trim().toLowerCase();
                    String v = decl.substring(colon + 1).trim();
                    if (!k.isEmpty()) map.put(k, v);
                }
            }
        }
        return map;
    }
}
