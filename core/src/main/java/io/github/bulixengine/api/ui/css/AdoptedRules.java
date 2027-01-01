package io.github.bulixengine.api.ui.css;

import io.github.bulixengine.api.cssom.CSSRuleList;
import io.github.bulixengine.api.cssom.CSSStyleRule;
import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.api.dom.Document;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * {@link CssClass} の規則を、文書の {@code adoptedStyleSheets} へ 1 枚の構築したシートとして採用する（標準の CSSOM だけを使う）。
 * 文書が同じ規則のシートを採用済みなら何もせず、同じ先頭のセレクタで別の規則のシートを採用済みなら名前の衝突として
 * {@link IllegalStateException}（Java で定義したクラスどうしの衝突。作者の CSS との重なりは棄却せず {@link CssCheck} が知らせる）。
 */
final class AdoptedRules {

    private final String owner;
    /** 規則の CSS（{@code selector{prop:value;…}}。採用の順）。 */
    private final List<String> rules;
    private final String firstSelector;
    /** エンジンが直列化した規則の文（{@code cssText}）。初めて採用したシートから作る（決まった値の写し。どの文書でも同じ）。 */
    private volatile List<String> serialized;

    AdoptedRules(String owner, List<String> rules) {
        this.owner = owner;
        this.rules = List.copyOf(rules);
        this.firstSelector = rules.isEmpty() ? "" : rules.get(0).substring(0, rules.get(0).indexOf('{')).trim();
    }

    /** {@code selector} と宣言（{@code prop:value} の並び）の規則の CSS。 */
    static String rule(String selector, List<String> declarations) {
        StringBuilder sb = new StringBuilder(selector.length() + declarations.size() * 24).append(selector).append('{');
        for (String d : declarations) sb.append(d).append(';');
        return sb.append('}').toString();
    }

    void adopt(Document document) {
        Objects.requireNonNull(document, "document");
        if (rules.isEmpty()) return;
        List<CSSStyleSheet> sheets = document.getAdoptedStyleSheets();
        for (CSSStyleSheet sheet : sheets) {
            CSSRuleList list = sheet.getCssRules();
            if (list.getLength() == 0 || !(list.item(0) instanceof CSSStyleRule first) || !first.getSelectorText().equals(firstSelector)) continue;
            if (sameRules(list, document)) return;
            throw new IllegalStateException("スタイル名 '" + owner + "' は別の規則で採用済み（名前の衝突）");
        }
        CSSStyleSheet sheet = build(document);
        List<CSSStyleSheet> next = new ArrayList<>(sheets.size() + 1);
        next.addAll(sheets);
        next.add(sheet);
        document.setAdoptedStyleSheets(next);
    }

    private CSSStyleSheet build(Document document) {
        CSSStyleSheet sheet = document.getDefaultView().newCSSStyleSheet();
        for (String r : rules) sheet.insertRule(r, sheet.getCssRules().getLength());
        if (serialized == null) serialized = texts(sheet.getCssRules());
        return sheet;
    }

    private boolean sameRules(CSSRuleList list, Document document) {
        List<String> mine = serialized;
        if (mine == null) mine = serialized = texts(build(document).getCssRules()); // 採用しない下書きのシートで直列化を知る
        if (list.getLength() != mine.size()) return false;
        for (int i = 0; i < mine.size(); i++) {
            if (!mine.get(i).equals(list.item(i).getCssText())) return false;
        }
        return true;
    }

    private static List<String> texts(CSSRuleList list) {
        List<String> out = new ArrayList<>(list.getLength());
        for (int i = 0; i < list.getLength(); i++) out.add(list.item(i).getCssText());
        return List.copyOf(out);
    }
}
