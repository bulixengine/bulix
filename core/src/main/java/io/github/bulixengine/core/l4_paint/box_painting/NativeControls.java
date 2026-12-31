package io.github.bulixengine.core.l4_paint.box_painting;

import static io.github.bulixengine.core.l4_paint.box_painting.PaintSupport.addElement;

import io.github.bulixengine.core.l2_document.css.StyleResolver;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l4_paint.box_painting.BoxDecorationPainter.BorderSpec;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.Corners;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ItemFigure;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ItemFigure.Ink;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ItemFigure.Len;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.paint_item.RenderMeta;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.RoundedBorderSpec;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.BoxPaint;

/**
 * UA が描く部品の関数（チェックボックス・ラジオボタン・レンジ・ゲージ。BX-323C ②・決定 DM）。どれも原始的な命令だけを出す: 背景の矩形に、
 * 項目の箱に相対の図形（{@link ItemFigure}。印・点・溝・つまみ・値の幅）を載せ、輪は角丸の枠。描画器は部品の種類を知らない。
 * 部品の状態（値・選択・未確定）は箱の値（{@code SceneLayer#values}）だけを読む（決定 F）。文字列の値（{@code accent-color}・値の属性）を読むのは
 * {@link ControlPainter} の補助で、ここは文字列を読まない。
 *
 * <p>図形は組み立ての座標でなく項目の箱の割合と画素で持つ。描画器は項目の箱を整数に丸めてから図形を解くので（{@code ItemComposer#place}）、
 * 以前の部品ごとの描き方（丸めた箱から形を作る）と同じ画素になる。</p>
 */
final class NativeControls {
    private NativeControls() { }

    /** 部品の背景と印の色（Chromium のライトテーマ）。 */
    static final int NATIVE_WHITE = 0xFFFFFFFF;

    /** 暗い配色の部品の色（Chromium のダークテーマ）。 */
    static final int NATIVE_DARK = 0xFF3B3B3B;

    /** チェックボックスの角の半径（Chromium の既定、CSS px）。 */
    static final int NATIVE_CHECKBOX_RADIUS = 2;

    /** ua.css の状態ごとの部品の色（マウスを乗せたとき・押したとき）。 */
    static final int NATIVE_ACCENT_HOVER = 0xFF005CC8, NATIVE_ACCENT_ACTIVE = 0xFF3793FF;

    static final float ACCENT_LIGHTNESS_STEP = 0.11f;

    /** 溝の色と枠の色（Chrome の実測: 枠は溝の上で #b2b2b2・値の上で #3b75ba になる 50% の #767676。暗い配色は溝の上で #858585）。 */
    static final int RANGE_TRACK_LIGHT = 0xFFEFEFEF, RANGE_TRACK_BORDER_LIGHT = 0x80767676;

    static final int RANGE_TRACK_DARK = 0xFF3B3B3B, RANGE_TRACK_BORDER_DARK = 0x80CFCFCF;

    /** Chromium のスライダーの溝の高さとつまみの直径（CSS px）。 */
    static final float RANGE_TRACK_HEIGHT = 8f, RANGE_THUMB_SIZE = 16f;

    /** 値の色が無い（透明な黒の）ゲージの値の色。 */
    static final int GAUGE_DEFAULT_COLOR = 0xFF28A745;

    /**
     * UA の部品で描くラジオボタン・チェックボックス（appearance: auto）。Chromium の描き方
     * （NativeThemeBase::PaintRadio / PaintCheckbox）に合わせ、箱に収まる最大の正方形を中央に置いて描く:
     * <ul>
     *   <li>ラジオボタン: 白い円と 1px の輪。選択時は輪と点（直径の 60%）を強調色で</li>
     *   <li>チェックボックス: 未選択は白い角丸（2px）の四角と 1px の枠。選択・未確定（indeterminate 属性）は
     *       四角全体を強調色で塗って枠を描かず、白い印（チェックの折れ線・横棒）を重ねる</li>
     * </ul>
     * 作者の枠線・背景・padding は使わない（{@code StyleResolver#adjustForAppearance} が枠線と padding を 0 にし、
     * 枠の色を UA の状態ごとの色（ua.css の :hover / :active / :checked）に置き換えてある）。
     * {@code accent-color} があれば選択時の強調色はその色。その色が白と見分けにくい（コントラスト比 3 未満）なら、
     * Chrome と同じく選択時だけ暗い配色にする（チェックの印・ラジオの輪と点の間が #3b3b3b）。
     */
    static void drawToggle(OpList elements, PaintBounds bounds, BoxPaint box, boolean radio, int color,
                           ItemProps partsEvents, ItemProps passiveBorderEvents,
                           BorderSpec border, RenderMeta baseMeta, int transDur, AnimationSpec colorBgAnim) {
        boolean mixed = !radio && box.values().attrs().containsKey("indeterminate");
        boolean checked = box.values().attrs().containsKey("checked");
        int stateColor = border.bcTop();
        Integer accent = ControlPainter.accentColor(box, color);
        // accent-color が白と見分けにくければ暗い配色（Chrome の実測。濃淡の向きもこれで決まる）
        boolean darkAccent = accent != null && contrastRatio(accent, NATIVE_WHITE) < 3f;
        int strong = (checked || mixed) && accent != null ? shadeAccent(accent, stateColor, darkAccent) : stateColor;

        float size = Math.min(box.w, box.h);
        float x = bounds.px() + (box.w - size) / 2, y = bounds.py() + (box.h - size) / 2;
        int radius = radio ? Math.round(size / 2) : Math.min(NATIVE_CHECKBOX_RADIUS, Math.round(size / 2));
        Corners corners = Corners.all(radius);
        RenderMeta meta = new RenderMeta(baseMeta.clipRect(), corners, null,
                baseMeta.fontHeight(), baseMeta.originX(), baseMeta.originY());

        boolean filled = !radio && (checked || mixed);
        // 暗い配色ではチェックの印と、ラジオの輪と点の間が #3b3b3b になる（未確定の横棒は白のまま、未選択の部品は変わらない）
        boolean dark = checked && darkAccent;
        int mark = radio ? strong : dark && !mixed ? NATIVE_DARK : NATIVE_WHITE;
        int fill = filled ? strong : radio && dark ? NATIVE_DARK : NATIVE_WHITE;
        // 背景の矩形が部品の地を塗り、印（点・チェック・横棒）を図形として載せる。輪はその上に重ねる
        ItemProps markEvents = partsEvents;
        ItemFigure figure = toggleMark(radio, checked, mixed);
        if (figure != null) markEvents = partsEvents.copy().figure(figure);
        long toggleKey = PaintSupport.partKey(box, radio ? PaintKeys.PART_RADIO : PaintKeys.PART_CHECKBOX);
        addElement(elements, ElementType.RECT, x, y, size, size, "", mark, fill, markEvents, radius,
                1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, meta, toggleKey);
        if (filled) return;
        int ring = radio ? strong : stateColor;
        RoundedBorderSpec spec = new RoundedBorderSpec(1f, 1f, 1f, 1f, ring, ring, ring, ring);
        RenderMeta ringMeta = new RenderMeta(baseMeta.clipRect(), corners, null,
                baseMeta.fontHeight(), 0f, baseMeta.originX(), baseMeta.originY(), spec);
        long roundKey = PaintSupport.partKey(box, PaintKeys.PART_BORDER);
        addElement(elements, ElementType.ROUNDED_BORDER, x, y, size, size, "", 0, 0x00000000,
                passiveBorderEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0, AnimationSpec.NONE, ringMeta, roundKey);
    }

    /**
     * 印の図形（色は項目の色）。ラジオの点は直径の 60% の円、未確定の横棒は (0.2w, 0.4h)〜(0.8w, 0.6h) の角丸（半径は 2px か高さの 10%）、
     * チェックは Chromium の NativeThemeBase::PaintCheckbox と同じ (0.2w, 0.5h) → (0.4w, 0.7h) → (0.8w, 0.2h) の太さ 0.16h の折れ線。
     * 選択も未確定もでなければ null。
     */
    static ItemFigure toggleMark(boolean radio, boolean checked, boolean mixed) {
        ItemFigure.Builder b = ItemFigure.builder();
        if (radio) {
            if (checked) b.pill(Len.ofW(0.2f), new Len(0f, -0.3f, 0.5f), Len.ofW(0.8f), new Len(0f, 0.3f, 0.5f), Ink.ITEM_COLOR);
        } else if (mixed) {
            b.rect(Len.ofW(0.2f), Len.ofH(0.4f), Len.ofW(0.8f), Len.ofH(0.6f), ItemFigure.PILL, Len.px(2f), ItemFigure.ALL_CORNERS, Ink.ITEM_COLOR);
        } else if (checked) {
            Len stroke = Len.ofH(0.16f);
            b.line(Len.ofW(0.2f), Len.ofH(0.5f), Len.ofW(0.4f), Len.ofH(0.7f), stroke, Ink.ITEM_COLOR);
            b.line(Len.ofW(0.4f), Len.ofH(0.7f), Len.ofW(0.8f), Len.ofH(0.2f), stroke, Ink.ITEM_COLOR);
        }
        return b.build();
    }

    /**
     * レンジ（Chromium の NativeThemeBase::PaintSliderTrack / PaintSliderThumb と同じ形）。border box いっぱいを使い、
     * 縦の中央に高さ 8px・角丸の溝（#efefef）を置き、値までを強調色で塗り、溝全体に 1px の半透明の枠（#767676 の 50%）を重ね、
     * 直径 16px の強調色の円をつまみにする。つまみの中心は両端から 8px の間を動く。
     * 強調色は ua.css の状態ごとの色（StyleResolver が枠の色に置いたもの）か {@code accent-color}。
     * {@code accent-color} が溝の色と見分けにくい（コントラスト比 3 未満）なら、Chrome と同じく溝を暗い配色（#3b3b3b、枠 #cfcfcf の 50%）にする。
     * {@code track} が偽ならつまみだけ（appearance: none）。背景は描かない（項目の背景は透明）。
     */
    /** 箱の組み立てが属性を HTML の数の規則で解いた値の位置（0〜1。BX-323B ②）。写していない箱（数の部品でない）は 0。 */
    private static float fraction(BoxPaint box) {
        float f = box.values().fraction();
        return Float.isNaN(f) ? 0f : f;
    }

    static void drawRange(OpList elements, PaintBounds bounds, BoxPaint box, int color, boolean track,
                          ItemProps partsEvents, BorderSpec border, RenderMeta baseMeta,
                          int transDur, AnimationSpec colorBgAnim) {
        Integer accent = ControlPainter.accentColor(box, color);
        boolean dark = accent != null && contrastRatio(accent, RANGE_TRACK_LIGHT) < 3f;
        int strong = accent != null ? shadeAccent(accent, border.bcTop(), dark) : border.bcTop();
        int fill = dark ? RANGE_TRACK_DARK : RANGE_TRACK_LIGHT;
        int edge = dark ? RANGE_TRACK_BORDER_DARK : RANGE_TRACK_BORDER_LIGHT;
        float ratio = fraction(box);
        int flow = WritingModes.flowOf(box.style);
        boolean vertical = WritingModes.isVertical(flow), fromEnd = WritingModes.inlineFromEnd(flow, box.style.typed().facts.rtl);
        ItemFigure figure = rangeShapes(ratio, vertical, fromEnd, (vertical ? box.h : box.w) >= RANGE_THUMB_SIZE, track, fill, edge);
        RenderMeta meta = new RenderMeta(baseMeta.clipRect(), null, null, baseMeta.fontHeight(),
                baseMeta.originX(), baseMeta.originY());
        long rangeKey = PaintSupport.partKey(box, PaintKeys.PART_INPUT);
        // 背景は塗らないので、背景色の補間は載せない（項目の色だけが状態の色へ動く）
        addElement(elements, ElementType.RECT, bounds.px(), bounds.py(), box.w, box.h, "", strong, 0x00000000,
                partsEvents.copy().figure(figure), 0, 1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim.withChannels(AnimationSpec.CH_COLOR), meta, rangeKey);
    }

    /**
     * レンジの図形（色は項目の色が強調色）。{@code vertical} なら縦に動く。{@code fromEnd} なら最小の側が右（縦なら下）。{@code travels} は、動く向きの
     * 長さがつまみより広いか（狭ければ、つまみは最小の側の端から半径の所で動かない）。{@code track} が偽なら溝を描かない。
     */
    static ItemFigure rangeShapes(float ratio, boolean vertical, boolean fromEnd, boolean travels, boolean track, int fill, int edge) {
        float half = RANGE_TRACK_HEIGHT / 2, thumb = RANGE_THUMB_SIZE / 2;
        // つまみの中心: 左（上）端 + 半径 + 左（上）からの割合 × (長さ − 直径)
        float at = travels ? (fromEnd ? 1 - ratio : ratio) : fromEnd ? 1 : 0, center = thumb - RANGE_THUMB_SIZE * at;
        ItemFigure.Builder b = ItemFigure.builder();
        if (track) {
            int start = vertical ? ItemFigure.TOP_LEFT | ItemFigure.TOP_RIGHT : ItemFigure.LEFT_CORNERS;
            int corners = fromEnd ? ItemFigure.ALL_CORNERS ^ start : start;
            for (int inset = 0; inset < 2; inset++) { // 外側が枠、1px 内側が中
                bar(b, vertical, inset, 0f, -inset, 1f, half - inset, ItemFigure.ALL_CORNERS, Ink.literal(inset == 0 ? ItemFigure.over(edge, fill) : fill));
            }
            for (int inset = 0; inset < 2; inset++) {
                Ink ink = inset == 0 ? Ink.ITEM_COLOR_OPAQUE.under(edge) : Ink.ITEM_COLOR_OPAQUE;
                if (fromEnd) bar(b, vertical, center, at, -inset, 1f, half - inset, corners, ink);
                else bar(b, vertical, inset, 0f, center, at, half - inset, corners, ink);
            }
        }
        bar(b, vertical, center - thumb, at, center + thumb, at, thumb, ItemFigure.ALL_CORNERS, Ink.ITEM_COLOR);
        return b.build();
    }

    /** 動く向きに {@code from}（px と長さの割合）から {@code to} まで、太さが中央から両側へ {@code half} の、端の丸い棒。 */
    private static void bar(ItemFigure.Builder b, boolean vertical, float from, float fromPart, float to, float toPart, float half, int corners, Ink ink) {
        Len near = new Len(-half, vertical ? 0.5f : 0f, vertical ? 0f : 0.5f), far = new Len(half, near.fw(), near.fh());
        Len start = vertical ? new Len(from, 0f, fromPart) : new Len(from, fromPart, 0f), end = vertical ? new Len(to, 0f, toPart) : new Len(to, toPart, 0f);
        b.rect(vertical ? near : start, vertical ? start : near, vertical ? far : end, vertical ? end : far, ItemFigure.PILL, Len.UNBOUNDED, corners, ink);
    }

    /**
     * 数値の表示部品（{@code progress}・{@code meter}）。背景と枠は箱のもの、値の幅（値の割合 × 幅）を文字色で塗る。左の角は箱の角の丸み、
     * 右の角は値が 98% を超えたときだけ丸める。値の幅が 0.5px 以下なら塗らない。
     */
    static void drawGauge(OpList elements, PaintBounds bounds, BoxPaint box, int color, int bgColor, int fallbackRadius,
                          ItemProps partsEvents, RenderMeta baseMeta, int transDur, AnimationSpec colorBgAnim) {
        float ratio = fraction(box);
        ItemProps events = partsEvents;
        if (ratio * box.w > 0.5f) {
            Ink ink = color != 0 ? Ink.ITEM_COLOR : Ink.literal(GAUGE_DEFAULT_COLOR);
            int corners = ItemFigure.LEFT_CORNERS | (ratio > 0.98f ? ItemFigure.TOP_RIGHT | ItemFigure.BOTTOM_RIGHT : 0);
            ItemFigure value = ItemFigure.builder().rect(Len.ZERO, Len.ZERO, Len.ofW(ratio), Len.ofH(1f), ItemFigure.ITEM, Len.UNBOUNDED, corners, ink).build();
            events = partsEvents.copy().figure(value);
        }
        long key = PaintSupport.partKey(box, PaintKeys.PART_PROGRESS);
        addElement(elements, ElementType.RECT, bounds.px(), bounds.py(), box.w, box.h, "", color, bgColor, events, fallbackRadius,
                1f, 0, 0, 1f, 1f, 0, transDur, colorBgAnim, baseMeta, key);
    }

    /**
     * {@code accent-color} の状態ごとの濃淡（Chrome の実測。12 色・24 個の値がすべて一致）。HSL の明度を 0.11 ずらし、
     * 明るい配色ではマウスを乗せると暗く・押すと明るく、暗い配色では逆にする。配色は部品の背景との
     * コントラストで決まるので、同じ色でもチェックボックスとレンジで向きが違うことがある（マゼンタなど）。
     * 状態は ua.css が状態ごとに置いた部品の色（StyleResolver が枠の色に置いたもの。作者の CSS では変わらない）から読む。
     */
    static int shadeAccent(int accent, int stateColor, boolean dark) {
        int direction = stateColor == NATIVE_ACCENT_HOVER ? -1 : stateColor == NATIVE_ACCENT_ACTIVE ? 1 : 0;
        if (direction == 0) return accent;
        return shiftLightness(accent, (dark ? -direction : direction) * ACCENT_LIGHTNESS_STEP);
    }

    /** HSL の明度を {@code delta} だけずらす（0〜1 に収める）。色相・彩度と不透明度はそのまま。 */
    static int shiftLightness(int argb, float delta) {
        float r = ((argb >>> 16) & 0xFF) / 255f, g = ((argb >>> 8) & 0xFF) / 255f, b = (argb & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        float l = (max + min) / 2f, chroma = max - min;
        float s = chroma == 0f ? 0f : chroma / (1f - Math.abs(2f * l - 1f));
        float h;
        if (chroma == 0f) h = 0f;
        else if (max == r) h = ((g - b) / chroma + 6f) % 6f;
        else if (max == g) h = (b - r) / chroma + 2f;
        else h = (r - g) / chroma + 4f;

        l = Math.clamp(l + delta, 0f, 1f);
        float c = (1f - Math.abs(2f * l - 1f)) * s;
        float x = c * (1f - Math.abs(h % 2f - 1f));
        float m = l - c / 2f;
        float[] rgb = switch ((int) h) {
            case 0 -> new float[]{c, x, 0};
            case 1 -> new float[]{x, c, 0};
            case 2 -> new float[]{0, c, x};
            case 3 -> new float[]{0, x, c};
            case 4 -> new float[]{x, 0, c};
            default -> new float[]{c, 0, x};
        };
        return (argb & 0xFF000000) | Math.round((rgb[0] + m) * 255f) << 16 | Math.round((rgb[1] + m) * 255f) << 8 | Math.round((rgb[2] + m) * 255f);
    }

    /** WCAG 2 のコントラスト比（1〜21）。 */
    static float contrastRatio(int a, int b) {
        double la = relativeLuminance(a), lb = relativeLuminance(b);
        return (float) ((Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05));
    }

    static double relativeLuminance(int argb) {
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = ((argb >>> (16 - 8 * i)) & 0xFF) / 255.0;
            c[i] = v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    /** {@code appearance: none} のレンジ。 */
    static boolean isPlainRange(BoxPaint box) {
        return box.def.control() == ControlKind.RANGE && !StyleResolver.isNativeRange(box.node(), box.style.typed());
    }

    /** {@code appearance: none} のチェックボックス・ラジオボタン。 */
    static boolean isPlainToggle(BoxPaint box) {
        return box.def.checkable() && !StyleResolver.isNativeToggle(box.node(), box.style.typed());
    }
}
