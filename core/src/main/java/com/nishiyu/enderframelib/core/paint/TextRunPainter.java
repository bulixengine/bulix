package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.paint.scene.SceneRun;
import com.nishiyu.enderframelib.core.css.ColorParser;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.InheritedPaintStyle;
import com.nishiyu.enderframelib.core.css.InheritedStyle;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.TextOrientation;
import com.nishiyu.enderframelib.core.css.WritingModes;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.BlendMode;
import com.nishiyu.enderframelib.core.paint.model.ClipRect;
import com.nishiyu.enderframelib.core.paint.model.PaintKeys;
import com.nishiyu.enderframelib.core.paint.model.PaintParts;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.FilterOp;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.RenderMeta;
import com.nishiyu.enderframelib.core.paint.model.TextProps;

import java.util.ArrayList;
import java.util.List;

import static com.nishiyu.enderframelib.core.paint.PaintSupport.addLineElement;

/**
 * 文字の箱の行（語の断片・部品の中の行）を文字の項目にする（M2c ②。旧 {@code DisplayListBuilder} から取り出した）。{@code text-shadow}・
 * {@code ::first-line}・縦書きの正立の字を扱う。部品の ID の通し番号・ビューポート・マスク中の影の抑止は {@link BoxItemPainter} と共有する。
 */
final class TextRunPainter {
    private final BoxItemPainter owner;

    TextRunPainter(BoxItemPainter owner) {
        this.owner = owner;
    }

    /**
     * 文字 1 行（断片）を足す。{@code text-shadow} があれば、後ろに書いた影から先に（下に）、ずらした影色の文字を出してから本体を出す。
     * ぼかしのある影は、錨（NODE）に {@code blur} のレイヤーを載せ、その中に影の文字を置く（ぼかしの σ は半径の半分）。
     * 影はクリックを受けず、色のアニメーション・トランジションも受けない。{@code wm} は断片を置いた行の書字方向で、縦書きなら
     * {@link #addVerticalTextRuns} が字を縦に並べる（M8-2）。
     */
    private void addTextRun(OpList elements, SceneLayer box, com.nishiyu.enderframelib.core.css.ComputedStyle effStyle,
                            String id, float x, float y, float w, float h, String text, int color, int bgColor,
                            ItemProps events, RenderMeta meta, float baseline, float lineH, int transDur, AnimationSpec colorAnim,
                            List<BoxDecorations.Shadow> shadows, int run, int wm) {
        if (WritingModes.isVertical(wm) && effStyle != null) {
            addVerticalTextRuns(elements, box, effStyle, id, x, y, w, h, text, color, bgColor, events, meta, baseline, transDur,
                    colorAnim, shadows, wm);
            return;
        }
        emitTextRun(elements, box, effStyle, id, x, y, w, h, text, color, bgColor, events, meta, baseline, lineH, transDur, colorAnim,
                shadows, 0f, run);
    }

    /**
     * 縦書きの行の文字（物理の縦長の矩形 {@code (x, y, w, h)}。幅 {@code w} が行の太さ）を、寝かせる字の並び（ラテン文字など）と正立させる字
     * （かな・漢字・全角など。1 字ずつ）に分けて出す（M8-2。レイアウトは同じ規則で測った論理の座標で組み、出口が物理の矩形へ写した）。
     * 寝かせる字は自分の中心まわりに 90°（{@code sideways-lr} は -90°）回した横書きの矩形で出し、ベースラインは行の上（line-over。
     * 右、{@code sideways-lr} は左）から。正立させる字は回さず、行の太さの中央に置いて字の箱を縦の送りの中央に寄せる。字は行の左
     * （上。{@code sideways-lr} は下）から並べ、各片の送りは書体で測って矩形の長さに合うよう等倍して配る。
     */
    private void addVerticalTextRuns(OpList elements, SceneLayer box, com.nishiyu.enderframelib.core.css.ComputedStyle effStyle,
                                     String id, float x, float y, float w, float h, String text,
                                     int color, int bgColor, ItemProps events, RenderMeta meta, float baseline,
                                     int transDur, AnimationSpec colorAnim, List<BoxDecorations.Shadow> shadows, int wm) {
        TextOrientation o = WritingModes.usesUpright(wm, effStyle)
                ? WritingModes.orientationOf(effStyle) : TextOrientation.SIDEWAYS;
        List<String> runs = new ArrayList<>();
        List<Boolean> upright = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean curUpright = false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            boolean up = WritingModes.isUpright(o, cp);
            if (cur.length() > 0 && (up != curUpright || up)) {
                runs.add(cur.toString());
                upright.add(curUpright);
                cur.setLength(0);
            }
            curUpright = up;
            cur.appendCodePoint(cp);
        }
        if (cur.length() > 0) {
            runs.add(cur.toString());
            upright.add(curUpright);
        }
        com.nishiyu.enderframelib.core.text.model.FontFace face =
                PaintServices.fontResolver().resolve(effStyle.typed().inherited.fontFamily);
        com.nishiyu.enderframelib.core.text.model.FontStyle font = effStyle.facts().fontStyle;
        float[] adv = new float[runs.size()];
        float total = 0;
        for (int i = 0; i < adv.length; i++) {
            adv[i] = Math.max(0f, upright.get(i) ? face.verticalAdvance(runs.get(i), font) : face.advance(runs.get(i), font));
            total += adv[i];
        }
        float scale = total > 0 ? h / total : 1f;
        boolean fromBottom = WritingModes.lineLeftAtBottom(wm);
        float rot = fromBottom ? -90f : 90f;
        float ascent = face.ascent(font), descent = face.descent(font);
        float pos = 0;
        for (int i = 0; i < adv.length; i++) {
            float len = adv[i] * scale;
            float sy = fromBottom ? y + h - pos - len : y + pos;
            String seg = runs.get(i);
            if (upright.get(i)) {
                float hw = Math.max(0f, face.advance(seg, font));
                // ベースラインは書体の縦の原点（VORG・vmtx）。無ければ字の箱（ascent + descent）を送りの中央に寄せる
                float origin = face.verticalOrigin(seg, font);
                float base = Float.isNaN(origin) ? (len + ascent - descent) / 2f : origin * scale;
                // 正立させる字は縦書きの字形（vert。句読点・括弧の向き。vrt2 は欧文を横倒しの字形にするので掛けない〔HarfBuzz と同じ〕。M8-6 ③）で描く
                ItemProps upEvents = events.copy();
                TextProps curText = events.text() != null ? events.text() : TextProps.DEFAULT;
                upEvents.text(curText.withFeatures(com.nishiyu.enderframelib.core.text.model.FontFeatures.vertical(curText.features())));
                emitTextRun(elements, box, effStyle, id, x + (w - hw) / 2f, sy, hw, len, seg, color, bgColor, upEvents, meta,
                        base, len, transDur, colorAnim, shadows, 0f, -1);
            } else {
                float cx = x + w / 2f, cy = sy + len / 2f;
                emitTextRun(elements, box, effStyle, id, cx - len / 2f, cy - w / 2f, len, w, seg, color, bgColor, events, meta,
                        baseline, w, transDur, colorAnim, shadows, rot, -1);
            }
            pos += len;
        }
    }

    private void emitTextRun(OpList elements, SceneLayer box, com.nishiyu.enderframelib.core.css.ComputedStyle effStyle,
                             String id, float x, float y, float w, float h, String text, int color, int bgColor,
                             ItemProps events, RenderMeta meta, float baseline, float lineH, int transDur, AnimationSpec colorAnim,
                             List<BoxDecorations.Shadow> shadows, float rot, int run) {
        for (int i = shadows.size() - 1; i >= 0; i--) {
            BoxDecorations.Shadow sh = shadows.get(i);
            if ((sh.color() >>> 24) == 0) continue;
            ItemProps shadowEvents = events.copy();
            shadowEvents.pointerEventsNone();
            boolean blurred = sh.blur() > 0f;
            if (blurred) {
                int anchorPart = owner.fragIds.getAndIncrement();
                String anchorId = PaintParts.idOf(id, PaintParts.textShadowAnchor(anchorPart));
                long anchorKey = PaintSupport.partKey(box, PaintParts.textShadowAnchor(anchorPart));
                ItemProps anchorEvents = new ItemProps();
                String ownerId = events.parentId();
                if (ownerId != null) anchorEvents.parentId(ownerId);
                anchorEvents.pointerEventsNone();
                addLineElement(elements, ElementType.NODE, x, y, w, h, "", 0, 0, anchorEvents, 0, 1f, 0, 0, 1f, 1f, 0, 0,
                        AnimationSpec.NONE, meta, baseline, lineH, anchorKey, -1);
                int at = elements.lastEntry();
                shadowEvents.parentId(anchorId);
                int shadowPart = owner.fragIds.getAndIncrement();
                long shadowKey = PaintSupport.partKey(box, PaintParts.text(shadowPart));
                addLineElement(elements, ElementType.TEXT, x + sh.offsetX(), y + sh.offsetY(), w, h, text,
                        sh.color(), 0, shadowEvents, 0, 1f, 0, 0, 1f, 1f, rot, 0, AnimationSpec.NONE, meta, baseline, lineH, shadowKey, -1);
                LayerSpec spec = new LayerSpec(1f, List.of(FilterOp.blur(sh.blur() / 2f)), BlendMode.NORMAL, false);
                elements.withLayer(at, spec);
            } else {
                int shadowPart = owner.fragIds.getAndIncrement();
                long shadowKey = PaintSupport.partKey(box, PaintParts.text(shadowPart));
                addLineElement(elements, ElementType.TEXT, x + sh.offsetX(), y + sh.offsetY(), w, h, text,
                        sh.color(), 0, shadowEvents, 0, 1f, 0, 0, 1f, 1f, rot, 0, AnimationSpec.NONE, meta, baseline, lineH, shadowKey, -1);
            }
        }
        int mainPart = owner.fragIds.getAndIncrement();
        long mainKey = PaintSupport.partKey(box, PaintParts.text(mainPart));
        addLineElement(elements, ElementType.TEXT, x, y, w, h, text, color, bgColor, events, 0, 1f, 0, 0, 1f,
                1f, rot, transDur, colorAnim, meta, baseline, lineH, mainKey, run);
    }

    private ItemProps textPropsForStyle(com.nishiyu.enderframelib.core.css.ComputedStyle style, ItemProps partsEvents, int resolvedColor) {
        ItemProps props = partsEvents.copy();
        InheritedStyle inh = style.typed().inherited; InheritedPaintStyle paint = style.typed().inheritedPaint;
        if (inh.fontFamily != null) props.fontFamily(inh.fontFamily);
        float strokeWidth = com.nishiyu.enderframelib.core.css.LineWidth.textStrokePx(style.typed(), owner.rootW, owner.rootH);
        int strokeColor = 0;
        if (strokeWidth > 0f) {
            String colorValue = paint.webkitTextStrokeColor;
            strokeColor = colorValue == null || colorValue.isBlank() || "currentcolor".equalsIgnoreCase(colorValue.trim())
                    ? resolvedColor : ColorParser.parseColor(colorValue);
        } else {
            strokeWidth = 0f;
        }
        props.text(PaintSupport.fontProps(style).withRun(TextProps.decorationBits(com.nishiyu.enderframelib.core.css.TextDecorations.underline(style),
                com.nishiyu.enderframelib.core.css.TextDecorations.lineThrough(style)), false, strokeWidth, strokeColor));
        return props;
    }

    private List<BoxDecorations.Shadow> textShadowsForStyle(com.nishiyu.enderframelib.core.css.ComputedStyle style, int resolvedColor, ItemProps props) {
        InheritedStyle inh = style.typed().inherited; String shadowValue = style.typed().inheritedPaint.textShadow;
        if (shadowValue == null || shadowValue.isBlank() || "none".equalsIgnoreCase(shadowValue.trim())) return List.of();
        List<BoxDecorations.Shadow> list = owner.suppressTextShadow() ? List.of()
                : BoxDecorations.parseBoxShadows(shadowValue, resolvedColor, owner.rootW, owner.rootH, inh.fontSize, inh.rootFontSizePx)
                        .stream().filter(sh -> !sh.inset()).toList();
        if (list.isEmpty() && !owner.suppressTextShadow()) {
            TextProps cur = props.text() != null ? props.text() : TextProps.DEFAULT;
            props.text(cur.withRun(cur.decoration(), true, cur.strokeWidth(), cur.strokeArgb()));
        }
        return list;
    }

    private static RenderMeta textMeta(ClipRect clipRect, float fontHeight, float baseline, float lineHeight, float originX, float originY) {
        return new RenderMeta(clipRect, null, null, fontHeight, baseline, lineHeight, originX, originY, 1, false, null);
    }

    /**
     * 文字の箱 {@code box} の断片（{@link SceneRun}）を文字の項目にする。断片の座標は原点の節からなので、原点の節の左上 {@code (opX, opY)} を
     * 足す（層の記憶は 0。M3b-4a からその命令に {@link com.nishiyu.enderframelib.core.paint.scene.DrawOps#BASE_ORIGIN_PARENT} の印を付ける）。
     */
    void drawTextNodeElement(OpList elements, SceneLayer box, float opX, float opY, String id, int color, int bgColor,
                             ClipRect normalizedClip, float fontHVal, float ox, float oy, ItemProps partsEvents,
                             int transDur, AnimationSpec colorAnim) {
        com.nishiyu.enderframelib.core.paint.scene.DrawOps runs = elements.runsOf(box);
        if (runs.runCount() == 0) return;
        ItemProps baseTextEvents = null;
        List<BoxDecorations.Shadow> baseTextShadows = null;
        RenderMeta baseTextMeta = null; // 箱の文字で共有するメタ（行の値は命令ごと。M3b-4c-1b）
        long savedBase = elements.saveOrigin();
        if (!box.runsFromSelf()) elements.baseOriginParent(); // 断片は原点の節の座標（M3b-4a）。ブロックの文字の層は層自身から（M3b-5b）
        try {
            for (int ri = 0, rn = runs.runCount(); ri < rn; ri++) {
                String runText = runs.runText(ri);
                if (runText == null || runText.isBlank()) continue;
                float rx = runs.runX(ri), ry = runs.runY(ri), rw = runs.runW(ri), rh = runs.runH(ri), rb = runs.runBaseline(ri);
                com.nishiyu.enderframelib.core.css.ComputedStyle fl = runs.runFirstLine(ri);
                if (fl != null) {
                    InheritedStyle flInh = fl.typed().inherited;
                    int flColor = fl.typed().declaresColor() ? fl.typed().inheritedPaint.color : color;
                    float flFontH = Math.max(1.0f, flInh.fontSize);
                    ItemProps flEvents = textPropsForStyle(fl, partsEvents, flColor);
                    List<BoxDecorations.Shadow> flShadows = textShadowsForStyle(fl, flColor, flEvents);
                    RenderMeta flMeta = textMeta(normalizedClip, flFontH, 0f, 0f, ox, oy);
                    addTextRun(elements, box, fl, id, rx + opX, ry + opY, rw, rh, runText, flColor, bgColor,
                            flEvents, flMeta, rb, rh, transDur, AnimationSpec.NONE, flShadows, ri, runs.runWritingMode(ri));
                } else {
                    if (baseTextEvents == null) {
                        baseTextEvents = textPropsForStyle(box.style, partsEvents, color);
                        baseTextShadows = textShadowsForStyle(box.style, color, baseTextEvents);
                        baseTextMeta = textMeta(normalizedClip, fontHVal, 0f, 0f, ox, oy);
                    }
                    addTextRun(elements, box, box.style, id, rx + opX, ry + opY, rw, rh, runText, color, bgColor,
                            baseTextEvents, baseTextMeta, rb, rh, transDur, colorAnim, baseTextShadows, ri, runs.runWritingMode(ri));
                }
            }
        } finally {
            elements.restoreOrigin(savedBase);
        }
    }
}
