package io.github.bulixengine.core.l4_paint.box_painting;

import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BoxDecorations;
import io.github.bulixengine.core.l4_paint.paint_item.RenderMeta;
import io.github.bulixengine.core.l4_paint.paint_item.TextProps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.BoxPaint;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_types.Display;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.InheritedStyle;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipRect;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.Corners;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ImageFitMode;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l4_paint.paint_item.PaintParts;

import io.github.bulixengine.core.l2_document.css.keyword_types.TextAlign;
import io.github.bulixengine.core.l2_document.css.keyword_types.Visibility;

/** {@code DisplayListBuilder} の部品群が共通で使う、状態を持たない道具（要素の追加・クリップ・属性の読み取りなど）。 */
public final class PaintSupport {
    /**
     * {@code visibility: hidden / collapse}。箱自身は描かずヒットテストにも出さないが、場所は取り、子孫は自分の値で描く。
     *
     * LIMITATION(制約): 表の行・列の {@code collapse} も hidden と同じで、場所を詰めない。README の "Not supported" に対応。
     */
    static boolean isInvisible(BoxPaint box) {
        return box.style.typed().inherited.visibility != Visibility.VISIBLE;
    }

    /** 中身ごと 1 つの単位として描くインラインレベルの箱（inline-block / inline-flex など。インラインの流れでないもの）。 */
    static boolean atomicInline(BoxPaint box) {
        Display d = box.display;
        return d.isInlineLevel() && d.inner() != Display.Inner.FLOW;
    }

    /**
     * 自分の錨（節）を出す箱か: 節を出す箱（{@link SceneLayer#hasNode}。自分を描く箱と、大きさ 0 でも子孫へ効果・変形を渡す箱）のうち、根・文字の節でないもの。子の座標の原点と親の錨はこの箱になる
     * （錨を出さない箱は、親の錨と座標の原点を素通しにする）。
     */
    public static boolean hasOwnNode(SceneLayer l) {
        return l.hasNode() && makesNode(l.def().role());
    }

    /** {@link #hasOwnNode(SceneLayer)} と同じ答えを、層を作る前の入力から。 */
    static boolean hasOwnNode(BoxPaint b) {
        return b.hasNode() && makesNode(b.def.role());
    }

    private static boolean makesNode(ElementRole role) {
        return role != ElementRole.DOCUMENT && role != ElementRole.TEXT;
    }

    /**
     * 描画される {@code <legend>}（fieldset の子の並び {@code sc} の層。{@code display: none} なら null）と、fieldset の左上からの位置
     * （{@code out = {x, y}}。fieldset は原点の箱なので、子の座標はチャンクの位置と子の位置の和）。
     */
    static SceneLayer renderedLegend(SceneChildren sc, float[] out) {
        for (int k = 0; k < sc.chunks.length; k++) {
            for (SceneLayer c : sc.chunks[k].layers) {
                if (!sc.isRenderedLegend(c)) continue;
                if (c.displayNone()) return null;
                if (out != null) {
                    out[0] = sc.chunkX[k] + c.x;
                    out[1] = sc.chunkY[k] + c.y;
                }
                return c;
            }
        }
        return null;
    }

    /**
     * 描画要素を 1 つ命令として足す（BX-190）。座標は今の原点（{@link OpList#originX}）からの float のまま持ち、整数に丸めるのは
     * 組み立て（{@code ItemComposer}）の 1 箇所だけ（軸 3）。丸めは幅と高さを個別にせず左右（上下）の辺を丸めて差を取る
     * （隣り合う箱の辺が同じ整数に落ち、端数の幅が並んでも隙間や重なりが出ない）。命令の同一性は鍵 {@code key} だけで、描画 ID の文字列は
     * 渡さない（BX-209E。ID は読む側が持ち主の節の鍵と鍵の部品の番号から組む。鍵は {@link #partKey}）。
     */
    static void addElement(OpList elements, ElementType type, ImageFitMode fitMode,
                            float x, float y, float w, float h, String text,
                            int color, int bgColor, ItemProps events, int radius, float opacity,
                            float tx, float ty, float sx, float sy, float rot, int trans, AnimationSpec animDef,
                            RenderMeta meta, long key) {
        add(elements, type, fitMode, x, y, w, h, text, color, bgColor, events, radius, opacity, tx, ty, sx, sy, rot,
                trans, animDef, meta, key, false, 0f, -1);
    }

    public static void addElement(OpList elements, ElementType type,
                            float x, float y, float w, float h, String text,
                            int color, int bgColor, ItemProps events, int radius, float opacity,
                            float tx, float ty, float sx, float sy, float rot, int trans, AnimationSpec animDef,
                            RenderMeta meta, long key) {
        addElement(elements, type, ImageFitMode.FILL, x, y, w, h, text, color, bgColor, events, radius, opacity, tx, ty, sx, sy, rot, trans, animDef, meta, key);
    }

    /**
     * 文字の命令を足す（BX-203）。{@code textMeta} は箱で共有する文字のメタ（行の値は 0）で、行ごとのベースライン {@code baseline}
     * は命令の語に持つ（組み立てた項目のメタは、行ごとにメタを作っていた以前と同じ値）。{@code run} は命令を
     * 作った層の断片の番号（無ければ -1）で、座標・中身・行の値が断片と同じなら命令は断片を指すだけになる。
     */
    static void addLineElement(OpList elements, ElementType type,
                               float x, float y, float w, float h, String text,
                               int color, int bgColor, ItemProps events, int radius, float opacity,
                               float tx, float ty, float sx, float sy, float rot, int trans, AnimationSpec animDef,
                               RenderMeta textMeta, float baseline, long key, int run) {
        add(elements, type, ImageFitMode.FILL, x, y, w, h, text, color, bgColor, events, radius, opacity, tx, ty, sx, sy,
                rot, trans, animDef, textMeta, key, true, baseline, run);
    }

    private static void add(OpList elements, ElementType type, ImageFitMode fitMode,
                            float x, float y, float w, float h, String text,
                            int color, int bgColor, ItemProps events, int radius, float opacity,
                            float tx, float ty, float sx, float sy, float rot, int trans, AnimationSpec animDef,
                            RenderMeta meta, long key, boolean line, float baseline, int run) {
        int ox = elements.originX, oy = elements.originY;
        if (ox != 0 || oy != 0) {
            x -= ox;
            y -= oy;
        }
        // 付帯情報は部品の値を命令のメタの語へ直接書く（BX-209D。以前は付帯情報のオブジェクトをメタに載せ直していた）
        io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOpsBuilder.Hints hints = elements.hints;
        events.writeHints(hints);
        if (ox != 0 || oy != 0) hints.shift(-ox, -oy, !events.isShaderGradientLocal());
        if (type == ElementType.RECT && drawsNothing(text, bgColor, events, hints)
                && !(elements.backgroundMoves && (trans > 0 || !animDef.isEmpty()))) return;
        int flags = elements.flags();
        if (animDef == OpList.TEXT_COLOR_ANIM_FROM_ANCESTORS) {
            animDef = AnimationSpec.NONE;
            flags |= DrawOps.INHERIT_TEXT_COLOR_ANIM;
        }
        elements.add(type, flags, fitMode, key, x, y, w, h, text, color, bgColor, events.content(), radius, opacity,
                tx, ty, sx, sy, rot, trans, animDef, meta, line, baseline, run);
    }

    /**
     * 何も描かない四角か（BX-399C: 透明で、文字も画像も勾配も図形も持たない）。命令にしない。以前は背景の無い箱も {@code _bg} の命令を持ち、
     * {@code backdrop-filter} の土台と、動く箱・消えた箱の範囲を兼ねていた（今はそれぞれ、箱の錨〔{@code SceneWalker}〕と {@code SceneDamage} が受け持つ）。
     * 背景色が動く箱（{@link OpList#backgroundMoves}）の四角は、今の色が透明でも途中の色を描くので残す。
     */
    private static boolean drawsNothing(String text, int bgColor, ItemProps events, io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOpsBuilder.Hints h) {
        return bgColor >>> 24 == 0 && (text == null || text.isEmpty()) && events.content() == null && !h.paints();
    }

    static String resolveLiveInputValue(String nodeId, String attrValue) {
        return attrValue != null ? attrValue : "";
    }

    static int growRadius(int radius, float grow) {
        return radius <= 0 ? 0 : Math.max(0, Math.round(radius + grow));
    }

    /** 箱 {@code box} の節の部品 {@code part} の項目の鍵（文書の外の木の節は ID を綴った文字列の鍵。BX-209E）。節も鍵も無ければ 0。 */
    static long partKey(BoxPaint box, int part) {
        int handle = box.paintHandle();
        return handle > 0 ? PaintKeys.keyOf(handle, part) : partKey(0, box.key(), part);
    }

    /** 節の番号 {@code handle}・鍵 {@code key} の部品 {@code part} の項目の鍵。番号が無ければ（文書の外の木の節・生成した箱）鍵の文字列から。 */
    public static long partKey(int handle, String key, int part) {
        if (handle > 0) return PaintKeys.keyOf(handle, part);
        return key.isEmpty() ? 0L : PaintParts.keyOf(0, key, part);
    }

    private static final Object FONT_ATTRS_KEY = new Object();

    /**
     * 描画側が測定と同じ書体・字の位置を引けるように、書体の照合と字の送りに効く指定を載せる
     * （太さ・斜体・カーニング・字間）。算出スタイルだけで決まるため、不変マップをスタイルへメモ化する。
     */
    static TextProps fontProps(io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle style) {
        return style.paintMemoSelf(FONT_ATTRS_KEY, PaintSupport::computeFontProps);
    }

    private static TextProps computeFontProps(ComputedStyle style) {
        InheritedStyle inh = style.typed().inherited;
        // 成形の機能（合字・font-feature-settings・font-kerning: none は kern=0。BX-308 ③）
        String features = inh.fontStyleSpec.features();
        // 長さの解決は要素ごとには重いので、指定があるときだけ（初期値は normal = 0）
        float letterSpacing = 0f;
        if (CssLength.isDeclared(inh.letterSpacing)) {
            // % は自分の font-size が基準（CSS Text 4 §8.1。% のまま継承し、要素ごとに解く）
            letterSpacing = CssLength.resolve(inh.letterSpacing, inh.exprs, inh.fontSize);
        }
        float stretch = io.github.bulixengine.core.l1_base.text.text_types.FontStyle.stretchPercent(inh.fontStretch);
        return TextProps.font(inh.fontWeight, inh.fontStyle != CssKeywords.FontStyle.NORMAL, letterSpacing, features, stretch, inh.language);
    }

    /** text-align が行に与える水平方向のずれ。 */
    static float alignOffset(TextAlign align, boolean rtl, float availableW, float lineW) {
        return switch (align.physical(rtl)) {
            case CENTER -> Math.max(0, (availableW - lineW) / 2);
            case RIGHT -> Math.max(0, availableW - lineW);
            default -> 0;
        };
    }

    /**
     * 描画領域（角丸 {@code r}）で親のクリップを狭める（{@link BoxDecorations#intersectClip}）。
     * 領域は要素（錨の鍵 {@code owner}。{@link #partKey} の {@link PaintKeys#PART_NODE}）自身の箱なので、その要素の変形に矩形も付いていく
     * （{@link ClipRect#owner()}）。
     */
    static ClipRect intersectClip(ClipRect parent, BoxDecorations.Rect area, Corners r, long owner) {
        return intersectClip(null, parent, area, r, owner);
    }

    static ClipRect intersectClip(OpList elements, ClipRect parent, BoxDecorations.Rect area, Corners r, long owner) {
        float x0 = area.x(), y0 = area.y(), x1 = x0 + area.w(), y1 = y0 + area.h();
        float rx0 = 0f, rx1 = 0f, rx2 = 0f, rx3 = 0f, ry0 = 0f, ry1 = 0f, ry2 = 0f, ry3 = 0f;
        boolean ell = false;
        if (r != null) {
            rx0 = r.topLeft(); rx1 = r.topRight(); rx2 = r.bottomRight(); rx3 = r.bottomLeft();
            if (r.isElliptical()) {
                ell = true;
                ry0 = r.topLeftV(); ry1 = r.topRightV(); ry2 = r.bottomRightV(); ry3 = r.bottomLeftV();
            }
        }
        int ox = elements != null ? elements.originX : 0, oy = elements != null ? elements.originY : 0;
        float[] chainOwn = ell
                ? new float[]{x0 - ox, y0 - oy, x1 - ox, y1 - oy, rx0, rx1, rx2, rx3, ry0, ry1, ry2, ry3}
                : new float[]{x0 - ox, y0 - oy, x1 - ox, y1 - oy, rx0, rx1, rx2, rx3};
        return BoxDecorations.intersectClipRect(
                parent, x0, y0, x1, y1, rx0, rx1, rx2, rx3, ry0, ry1, ry2, ry3,
                ell, owner, ClipRect.appendChain(parent, chainOwn, owner));
    }
}
