package com.nishiyu.enderframelib.core.media;

import com.nishiyu.enderframelib.core.kernel.style.CssUnits;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 画像の候補の選択: {@code <img srcset sizes>}（HTML §4.8.4.3）と {@code image-set()}（CSS Images 4 §2.3）。
 *
 * 候補は {@code (url, density)}。{@code w} 記述子は {@code sizes} で決めた描画幅で割って密度にする。描画幅は呼び手が渡す
 * （{@code sizes} の条件と長さは CSS の媒体の評価器と数式で読む {@code core.css.SourceSizes}。この層は CSS を参照できない。M8-8 ④）。
 * 選び方は仕様どおり、デバイスピクセル比以上で最小の密度、無ければ最大の密度。
 * 選んだ画像の固有サイズは、画像の画素数を選んだ密度で割った CSS px になる。
 *
 * デバイスピクセル比は画面ごとの値なので、状態は持たず、呼び出し側が文書ごとの値
 * （{@code Viewport#devicePixelRatio}）を渡す。
 */
public final class ImageSources {

    private ImageSources() {}

    /** 候補。{@code density} は 1 CSS px あたりの画像の画素数。 */
    public record Candidate(String url, double density) {}

    // ------------------------------------------------------------------ srcset / sizes

    private record Raw(String url, double x, double w) {}

    /**
     * {@code srcset} から選ぶ。{@code srcset} が空・不正なら {@code fallback}（{@code src}）を密度 1 で返す。
     *
     * @param sourceSize {@code w} 記述子を割る描画幅（CSS px）。{@code w} 記述子があるときだけ 1 回求める
     */
    public static ImageChoice selectSrcset(String srcset, java.util.function.DoubleSupplier sourceSize, String fallback, double dppx) {
        List<Raw> raws = parseSrcset(srcset);
        if (raws.isEmpty()) return fallback == null || fallback.isBlank() ? null : new ImageChoice(fallback.trim(), 1);
        boolean anyW = false;
        for (Raw r : raws) anyW |= r.w > 0;
        double size = anyW ? sourceSize.getAsDouble() : 0;
        List<Candidate> cands = new ArrayList<>();
        for (Raw r : raws) {
            double density;
            if (r.w > 0) {
                if (!(size > 0)) continue;
                density = r.w / size;
            } else {
                density = r.x > 0 ? r.x : 1;
            }
            cands.add(new Candidate(r.url, density));
        }
        // src は密度 1 の候補として加わる（w 記述子だけの srcset では加えない: HTML §4.8.4.3.? のとおり src は 1x）
        if (!anyW && fallback != null && !fallback.isBlank()
                && cands.stream().noneMatch(c -> c.density == 1)) {
            cands.add(new Candidate(fallback.trim(), 1));
        }
        return pick(cands, dppx);
    }

    static List<Raw> parseSrcset(String srcset) {
        List<Raw> out = new ArrayList<>();
        if (srcset == null) return out;
        int i = 0;
        int n = srcset.length();
        while (i < n) {
            while (i < n && (Character.isWhitespace(srcset.charAt(i)) || srcset.charAt(i) == ',')) i++;
            if (i >= n) break;
            int start = i;
            while (i < n && !Character.isWhitespace(srcset.charAt(i))) i++;
            String url = srcset.substring(start, i);
            // URL 末尾のカンマは区切り（記述子なし）。URL 内のカンマ（data: など）は残す
            boolean trailingComma = false;
            while (url.endsWith(",")) {
                url = url.substring(0, url.length() - 1);
                trailingComma = true;
            }
            String desc = "";
            if (!trailingComma) {
                int dStart = i;
                int paren = 0;
                while (i < n && !(srcset.charAt(i) == ',' && paren == 0)) {
                    if (srcset.charAt(i) == '(') paren++;
                    else if (srcset.charAt(i) == ')') paren = Math.max(0, paren - 1);
                    i++;
                }
                desc = srcset.substring(dStart, i).trim();
            }
            if (url.isEmpty()) continue;
            double x = 0, w = 0;
            if (desc.isEmpty()) {
                x = 1;
            } else {
                // 記述子は HTML の字句（数の後ろに 1 文字の x・w。CSS の単位ではない。HTML §4.8.4.2.2）
                char kind = Character.toLowerCase(desc.charAt(desc.length() - 1));
                String number = desc.substring(0, desc.length() - 1);
                try {
                    if (kind == 'x') x = Double.parseDouble(number);
                    else if (kind == 'w') w = Integer.parseInt(number);
                    else continue;
                } catch (NumberFormatException e) {
                    continue;
                }
                if ((kind == 'x' && !(x > 0)) || (kind == 'w' && w <= 0)) continue;
            }
            out.add(new Raw(url, x, w));
        }
        return out;
    }

    /** 最も近い密度を選ぶ: dppx 以上で最小、無ければ最大。同じ密度は先のもの。 */
    static ImageChoice pick(List<Candidate> cands, double dppx) {
        if (cands.isEmpty()) return null;
        Candidate best = null;
        for (Candidate c : cands) {
            if (best == null) best = c;
            else if (best.density < dppx) {
                if (c.density > best.density) best = c;
            } else if (c.density >= dppx && c.density < best.density) {
                best = c;
            }
        }
        return new ImageChoice(best.url, best.density);
    }

    private static List<String> splitTopLevel(String s, char sep) {
        List<String> out = new ArrayList<>();
        int depth = 0, start = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') depth = Math.max(0, depth - 1);
            else if (c == sep && depth == 0) {
                out.add(s.substring(start, i));
                start = i + 1;
            }
        }
        out.add(s.substring(start));
        return out;
    }

    // ------------------------------------------------------------------ image-set()

    /**
     * {@code image-set(url(a.png) 1x, url("b.png") 2x, "c.png" 3x, url(d.png) 96dpi)} から選ぶ。
     * {@code image-set} でなければ null。{@code dpi} / {@code dpcm} は 96dpi = 1x に直す。
     */
    public static ImageChoice selectImageSet(String value, double dppx) {
        if (value == null) return null;
        String v = value.trim();
        String lower = v.toLowerCase(Locale.ROOT);
        String prefix = lower.startsWith("-webkit-image-set(") ? "-webkit-image-set(" : lower.startsWith("image-set(") ? "image-set(" : null;
        if (prefix == null || !v.endsWith(")")) return null;
        String inner = v.substring(prefix.length(), v.length() - 1);
        List<Candidate> cands = new ArrayList<>();
        for (String option : splitTopLevel(inner, ',')) {
            String o = option.trim();
            if (o.isEmpty()) continue;
            String url;
            String rest;
            if (o.regionMatches(true, 0, "url(", 0, 4)) {
                int close = matchingParen(o, 3);
                if (close < 0) continue;
                url = unquote(o.substring(4, close).trim());
                rest = o.substring(close + 1).trim();
            } else if (o.startsWith("\"") || o.startsWith("'")) {
                char q = o.charAt(0);
                int end = o.indexOf(q, 1);
                if (end < 0) continue;
                url = o.substring(1, end);
                rest = o.substring(end + 1).trim();
            } else {
                continue;
            }
            if (url.isEmpty()) continue;
            double density = 1;
            for (String word : rest.split("\\s+")) {
                String w = word.toLowerCase(Locale.ROOT);
                if (w.isEmpty() || w.startsWith("type(")) continue;
                density = resolution(w, density);
            }
            if (!(density > 0)) continue;
            cands.add(new Candidate(url, density));
        }
        return pick(cands, dppx);
    }

    public static boolean isImageSet(String value) {
        if (value == null) return false;
        String l = value.trim().toLowerCase(Locale.ROOT);
        return l.startsWith("image-set(") || l.startsWith("-webkit-image-set(");
    }

    private static double resolution(String w, double def) {
        try {
            int at = CssUnits.unitStart(w);
            double dppx = CssUnits.dppx(1, w.substring(at));
            if (at > 0 && !Double.isNaN(dppx)) return Double.parseDouble(w.substring(0, at)) * dppx;
        } catch (NumberFormatException e) {
            return -1;
        }
        return def;
    }

    private static int matchingParen(String s, int open) {
        int depth = 0;
        char quote = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '(') {
                depth++;
            } else if (c == ')' && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    private static String unquote(String s) {
        if (s.length() >= 2 && (s.startsWith("\"") || s.startsWith("'")) && s.charAt(s.length() - 1) == s.charAt(0)) {
            return s.substring(1, s.length() - 1);
        }
        return s;
    }
}
