package io.github.bulixengine.core.l1_base.text.font;

import io.github.bulixengine.core.l1_base.raster.image_decoding.DecodedBitmap;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.font.color_glyphs.ColorBitmap;
import io.github.bulixengine.core.l1_base.text.font.color_glyphs.ColorLayers;
import io.github.bulixengine.core.l1_base.text.font.color_glyphs.ColrV1Renderer;
import io.github.bulixengine.core.l1_base.text.font.color_glyphs.ColrV1Renderers;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.BitmapStrikes;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.ColorTables;
import io.github.bulixengine.core.l1_base.text.font.font_file.SfntFont;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 1 面のカラー字形: COLR v1 の描き方（{@link ColrV1Renderer}）・COLR v0 の層・カラーのビットマップ（{@code CBDT}・{@code sbix}）と、
 * その覚え。優先の順は COLR v1 → COLR v0 → ビットマップ → 単色（{@link LoadedFace#colorBitmap} の約束）。
 */
final class ColorGlyphs {

    private static final ColorLayers NO_COLOR = new ColorLayers(new int[0], new int[0], new boolean[0]);
    private static final ColorBitmap NO_BITMAP = new ColorBitmap(new Pixmap(1, 1), 0, 0);
    /** {@link #colorBitmapCache} の上限（4,096 件を超えたら捨てる）。 */
    private static final int MAX_COLOR_BITMAPS = 4097;
    private static final StrikeBitmap NO_STRIKE = new StrikeBitmap(new Pixmap(1, 1), 0, 0, 1f);

    private record StrikeBitmap(Pixmap pixmap, int left, int top, float strikeEm) {}

    private record ForegroundKey(int glyphId, int sizeBits, int foregroundArgb) {}

    /** (字形番号, 大きさ) → 前景色を使わない v1 / ビットマップ絵文字（描けない・持たない字形は {@link #NO_BITMAP}）。 */
    private final LongKeyedCache<ColorBitmap> colorBitmapCache = new LongKeyedCache<>(MAX_COLOR_BITMAPS);
    private final Object colorBitmapLock = new Object();
    /** (字形番号, 大きさ, 前景色 ARGB) → COLR v1 で {@code 0xFFFF} を参照したビットマップ絵文字。 */
    private final Map<ForegroundKey, ColorBitmap> foregroundBitmapCache = new ConcurrentHashMap<>();
    /** (字形番号, ストライク番号) → 元のカラービットマップ（同じストライクを異なる大きさで共有）。 */
    private final Map<Long, StrikeBitmap> strikeBitmapCache = new ConcurrentHashMap<>();
    /** 字形番号 → レイヤー（カラー字形でなければ {@link #NO_COLOR}）。 */
    private final Map<Integer, ColorLayers> colorCache = new ConcurrentHashMap<>();

    /** {@link LoadedFace#colorBitmap(int, float, int)} の中身。{@code gid} は 0 でない字形番号。 */
    ColorBitmap colorBitmap(LoadedFace owner, SfntFont font, int gid, float pixelSize, int foregroundArgb) {
        int sizeBits = Float.floatToIntBits(pixelSize);
        long key = ((long) gid << 32) | (sizeBits & 0xFFFFFFFFL);
        ColorBitmap c;
        synchronized (colorBitmapLock) {
            c = colorBitmapCache.get(key);
        }
        if (c != null) return c == NO_BITMAP ? null : c;
        ForegroundKey fgKey = new ForegroundKey(gid, sizeBits, foregroundArgb);
        ColorBitmap fc = foregroundBitmapCache.get(fgKey);
        if (fc != null) return fc == NO_BITMAP ? null : fc;

        ColrV1Renderer.Result v1 = font.color() != null ? ColrV1Renderers.render(owner, gid, pixelSize, foregroundArgb) : null;
        if (v1 != null && v1.usedForeground()) {
            ColorBitmap val = v1.bitmap() != null ? v1.bitmap() : NO_BITMAP;
            if (foregroundBitmapCache.size() > 1024) foregroundBitmapCache.clear();
            foregroundBitmapCache.put(fgKey, val);
            return v1.bitmap();
        }
        ColorBitmap rendered = v1 != null ? v1.bitmap() : null;
        if (rendered == null && layers(font, gid) == null) rendered = bitmapStrike(font, gid, pixelSize);
        c = rendered != null ? rendered : NO_BITMAP;
        synchronized (colorBitmapLock) {
            colorBitmapCache.put(key, c); // 4,096 件を超えて足すときは先に全てを捨てる
        }
        return c == NO_BITMAP ? null : c;
    }

    /** COLR v0 の層。カラー字形でなければ null。 */
    ColorLayers layers(SfntFont font, int gid) {
        ColorLayers c = colorCache.get(gid);
        if (c == null) {
            c = loadLayers(font.color(), gid);
            colorCache.put(gid, c);
        }
        return c == NO_COLOR ? null : c;
    }

    private static ColorLayers loadLayers(ColorTables color, int gid) {
        if (color == null) return NO_COLOR;
        int[][] layers = color.layers(gid);
        if (layers == null) return NO_COLOR;
        int n = layers.length;
        int[] glyphs = new int[n], colors = new int[n];
        boolean[] fgs = new boolean[n];
        int kept = 0;
        for (int[] l : layers) {
            int ci = l[1];
            boolean fg = ci == 0xFFFF;
            if (!fg && ci >= color.paletteSize()) continue;
            glyphs[kept] = l[0];
            colors[kept] = fg ? 0 : color.color(ci);
            fgs[kept] = fg;
            kept++;
        }
        if (kept == 0) return NO_COLOR;
        return new ColorLayers(java.util.Arrays.copyOf(glyphs, kept), java.util.Arrays.copyOf(colors, kept), java.util.Arrays.copyOf(fgs, kept));
    }

    /** 最も合うストライクのカラービットマップを {@code pixelSize} へ縮尺する。 */
    private ColorBitmap bitmapStrike(SfntFont font, int gid, float pixelSize) {
        BitmapStrikes strikes = font.strikes();
        if (strikes == null || !(pixelSize > 0f) || pixelSize > 4096f) return null;
        int bestIdx = -1;
        float bestEm = 0f;
        for (int i = 0; i < strikes.count(); i++) {
            float em = strikes.strike(i).ppem();
            if (em <= 0f) continue;
            if (bestIdx < 0) {
                bestIdx = i;
                bestEm = em;
            } else if (em >= pixelSize) {
                if (bestEm < pixelSize || em < bestEm) {
                    bestIdx = i;
                    bestEm = em;
                }
            } else if (bestEm < pixelSize && em > bestEm) {
                bestIdx = i;
                bestEm = em;
            }
        }
        if (bestIdx < 0) return null;
        long strikeKey = ((long) gid << 32) | (bestIdx & 0xFFFFFFFFL);
        StrikeBitmap sb = strikeBitmapCache.get(strikeKey);
        if (sb == null) {
            sb = loadStrike(strikes, gid, bestIdx, bestEm);
            if (strikeBitmapCache.size() > 4096) strikeBitmapCache.clear();
            strikeBitmapCache.put(strikeKey, sb);
        }
        if (sb == NO_STRIKE) return null;
        float scale = pixelSize / sb.strikeEm();
        return new ColorBitmap(sb.pixmap(), sb.left() * scale, sb.top() * scale,
                sb.pixmap().width() * scale, sb.pixmap().height() * scale);
    }

    private static StrikeBitmap loadStrike(BitmapStrikes strikes, int gid, int strikeIdx, float strikeEm) {
        BitmapStrikes.Image img = strikes.image(strikeIdx, gid);
        if (img == null) return NO_STRIKE;
        DecodedBitmap bmp;
        try {
            bmp = ImageDecoder.standard().decode(img.png());
        } catch (IOException | RuntimeException e) {
            return NO_STRIKE; // 読めない絵は無いものとして単色へ戻す
        }
        if (bmp == null || bmp.width() <= 0 || bmp.height() <= 0) return NO_STRIKE;
        return new StrikeBitmap(Pixmap.fromStraightArgb(bmp.width(), bmp.height(), bmp.argb()), img.left(), img.top(), strikeEm);
    }

    /** ビットマップだけの書体の送り幅（em）: 最も大きいストライクの絵の送り幅。無ければ 1em。 */
    static float strikeAdvanceEm(SfntFont font, int gid) {
        BitmapStrikes strikes = font.strikes();
        if (strikes == null || strikes.count() == 0) return 0f;
        int idx = 0;
        for (int i = 1; i < strikes.count(); i++) if (strikes.strike(i).ppem() > strikes.strike(idx).ppem()) idx = i;
        float em = strikes.strike(idx).ppem();
        if (em <= 0f) return 0f;
        BitmapStrikes.Image img = strikes.image(idx, gid);
        if (img != null && img.advance() > 0) return img.advance() / em;
        return 1f;
    }
}
