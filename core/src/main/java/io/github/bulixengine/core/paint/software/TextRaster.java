package io.github.bulixengine.core.paint.software;

import io.github.bulixengine.core.paint.emit.SoftShapes;

import io.github.bulixengine.core.paint.emit.Clip;
import io.github.bulixengine.core.paint.emit.GpuAttempt;
import io.github.bulixengine.core.paint.emit.ShapeGeometry;

import io.github.bulixengine.core.text.font.ColorBitmap;
import io.github.bulixengine.core.text.font.ColorLayers;
import io.github.bulixengine.core.text.font.GlyphBitmap;

import io.github.bulixengine.core.paint.AnimatedValues;

import io.github.bulixengine.core.paint.SceneWalker.Resolved;
import io.github.bulixengine.core.paint.model.PaintItem;
import io.github.bulixengine.core.paint.model.RenderMeta;
import io.github.bulixengine.core.paint.model.TextBlock;
import io.github.bulixengine.core.paint.model.TextProps;
import io.github.bulixengine.core.raster.Matrix2D;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.core.text.BidiText;
import io.github.bulixengine.core.text.font.LoadedFace;
import io.github.bulixengine.core.text.font.OutlineFontFace;
import io.github.bulixengine.core.text.font.ShapedText;
import io.github.bulixengine.core.text.font.SystemFonts;
import io.github.bulixengine.core.text.model.FontFace;
import io.github.bulixengine.core.text.model.FontStyle;

import java.util.Map;

/**
 * ソフトウェア描画の文字（{@link SceneRasterizer} の TEXT・入力欄の項目）: 書体の選択・下ごしらえ（{@code TextSetup}。P9b）・
 * 字形の塗り（揃った位置の高速経路・変形・縁取り・色付きの字形）。A8 で {@code SoftwareRenderBackend} から切り出した。
 *
 * <p>画素はすべて持ち主の {@code CpuRaster} とタイル実行（{@code paint}）を通して書く。このクラスは 1 フレームの間の作業表と、
 * 項目の実体ごとの下ごしらえの記憶だけを持つ。</p>
 */
final class TextRaster {
    private final SceneRasterizer backend;

    TextRaster(SceneRasterizer backend) {
        this.backend = backend;
    }

    // ------------------------------------------------------------------ 文字

    OutlineFontFace faceFor(PaintItem el) {
        String family = el.fontFamily();
        TextProps tp = el.textProps();
        String lang = tp != null ? tp.language() : null;
        FontFace f = backend.resources.fonts().resolve(family, lang);
        if (f instanceof OutlineFontFace o) return o;
        f = SystemFonts.system().resolve(family, lang);
        return f instanceof OutlineFontFace o ? o : null;
    }

    static FontStyle styleFor(PaintItem el, float fontPx) {
        return io.github.bulixengine.core.paint.ItemFonts.fontStyleFor(el, fontPx);
    }

    /**
     * 文字項目の「項目だけで決まる」下ごしらえ（書体・スタイル・見た目の順の文字列・送り位置・基線・縁取り・影・下線）。
     * 描くたびに作る（以前は項目の実体で覚えたが、項目は描くたびに組む読み口なので実体で引けない。M3b-4.24b から当たっていなかった。M3b-4.29 で消した）。
     */
    static final class TextSetup {
        OutlineFontFace face;
        FontStyle style;
        String visual;
        float[] positions;
        float textX, baseline;
        Stroke stroke;
        boolean shadow, underline, lineThrough;
        float width;
    }

    /** 下ごしらえを作る。描くものが無ければ null。 */
    TextSetup buildTextSetup(PaintItem el, OutlineFontFace face, boolean field) {
        String text = el.text() == null ? "" : el.text().replace((char) 0xA0, ' ');
        if (!field && text.isEmpty()) return null;
        TextSetup s = new TextSetup();
        s.face = face;
        float fontPx = el.fontHeight() > 0f ? el.fontHeight() : Math.max(1f, el.height());
        s.style = styleFor(el, fontPx);
        s.baseline = el.y() + recordedBaseline(el, face, s.style);
        // 文書の文字は丸める前の測った位置から横に置く（片に分けても 1 つの並びと同じ字の位置。M8-6 ③）。入力欄は箱の画素から
        s.textX = el.x() + (field ? 4f : el.subpixelX());
        s.stroke = textStroke(el);
        String shown = text;
        if (field || el.isPart("_ph")) {
            float available = Math.max(0f, el.width() - 8f);
            shown = text.substring(0, face.fitChars(text, s.style, available));
        }
        TextProps tp = el.textProps() != null ? el.textProps() : TextProps.DEFAULT;
        s.shadow = tp.shadow();
        boolean decorated = !field && !el.isPart("_ph");
        s.underline = decorated && tp.underline();
        s.lineThrough = decorated && tp.lineThrough();
        s.width = el.width();
        if (!shown.isEmpty()) {
            // 文書の文字はレイアウトが行ごとに並べ替えた描く順のまま（M8-6 ①）。入力欄と placeholder は 1 つの文字列で閉じて並べ替える
            s.visual = field || el.isPart("_ph") ? BidiText.toVisual(shown, null) : shown;
            s.positions = face.positions(s.visual, s.style);
        }
        return s;
    }

    void drawText(PaintItem el, AnimatedValues anim, Resolved res, Clip clip, float opacity) {
        boolean field = TextProps.blockOf(el.textProps()) == TextBlock.FIELD; // 1 行の欄（M9-3C ②。以前は項目の種類で分けた）
        OutlineFontFace face = faceFor(el);
        if (face == null) return;
        TextSetup s = buildTextSetup(el, face, field);
        if (s == null) return;

        int alpha = (int) (((anim.color() >>> 24) & 0xFF));
        if (alpha < 4 && s.stroke == null) return;
        int argb = (alpha << 24) | (anim.color() & 0x00FFFFFF);

        if (s.visual != null) {
            if (alpha >= 4) {
                if (s.shadow) {
                    float off = s.style.fontSizePx() / 9f;
                    int shadowColor = (argb & 0xFF000000) | ((argb & 0xFCFCFC) >> 2);
                    drawGlyphs(s.visual, s.positions, face, s.style, s.textX + off, s.baseline + off, shadowColor, res.pose(), clip, opacity, true);
                }
                drawGlyphs(s.visual, s.positions, face, s.style, s.textX, s.baseline, argb, res.pose(), clip, opacity);
            }
            if (s.stroke != null) {
                drawGlyphStrokes(s.visual, s.positions, face, s.style, s.textX, s.baseline, s.stroke.argb(), s.stroke.width(), res.pose(), clip, opacity);
            }
        }
        if (alpha < 4) return; // 塗りが透明（縁取りだけの文字）なら、下線などは付けない

        if (s.underline || s.lineThrough) {
            LoadedFace primary = face.primaryFace(s.style);
            float size = s.style.fontSizePx();
            if (s.underline) {
                float top = s.baseline + primary.underlineOffset(size);
                backend.fillRect(res.pose(), s.textX, top, s.textX + s.width, top + primary.underlineThickness(size), argb, clip, opacity);
            }
            if (s.lineThrough) {
                float thick = primary.strikeoutThickness(size);
                float top = s.baseline - primary.strikeoutPosition(size) - thick / 2f;
                backend.fillRect(res.pose(), s.textX, top, s.textX + s.width, top + thick, argb, clip, opacity);
            }
        }
    }

    /** 改行で分けた複数の行（{@link TextBlock#LINES}。箱の左から 4px の内側に置き、箱の外は描かない）。 */
    void drawLines(PaintItem el, AnimatedValues anim, Resolved res, Clip clip, float opacity) {
        String full = el.text() == null ? "" : el.text();
        if (full.isEmpty()) return;
        OutlineFontFace face = faceFor(el);
        if (face == null) return;
        float fontH = el.hasMeta() ? el.fontHeight() : RenderMeta.EMPTY.fontHeight();
        FontStyle style = styleFor(el, fontH > 0f ? fontH : 16f);
        float lineHeight = el.lineHeight() > 0f ? el.lineHeight() : fontH * (1.0f + io.github.bulixengine.core.text.model.BitmapFontFace.DEFAULT_LINE_GAP_RATIO); // RenderMeta#resolvedLineHeight
        int alpha = (anim.color() >>> 24) & 0xFF;
        if (alpha < 4) return;
        // 箱の外へは出さない。箱は項目の座標（親相対のことがある）なので、項目自身の姿勢で解く
        Clip boxed = backend.clips.plusBox(clip, new float[]{el.x(), el.y(), el.x() + el.width(), el.y() + el.height(), 0, 0, 0, 0}, el.key());
        // 最初の行のベースラインはレイアウトが記録した値（M8-8 ⑤）。後ろの行は行の高さずつ下。改行は CR LF・CR・LF のどれも 1 つ
        // （HTML の改行の正規化）。行ごとに文字を走査して分け、全体の置き換えと行の配列を作らない
        float first = el.y() + recordedBaseline(el, face, style), ascent = face.ascent(style);
        int start = 0, len = full.length();
        for (int i = 0; start <= len; i++) {
            int end = start;
            while (end < len && full.charAt(end) != '\n' && full.charAt(end) != '\r') end++;
            float baseline = first + i * lineHeight;
            if (baseline - ascent > el.y() + el.height()) break;
            if (end > start) drawRun(full.substring(start, end), face, style, el.x() + 4f, baseline, anim.color(), false, res, boxed, opacity);
            if (end == len) break;
            start = end + (full.charAt(end) == '\r' && end + 1 < len && full.charAt(end + 1) == '\n' ? 2 : 1);
        }
    }

    /**
     * 項目の上端から文字のベースラインまで: レイアウトが記録した値（文書の文字は行の片、部品は断片の {@code Baselines#controlText}。M8-8 ⑤）。
     * 記録の無い項目（ホストの重ね描き・縦書きの流れの部品）は字の上端を項目の上端に置く（描画は書体の指標から縦の位置を決め直さない）。
     */
    static float recordedBaseline(PaintItem el, OutlineFontFace face, FontStyle style) {
        return el.hasMeta() && el.baseline() > 0f ? el.baseline() : face.ascent(style);
    }

    /** 1 行の文字を描く。影があれば 1/9 em ずらして 1/4 の明るさで先に描く（GL 版と同じ）。 */
    void drawRun(String text, OutlineFontFace face, FontStyle style, float x, float baseline, int argb, boolean shadow,
                         Resolved res, Clip clip, float opacity) {
        drawRun(text, face, style, x, baseline, argb, shadow, res, clip, opacity, true, null);
    }

    /**
     * @param fill   塗りを描くか（縁取りだけの文字では false）
     * @param stroke 縁取り（幅は CSS px、色は非乗算 ARGB）。null なら縁取りなし。塗りの上に重ねる
     */
    void drawRun(String text, OutlineFontFace face, FontStyle style, float x, float baseline, int argb, boolean shadow,
                         Resolved res, Clip clip, float opacity, boolean fill, Stroke stroke) {
        if (text == null || text.isEmpty()) return;
        text = BidiText.toVisual(text, null);
        float[] positions = face.positions(text, style);
        if (!fill) {
            drawGlyphStrokes(text, positions, face, style, x, baseline, stroke.argb(), stroke.width(), res.pose(), clip, opacity);
            return;
        }
        if (shadow) {
            float off = style.fontSizePx() / 9f;
            int shadowColor = (argb & 0xFF000000) | ((argb & 0xFCFCFC) >> 2);
            drawGlyphs(text, positions, face, style, x + off, baseline + off, shadowColor, res.pose(), clip, opacity, true);
        }
        drawGlyphs(text, positions, face, style, x, baseline, argb, res.pose(), clip, opacity);
        if (stroke != null) {
            drawGlyphStrokes(text, positions, face, style, x, baseline, stroke.argb(), stroke.width(), res.pose(), clip, opacity);
        }
    }

    /** 縁取り（幅は CSS px、色は非乗算 ARGB）。 */
    record Stroke(float width, int argb) {}

    /** 項目の縁取り（{@link TextProps#hasStroke}）。無ければ null。 */
    static Stroke textStroke(PaintItem el) {
        TextProps tp = el.textProps();
        return tp != null && tp.hasStroke() ? new Stroke(tp.strokeWidth(), tp.strokeArgb()) : null;
    }

    /**
     * 文字の縁取り。輪郭からの符号付き距離（SDF の字形）が {@code |d| <= 幅/2} の帯を、1 画素の傾斜でなめらかに塗る
     * （{@code -webkit-text-stroke} と同じ、輪郭の上に中心を置く）。幅は SDF の広がり（{@link LoadedFace#SDF_SPREAD}）で頭打ち。
     */
    void drawGlyphStrokes(String text, float[] positions, OutlineFontFace face, FontStyle style, float x, float baseline,
                                  int argb, float widthCss, Matrix2D pose, Clip clip, float opacity) {
        boolean aligned = ShapeGeometry.glyphAxisAligned(pose);
        float pixelSize = GlyphCache.quantize((float) (style.fontSizePx() * pose.meanScale()));
        if (pixelSize < 0.5f) return;
        float half = Math.min(widthCss * (float) pose.meanScale() / 2f, LoadedFace.SDF_SPREAD - 1.5f);
        if (half <= 0.01f) return;
        int pm = Pixmap.premultiply(argb);
        if ((argb >>> 24) < 4) return;
        ShapedText shaped = face.shaped(text, style);
        int count = shaped != null ? shaped.length() : text.length();
        for (int i = 0; i < count; ) {
            int cp, gid = -1;
            OutlineFontFace.GlyphFace gf;
            float gx, gy = baseline;
            if (shaped != null) {
                int k = i++;
                if (shaped.hidden(k)) continue;
                gf = shaped.face(k);
                cp = text.codePointAt(shaped.cluster(k));
                gx = x + shaped.x(k);
                gy = baseline + shaped.dy(k);
                if (shaped.glyph(k) != gf.face().glyphId(cp)) gid = shaped.glyph(k);
            } else {
                cp = text.codePointAt(i);
                int at = i;
                i += Character.charCount(cp);
                if (cp <= 0x20 || cp == 0xA0 || Character.isWhitespace(cp) || io.github.bulixengine.core.text.model.ZeroWidth.is(cp)) continue;
                gf = face.glyphFace(cp, style);
                gx = x + positions[at];
            }
            if (aligned) {
                double devX = pose.applyX(gx, gy), devY = pose.applyY(gx, gy);
                float originX = ShapeGeometry.glyphOriginX(devX), originY = ShapeGeometry.glyphOriginY(devY);
                int sub = ShapeGeometry.glyphSubpixel(devX);
                GlyphBitmap sdf = gid < 0 ? backend.glyphCache.sdfGlyph(gf, cp, pixelSize, sub) : backend.glyphCache.glyphIndex(gf, gid, pixelSize, sub, false, true);
                if (!sdf.isEmpty() && !GpuAttempt.glyphStroke(backend.route.current(), sdf, originX, originY, half, argb, clip, opacity)) {
                    blitStrokeAligned(sdf, originX, originY, half, pm, clip, opacity);
                }
            } else {
                GlyphBitmap sdf = gid < 0 ? backend.glyphCache.sdfGlyph(gf, cp, pixelSize, 0) : backend.glyphCache.glyphIndex(gf, gid, pixelSize, 0, false, true);
                if (!sdf.isEmpty()) blitStrokeTransformed(sdf, gx, gy, pixelSize / style.fontSizePx(), pose, half, pm, clip, opacity);
            }
        }
    }

    void blitStrokeAligned(GlyphBitmap g, float originX, float originY, float half, int pm, Clip clip, float opacity) {
        float bx = originX + g.left(), by = originY - g.top();
        backend.paint(Matrix2D.IDENTITY, bx, by, bx + g.width(), by + g.height(), clip, opacity, (lx, ly) -> {
            int col = (int) Math.floor(lx - bx), row = (int) Math.floor(ly - by);
            if (col < 0 || row < 0 || col >= g.width() || row >= g.height()) return 0;
            float cov = GlyphCache.strokeCoverage(g.coverageAt(col, row), half);
            return cov <= 0f ? 0 : SoftShapes.scalePremul(pm, cov);
        }, Ring.PURE);
    }

    void blitStrokeTransformed(GlyphBitmap g, float ox, float oy, float s, Matrix2D pose, float half, int pm, Clip clip, float opacity) {
        float[] lb = ShapeGeometry.glyphLocalBounds(g, ox, oy, s);
        backend.paint(pose, lb[0], lb[1], lb[2], lb[3], clip, opacity, (lx, ly) -> {
            float col = (lx - ox) * s - g.left() - 0.5f, row = (ly - oy) * s + g.top() - 0.5f;
            float cov = GlyphCache.strokeCoverage(GlyphCache.sampleRaw(g, col, row), half);
            return cov <= 0f ? 0 : SoftShapes.scalePremul(pm, cov);
        }, Ring.PURE);
    }

    void drawGlyphs(String text, float[] positions, OutlineFontFace face, FontStyle style, float x, float baseline,
                            int argb, Matrix2D pose, Clip clip, float opacity) {
        drawGlyphs(text, positions, face, style, x, baseline, argb, pose, clip, opacity, false);
    }

    /** {@code monochrome}: カラー字形でも 1 色（{@code argb}）で塗る（影）。 */
    void drawGlyphs(String text, float[] positions, OutlineFontFace face, FontStyle style, float x, float baseline,
                            int argb, Matrix2D pose, Clip clip, float opacity, boolean monochrome) {
        // 回転・せん断・縦横で違う拡縮が無ければ、字をデバイス画素の格子に揃えて置く（サブピクセル位置は 1/4 画素）
        boolean aligned = ShapeGeometry.glyphAxisAligned(pose);
        float pixelSize = GlyphCache.quantize((float) (style.fontSizePx() * pose.meanScale()));
        if (pixelSize < 0.5f) return;
        boolean light = GlyphCache.isLight(argb);
        int pm = Pixmap.premultiply(argb);
        // 成形した並びは字形の番号で描く（合字・置き換え・マークのずれ。M8-6 ③）。成形しない並びは字ごとに cmap の字形
        ShapedText shaped = face.shaped(text, style);
        int count = shaped != null ? shaped.length() : text.length();
        for (int i = 0; i < count; ) {
            int cp, gid = -1;
            OutlineFontFace.GlyphFace gf;
            float gx, gy = baseline;
            if (shaped != null) {
                int k = i++;
                if (shaped.hidden(k)) continue;
                gf = shaped.face(k);
                cp = text.codePointAt(shaped.cluster(k));
                gx = x + shaped.x(k);
                gy = baseline + shaped.dy(k);
                if (shaped.glyph(k) != gf.face().glyphId(cp)) gid = shaped.glyph(k);
            } else {
                cp = text.codePointAt(i);
                int n = Character.charCount(cp);
                int at = i;
                i += n;
                if (cp <= 0x20 || cp == 0xA0 || Character.isWhitespace(cp) || io.github.bulixengine.core.text.model.ZeroWidth.is(cp)) continue;
                gf = face.glyphFace(cp, style);
                gx = x + positions[at];
            }
            if (gid < 0) {
                drawCodePoint(gf, cp, gx, gy, pixelSize, aligned, light, pm, argb, style, pose, clip, opacity, monochrome);
                continue;
            }
            if (aligned) {
                double devX = pose.applyX(gx, gy), devY = pose.applyY(gx, gy);
                float originX = ShapeGeometry.glyphOriginX(devX), originY = ShapeGeometry.glyphOriginY(devY);
                GlyphBitmap bmp = backend.glyphCache.glyphIndex(gf, gid, pixelSize, ShapeGeometry.glyphSubpixel(devX), light, false);
                if (!bmp.isEmpty() && !GpuAttempt.glyph(backend.route.current(), bmp, originX, originY, argb, clip, opacity)) {
                    blitAligned(bmp, originX, originY, pm, clip, opacity);
                }
            } else {
                GlyphBitmap bmp = backend.glyphCache.glyphIndex(gf, gid, pixelSize, 0, light, false);
                if (!bmp.isEmpty() && !GpuAttempt.glyphTransformed(backend.route.current(), bmp, gx, gy, pixelSize / style.fontSizePx(), pose, argb, clip, opacity)) {
                    blitTransformed(bmp, gx, gy, pixelSize / style.fontSizePx(), pose, pm, clip, opacity);
                }
            }
        }
    }

    /** cmap の字形のまま（置き換わっていない）字 {@code cp} を描く（カラー字形の経路も）。 */
    private void drawCodePoint(OutlineFontFace.GlyphFace gf, int cp, float gx, float baseline, float pixelSize, boolean aligned,
                               boolean light, int pm, int argb, FontStyle style, Matrix2D pose, Clip clip, float opacity,
                               boolean monochrome) {
        if (!monochrome) {
            // COLR v1（グラデーション・変形・合成）は、描いた色付きビットマップを画像と同じ経路で置く
            ColorBitmap colorBitmap = gf.face().colorBitmap(cp, pixelSize, argb);
            if (colorBitmap != null) {
                drawColorBitmapGlyph(colorBitmap, gx, baseline, pixelSize, aligned, style, pose, clip, opacity);
                return;
            }
        }
        ColorLayers colorLayers = monochrome ? null : gf.face().colorLayers(cp);
        if (colorLayers != null) {
            drawColorGlyph(gf, colorLayers, gx, baseline, argb, pixelSize, aligned, style, pose, clip, opacity);
            return;
        }
        if (aligned) {
            double devX = pose.applyX(gx, baseline), devY = pose.applyY(gx, baseline);
            float originX = ShapeGeometry.glyphOriginX(devX), originY = ShapeGeometry.glyphOriginY(devY);
            GlyphBitmap bmp = backend.glyphCache.glyph(gf, cp, pixelSize, ShapeGeometry.glyphSubpixel(devX), light);
            if (!bmp.isEmpty() && !GpuAttempt.glyph(backend.route.current(), bmp, originX, originY, argb, clip, opacity)) {
                blitAligned(bmp, originX, originY, pm, clip, opacity);
            }
        } else {
            GlyphBitmap bmp = backend.glyphCache.glyph(gf, cp, pixelSize, 0, light);
            if (!bmp.isEmpty() && !GpuAttempt.glyphTransformed(backend.route.current(), bmp, gx, baseline, pixelSize / style.fontSizePx(), pose, argb, clip, opacity)) {
                blitTransformed(bmp, gx, baseline, pixelSize / style.fontSizePx(), pose, pm, clip, opacity);
            }
        }
    }

    static final float[] NO_RADII = new float[4];

    /** 色付きのビットマップの字形。画素の格子に載せるときは等倍、回転などの姿勢の下では双一次補間で貼る。 */
    void drawColorBitmapGlyph(ColorBitmap cb, float gx, float baseline, float pixelSize, boolean aligned,
                                      FontStyle style, Matrix2D pose, Clip clip, float opacity) {
        Pixmap pm = cb.pixmap();
        if (aligned) {
            double devX = pose.applyX(gx, baseline), devY = pose.applyY(gx, baseline);
            float bx = ShapeGeometry.glyphOriginX(devX) + cb.left(), by = ShapeGeometry.glyphOriginY(devY) - cb.top();
            drawGlyphPixmap(pm, bx, by, cb.width(), cb.height(), Matrix2D.IDENTITY, 1f, clip, opacity);
        } else {
            float s = pixelSize / style.fontSizePx();
            drawGlyphPixmap(pm, gx + cb.left() / s, baseline - cb.top() / s, cb.width() / s, cb.height() / s, pose,
                    (float) pose.meanScale(), clip, opacity);
        }
    }

    /** 事前乗算の画素を、局所の矩形 {@code (x0, y0, w, h)} に貼る（GPU が受ければ GPU、なければ CPU）。 */
    void drawGlyphPixmap(Pixmap pm, float x0, float y0, float w, float h, Matrix2D pose, float scale, Clip clip, float opacity) {
        if (!(w > 0) || !(h > 0)) return;
        float sx = pm.width() / w, sy = pm.height() / h;
        if (GpuAttempt.image(backend.route.current(), pose, pm, x0, y0, w, h, x0, y0, w, h, sx, sy, NO_RADII, NO_RADII, 1, scale, clip, opacity)) return;
        float m = 1f / Math.max(scale, 0.01f);
        backend.paint(pose, x0 - m, y0 - m, x0 + w + m, y0 + h + m, clip, opacity, (lx, ly) -> {
            float u = (lx - x0) * sx, v = (ly - y0) * sy;
            if (u < -0.5f || v < -0.5f || u > pm.width() + 0.5f || v > pm.height() + 0.5f) return 0;
            return LayerComposite.bilinear(pm, u - 0.5f, v - 0.5f);
        }, Ring.PURE);
    }

    /** カラー字形（COLR）を、レイヤーごとの色で下から重ねて描く。レイヤーの被覆率は通常の字形と同じ経路（GL でも CPU でも）を通る。 */
    void drawColorGlyph(OutlineFontFace.GlyphFace gf, ColorLayers layers, float gx, float baseline, int textArgb,
                                float pixelSize, boolean aligned, FontStyle style, Matrix2D pose, Clip clip, float opacity) {
        double devX = pose.applyX(gx, baseline), devY = pose.applyY(gx, baseline);
        int sub = aligned ? ShapeGeometry.glyphSubpixel(devX) : 0;
        float originX = ShapeGeometry.glyphOriginX(devX), originY = ShapeGeometry.glyphOriginY(devY);
        for (int k = 0; k < layers.count(); k++) {
            int layerArgb = layers.foreground()[k] ? textArgb : layers.argb()[k];
            if ((layerArgb >>> 24) == 0) continue;
            GlyphBitmap bmp = backend.glyphCache.layerGlyph(gf, layers.glyphs()[k], pixelSize, sub, GlyphCache.isLight(layerArgb));
            if (bmp.isEmpty()) continue;
            int pm = Pixmap.premultiply(layerArgb);
            if (aligned) {
                if (!GpuAttempt.glyph(backend.route.current(), bmp, originX, originY, layerArgb, clip, opacity)) {
                    blitAligned(bmp, originX, originY, pm, clip, opacity);
                }
            } else if (!GpuAttempt.glyphTransformed(backend.route.current(), bmp, gx, baseline, pixelSize / style.fontSizePx(), pose, layerArgb, clip, opacity)) {
                blitTransformed(bmp, gx, baseline, pixelSize / style.fontSizePx(), pose, pm, clip, opacity);
            }
        }
    }

    /** デバイス画素の格子にそのまま置く（原点 {@code (originX, originY)}）。 */
    void blitAligned(GlyphBitmap g, float originX, float originY, int pm, Clip clip, float opacity) {
        float bx = originX + g.left(), by = originY - g.top();
        if (backend.fastSolid && bx == Math.rint(bx) && by == Math.rint(by) && Math.abs(bx) < 1e6f && Math.abs(by) < 1e6f) {
            blitGridAligned(g, (int) bx, (int) by, pm, clip, opacity);
            return;
        }
        backend.paint(Matrix2D.IDENTITY, bx, by, bx + g.width(), by + g.height(), clip, opacity, (lx, ly) -> {
            int col = (int) Math.floor(lx - bx), row = (int) Math.floor(ly - by);
            if (col < 0 || row < 0 || col >= g.width() || row >= g.height()) return 0;
            int cov = g.coverageAt(col, row);
            return cov == 0 ? 0 : SoftShapes.scalePremul(pm, cov / 255f);
        }, Ring.PURE);
    }

    /** 被覆率 0..255 → 色（{@code covLutColor} の事前乗算を {@code cov/255} 倍したもの）。同じ色の字が続く間は再利用（命令が参照するので上書きしない）。 */
    int[] covLut;
    int covLutColor;
    /**
     * 色の表の置き場（M3b-4.30f。以前は字の色が変わるたびに 256 項の表を作り、文字の多い描くフレームの確保の約 2 割だった）。溜めた画素命令
     * （{@code PixelOps.GlyphOp}）が表を参照するので、溜めた命令がある間は使った表を書き換えず次の表を使い、溜めた命令が無くなった（実行し終えた）ら
     * 初めから使う。溜めた命令の間に同じ色が戻れば、その表を引く（覚えるのは溜めた命令の間だけで、フレームをまたいで引く記憶ではない）。
     */
    private int[][] luts = new int[8][];
    private int[] lutColors = new int[8];
    private int lutCount;
    /** 置き場の表の数の上限（溜めた命令の間に色がこれより多く変われば、置き場の外に作る）。 */
    static final int MAX_LUTS = 64;

    /** 事前乗算の色 {@code pm} の表（{@link #luts}）。 */
    private int[] lutFor(int pm) {
        if (backend.queue.isEmpty()) lutCount = 0; // 前の表を参照する命令は全部実行した
        for (int i = 0; i < lutCount; i++) if (lutColors[i] == pm) return luts[i];
        int[] lut;
        if (lutCount < MAX_LUTS) {
            if (lutCount == luts.length) {
                luts = java.util.Arrays.copyOf(luts, lutCount * 2);
                lutColors = java.util.Arrays.copyOf(lutColors, lutCount * 2);
            }
            lut = luts[lutCount];
            if (lut == null) lut = luts[lutCount] = new int[256];
            lutColors[lutCount++] = pm;
        } else {
            lut = new int[256]; // 置き場の外（溜めた命令の間に色が上限より多く変わった）
        }
        lut[0] = 0;
        for (int i = 1; i < 256; i++) lut[i] = SoftShapes.scalePremul(pm, i / 255f);
        return lut;
    }

    /**
     * 字形の左上が画素の格子に載るとき（原点・左・上が整数）の貼り付け。恒等の姿勢の {@code paint} と同じ画素を同じ式で重ねるが、
     * 画素ごとの逆変換・シェーダー呼び出しをせず、被覆率→色は 256 項の表で引く。
     */
    void blitGridAligned(GlyphBitmap g, int bx, int by, int pm, Clip clip, float opacity) {
        if (opacity <= 0f || g.width() <= 0 || g.height() <= 0) return;
        int[] r = backend.paintRange(Matrix2D.IDENTITY, bx, by, bx + g.width(), by + g.height(), clip);
        if (r == null) return;
        if (covLut == null || covLutColor != pm) {
            covLut = lutFor(pm);
            covLutColor = pm;
        }
        PixelOps.GlyphOp op = backend.pool.acquireGlyph();
        op.px = backend.raster.target().pixels();
        op.w = backend.raster.targetWidth();
        op.x0 = r[0]; op.y0 = r[1]; op.x1 = r[2]; op.y1 = r[3];
        op.g = g; op.bx = bx; op.by = by; op.lut = covLut; op.clip = clip; op.clipped = !clip.parts().isEmpty(); op.opacity = opacity;
        backend.queue.submit(op, true);
    }

    /** 回転などの姿勢の下で、字形を双一次補間で貼る。{@code s} は 1 レイアウト単位あたりの字形の画素数。 */
    void blitTransformed(GlyphBitmap g, float ox, float oy, float s, Matrix2D pose, int pm, Clip clip, float opacity) {
        float[] lb = ShapeGeometry.glyphLocalBounds(g, ox, oy, s);
        backend.paint(pose, lb[0], lb[1], lb[2], lb[3], clip, opacity, (lx, ly) -> {
            float col = (lx - ox) * s - g.left() - 0.5f, row = (ly - oy) * s + g.top() - 0.5f;
            float cov = GlyphCache.sampleCoverage(g, col, row);
            return cov <= 0f ? 0 : SoftShapes.scalePremul(pm, cov);
        }, Ring.PURE);
    }
}
