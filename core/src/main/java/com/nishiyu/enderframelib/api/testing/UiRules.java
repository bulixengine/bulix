package com.nishiyu.enderframelib.api.testing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * スタイルシートの規則の層（{@link UiDiff.Layer#RULES}）: 文書の {@code <style>} の中身を規則ごとに分けた写しと、その差。
 *
 * <p>規則の鍵はセレクタ（{@code @keyframes} は {@code @keyframes 名前}。{@code @media}・{@code @supports}・{@code @container}・
 * {@code @layer} と入れ子の規則は外側の条件を {@code ›} でつないで頭に付ける）、中身は宣言（{@code @keyframes} はキーフレーム）を書いた順に
 * 並べた項目。空白と注釈は比べない。同じ鍵が 2 度あれば 2 つ目から {@code (2)} を付ける。要素の計算済みスタイルに現れない変更
 * （{@code @keyframes} の中・使われていない規則）も、ここで名指しできる。</p>
 */
final class UiRules {
    private UiRules() {}

    /** 規則の写し（鍵 → 項目。文書の順）。 */
    static Map<String, List<String>> parse(String css) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        rules(stripComments(css), "", out);
        return Collections.unmodifiableMap(out);
    }

    // ---- 分ける ----

    /** {@code text} に並ぶ規則を {@code out} へ足す。宣言（規則の外の {@code a: b;}）は {@code decls} があればそこへ、無ければ捨てる。 */
    private static void rules(String text, String prefix, Map<String, List<String>> out) {
        body(text, prefix, out, null);
    }

    private static void body(String text, String prefix, Map<String, List<String>> out, List<String> decls) {
        int i = 0, n = text.length();
        while (i < n) {
            int stop = scan(text, i); // 次の ; か { か終わり（括弧と文字列の中は飛ばす）
            String head = text.substring(i, stop).trim();
            if (stop >= n || text.charAt(stop) == ';') {
                if (!head.isEmpty()) {
                    if (head.startsWith("@")) put(out, prefix + norm(head), List.of());
                    else if (decls != null) decls.add(decl(head));
                }
                i = stop + 1;
                continue;
            }
            int close = matching(text, stop);
            String inner = text.substring(stop + 1, Math.min(close, n));
            String key = norm(head);
            String lower = key.toLowerCase(Locale.ROOT);
            if (lower.startsWith("@keyframes") || lower.startsWith("@-webkit-keyframes")) {
                put(out, prefix + key, keyframes(inner));
            } else if (lower.startsWith("@media") || lower.startsWith("@supports") || lower.startsWith("@container")
                    || lower.startsWith("@layer") || lower.startsWith("@scope") || lower.startsWith("@starting-style")) {
                rules(inner, prefix + key + " › ", out);
            } else {
                List<String> own = new ArrayList<>();
                Map<String, List<String>> nested = new LinkedHashMap<>();
                body(inner, prefix + key + " › ", nested, own); // 入れ子の規則（CSS Nesting）は自分の後に並べる
                put(out, prefix + key, own);
                for (var e : nested.entrySet()) put(out, e.getKey(), e.getValue());
            }
            i = close + 1;
        }
    }

    /** {@code @keyframes} の中身: キーフレームごとに {@code 15% { transform: scale(.5) }}。 */
    private static List<String> keyframes(String inner) {
        Map<String, List<String>> frames = new LinkedHashMap<>();
        int i = 0, n = inner.length();
        while (i < n) {
            int stop = scan(inner, i);
            if (stop >= n || inner.charAt(stop) == ';') {
                i = stop + 1;
                continue;
            }
            int close = matching(inner, stop);
            List<String> decls = new ArrayList<>();
            body(inner.substring(stop + 1, Math.min(close, n)), "", new LinkedHashMap<>(), decls);
            frames.put(norm(inner.substring(i, stop)).replace(" ,", ",").replace(", ", ","), decls);
            i = close + 1;
        }
        List<String> out = new ArrayList<>();
        for (var e : frames.entrySet()) out.add(e.getKey() + " { " + String.join("; ", e.getValue()) + " }");
        return out;
    }

    private static void put(Map<String, List<String>> out, String key, List<String> items) {
        String k = key;
        for (int dup = 2; out.containsKey(k); dup++) k = key + " (" + dup + ")";
        out.put(k, List.copyOf(items));
    }

    /** 宣言 1 つ: プロパティは小文字、値の空白は 1 つにそろえる。 */
    private static String decl(String text) {
        int colon = text.indexOf(':');
        if (colon < 0) return norm(text);
        String value = norm(text.substring(colon + 1)).replaceAll("!\\s*important$", "!important");
        return text.substring(0, colon).trim().toLowerCase(Locale.ROOT) + ": " + value;
    }

    /** {@code from} から、括弧・文字列の外の {@code ;} か {@code {} の位置（無ければ長さ）。 */
    private static int scan(String s, int from) {
        int depth = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') i = skipString(s, i);
            else if (c == '(' || c == '[') depth++;
            else if (c == ')' || c == ']') depth = Math.max(0, depth - 1);
            else if (depth == 0 && (c == ';' || c == '{')) return i;
        }
        return s.length();
    }

    /** {@code open} の {@code {} に対応する {@code }} の位置（閉じていなければ長さ）。 */
    private static int matching(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\'') i = skipString(s, i);
            else if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i;
        }
        return s.length();
    }

    private static int skipString(String s, int start) {
        char q = s.charAt(start);
        for (int i = start + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') i++;
            else if (c == q) return i;
        }
        return s.length();
    }

    private static String stripComments(String css) {
        StringBuilder sb = new StringBuilder(css.length());
        for (int i = 0; i < css.length(); i++) {
            char c = css.charAt(i);
            if (c == '"' || c == '\'') {
                int end = skipString(css, i);
                sb.append(css, i, Math.min(end + 1, css.length()));
                i = end;
            } else if (c == '/' && i + 1 < css.length() && css.charAt(i + 1) == '*') {
                int end = css.indexOf("*/", i + 2);
                i = end < 0 ? css.length() : end + 1;
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String norm(String s) {
        return s.trim().replaceAll("\\s+", " ");
    }

    // ---- 差 ----

    /** 規則の差（1 行ずつ。前の版の順、続いて後の版にだけある規則）。どちらかが写しを持たない（古い基準のファイル）なら空。 */
    static List<String> diff(Map<String, List<String>> a, Map<String, List<String>> b) {
        List<String> out = new ArrayList<>();
        if (a == null || b == null || a.equals(b)) return out;
        for (var e : a.entrySet()) {
            List<String> ib = b.get(e.getKey());
            if (ib == null) out.add("− " + e.getKey() + block(e.getValue()));
            else if (!ib.equals(e.getValue())) out.add(e.getKey() + " { " + String.join("; ", changes(e.getValue(), ib)) + " }");
        }
        for (var e : b.entrySet()) if (!a.containsKey(e.getKey())) out.add("+ " + e.getKey() + block(e.getValue()));
        return out;
    }

    private static String block(List<String> items) {
        return items.isEmpty() ? "" : " { " + String.join("; ", items) + " }";
    }

    /**
     * 項目の差: 同じ名前の項目は {@code 前 → 後}（宣言は {@code color: red → blue}、キーフレームは中身ごと）。残りのキーフレームは、数が同じなら
     * 順に {@code 前 → 後}（位置を動かした変更）。それ以外は {@code − 前}・{@code + 後}。
     */
    private static List<String> changes(List<String> a, List<String> b) {
        List<String> gone = new ArrayList<>(), come = new ArrayList<>();
        List<String> restB = new ArrayList<>(b);
        for (String x : a) if (!restB.remove(x)) gone.add(x);
        List<String> restA = new ArrayList<>(a);
        for (String y : b) if (!restA.remove(y)) come.add(y);
        List<String> out = new ArrayList<>();
        for (var it = gone.iterator(); it.hasNext(); ) {
            String x = it.next();
            String y = come.stream().filter(c -> Objects.equals(name(c), name(x))).findFirst().orElse(null);
            if (y == null) continue;
            out.add(isKeyframe(x) ? x + " → " + y : x + " → " + y.substring(name(y).length() + 2));
            come.remove(y);
            it.remove();
        }
        if (gone.size() == come.size() && gone.stream().allMatch(UiRules::isKeyframe) && come.stream().allMatch(UiRules::isKeyframe)) {
            for (int i = 0; i < gone.size(); i++) out.add(gone.get(i) + " → " + come.get(i));
        } else {
            for (String x : gone) out.add("− " + x);
            for (String y : come) out.add("+ " + y);
        }
        return out;
    }

    private static boolean isKeyframe(String item) {
        return item.contains(" {");
    }

    /** 項目の名前: 宣言はプロパティ、キーフレームは位置。 */
    private static String name(String item) {
        int brace = item.indexOf(" {");
        if (brace >= 0) return item.substring(0, brace);
        int colon = item.indexOf(':');
        return colon >= 0 ? item.substring(0, colon) : item;
    }
}
