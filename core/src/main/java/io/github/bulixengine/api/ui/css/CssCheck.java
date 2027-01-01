package io.github.bulixengine.api.ui.css;

import io.github.bulixengine.api.cssom.CSSRuleList;
import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.cssom.CSSStyleRule;
import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.NodeList;
import io.github.bulixengine.api.dom.Window;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 開発時の CSS の診断。呼んだときだけ文書と Java で定義したクラスを調べ、見つけたことの一覧を返す（描くフレームの費用は増えない）。
 * 診断は知らせるだけで、作者の CSS の有効な宣言を棄却しない。
 *
 * <pre>{@code
 * for (CssCheck.Finding f : CssCheck.run(document, Styles.ALL)) System.err.println(f);
 * }</pre>
 *
 * <p>作者の CSS は文書の {@code <style>} と採用したシートを読む（外部のシート {@code <link>} の中身は読まない）。カスタムプロパティの
 * 未定義・未使用は、作者の CSS・インラインスタイルと、文書が採用した（今の画面で使っている）クラスから数える。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class CssCheck {

    /** 見つけたことの種類。 */
    public enum Kind {
        /** Java のクラスと同じ名前のクラスを作者の CSS も選ぶ・同じ名前の Java のクラスが別の規則を持つ。 */
        SAME_NAME,
        /** 同じ詳細度の 2 つのクラスの規則が、1 つの要素で同じプロパティに違う値を宣言する（勝ち負けが採用の順で決まる）。 */
        SAME_SPECIFICITY,
        /** {@code var(--x)} を代わりの値なしで読むのに、どこでも宣言していない。 */
        UNDEFINED_CUSTOM_PROPERTY,
        /** 宣言したカスタムプロパティを、どこでも読まない。 */
        UNUSED_CUSTOM_PROPERTY,
        /** {@code !important} の宣言。 */
        IMPORTANT,
        /** 型の無い生の値（{@link Raw}）の宣言。 */
        RAW_VALUE,
        /** パーサーが受け付けずに捨てた宣言・規則（値の書き誤り・知らないプロパティ）。 */
        DROPPED
    }

    /** 見つけたこと 1 つ（種類・対象〈セレクタやプロパティ〉・説明）。 */
    public record Finding(Kind kind, String subject, String message) {
        @Override
        public String toString() {
            return kind + " " + subject + ": " + message;
        }
    }

    private static final Pattern VAR = Pattern.compile("var\\(\\s*(--[A-Za-z0-9_-]+)\\s*(,)?");

    private final Document document;
    private final Window window;
    private final List<Finding> out = new ArrayList<>();
    private final Set<String> declared = new LinkedHashSet<>();
    private final Map<String, Boolean> referenced = new LinkedHashMap<>(); // 名前 → 代わりの値なしで読む所があるか

    private CssCheck(Document document) {
        this.document = Objects.requireNonNull(document, "document");
        Window w = document.getDefaultView();
        if (w == null) throw new IllegalArgumentException("Window の無い文書は調べられない");
        this.window = w;
    }

    /** {@code document} と、Java で定義したクラス {@code classes}（土台も含めて調べる）を調べる。 */
    public static List<Finding> run(Document document, CssClass... classes) {
        return run(document, List.of(classes));
    }

    /** {@code document} と、Java で定義したクラス {@code classes}（土台も含めて調べる）を調べる。 */
    public static List<Finding> run(Document document, List<CssClass> classes) {
        CssCheck c = new CssCheck(document);
        List<CssClass> all = new ArrayList<>();
        for (CssClass k : classes) collect(Objects.requireNonNull(k, "class"), all);
        Map<CssClass, List<CSSStyleRule>> parsed = new LinkedHashMap<>();
        for (CssClass k : all) parsed.put(k, c.parseClass(k));
        List<CSSStyleRule> author = c.authorRules(all);
        c.sameNames(all, author);
        c.sameSpecificity(all, parsed);
        for (CSSStyleRule r : author) c.scan(r.getSelectorText(), r.getStyle());
        // カスタムプロパティの宣言と読みは、文書が採用したクラス（今の画面で使っているもの）だけを数える
        List<String> adopted = new ArrayList<>();
        for (CSSStyleSheet sheet : document.getAdoptedStyleSheets()) {
            for (int i = 0; i < sheet.getCssRules().getLength(); i++) {
                if (sheet.getCssRules().item(i) instanceof CSSStyleRule s) adopted.add(s.getSelectorText());
            }
        }
        for (var e : parsed.entrySet()) {
            if (adopted.stream().noneMatch(sel -> ownRule(e.getKey(), sel))) continue;
            for (CSSStyleRule r : e.getValue()) if (r != null) c.scan(r.getSelectorText(), r.getStyle());
        }
        c.inlineStyles();
        c.customProperties();
        return List.copyOf(c.out);
    }

    private static void collect(CssClass k, List<CssClass> into) {
        if (into.contains(k)) return;
        for (CssClass b : k.bases()) collect(b, into);
        into.add(k);
    }

    /** クラスの規則を下書きのシート（採用しない）で読み、生の値と捨てた宣言を知らせる。読めない規則は null。 */
    private List<CSSStyleRule> parseClass(CssClass k) {
        List<CSSStyleRule> rules = new ArrayList<>();
        for (CssClass.Rule r : k.rules()) {
            CSSStyleSheet draft = window.newCSSStyleSheet();
            CSSStyleRule parsed = null;
            try {
                draft.insertRule(AdoptedRules.rule(r.selector(), r.declarations()), 0);
                if (draft.getCssRules().item(0) instanceof CSSStyleRule s) parsed = s;
            } catch (DOMException e) {
                out.add(new Finding(Kind.DROPPED, r.selector(), "規則が読めない（" + e.getMessage() + "）"));
            }
            rules.add(parsed);
            for (String p : r.rawProperties()) {
                out.add(new Finding(Kind.RAW_VALUE, r.selector() + " " + p, "型の無い生の値（型を足したら置き換える）"));
            }
            if (parsed == null) continue;
            for (String p : r.properties()) {
                if (parsed.getStyle().getPropertyValue(p).isEmpty()) {
                    out.add(new Finding(Kind.DROPPED, r.selector() + " " + p, "パーサーが捨てた宣言（値か名前の書き誤り）"));
                }
            }
        }
        return rules;
    }

    /**
     * 作者の CSS の規則: {@code <style>} の中身を下書きのシートで読んだものと、採用したシートの規則（調べるクラスが採用した自分の規則は除く）。
     */
    private List<CSSStyleRule> authorRules(List<CssClass> classes) {
        List<CSSStyleRule> rules = new ArrayList<>();
        NodeList styles = document.querySelectorAll("style");
        for (int i = 0; i < styles.getLength(); i++) {
            CSSStyleSheet draft = window.newCSSStyleSheet();
            draft.replaceSync(Objects.requireNonNullElse(styles.item(i).getTextContent(), ""));
            addStyleRules(draft.getCssRules(), rules);
        }
        List<CSSStyleRule> adopted = new ArrayList<>();
        for (CSSStyleSheet sheet : document.getAdoptedStyleSheets()) addStyleRules(sheet.getCssRules(), adopted);
        for (CSSStyleRule r : adopted) if (classes.stream().noneMatch(k -> ownRule(k, r.getSelectorText()))) rules.add(r);
        return rules;
    }

    private static void addStyleRules(CSSRuleList list, List<CSSStyleRule> into) {
        for (int i = 0; i < list.getLength(); i++) if (list.item(i) instanceof CSSStyleRule s) into.add(s);
    }

    private void sameNames(List<CssClass> all, List<CSSStyleRule> author) {
        Map<String, CssClass> byName = new LinkedHashMap<>();
        for (CssClass k : all) {
            CssClass prev = byName.putIfAbsent(k.className(), k);
            if (prev != null && !prev.rules().equals(k.rules())) {
                out.add(new Finding(Kind.SAME_NAME, "." + k.className(), "同じ名前の Java のクラスが 2 つあり、規則が違う（後から採用した方が例外になる）"));
            }
            Pattern token = Pattern.compile("\\." + Pattern.quote(k.className()) + "(?![A-Za-z0-9_-])");
            for (CSSStyleRule r : author) {
                if (token.matcher(r.getSelectorText()).find()) {
                    out.add(new Finding(Kind.SAME_NAME, "." + k.className(), "作者の CSS の規則 '" + r.getSelectorText()
                            + "' も同じ名前のクラスを選ぶ（両方の宣言が掛かる）"));
                }
            }
        }
    }

    /** 規則がこのクラス自身の規則か（採用したクラスのシートを作者の CSS と数えない）。 */
    private static boolean ownRule(CssClass k, String selectorText) {
        for (CssClass.Rule r : k.rules()) if (r.selector().replace(" ", "").equals(selectorText.replace(" ", ""))) return true;
        return false;
    }

    private void sameSpecificity(List<CssClass> all, Map<CssClass, List<CSSStyleRule>> parsed) {
        for (int i = 0; i < all.size(); i++) {
            for (int j = i + 1; j < all.size(); j++) {
                CssClass a = all.get(i), b = all.get(j);
                if (a.extendsOrIs(b) || b.extendsOrIs(a)) continue; // 土台と派生は採用の順が決まっている
                List<CssClass.Rule> ra = a.rules(), rb = b.rules();
                for (int x = 0; x < ra.size(); x++) {
                    for (int y = 0; y < rb.size(); y++) {
                        compare(ra.get(x), parsed.get(a).get(x), rb.get(y), parsed.get(b).get(y));
                    }
                }
            }
        }
    }

    private void compare(CssClass.Rule a, @Nullable CSSStyleRule pa, CssClass.Rule b, @Nullable CSSStyleRule pb) {
        if (pa == null || pb == null) return;
        int[] sa = specificity(a.selector()), sb = specificity(b.selector());
        if (sa == null || sb == null || !java.util.Arrays.equals(sa, sb)) return;
        List<String> clash = new ArrayList<>();
        for (String p : a.properties()) {
            if (!b.properties().contains(p)) continue;
            String va = pa.getStyle().getPropertyValue(p), vb = pb.getStyle().getPropertyValue(p);
            if (!va.isEmpty() && !vb.isEmpty() && !va.equals(vb)) clash.add(p);
        }
        if (clash.isEmpty()) return;
        NodeList candidates = document.querySelectorAll(a.selector());
        int both = 0;
        for (int i = 0; i < candidates.getLength(); i++) if (candidates.item(i) instanceof Element e && e.matches(b.selector())) both++;
        if (both == 0) return;
        out.add(new Finding(Kind.SAME_SPECIFICITY, a.selector() + " / " + b.selector(), "同じ詳細度の規則が " + both
                + " 個の要素で " + String.join("・", clash) + " を競る（採用の順で後の方が勝つ。土台にするか、複合セレクタで詳細度を上げる）"));
    }

    /** 単純なセレクタの詳細度（ID・クラスと属性と疑似クラス・型）。括弧・カンマを含むものは数えない（null）。 */
    static int @Nullable [] specificity(String selector) {
        if (selector.indexOf('(') >= 0 || selector.indexOf(',') >= 0) return null;
        int ids = 0, classes = 0, types = 0;
        boolean inAttr = false;
        boolean compoundStart = true;
        for (int i = 0; i < selector.length(); i++) {
            char c = selector.charAt(i);
            if (inAttr) {
                if (c == ']') inAttr = false;
                continue;
            }
            switch (c) {
                case '#' -> ids++;
                case '.', '[' -> {
                    classes++;
                    inAttr = c == '[';
                }
                case ':' -> {
                    if (i + 1 < selector.length() && selector.charAt(i + 1) == ':') {
                        types++; // 疑似要素
                        i++;
                    } else {
                        classes++;
                    }
                }
                case ' ', '>', '+', '~' -> compoundStart = true;
                default -> {
                    if (compoundStart && Character.isLetter(c)) types++;
                }
            }
            if (c != ' ' && c != '>' && c != '+' && c != '~') compoundStart = false;
        }
        return new int[] {ids, classes, types};
    }

    /** 規則の宣言から、カスタムプロパティの宣言・読み・{@code !important} を拾う。 */
    private void scan(String where, CSSStyleDeclaration style) {
        for (int i = 0; i < style.getLength(); i++) {
            String p = style.item(i);
            if (p.startsWith("--")) declared.add(p);
            if ("important".equals(style.getPropertyPriority(p))) {
                out.add(new Finding(Kind.IMPORTANT, where + " " + p, "!important（詳細度と採用の順を飛び越える。複合セレクタで足りないか確かめる）"));
            }
        }
        references(style.getCssText());
    }

    private void references(String cssText) {
        Matcher m = VAR.matcher(cssText);
        while (m.find()) referenced.merge(m.group(1), m.group(2) == null, Boolean::logicalOr);
    }

    /** 要素のインラインスタイル（{@code style} 属性・{@code Css.inline}）の宣言と読み。 */
    private void inlineStyles() {
        NodeList styled = document.querySelectorAll("[style]");
        for (int i = 0; i < styled.getLength(); i++) {
            if (!(styled.item(i) instanceof Element e)) continue;
            CSSStyleDeclaration style = e.getStyle();
            for (int k = 0; k < style.getLength(); k++) if (style.item(k).startsWith("--")) declared.add(style.item(k));
            references(style.getCssText());
        }
    }

    private void customProperties() {
        for (var e : referenced.entrySet()) {
            if (e.getValue() && !declared.contains(e.getKey())) {
                out.add(new Finding(Kind.UNDEFINED_CUSTOM_PROPERTY, e.getKey(), "代わりの値なしで読むのに、どこでも宣言していない"));
            }
        }
        for (String d : declared) {
            if (!referenced.containsKey(d)) out.add(new Finding(Kind.UNUSED_CUSTOM_PROPERTY, d, "宣言したのに、どこでも読まない"));
        }
    }
}
