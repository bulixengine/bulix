package io.github.bulixengine.core.l5_host.host_media;

import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.core.l4_paint.paint_item.HostTextFace;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.SceneDrawer;
import io.github.bulixengine.core.l4_paint.paint_item.TextProps;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.HostCanvasFace;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.BitmapFontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.extension.HostDrawing;
import io.github.bulixengine.extension.HostFont;
import io.github.bulixengine.extension.HostTextRun;
import io.github.bulixengine.extension.SurfaceImage;
import io.github.bulixengine.host.ErrorReport;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * ビューの書体の解決に、拡張が渡した字形をホストが描く書体（{@code ExtensionResources#fonts}・{@link HostFont}。BX-365F）を重ねる。
 * {@code font-family} の並びを前から見て、総称でない名前ごとに、ビューの {@code @font-face} にあれば輪郭の書体、無ければ拡張の口に聞き、
 * 答えが無くシステム・ビューの書体にあれば輪郭の書体を使う（以前の MOD の {@code McFontResolver} と {@code FontFaceRules#prefersHostFont}
 * の決め方）。拡張の書体は測定（{@link BitmapFontFace}）と描画（{@link HostTextFace}）の両方を 1 つの面で持つ。
 *
 * <p>名前ごとの答えはビューに 1 つの表で覚え、{@code @font-face} の登録が変わるか、ホストが {@code invalidate().fonts()} で知らせたら
 * （{@link #clear}）忘れる。描画の側と論理の側のどちらから引いてもよい。</p>
 */
public final class HostFonts implements FontResolver {
    private final SystemFonts base;
    private final List<Function<String, ? extends HostFont>> lookups;
    /** {@code font-family} の値 → 拡張の書体（無ければ空。輪郭の書体は基の解決が覚える）。 */
    private final Map<String, Optional<Face>> chosen = new ConcurrentHashMap<>();
    /** 名前 → 拡張の書体（同じ名前を並びの違う値から引いても同じ面〈送り幅の記憶〉を使う）。 */
    private final Map<String, Optional<Face>> byName = new ConcurrentHashMap<>();
    private volatile int webVersion;
    private final UserErrors errors;

    private HostFonts(SystemFonts base, List<Function<String, ? extends HostFont>> lookups, UserErrors errors) {
        this.errors = errors;
        this.base = base;
        this.lookups = List.copyOf(lookups);
        this.webVersion = base.webFonts().version();
    }

    /** 拡張の書体が無ければ {@code base} のまま。 */
    public static FontResolver over(SystemFonts base, List<Function<String, ? extends HostFont>> lookups, UserErrors errors) {
        return lookups.isEmpty() ? base : new HostFonts(base, lookups, errors);
    }

    /** ホストが書体の中身を替えた（{@code invalidate().fonts()}）。覚えた答えと送り幅を忘れる。 */
    public void clear() {
        chosen.clear();
        byName.clear();
    }

    @Override
    public FontFace resolve(String fontFamily) {
        return resolve(fontFamily, null);
    }

    /** 要素の言語 {@code language} つきの解決（BX-361H）。ホストの書体は言語に依らず、輪郭の書体は言語ごとの候補と {@code locl} で引く。 */
    @Override
    public FontFace resolve(String fontFamily, String language) {
        int v = base.webFonts().version();
        if (v != webVersion) { // @font-face の登録が変わった
            webVersion = v;
            chosen.clear();
        }
        String key = fontFamily == null ? "" : fontFamily;
        Optional<Face> host = chosen.get(key); // 当たりは確保しない（描くたびに文字の項目ごとに引かれる）
        if (host == null) host = chosen.computeIfAbsent(key, this::choose);
        return host.isPresent() ? host.get() : base.resolve(fontFamily, language);
    }

    private Optional<Face> choose(String fontFamily) {
        for (SystemFonts.FamilyEntry e : SystemFonts.parseFamilyList(fontFamily)) {
            if (!e.generic()) {
                String name = e.name().toLowerCase(Locale.ROOT);
                if (base.webFonts().has(name)) return Optional.empty(); // @font-face で読めた名前は輪郭の書体
                Optional<Face> f = byName.computeIfAbsent(name, this::lookup);
                if (f.isPresent()) return f;
            }
            if (base.isAvailable(e)) return Optional.empty();
        }
        return Optional.empty();
    }

    private Optional<Face> lookup(String name) {
        for (Function<String, ? extends HostFont> l : lookups) {
            HostFont f = l.apply(name);
            if (f != null) return Optional.of(new Face(f, name, errors));
        }
        return Optional.empty();
    }

    /** 拡張の書体 1 つの面（測定と、文書・canvas の描画）。 */
    static final class Face extends BitmapFontFace implements HostTextFace, HostCanvasFace {
        private final HostFont font;
        private final String family;
        private final UserErrors errors;
        /** 描き手が返した画素 → 変換した画素（同じ参照なら変換と転送を使い回す。描き手が手放せば消える）。 */
        private final Map<SurfaceImage, Pixmap> converted = Collections.synchronizedMap(new WeakHashMap<>());
        private volatile boolean reported, reportedCanvas;

        Face(HostFont font, String family, UserErrors errors) {
            super(positive(font.unitsPerEm()), font.ascent(), font.descent(), BitmapFontFace.DEFAULT_LINE_GAP_RATIO);
            this.errors = errors;
            this.font = font;
            this.family = family;
        }

        private static float positive(float unitsPerEm) {
            if (!(unitsPerEm > 0f)) throw new IllegalArgumentException("HostFont#unitsPerEm は正の値: " + unitsPerEm);
            return unitsPerEm;
        }

        @Override
        protected float naturalAdvance(String text, boolean bold) {
            return font.advance(text.replace((char) 0xA0, ' '), bold);
        }

        @Override
        public SceneDrawer.Drawn drawText(PaintItem el, int pixelWidth, int pixelHeight) {
            TextProps tp = el.textProps() != null ? el.textProps() : TextProps.DEFAULT;
            boolean meta = el.hasMeta();
            float fontSize = meta && el.fontHeight() > 0f ? el.fontHeight() : el.height();
            float baseline = meta && el.baseline() > 0f ? el.baseline() : font.ascent() * fontSize / font.unitsPerEm();
            HostTextRun run = HostTextRun.builder(el.text().replace((char) 0xA0, ' '), family).fontSize(fontSize).baseline(baseline)
                    .color(el.color()).bold(tp.bold()).italic(tp.italic()).shadow(tp.shadow()).underline(tp.underline())
                    .lineThrough(tp.lineThrough()).size(el.width(), el.height()).pixelSize(pixelWidth, pixelHeight).build();
            HostDrawing d;
            try {
                d = font.draw(run);
            } catch (RuntimeException e) {
                if (!reported) { // 毎フレーム呼ぶので、知らせるのは書体ごとに最初の 1 度だけ
                    reported = true;
                    errors.report(ErrorReport.Source.RENDERER, family, e);
                }
                return null;
            }
            return switch (d) {
                case null -> null;
                case HostDrawing.Pixels p -> new SceneDrawer.Pixels(pixmap(p.image()));
                case HostDrawing.Texture t -> new SceneDrawer.Texture(t.handle(), t.width(), t.height(), t.fence(), t.bottomUp());
            };
        }

        @Override
        public Pixmap canvasText(String text, FontStyle style, float baseline, float width, float height, int color, int pixelWidth, int pixelHeight) {
            HostTextRun run = HostTextRun.builder(text.replace((char) 0xA0, ' '), family).fontSize(style.fontSizePx()).baseline(baseline)
                    .color(color).bold(style.bold()).italic(style.italic()).size(width, height).pixelSize(pixelWidth, pixelHeight).build();
            try {
                SurfaceImage img = font.rasterize(run);
                return img == null ? null : pixmap(img);
            } catch (RuntimeException e) {
                if (!reportedCanvas) { // canvas に描けない書体（口を持たない・投げた）: 黙って描かないままにしない
                    reportedCanvas = true;
                    errors.report(ErrorReport.Source.RENDERER, family, e);
                }
                return null;
            }
        }

        private Pixmap pixmap(SurfaceImage image) {
            return converted.computeIfAbsent(image, img -> Pixmap.fromStraightArgb(img.width(), img.height(), img.argb()));
        }
    }
}
