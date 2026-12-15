package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.BorderImageRepeat;
import com.nishiyu.enderframelib.core.css.BorderImageRepeat.Mode;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.ImageLayers;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.media.ImageChoice;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code border-image}（9-slice）の幾何。スタイルと画像の画素数、枠線ボックスと枠線の太さから、9 つの
 * 「画像の切り出し（画素）→ 描く矩形（CSS px）」の組を決める。描画 API に依存せず（L0）、結果は
 * 画像の項目 9 つ以内に落ちるので、どのバックエンド（CPU・GL・Vulkan 等）でも同じ見た目になる。
 *
 * <p>対応: {@code border-image-source}（{@code url()}）・{@code slice}（数値・%・{@code fill}）・{@code width}
 * （数値＝枠線の太さの倍数・長さ・%・{@code auto}）・{@code repeat}（{@code stretch / repeat / round / space}。M9-3B）。
 * {@code outset} は未対応。並べる区画は画像を格子に並べた 1 項目（{@link Cell#nx()}・{@link Cell#ny()}）か、隙間を挟むなら 1 枚ずつの項目で、
 * 区画からはみ出すタイルは区画で切る（{@link Cell#clip()}）。
 */
public final class BorderImage {

    /**
     * 切り出し {@code (sx, sy, sw, sh)}（画像の画素）を、{@code (dx, dy, dw, dh)}（CSS px）へ横 {@code nx}・縦 {@code ny} 枚並べて貼る 1 項目。
     * {@code clip} はタイルが区画からはみ出すときの区画（はみ出さなければ null）。
     */
    public record Cell(int sx, int sy, int sw, int sh, float dx, float dy, float dw, float dh, int nx, int ny, BoxDecorations.Rect clip) {}

    /** 1 枚ずつ並べる（隙間を挟む {@code space}）ときの、項目の数の上限。 */
    private static final int MAX_CELLS = 400;

    private BorderImage() {}

    /** {@code border-image-source} が {@code url()} ならその URL。無い・{@code none}・画像でなければ null。 */
    public static String sourceUrl(ComputedStyle style) {
        ImageLayers v = style.typed().visual.borderImageSource;
        if (v == null || v.size() != 1) return null;
        ImageChoice c = v.image(0, 1.0);
        return c == null ? null : c.url();
    }

    /**
     * @param imgW   画像の幅（画素）
     * @param boxX   枠線ボックスの左上と大きさ（CSS px）
     * @param border 上・右・下・左の枠線の太さ（CSS px）
     * @return 区画（0〜9 個）。貼る先が空の区画は含めない
     */
    public static List<Cell> cells(ComputedStyle style, int imgW, int imgH, float boxX, float boxY, float boxW, float boxH,
                                   float[] border) {
        List<Cell> out = new ArrayList<>(9);
        if (imgW <= 0 || imgH <= 0 || !(boxW > 0) || !(boxH > 0)) return out;

        Style st = style.typed();
        // slice: 上・右・下・左（画像の画素。% は縦横それぞれの画像の大きさに対して）
        boolean fill = false;
        List<String> sliceTokens = new ArrayList<>();
        for (String t : split(Style.or(st.visual.borderImageSlice, "100%"))) {
            if ("fill".equalsIgnoreCase(t)) fill = true;
            else sliceTokens.add(t);
        }
        float[] s = expand4(sliceTokens, new float[]{imgH, imgW, imgH, imgW}, 1f, 0f, new float[]{imgH, imgW, imgH, imgW});
        for (int i = 0; i < 4; i++) s[i] = Math.max(0, Math.min(s[i], (i % 2 == 0) ? imgH : imgW));
        int stTop = Math.round(s[0]), sr = Math.round(s[1]), sb = Math.round(s[2]), sl = Math.round(s[3]);
        // 向かい合う辺の合計が画像を超えるときは、両方とも画像いっぱいに収める（仕様どおり、中央が空になる）
        if (sl + sr > imgW) { sl = Math.min(sl, imgW); sr = imgW - sl; }
        if (stTop + sb > imgH) { stTop = Math.min(stTop, imgH); sb = imgH - stTop; }

        // width: 上・右・下・左（CSS px）。数値は枠線の太さの倍数、auto は切り出しの大きさ
        float[] sliceCss = {stTop, sr, sb, sl};
        float fontPx = st.inherited.fontSize;
        float[] bw = new float[4];
        List<String> widthTokens = split(Style.or(st.visual.borderImageWidth, "1"));
        for (int i = 0; i < 4; i++) {
            String tok = widthTokens.isEmpty() ? "1" : widthTokens.get(sideIndex(widthTokens.size(), i));
            bw[i] = widthOf(tok, border[i], sliceCss[i], (i % 2 == 0) ? boxH : boxW, fontPx);
        }
        // 向かい合う辺の合計が箱を超えるときは、4 辺を同じ比で縮める（CSS Backgrounds 3 §6.2）
        float f = 1f;
        if (bw[1] + bw[3] > boxW && bw[1] + bw[3] > 0) f = Math.min(f, boxW / (bw[1] + bw[3]));
        if (bw[0] + bw[2] > boxH && bw[0] + bw[2] > 0) f = Math.min(f, boxH / (bw[0] + bw[2]));
        for (int i = 0; i < 4; i++) bw[i] *= f;
        float wt = bw[0], wr = bw[1], wb = bw[2], wl = bw[3];

        float x1 = boxX + wl, x2 = boxX + boxW - wr, y1 = boxY + wt, y2 = boxY + boxH - wb;
        int cx = imgW - sl - sr, cy = imgH - stTop - sb;
        BorderImageRepeat rep = BorderImageRepeat.orStretch(st.visual.borderImageRepeat);
        // 辺の画像は枠の太さに合わせて縮め、並べる向きも同じ比で縮める（§6.5）。中央は上（無ければ下）・左（無ければ右）と同じ比
        float topK = scale(wt, stTop), bottomK = scale(wb, sb), leftK = scale(wl, sl), rightK = scale(wr, sr);
        float midKx = topK > 0 ? topK : bottomK > 0 ? bottomK : 1f, midKy = leftK > 0 ? leftK : rightK > 0 ? rightK : 1f;
        Mode none = Mode.STRETCH;
        add(out, 0, 0, sl, stTop, boxX, boxY, wl, wt, none, 0, none, 0);                                     // 左上
        add(out, sl, 0, cx, stTop, x1, boxY, x2 - x1, wt, rep.x(), cx * topK, none, 0);                      // 上
        add(out, imgW - sr, 0, sr, stTop, x2, boxY, wr, wt, none, 0, none, 0);                               // 右上
        add(out, 0, stTop, sl, cy, boxX, y1, wl, y2 - y1, none, 0, rep.y(), cy * leftK);                     // 左
        if (fill) add(out, sl, stTop, cx, cy, x1, y1, x2 - x1, y2 - y1, rep.x(), cx * midKx, rep.y(), cy * midKy); // 中央（fill のときだけ）
        add(out, imgW - sr, stTop, sr, cy, x2, y1, wr, y2 - y1, none, 0, rep.y(), cy * rightK);              // 右
        add(out, 0, imgH - sb, sl, sb, boxX, y2, wl, wb, none, 0, none, 0);                                  // 左下
        add(out, sl, imgH - sb, cx, sb, x1, y2, x2 - x1, wb, rep.x(), cx * bottomK, none, 0);                // 下
        add(out, imgW - sr, imgH - sb, sr, sb, x2, y2, wr, wb, none, 0, none, 0);                            // 右下
        return out;
    }

    /** 枠の太さ {@code width} と切り出しの大きさ {@code slice} の比（どちらかが 0 なら 0）。 */
    private static float scale(float width, int slice) {
        return slice > 0 && width > 0 ? width / slice : 0f;
    }

    /**
     * 区画 {@code (dx, dy, dw, dh)} に切り出しを貼る。横は {@code modeX}（タイルの幅 {@code tileW}）、縦は {@code modeY}（{@code tileH}）で
     * 並べる（{@code stretch} なら区画いっぱいに 1 枚）。
     */
    private static void add(List<Cell> out, int sx, int sy, int sw, int sh, float dx, float dy, float dw, float dh,
                            Mode modeX, float tileW, Mode modeY, float tileH) {
        if (sw <= 0 || sh <= 0 || !(dw > 0.001f) || !(dh > 0.001f)) return;
        float[] ax = axis(modeX, dx, dw, tileW), ay = axis(modeY, dy, dh, tileH);
        if (ax == null || ay == null) return;
        float firstX = ax[0], stepX = ax[1], tw = ax[3], firstY = ay[0], stepY = ay[1], th = ay[3];
        int nx = (int) ax[2], ny = (int) ay[2];
        boolean spills = firstX < dx - 0.001f || firstX + (nx - 1) * stepX + tw > dx + dw + 0.001f
                || firstY < dy - 0.001f || firstY + (ny - 1) * stepY + th > dy + dh + 0.001f;
        BoxDecorations.Rect clip = spills ? new BoxDecorations.Rect(dx, dy, dw, dh) : null;
        if (stepX == tw && stepY == th) { // 隙間なく並ぶ: 格子に並べた 1 項目
            out.add(new Cell(sx, sy, sw, sh, firstX, firstY, nx * tw, ny * th, nx, ny, clip));
            return;
        }
        for (int j = 0; j < ny; j++) {
            for (int i = 0; i < nx && out.size() < MAX_CELLS; i++) {
                out.add(new Cell(sx, sy, sw, sh, firstX + i * stepX, firstY + j * stepY, tw, th, 1, 1, clip));
            }
        }
    }

    /**
     * 1 軸の並び {@code {始点, 間隔, 数, タイル}}。{@code repeat} はタイルを区画の中央に置いて両側へ、{@code round} は整数枚に収まるよう
     * タイルを伸び縮みさせ、{@code space} は収まる枚数を余りを均等に挟んで置く（1 枚も収まらなければ null）。
     */
    private static float[] axis(Mode mode, float start, float len, float tile) {
        if (mode == Mode.STRETCH || !(tile > 0.01f)) return new float[]{start, len, 1, len};
        return switch (mode) {
            case ROUND -> {
                int n = Math.max(1, Math.round(len / tile));
                yield new float[]{start, len / n, n, len / n};
            }
            case SPACE -> {
                int n = Math.min((int) Math.floor(len / tile), MAX_CELLS);
                if (n <= 0) yield null;
                float gap = (len - n * tile) / (n + 1);
                yield new float[]{start + gap, tile + gap, n, tile};
            }
            default -> { // REPEAT
                float first = start + (len - tile) / 2f;
                first -= (float) Math.ceil((first - start) / tile) * tile;
                int n = (int) Math.ceil((start + len - first) / tile - 1e-4f);
                yield new float[]{first, tile, Math.clamp(n, 1, 1 << 16), tile};
            }
        };
    }

    /** CSS の 1〜4 値の展開（上・右・下・左）の添字。 */
    private static int sideIndex(int n, int side) {
        return switch (n) {
            case 1 -> 0;
            case 2 -> side % 2;
            case 3 -> side == 3 ? 1 : side;
            default -> side;
        };
    }

    /** 数値（{@code unit} 倍）または % を、1〜4 値の展開で 4 辺に割る。{@code pctBase} は辺ごとの % の基準。 */
    private static float[] expand4(List<String> tokens, float[] numberBase, float numberScale, float fallback, float[] pctBase) {
        float[] out = new float[4];
        for (int i = 0; i < 4; i++) {
            if (tokens.isEmpty()) { out[i] = Float.isNaN(fallback) ? numberBase[i] : fallback; continue; }
            String t = tokens.get(sideIndex(tokens.size(), i)).toLowerCase(Locale.ROOT);
            try {
                if (t.endsWith("%")) out[i] = Float.parseFloat(t.substring(0, t.length() - 1)) / 100f * pctBase[i];
                else out[i] = Float.parseFloat(t) * numberScale;
            } catch (NumberFormatException e) {
                out[i] = Float.isNaN(fallback) ? numberBase[i] : fallback;
            }
        }
        return out;
    }

    private static float widthOf(String token, float borderPx, float slicePx, float percentBase, float fontPx) {
        String t = token.trim().toLowerCase(Locale.ROOT);
        try {
            if (t.equals("auto")) return slicePx;
            if (t.endsWith("%")) return Float.parseFloat(t.substring(0, t.length() - 1)) / 100f * percentBase;
            if (t.endsWith("px")) return Float.parseFloat(t.substring(0, t.length() - 2));
            if (t.endsWith("rem")) return Float.parseFloat(t.substring(0, t.length() - 3)) * 16f;
            if (t.endsWith("em")) return Float.parseFloat(t.substring(0, t.length() - 2)) * fontPx;
            return Float.parseFloat(t) * borderPx; // 無単位の数値は枠線の太さの倍数
        } catch (NumberFormatException e) {
            return borderPx;
        }
    }

    private static List<String> split(String v) {
        List<String> out = new ArrayList<>();
        if (v == null) return out;
        for (String t : v.trim().split("\s+")) if (!t.isEmpty()) out.add(t);
        return out;
    }
}
