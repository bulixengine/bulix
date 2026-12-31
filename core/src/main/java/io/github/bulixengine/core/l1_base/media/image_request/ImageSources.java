package io.github.bulixengine.core.l1_base.media.image_request;

import java.util.ArrayList;
import java.util.List;

/**
 * 画像の候補の選択: {@code <img srcset sizes>}（HTML §4.8.4.3）。{@code image-set()}（CSS Images 4 §2.3）の候補は値の型
 * （{@code core.l2_document.css.property_values.image_and_gradient.ImageLayers}）が字句の木から読み、選び方（{@link #nearer}）だけをここと共有する。
 *
 * 候補は {@code (url, density)}。{@code w} 記述子は {@code sizes} で決めた描画幅で割って密度にする。描画幅は呼び手が渡す
 * （{@code sizes} の条件と長さは CSS の媒体の評価器と数式で読む {@code core.l2_document.css.stylesheet.SourceSizes}。この層は CSS を参照できない。BX-330 ④）。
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

    /** 最も近い密度を選ぶ（{@link #nearer}）。 */
    public static ImageChoice pick(List<Candidate> cands, double dppx) {
        Candidate best = null;
        for (Candidate c : cands) if (best == null || nearer(c.density, best.density, dppx)) best = c;
        return best == null ? null : new ImageChoice(best.url, best.density);
    }

    /** 密度 {@code candidate} が今の候補 {@code best} より良いか: dppx 以上で最小、無ければ最大。同じ密度は先のもの（{@code srcset} と {@code image-set()} の共通の規則）。 */
    public static boolean nearer(double candidate, double best, double dppx) {
        return best < dppx ? candidate > best : candidate >= dppx && candidate < best;
    }
}
