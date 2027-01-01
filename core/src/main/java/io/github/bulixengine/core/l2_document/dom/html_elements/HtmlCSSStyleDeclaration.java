package io.github.bulixengine.core.l2_document.dom.html_elements;

import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.core.l2_document.dom.document_context.NodeServices;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * 要素の {@code style} 属性を写した {@link CSSStyleDeclaration}（CSSOM §6.6.1）。
 *
 * <p>属性の字句は CSS の宣言の並びとして読む（{@link NodeServices#parseStyleDeclarations}。文字列・{@code url()} の中の
 * {@code ;} で切らない）。プロパティの名前は {@code --*} 以外を ASCII の小文字にし、カスタムプロパティは書いたとおりの名前で持つ。
 * 知らない名前・文法に合わない値の宣言は持たず、{@code setProperty} も受け取らない（BX-317A。以前は {@code ;} で字句を切り、
 * {@code --Foo} を小文字にし、どんな値も受け取っていた）。</p>
 */
public final class HtmlCSSStyleDeclaration implements CSSStyleDeclaration {

    private record PropertyEntry(String value, String priority) {}

    private final HtmlElement element;
    private final Map<String, PropertyEntry> properties = new LinkedHashMap<>();
    private boolean isSyncing = false;

    public HtmlCSSStyleDeclaration(HtmlElement element) {
        this.element = element;
        syncFromAttribute(element.getAttribute("style"));
    }

    public void syncFromAttribute(@Nullable String styleText) {
        if (isSyncing) return;
        properties.clear();
        if (styleText == null || styleText.isBlank()) return;
        for (NodeServices.StyleDeclaration d : NodeServices.get().parseStyleDeclarations(styleText)) {
            PropertyEntry previous = properties.get(d.name());
            // 同じ組の中では !important の宣言が後の通常の宣言に勝つ（CSS Cascade 5 §6.4）
            if (previous != null && !previous.priority().isEmpty() && !d.important()) continue;
            properties.remove(d.name()); // 後に書いた宣言の位置へ動かす
            properties.put(d.name(), new PropertyEntry(d.value(), d.important() ? "important" : ""));
        }
    }

    private void syncToAttribute() {
        if (isSyncing) return;
        isSyncing = true;
        try {
            if (properties.isEmpty()) {
                element.removeAttribute("style");
            } else {
                StringBuilder sb = new StringBuilder();
                for (Map.Entry<String, PropertyEntry> entry : properties.entrySet()) {
                    if (!sb.isEmpty()) sb.append(' ');
                    sb.append(entry.getKey()).append(": ").append(entry.getValue().value());
                    if (!entry.getValue().priority().isEmpty()) sb.append(" !important");
                    sb.append(';');
                }
                element.setAttribute("style", sb.toString());
            }
        } finally {
            isSyncing = false;
        }
    }

    /** CSSOM のプロパティ名: {@code --*} は書いたまま、それ以外は ASCII の小文字。 */
    private static String normalizeName(String property) {
        String name = property.trim();
        return name.startsWith("--") ? name : name.toLowerCase(Locale.ROOT);
    }

    @Override
    public String getCssText() {
        String attr = element.getAttribute("style");
        return attr != null ? attr : "";
    }

    @Override
    public void setCssText(String cssText) {
        syncFromAttribute(cssText);
        syncToAttribute();
    }

    @Override
    public int getLength() {
        return properties.size();
    }

    @Nullable
    @Override
    public String item(int index) {
        if (index < 0 || index >= properties.size()) return null;
        return new ArrayList<>(properties.keySet()).get(index);
    }

    @Override
    public String getPropertyValue(String property) {
        if (property == null) return "";
        PropertyEntry entry = properties.get(normalizeName(property));
        return entry != null ? entry.value() : "";
    }

    @Override
    public String getPropertyPriority(String property) {
        if (property == null) return "";
        PropertyEntry entry = properties.get(normalizeName(property));
        return entry != null ? entry.priority() : "";
    }

    /** CSSOM §6.6.1 {@code setProperty}: 空の値は削除。知らない名前・文法に合わない値・{@code important} 以外の優先度は何もしない。 */
    @Override
    public void setProperty(String property, @Nullable String value, @Nullable String priority) {
        if (property == null || property.isBlank()) return;
        String name = normalizeName(property);
        if (value == null || value.isBlank()) {
            removeProperty(name);
            return;
        }
        String pri = priority == null ? "" : priority.trim().toLowerCase(Locale.ROOT);
        if (!pri.isEmpty() && !pri.equals("important")) return;
        String v = value.trim();
        if (!NodeServices.get().acceptsDeclaration(name, v)) return;
        properties.put(name, new PropertyEntry(v, pri));
        syncToAttribute();
    }

    @Override
    public String removeProperty(String property) {
        if (property == null) return "";
        PropertyEntry removed = properties.remove(normalizeName(property));
        if (removed != null) {
            syncToAttribute();
            return removed.value();
        }
        return "";
    }
}
