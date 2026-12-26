package io.github.bulixengine.core.paint;

import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.paint.scene.SceneLayer;
import io.github.bulixengine.core.paint.scene.DrawOps;
import io.github.bulixengine.core.paint.scene.SceneChildren;
import io.github.bulixengine.core.paint.scene.SceneChunk;
import io.github.bulixengine.core.box.Display;
import io.github.bulixengine.core.css.model.AnimationSpec;
import io.github.bulixengine.core.css.ComputedStyle;
import io.github.bulixengine.core.css.CssLength;
import io.github.bulixengine.core.css.InheritedStyle;
import io.github.bulixengine.core.css.model.CssKeywords;
import io.github.bulixengine.core.css.model.AnimationSpec;
import io.github.bulixengine.core.paint.model.ClipRect;
import io.github.bulixengine.core.paint.model.Corners;
import io.github.bulixengine.core.paint.model.ElementType;
import io.github.bulixengine.core.paint.model.ImageFitMode;
import io.github.bulixengine.core.paint.model.PaintKeys;
import io.github.bulixengine.core.paint.model.PaintParts;

import io.github.bulixengine.core.paint.model.*;
import io.github.bulixengine.core.css.model.TextAlign;
import io.github.bulixengine.core.css.model.Visibility;

/** {@code DisplayListBuilder} の部品群が共通で使う、状態を持たない道具（要素の追加・クリップ・属性の読み取りなど）。 */
final class PaintSupport {
    /**
     * {@code visibility: hidden / collapse}。箱自身は描かずヒットテストにも出さないが、場所は取り、子孫は自分の値で描く。
     *
     * LIMITATION(制約): 表の行・列の {@code collapse} も hidden と同じで、場所を詰めない。README の "Not supported" に対応。
     */
    static boolean isInvisible(SceneLayer box) {
        return box.style.typed().inherited.visibility != Visibility.VISIBLE;
    }

    /** 中身ごと 1 つの単位として描くインラインレベルの箱（inline-block / inline-flex など。インラインの流れでないもの）。 */
    static boolean atomicInline(SceneLayer box) {
        Display d = box.display;
        return d != null && d.isInlineLevel() && d.inner() != Display.Inner.FLOW;
    }

    /**
     * 自分の錨（節）を出す箱か: 節を出す箱（{@link SceneLayer#hasNode}。自分を描く箱と、大きさ 0 でも子孫へ効果・変形を渡す箱）のうち、根・文字の節でないもの。子の座標の原点と親の錨はこの箱になる
     * （錨を出さない箱は、親の錨と座標の原点を素通しにする）。
     */
    static boolean hasOwnNode(SceneLayer b) {
        return b != null && b.hasNode() && (b.box != null || b.node != null)
                && b.def.role() != ElementRole.DOCUMENT && b.def.role() != ElementRole.TEXT;
    }

    /**
     * 背景をキャンバスに譲る要素（背景を持つ html、無ければ背景を持つ body。CSS Backgrounds 3 §2.11.2）。根 {@code root} の層から探す。無ければ
     * null。背景を持つかは算出値で決め（{@code html} の {@code background: transparent} は持たない。以前は宣言の有無で決め、body の背景が
     * 伝わらなかった。M9-3B の 5）、html か body に {@code contain} があれば body からは譲らない（CSS Contain 2 §3）。
     */
    static SceneLayer canvasBackgroundSource(SceneLayer root) {
        SceneLayer html = childWithRole(root, ElementRole.HTML);
        if (html != null && hasBackground(html)) return html;
        SceneLayer body = childWithRole(html != null ? html : root, ElementRole.BODY);
        if (body == null || !hasBackground(body) || body.style.typed().facts.containment != 0) return null;
        return html != null && html.style.typed().facts.containment != 0 ? null : body;
    }

    /** 根の要素（文書の根 {@code root} の子の html。無ければ null）。キャンバスの背景の画像の大きさと位置の基準（CSS Backgrounds 3 §2.11.1）。 */
    static SceneLayer rootElement(SceneLayer root) {
        return childWithRole(root, ElementRole.HTML);
    }

    /** キャンバスに描く背景の画像の層があるか（{@link #canvasBackgroundSource} の要素の {@code background-image}）。 */
    static boolean hasCanvasImages(SceneLayer source) {
        return source != null && !io.github.bulixengine.core.css.ImageLayers.isNone(source.style.typed().visual.backgroundImage);
    }

    /**
     * 前と今のフレームでキャンバスの背景の画像が同じ所に同じに描かれるか: 基準の根の要素の箱（位置・大きさ・枠・余白）と、背景を譲った要素の
     * 画像の固有の大きさ（取得が済んだ画像）が同じ（M9-3B ②。画像はキャンバスの全面に敷くので、根の箱だけを描き直しても足りない）。
     */
    static boolean sameCanvasImages(SceneLayer prevRoot, SceneLayer curRoot, SceneLayer prevSource, SceneLayer curSource) {
        if (!hasCanvasImages(curSource)) return true;
        if ((prevRoot == null) != (curRoot == null)) return false;
        if (curRoot != null && curRoot.effects != null) return false; // 根のグループの中に全面で描く（根の箱だけの描き直しでは足りない）
        if (prevRoot != null && prevRoot != curRoot && !(prevRoot.x == curRoot.x && prevRoot.y == curRoot.y && prevRoot.w == curRoot.w
                && prevRoot.h == curRoot.h && prevRoot.bT == curRoot.bT && prevRoot.bR == curRoot.bR && prevRoot.bB == curRoot.bB
                && prevRoot.bL == curRoot.bL && prevRoot.pT == curRoot.pT && prevRoot.pR == curRoot.pR && prevRoot.pB == curRoot.pB
                && prevRoot.pL == curRoot.pL)) return false;
        var a = prevSource.box != null ? prevSource.box.extras.images() : null;
        var b = curSource.box != null ? curSource.box.extras.images() : null;
        return java.util.Objects.equals(a, b);
    }

    private static SceneLayer childWithRole(SceneLayer parent, ElementRole role) {
        for (SceneChunk c : parent.children.chunks) {
            for (SceneLayer child : c.layers) {
                if (child.def.role() == role) return child;
            }
        }
        return null;
    }

    private static boolean hasBackground(SceneLayer box) {
        io.github.bulixengine.core.css.VisualStyle v = box.style.typed().visual;
        return (box.style.typed().backgroundColor() >>> 24) != 0 || !io.github.bulixengine.core.css.ImageLayers.isNone(v.backgroundImage);
    }

    /**
     * 描画される {@code <legend>}（fieldset の子の層。{@code display: none} なら null）と、fieldset の左上からの位置
     * （{@code out = {x, y}}。fieldset は原点の箱なので、子の座標はチャンクの位置と子の位置の和）。
     */
    static SceneLayer renderedLegend(SceneLayer fieldset, float[] out) {
        SceneChildren sc = fieldset.children;
        for (int k = 0; k < sc.chunks.length; k++) {
            for (SceneLayer c : sc.chunks[k].layers) {
                if (!sc.isRenderedLegend(c)) continue;
                if (c.display != null && c.display.isNone()) return null;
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
     * 描画要素を 1 つ命令として足す（M3b-4a）。座標は今の原点（{@link OpList#originX}）からの float のまま持ち、整数に丸めるのは
     * 組み立て（{@link ItemComposer}）の 1 箇所だけ（軸 3）。丸めは幅と高さを個別にせず左右（上下）の辺を丸めて差を取る
     * （隣り合う箱の辺が同じ整数に落ち、端数の幅が並んでも隙間や重なりが出ない）。命令の同一性は鍵 {@code key} だけで、描画 ID の文字列は
     * 渡さない（M3b-4.30e。ID は読む側が持ち主の節の鍵と鍵の部品の番号から組む。鍵は {@link #partKey}）。
     */
    static void addElement(OpList elements, ElementType type, ImageFitMode fitMode,
                            float x, float y, float w, float h, String text,
                            int color, int bgColor, ItemProps events, int radius, float opacity,
                            float tx, float ty, float sx, float sy, float rot, int trans, AnimationSpec animDef,
                            RenderMeta meta, long key) {
        add(elements, type, fitMode, x, y, w, h, text, color, bgColor, events, radius, opacity, tx, ty, sx, sy, rot,
                trans, animDef, meta, key, false, 0f, 0f, -1);
    }

    static void addElement(OpList elements, ElementType type,
                            float x, float y, float w, float h, String text,
                            int color, int bgColor, ItemProps events, int radius, float opacity,
                            float tx, float ty, float sx, float sy, float rot, int trans, AnimationSpec animDef,
                            RenderMeta meta, long key) {
        addElement(elements, type, ImageFitMode.FILL, x, y, w, h, text, color, bgColor, events, radius, opacity, tx, ty, sx, sy, rot, trans, animDef, meta, key);
    }

    /**
     * 文字の命令を足す（M3b-4c-1b）。{@code textMeta} は箱で共有する文字のメタ（行の値は 0）で、行ごとのベースライン {@code baseline}・
     * 行の高さ {@code lineHeight} は命令の語に持つ（組み立てた項目のメタは、行ごとにメタを作っていた以前と同じ値）。{@code run} は命令を
     * 作った層の断片の番号（無ければ -1）で、座標・中身・行の値が断片と同じなら命令は断片を指すだけになる。
     */
    static void addLineElement(OpList elements, ElementType type,
                               float x, float y, float w, float h, String text,
                               int color, int bgColor, ItemProps events, int radius, float opacity,
                               float tx, float ty, float sx, float sy, float rot, int trans, AnimationSpec animDef,
                               RenderMeta textMeta, float baseline, float lineHeight, long key, int run) {
        add(elements, type, ImageFitMode.FILL, x, y, w, h, text, color, bgColor, events, radius, opacity, tx, ty, sx, sy,
                rot, trans, animDef, textMeta, key, true, baseline, lineHeight, run);
    }

    private static void add(OpList elements, ElementType type, ImageFitMode fitMode,
                            float x, float y, float w, float h, String text,
                            int color, int bgColor, ItemProps events, int radius, float opacity,
                            float tx, float ty, float sx, float sy, float rot, int trans, AnimationSpec animDef,
                            RenderMeta meta, long key, boolean line, float baseline, float lineHeight, int run) {
        int ox = elements.originX, oy = elements.originY;
        if (ox != 0 || oy != 0) {
            x -= ox;
            y -= oy;
        }
        // 付帯情報は部品の値を命令のメタの語へ直接書く（M3b-4.30d。以前は付帯情報のオブジェクトをメタに載せ直していた）
        io.github.bulixengine.core.paint.scene.DrawOpsBuilder.Hints hints = elements.hints;
        events.writeHints(hints);
        if (ox != 0 || oy != 0) hints.shift(-ox, -oy, !events.isShaderGradientLocal());
        int flags = elements.flags();
        if (animDef == OpList.TEXT_COLOR_ANIM_FROM_ANCESTORS) {
            animDef = AnimationSpec.NONE;
            flags |= DrawOps.INHERIT_TEXT_COLOR_ANIM;
        }
        elements.add(type, flags, fitMode, key, x, y, w, h, text, color, bgColor, events.content(), radius, opacity,
                tx, ty, sx, sy, rot, trans, animDef, meta, line, baseline, lineHeight, run);
    }

    static String resolveLiveInputValue(String nodeId, String attrValue) {
        return attrValue != null ? attrValue : "";
    }

    static int growRadius(int radius, float grow) {
        return radius <= 0 ? 0 : Math.max(0, Math.round(radius + grow));
    }

    /** 箱 {@code box} の節の部品 {@code part} の項目の鍵（文書の外の木の節は ID を綴った文字列の鍵。M3b-4.30e）。節も鍵も無ければ 0。 */
    static long partKey(SceneLayer box, int part) {
        if (box == null) return 0L;
        int handle = box.paintHandle();
        if (handle > 0) return PaintKeys.keyOf(handle, part);
        String key = box.key(); // 文書の外の木の節・生成した箱（疑似要素・マーカー）は鍵の文字列から
        return key.isEmpty() ? 0L : PaintParts.keyOf(0, key, part);
    }

    private static final Object FONT_ATTRS_KEY = new Object();

    /**
     * 描画側が測定と同じ書体・字の位置を引けるように、書体の照合と字の送りに効く指定を載せる
     * （太さ・斜体・カーニング・字間）。算出スタイルだけで決まるため、不変マップをスタイルへメモ化する。
     */
    static TextProps fontProps(io.github.bulixengine.core.css.ComputedStyle style) {
        return style.paintMemoSelf(FONT_ATTRS_KEY, PaintSupport::computeFontProps);
    }

    private static TextProps computeFontProps(ComputedStyle style) {
        InheritedStyle inh = style.typed().inherited;
        // 成形の機能（合字・font-feature-settings・font-kerning: none は kern=0。M8-6 ③）
        String features = inh.fontStyleSpec.features();
        // 長さの解決は要素ごとには重いので、指定があるときだけ（初期値は normal = 0）
        float letterSpacing = 0f;
        if (CssLength.isDeclared(inh.letterSpacing)) {
            // % は自分の font-size が基準（CSS Text 4 §8.1。% のまま継承し、要素ごとに解く）
            letterSpacing = CssLength.resolve(inh.letterSpacing, inh.exprs, inh.fontSize, inh.fontSize, inh.rootFontSizePx, 0, 0);
        }
        float stretch = io.github.bulixengine.core.text.model.FontStyle.stretchPercent(inh.fontStretch);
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
                ell, owner, ClipRect.appendChain(parent, chainOwn, owner, ox, oy));
    }
}
