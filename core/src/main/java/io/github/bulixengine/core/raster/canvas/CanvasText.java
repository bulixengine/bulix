package io.github.bulixengine.core.raster.canvas;

import io.github.bulixengine.core.raster.*;
import io.github.bulixengine.core.text.font.*;
import io.github.bulixengine.core.text.model.FontFace;
import io.github.bulixengine.core.text.model.FontStyle;

import java.util.Locale;

/** {@link CanvasRenderingContext2D} の文字（{@code font} の解釈・{@code measureText}・{@code fillText}・{@code strokeText}）。本体から分けた（M5-9）。 */
final class CanvasText {
    private final CanvasRenderingContext2D ctx;
    private final CanvasHostText hostTexts;

    CanvasText(CanvasRenderingContext2D ctx) {
        this.ctx = ctx;
        this.hostTexts = new CanvasHostText(ctx);
    }

    record ParsedFont(float sizePx, int weight, boolean italic, String family) {}

    static ParsedFont parseFont(String css) {
        String s = css.trim();
        if (s.isEmpty()) return null;
        String[] tokens = s.split("\\s+");
        int weight = 400;
        boolean italic = false;
        int i = 0;
        for (; i < tokens.length; i++) {
            String t = tokens[i].toLowerCase(Locale.ROOT);
            if (t.equals("normal") || t.equals("small-caps")) continue;
            if (t.equals("italic") || t.equals("oblique")) {
                italic = true;
                continue;
            }
            if (t.equals("bold")) {
                weight = 700;
                continue;
            }
            if (t.equals("bolder")) {
                weight = 700;
                continue;
            }
            if (t.equals("lighter")) {
                weight = 300;
                continue;
            }
            if (t.matches("[1-9]00")) {
                weight = Integer.parseInt(t);
                continue;
            }
            break;
        }
        if (i >= tokens.length - 1) return null;
        String size = tokens[i].toLowerCase(Locale.ROOT);
        int slash = size.indexOf('/');
        if (slash >= 0) size = size.substring(0, slash);
        float px;
        try {
            if (size.endsWith("px")) px = Float.parseFloat(size.substring(0, size.length() - 2));
            else if (size.endsWith("pt")) px = Float.parseFloat(size.substring(0, size.length() - 2)) * 4f / 3f;
            else if (size.endsWith("rem")) px = Float.parseFloat(size.substring(0, size.length() - 3)) * 16f;
            else if (size.endsWith("em")) px = Float.parseFloat(size.substring(0, size.length() - 2)) * 16f;
            else if (size.endsWith("%")) px = Float.parseFloat(size.substring(0, size.length() - 1)) * 0.16f;
            else return null;
        } catch (NumberFormatException e) {
            return null;
        }
        if (!(px > 0) || !Float.isFinite(px)) return null;
        StringBuilder fam = new StringBuilder();
        for (int k = i + 1; k < tokens.length; k++) {
            if (fam.length() > 0) fam.append(' ');
            fam.append(tokens[k]);
        }
        return new ParsedFont(px, weight, italic, fam.toString());
    }

    ParsedFont currentFont() {
        ParsedFont f = parseFont(ctx.state.font);
        return f != null ? f : new ParsedFont(10, 400, false, "sans-serif");
    }

    TextMetrics measure(String text) {
        ParsedFont f = currentFont();
        FontFace face = ctx.fonts.resolve(f.family());
        FontStyle style = new FontStyle(f.sizePx(), f.weight() >= 600, f.italic(), 0, f.weight(), true);
        double width = text == null || text.isEmpty() ? 0 : face.advance(text, style);
        double dx = alignOffset(width);
        double asc = face.ascent(style), desc = face.descent(style);
        double shift = baselineShift(asc, desc);
        // 墨の範囲（輪郭があれば輪郭から。無ければ送り幅とフォントの上下で近似する）
        double inkLeft = dx, inkRight = dx + width, inkTop = asc - shift, inkBottom = desc + shift;
        if (text != null && !text.isEmpty() && face instanceof OutlineFontFace outline) {
            Path2D ink = textOutline(outline, text, outline.positions(text, style), 0, 0, f.sizePx(), style);
            double[] b = ink.bounds(Matrix2D.IDENTITY);
            if (b != null) {
                // 輪郭は原点（呼び出しの x, y に揃えた位置 + 揃えの補正）を基準にした canvas 座標（y が下向き）
                inkLeft = dx + b[0];
                inkRight = dx + b[2];
                inkTop = -(b[1] + shift);
                inkBottom = b[3] + shift;
            }
        }
        double em = f.sizePx();
        double emAsc = em * asc / Math.max(1e-9, asc + desc);
        return new TextMetrics(width, -inkLeft, inkRight, asc - shift, desc + shift, inkTop, inkBottom,
                emAsc - shift, em - emAsc + shift, asc * 0.8 - shift, -shift, -desc - shift);
    }

    boolean rtl() {
        return "rtl".equals(ctx.state.direction);
    }

    double alignOffset(double width) {
        return switch (ctx.state.textAlign) {
            case "center" -> -width / 2;
            case "right" -> -width;
            case "end" -> rtl() ? 0 : -width;
            case "start" -> rtl() ? -width : 0;
            default -> 0; // left
        };
    }

    /** 呼び出しの y から欧文のベースラインまでの下向きの距離（{@code textBaseline} による）。 */
    double baselineShift(double asc, double desc) {
        return switch (ctx.state.textBaseline) {
            case "top" -> asc;
            case "hanging" -> asc * 0.8;
            case "middle" -> (asc - desc) / 2;
            case "ideographic", "bottom" -> -desc;
            default -> 0;
        };
    }

    /** 文字列の輪郭を、原点 {@code (ox, oy)}（欧文のベースライン上）に置いたユーザー空間のパスにする。 */
    static Path2D textOutline(OutlineFontFace outline, String text, float[] positions, double ox, double oy,
                                      float px, FontStyle style) {
        Path2D out = new Path2D();
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int n = Character.charCount(cp);
            if (!Character.isWhitespace(cp) && cp >= 0x20 && !io.github.bulixengine.core.text.model.ZeroWidth.is(cp)) {
                var gf = outline.glyphFace(cp, style);
                var lf = gf.face();
                Path2D g = lf.glyphOutline(lf.glyphId(cp));
                if (!g.isEmpty()) {
                    double k = px / (double) lf.unitsPerEm();
                    Matrix2D m = Matrix2D.translate(ox + positions[i], oy).multiply(Matrix2D.scale(k, -k));
                    // 擬似斜体: 設計単位の y（上向き）に比例して右へ傾ける
                    if (gf.syntheticItalic()) m = m.multiply(new Matrix2D(1, 0, 0.2, 1, 0, 0));
                    out.append(g, m);
                }
            }
            i += n;
        }
        return out;
    }

    void drawText(String text, double x, double y, double maxWidth, Paint paint, boolean strokeOutline) {
        if (text == null || text.isEmpty() || !CanvasRenderingContext2D.finite(x, y) || maxWidth <= 0) return;
        ParsedFont f = currentFont();
        FontFace face = ctx.fonts.resolve(f.family());
        if (!(face instanceof OutlineFontFace) && !(face instanceof HostCanvasFace)) return;
        Matrix2D m = ctx.state.transform;
        double scale = m.meanScale();
        if (!(scale > 0) || !Double.isFinite(scale)) return;
        float px = f.sizePx();
        FontStyle userStyle = new FontStyle(px, f.weight() >= 600, f.italic(), 0, f.weight(), true);
        double width = face.advance(text, userStyle);
        if (Double.isFinite(maxWidth) && width > maxWidth) {
            px = (float) (px * maxWidth / width);
            width = maxWidth;
        }
        double ox = x + alignOffset(width);
        double asc = face.ascent(userStyle);
        double desc = face.descent(userStyle);
        double baselineShift = baselineShift(asc, desc);
        double oy = y + baselineShift;
        boolean plainScale = m.b() == 0 && m.c() == 0 && m.a() > 0 && Math.abs(m.a() - m.d()) <= 1e-9 * Math.max(1, m.a());
        if (!(face instanceof OutlineFontFace outline)) {
            FontStyle style = new FontStyle(px, f.weight() >= 600, f.italic(), 0, f.weight(), true);
            hostTexts.draw((HostCanvasFace) face, text, style, ox, oy, width, face.ascent(style), face.descent(style), paint, m, scale, plainScale);
            return;
        }
        int fgArgb = paint instanceof Paint.Solid s ? s.argb() : 0xFF000000;
        if (strokeOutline || !plainScale) {
            // 回転・せん断・反転・非一様な拡大、または縁取り: 輪郭をパスとして変換して塗る / 縁取る
            FontStyle style = new FontStyle(px, f.weight() >= 600, f.italic(), 0, f.weight(), true);
            float[] positions = outline.positions(text, style);
            if (strokeOutline) {
                Path2D outlinePath = textOutline(outline, text, positions, ox, oy, px, style);
                if (!outlinePath.isEmpty()) ctx.stroke(outlinePath);
            } else {
                drawTransformedText(outline, text, positions, ox, oy, px, scale, style, paint, m, fgArgb);
            }
            return;
        }
        double devX = m.applyX(ox, oy);
        double devY = m.applyY(ox, oy);
        float devPx = (float) (px * scale);
        FontStyle devStyle = new FontStyle(devPx, f.weight() >= 600, f.italic(), 0, f.weight(), true);
        float[] positions = outline.positions(text, devStyle);
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int n = Character.charCount(cp);
            if (!Character.isWhitespace(cp) && cp >= 0x20 && !io.github.bulixengine.core.text.model.ZeroWidth.is(cp)) {
                var gf = outline.glyphFace(cp, devStyle);
                ColorBitmap cb = gf.face().colorBitmap(cp, devPx, fgArgb);
                if (cb != null) {
                    drawColorBitmap(cb, Math.round(devX + positions[i]) + cb.left(), Math.round(devY) - cb.top(),
                            cb.width(), cb.height(), Matrix2D.IDENTITY);
                    i += n;
                    continue;
                }
                ColorLayers cl = gf.face().colorLayers(cp);
                if (cl != null) {
                    int baseX = (int) Math.round(devX + positions[i]);
                    int baseY = (int) Math.round(devY);
                    for (int k = 0; k < cl.count(); k++) {
                        var lbmp = gf.face().rasterizeGlyphIndex(cl.glyphs()[k], devPx, 0);
                        if (lbmp != null && !lbmp.isEmpty()) {
                            Rasterizer.Coverage cov = ctx.compositor.clipToBitmap(new Rasterizer.Coverage(
                                    baseX + lbmp.left(), baseY - lbmp.top(), lbmp.width(), lbmp.height(), lbmp.coverage()));
                            if (cov != null) {
                                ctx.compositor.drawCoverage(cov, cl.foreground()[k] ? paint : Paint.solid(cl.argb()[k]), Matrix2D.IDENTITY);
                            }
                        }
                    }
                    i += n;
                    continue;
                }
                var bmp = gf.face().rasterize(cp, devPx, gf.syntheticBold(), gf.syntheticItalic());
                if (bmp != null && !bmp.isEmpty()) {
                    int gx = (int) Math.round(devX + positions[i]) + bmp.left();
                    int gy = (int) Math.round(devY) - bmp.top();
                    Rasterizer.Coverage cov = ctx.compositor.clipToBitmap(new Rasterizer.Coverage(gx, gy, bmp.width(), bmp.height(), bmp.coverage()));
                    if (cov != null) ctx.compositor.drawCoverage(cov, paint, Matrix2D.IDENTITY);
                }
            }
            i += n;
        }
    }

    void drawTransformedText(OutlineFontFace outline, String text, float[] positions, double ox, double oy,
                                     float px, double scale, FontStyle style, Paint paint, Matrix2D m, int fgArgb) {
        Path2D mono = new Path2D();
        float devPx = (float) (px * scale);
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int n = Character.charCount(cp);
            if (!Character.isWhitespace(cp) && cp >= 0x20 && !io.github.bulixengine.core.text.model.ZeroWidth.is(cp)) {
                var gf = outline.glyphFace(cp, style);
                LoadedFace lf = gf.face();
                ColorBitmap cb = lf.colorBitmap(cp, devPx, fgArgb);
                if (cb != null) {
                    drawColorBitmap(cb, ox + positions[i] + cb.left() / scale, oy - cb.top() / scale,
                            cb.width() / scale, cb.height() / scale, m);
                    i += n;
                    continue;
                }
                ColorLayers cl = lf.colorLayers(cp);
                if (cl != null) {
                    double k = px / (double) lf.unitsPerEm();
                    Matrix2D gm = Matrix2D.translate(ox + positions[i], oy).multiply(Matrix2D.scale(k, -k));
                    if (gf.syntheticItalic()) gm = gm.multiply(new Matrix2D(1, 0, 0.2, 1, 0, 0));
                    for (int li = 0; li < cl.count(); li++) {
                        Path2D g = lf.glyphOutline(cl.glyphs()[li]);
                        if (!g.isEmpty()) {
                            ctx.fillPolys(g.flatten(m.multiply(gm), CanvasRenderingContext2D.FLATTEN_TOLERANCE), false,
                                    cl.foreground()[li] ? paint : Paint.solid(cl.argb()[li]));
                        }
                    }
                    i += n;
                    continue;
                }
                Path2D g = lf.glyphOutline(lf.glyphId(cp));
                if (!g.isEmpty()) {
                    double k = px / (double) lf.unitsPerEm();
                    Matrix2D gm = Matrix2D.translate(ox + positions[i], oy).multiply(Matrix2D.scale(k, -k));
                    if (gf.syntheticItalic()) gm = gm.multiply(new Matrix2D(1, 0, 0.2, 1, 0, 0));
                    mono.append(g, gm);
                }
            }
            i += n;
        }
        if (!mono.isEmpty()) ctx.fillPolys(mono.flatten(m, CanvasRenderingContext2D.FLATTEN_TOLERANCE), false, paint);
    }

    void drawColorBitmap(ColorBitmap cb, double gx, double gy, double w, double h, Matrix2D toDevice) {
        if (!(w > 0) || !(h > 0)) return;
        Pixmap img = cb.pixmap();
        CanvasPattern pattern = new CanvasPattern(img, 0, 0, img.width(), img.height(), "no-repeat")
                .smoothing(ctx.state.smoothing);
        pattern.setTransform(Matrix2D.translate(gx, gy).multiply(Matrix2D.scale(w / img.width(), h / img.height())));
        Rasterizer.Coverage cov = Rasterizer.fill(new Path2D().rect(gx, gy, w, h).flatten(toDevice, CanvasRenderingContext2D.FLATTEN_TOLERANCE),
                false, ctx.bitmap.width(), ctx.bitmap.height());
        if (cov != null) ctx.compositor.drawCoverage(cov, pattern, toDevice);
    }
}
