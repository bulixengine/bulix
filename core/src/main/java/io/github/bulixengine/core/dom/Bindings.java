package io.github.bulixengine.core.dom;

import io.github.bulixengine.core.dom.node.NodeBuild;

import io.github.bulixengine.core.dom.node.*;
import io.github.bulixengine.core.dom.node.HtmlDocument.HtmlDocumentFragment;

import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * テンプレート置換および宣言的バインディング（data-*）を一元的に解釈する純 Java エンジン。
 *
 * <p>STRUCTURE_PLAN S6 に準拠し、DOM に対するバインディング処理（{{...}} プレースホルダ、
 * 国際化属性、モデル同期、属性・スタイル・条件付き表示、繰り返しリスト、仮想リスト構築など）の
 * 解釈をこの 1 クラスに集約する。</p>
 *
 * <p>状態の値の DOM への同期は {@link ReactiveDomBinder}、キー単位の依存追跡は {@link TemplateDeps} にある。MOD の宣言
 * （pub/sub の {@code data-bind}・{@code data-list}・{@code data-hud}・{@code data-tracker}）とテンプレート変数 {@code {{@…}}} は M6f-7D で
 * MOD へ移した（エンジンは解かない）。</p>
 */
public final class Bindings {

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{\\{([^}]+)}}");
    static final Pattern FOR_EXPR_PATTERN = Pattern.compile("^([a-zA-Z0-9_]+)\\s+in\\s+([a-zA-Z0-9_.-]+)$");
    private static final Pattern COMPARE_EXPR_PATTERN = Pattern.compile("^([a-zA-Z0-9_.-]+)\\s*(==|!=|>=|<=|>|<)\\s*(.+)$");


    private Bindings() {}

    // ------------------------------------------------------------------
    // プレースホルダ解決（旧 TemplateEngine）
    // ------------------------------------------------------------------

    /**
     * テンプレート走査の共通実装。
     */
    public static void applyTemplate(HtmlNode node, Function<String, String> replacer) {
        if (node == null || replacer == null) return;

        if (node.text() != null && node.text().contains("{{")) {
            NodeBuild.writeText(node, replacer.apply(node.text()));
        }

        for (String key : node.getAttributeNames()) {
            String val = node.getAttribute(key);
            if (val != null && val.contains("{{")) {
                DomUtils.updateAttribute(node, key, replacer.apply(val), false);
            }
        }

        if (node.hasAttribute("id")) {
            node.setId(node.getAttribute("id"));
        }

        for (HtmlNode child : node.children()) {
            applyTemplate(child, replacer);
        }
    }

    /** {@code key, arg1, arg2} を分ける。引用符で囲んだ引数の中のカンマは区切りにしない。 */
    static List<String> splitI18n(String body) {
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        char quote = 0;
        for (char c : body.toCharArray()) {
            if (quote != 0) {
                if (c == quote) quote = 0;
                cur.append(c);
            } else if (c == '\'' || c == '"') {
                quote = c;
                cur.append(c);
            } else if (c == ',') {
                parts.add(cur.toString().trim());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        parts.add(cur.toString().trim());
        return parts;
    }

    /** 引数。状態にあるキーならその値、引用符つきなら中身、それ以外は書かれたまま。 */
    private static String i18nArg(String arg, Map<String, String> data) {
        if (arg.length() >= 2 && (arg.charAt(0) == '\'' || arg.charAt(0) == '"') && arg.charAt(arg.length() - 1) == arg.charAt(0)) {
            return arg.substring(1, arg.length() - 1);
        }
        return data != null && data.containsKey(arg) ? data.get(arg) : arg;
    }

    /**
     * i18n、ローカル環境変数（@key）、およびスコープデータ（key）の展開を一元的に処理します。
     */
    public static String resolve(String text, Map<String, String> data, Map<String, String> env) {
        if (text == null || !text.contains("{{")) return text != null ? text : "";

        Matcher m = PLACEHOLDER_PATTERN.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String expr = m.group(1).trim();
            String replacement = null;

            if (expr.startsWith("i18n:") || expr.startsWith("@i18n:")) {
                List<String> parts = splitI18n(expr.substring(expr.indexOf(':') + 1));
                if (parts.size() == 1) {
                    replacement = BindingHooks.current().i18nResolver().apply(parts.get(0));
                } else {
                    Object[] args = new Object[parts.size() - 1];
                    for (int i = 1; i < parts.size(); i++) args[i - 1] = i18nArg(parts.get(i), data);
                    replacement = BindingHooks.current().i18nFormatter().apply(parts.get(0), args);
                }
            } else if (expr.contains("|") && expr.toLowerCase(Locale.ROOT).endsWith("i18n")) {
                String rawKey = expr.substring(0, expr.indexOf('|')).trim().replaceAll("^['\"]+|['\"]+$", "");
                String resolvedKey = data != null ? data.getOrDefault(rawKey, rawKey) : rawKey;
                replacement = BindingHooks.current().i18nResolver().apply(resolvedKey);
            } else if (expr.startsWith("@")) {
                if (env != null && env.containsKey(expr)) {
                    replacement = env.get(expr);
                } else {
                    replacement = m.group(0);
                }
            } else {
                if (data != null && data.containsKey(expr)) {
                    replacement = data.get(expr);
                } else {
                    replacement = m.group(0);
                }
            }

            if (replacement == null) replacement = m.group(0);
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // 国際化属性（data-i18n*）
    // ------------------------------------------------------------------

    public static boolean applyI18nAttributes(HtmlNode vNode) {
        if (vNode == null) return false;
        boolean changed = false;

        if (vNode.hasAttribute("data-i18n")) {
            String key = vNode.getAttribute("data-i18n").trim();
            if (!key.isEmpty()) {
                String tr = BindingHooks.current().i18nResolver().apply(key);
                if (!Objects.equals(vNode.getTextContent(), tr)) {
                    vNode.updateTextContent(tr);
                    changed = true;
                }
            }
        }
        if (vNode.hasAttribute("data-i18n-placeholder")) {
            String tr = BindingHooks.current().i18nResolver().apply(vNode.getAttribute("data-i18n-placeholder").trim());
            if (!Objects.equals(vNode.getAttribute("placeholder"), tr)) {
                vNode.setAttribute("placeholder", tr);
                changed = true;
            }
        }
        if (vNode.hasAttribute("data-i18n-title")) {
            String tr = BindingHooks.current().i18nResolver().apply(vNode.getAttribute("data-i18n-title").trim());
            if (!Objects.equals(vNode.getAttribute("title"), tr)) {
                vNode.setAttribute("title", tr);
                changed = true;
            }
        }
        return changed;
    }

    // ------------------------------------------------------------------
    // 条件評価（旧 ReactiveStateStore.evaluateCondition）
    // ------------------------------------------------------------------

    public static Boolean evaluateCondition(String expr, Map<String, String> scopeData) {
        if (expr == null || expr.isEmpty()) return null;
        Matcher cm = COMPARE_EXPR_PATTERN.matcher(expr);
        if (cm.matches()) {
            String key = cm.group(1).trim();
            String op = cm.group(2).trim();
            String rhsRaw = cm.group(3).trim().replaceAll("^['\"]+|['\"]+$", "");
            if (scopeData == null || !scopeData.containsKey(key)) return null;
            String lhsRaw = scopeData.getOrDefault(key, "");

            try {
                double lhsNum = Double.parseDouble(lhsRaw);
                double rhsNum = Double.parseDouble(rhsRaw);
                return switch (op) {
                    case "==" -> Math.abs(lhsNum - rhsNum) < 1e-6;
                    case "!=" -> Math.abs(lhsNum - rhsNum) >= 1e-6;
                    case ">" -> lhsNum > rhsNum;
                    case ">=" -> lhsNum >= rhsNum;
                    case "<" -> lhsNum < rhsNum;
                    case "<=" -> lhsNum <= rhsNum;
                    default -> false;
                };
            } catch (NumberFormatException ignored) {
                int cmp = lhsRaw.compareTo(rhsRaw);
                return switch (op) {
                    case "==" -> lhsRaw.equals(rhsRaw);
                    case "!=" -> !lhsRaw.equals(rhsRaw);
                    case ">" -> cmp > 0;
                    case ">=" -> cmp >= 0;
                    case "<" -> cmp < 0;
                    case "<=" -> cmp <= 0;
                    default -> false;
                };
            }
        }

        boolean invert = expr.startsWith("!");
        String key = invert ? expr.substring(1).trim() : expr;
        if (scopeData == null || !scopeData.containsKey(key)) return null;
        String val = scopeData.getOrDefault(key, "");
        boolean truthy = !val.isEmpty() && !"false".equalsIgnoreCase(val) && !"0".equals(val);
        return invert != truthy;
    }

    // ------------------------------------------------------------------
    // テンプレート子要素抽出・ID一意化
    // ------------------------------------------------------------------

    public static List<HtmlNode> extractTemplateChildren(HtmlNode src) {
        if (src == null) return Collections.emptyList();
        List<HtmlNode> extracted = new ArrayList<>();
        for (HtmlNode c : src.children()) {
            if ("template".equalsIgnoreCase(c.tag)) {
                for (HtmlNode tc : templateContentChildren(c)) extracted.add(tc.cloneNode(true));
            }
        }
        if (extracted.isEmpty()) {
            for (HtmlNode c : src.children()) {
                extracted.add(c.cloneNode(true));
            }
        }
        return extracted;
    }

    /** {@code template} の不活性な中身。テンプレート以外では空。 */
    private static List<HtmlNode> templateContentChildren(HtmlNode template) {
        if (template instanceof HtmlElement el && el.isTemplateElement()) {
            HtmlDocumentFragment content = el.getContent();
            return content != null ? content.children() : Collections.emptyList();
        }
        return Collections.emptyList();
    }

    public static void uniquifyIds(HtmlNode node, int index, String rowKey) {
        if (node == null) return;
        if (!node.getId().isEmpty()) {
            String suffix = (rowKey != null && !rowKey.isEmpty()) ? "_k_" + rowKey : "_row_" + index;
            node.setId(node.getId() + suffix);
        }
        for (HtmlNode child : node.children()) uniquifyIds(child, index, rowKey);
    }
}
