package io.github.bulixengine.common.input;

import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.core.paint.scene.DrawOps;
import io.github.bulixengine.core.paint.scene.SceneLocation;
import io.github.bulixengine.core.paint.scene.SceneQuery;
import io.github.bulixengine.core.text.font.OutlineFontFace;
import io.github.bulixengine.core.text.font.SystemFonts;
import io.github.bulixengine.core.text.model.FontFace;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.core.text.model.FontStyle;


/**
 * テキスト欄（{@code <input>} / {@code <textarea>}）の編集の見た目（選択範囲・キャレット・IME の未確定文字）を重ね描きの命令（{@link OverlayOps}）として作り、
 * 点からキャレットの位置を求める。
 *
 * <p>欄の文字はコアの描画（{@code TextRaster}）が、欄の項目の左上から {@link #PAD} だけ内側に、{@link #face} の書体で描く。
 * ここも同じ書体・同じ原点で位置を決めるので、描いた文字とキャレットがずれない。スタンドアロンのビュー（{@code StandaloneHost}）と
 * Minecraft の MOD の画面が、この同じ計算を使う（M3a で MOD の旧レンダラの欄の描き方を撤去した）。
 */
public final class TextFieldOverlay {

    /** 欄の文字の原点（欄の項目の左上からの内側の余白。CSS px）。 */
    public static final float PAD = 4f;
    private static final int SELECTION = 0x663B82F6;

    private TextFieldOverlay() {}

    /** シーン上のテキスト欄を描く書体。輪郭の書体が無ければ null。 */
    public static OutlineFontFace face(FontResolver fonts, SceneLocation loc) {
        var inh = loc != null && loc.style() != null ? loc.style().typed().inherited : null;
        String family = inh != null ? inh.fontFamily : null;
        String lang = inh != null ? inh.language : null;
        return face(fonts, family, lang);
    }

    /** 書体の並び {@code family}・言語 {@code lang} の輪郭の書体（無ければ null）。 */
    static OutlineFontFace face(FontResolver fonts, String family, String lang) {
        FontFace f = fonts != null ? fonts.resolve(family, lang) : null;
        if (f instanceof OutlineFontFace o) return o;
        f = SystemFonts.system().resolve(family, lang);
        return f instanceof OutlineFontFace o ? o : null;
    }

    /** シーン上のテキスト欄の文字字形。 */
    public static FontStyle style(SceneLocation loc) {
        if (loc == null || loc.style() == null) {
            return new FontStyle(12f, false, false, 0f, 400, true);
        }
        return loc.style().typed().facts.fontStyle;
    }

    private static float lineHeight(SceneLocation loc, FontStyle style) {
        return loc.lineHeightPx() > 0f ? loc.lineHeightPx() : style.fontSizePx() * 1.2f;
    }

    /**
     * 欄の最初の行の字の上端（文書の座標）: 描いた文字と同じく、レイアウトが記録したベースライン（{@link SceneLocation#textBaseline}。M8-8 ⑤）
     * から ascent だけ上。記録が無ければ（縦書きの流れの部品）内側の上端（描画も字の上端を項目の上端に置く）。
     */
    private static float glyphTop(SceneLocation loc, OutlineFontFace face, FontStyle style) {
        float base = loc.textBaseline();
        return Float.isNaN(base) ? loc.y() + loc.bT() : loc.y() + base - face.ascent(style);
    }

    /** 点（文書の座標）の下の文字の位置（{@code text} の添字）。 */
    public static int caretAt(SceneLocation loc, OutlineFontFace face, String text, boolean multiline, double px, double py) {
        FontStyle st = style(loc);
        return caretAtRect(st, loc.x() + loc.bL(), glyphTop(loc, face, st), lineHeight(loc, st), face, text, multiline, px, py);
    }

    private static int caretAtRect(FontStyle style, float rx, float top, float lineH,
                                   OutlineFontFace face, String text, boolean multiline, double px, double py) {
        if (!multiline) return OutlineFontFace.nearestBoundary(text, face.positions(text, style), px - (rx + PAD));
        String[] lines = text.split("\n", -1);
        int row = Math.max(0, Math.min(lines.length - 1, (int) Math.floor((py - top) / lineH)));
        int offset = 0;
        for (int i = 0; i < row; i++) offset += lines[i].length() + 1;
        return offset + OutlineFontFace.nearestBoundary(lines[row], face.positions(lines[row], style), px - (rx + PAD));
    }

    /** 選択も未確定文字も無い、キャレットだけの見た目（ホストが自分の編集の状態から作るとき。詰めた重ね描きの命令）。 */
    public static DrawOps caret(String key, SceneLocation loc, OutlineFontFace face, String text, boolean multiline, int caret) {
        OverlayOps out = new OverlayOps();
        build(out, key, loc, face, text, multiline, new TextEditing.State(Math.max(0, Math.min(text.length(), caret))));
        return out.build();
    }

    /**
     * 選択範囲（行ごとの矩形）・キャレット・IME の未確定文字を重ね描き {@code out} へ足す（M3b-4.30b。以前は値の項目の列を返した）。
     * {@code key} は項目の ID の頭（欄の要素の ID）。
     *
     * @param loc       欄の要素の位置（画面の上の位置）
     * @param text      欄の今の値
     * @param multiline textarea なら true
     * @param st        キャレット・選択・未確定文字
     */
    public static void build(OverlayOps out, String key, SceneLocation loc, OutlineFontFace face, String text, boolean multiline,
                             TextEditing.State st) {
        build(out, key, loc, face, text, multiline, st, true);
    }

    /** {@code showCaret} が false ならキャレットだけ描かない（点滅の消灯時）。 */
    public static void build(OverlayOps out, String key, SceneLocation loc, OutlineFontFace face, String text, boolean multiline,
                             TextEditing.State st, boolean showCaret) {
        FontStyle style = style(loc);
        float rx = loc.x() + loc.bL(), ry = loc.y() + loc.bT();
        float rw = Math.max(0f, loc.w() - loc.bL() - loc.bR());
        float rh = Math.max(0f, loc.h() - loc.bT() - loc.bB());
        Style css = loc.style() != null ? loc.style().typed() : null;
        int color = css != null ? css.inheritedPaint.color : 0xFF000000;
        int bgColor = css != null ? css.backgroundColor() : 0;
        String fontFamily = css != null ? css.inherited.fontFamily : null;
        io.github.bulixengine.core.paint.model.TextProps textProps = css != null
                ? io.github.bulixengine.core.paint.model.TextProps.font(style.weight(), style.italic(), style.letterSpacingPx(),
                        style.features(), style.stretch(), css.inherited.language)
                : null;
        float lineH = multiline ? lineHeight(loc, style) : rh;
        buildRect(out, key, style, rx, ry, rw, rh, glyphTop(loc, face, style), lineH, color, bgColor, face, text, multiline, st, showCaret,
                fontFamily, textProps);
    }

    /** {@code top0} は最初の行の字の上端（{@link #glyphTop}）。行は行の高さずつ下。 */
    private static void buildRect(OverlayOps out, String key, FontStyle style, float rx, float ry, float rw, float rh, float top0, float lineH,
                                  int fgColor, int bgColor, OutlineFontFace face, String text, boolean multiline, TextEditing.State st,
                                  boolean showCaret, String fontFamily, io.github.bulixengine.core.paint.model.TextProps textProps) {
        float glyphH = face.ascent(style) + face.descent(style);
        float left = rx + PAD, right = rx + rw - PAD;
        int caretColor = (fgColor >>> 24) == 0 ? 0xFF000000 : (fgColor | 0xFF000000);
        String[] lines = multiline ? text.split("\n", -1) : new String[]{text};
        int offset = 0;
        for (int row = 0; row < lines.length; row++) {
            String line = lines[row];
            float top = top0 + row * lineH;
            if (top > ry + rh) break;
            float[] pos = face.positions(line, style);
            if (st.hasSelection() && st.start() <= offset + line.length() && st.end() >= offset) {
                int lo = Math.max(0, st.start() - offset), hi = Math.min(line.length(), st.end() - offset);
                float x0 = Math.min(right, left + pos[lo]);
                float x1 = Math.min(right, left + pos[hi]);
                // 行をまたぐ選択は、行末の改行も塗る
                if (st.end() > offset + line.length() && row < lines.length - 1) x1 = Math.min(right, x1 + 4f);
                if (x1 > x0) rect(out, key, "_sel" + row, x0, top, x1 - x0, glyphH, SELECTION);
            }
            if (st.caret() >= offset && st.caret() <= offset + line.length()) {
                int rel = st.caret() - offset;
                float caretX = Math.min(right, left + pos[rel]);
                if (st.isComposing() && st.compositionText != null && !st.compositionText.isEmpty()) {
                    caretX = composition(out, key, fgColor, bgColor, st, line, rel, caretX, top, glyphH, right, style, face, lineH,
                            fontFamily, textProps);
                }
                if (showCaret) rect(out, key, "_caret", caretX, top, 1f, glyphH, caretColor);
            }
            offset += line.length() + 1;
        }
    }

    /** IME の未確定文字を、キャレットの位置に重ねて描く項目。未確定文字の中のキャレットの x を返す。 */
    private static float composition(OverlayOps out, String key, int fgColor, int bgColor,
                                     TextEditing.State st, String line, int rel,
                                     float x0, float top, float glyphH, float right, FontStyle style, OutlineFontFace face, float lineH,
                                     String fontFamily, io.github.bulixengine.core.paint.model.TextProps textProps) {
        float[] pre = face.positions(st.compositionText, style);
        float preW = pre.length > 0 ? pre[pre.length - 1] : 0f;
        float x1 = Math.min(right, x0 + preW);
        int bg = (bgColor >>> 24) == 0 ? 0xFFFFFFFF : bgColor;
        if (x0 < right) rect(out, key, "_ime_clr", x0, top - 2f, right - x0, glyphH + 4f, bg);
        if (x1 > x0) {
            rect(out, key, "_ime_bg", x0, top, x1 - x0, glyphH, 0x333B82F6);
            rect(out, key, "_ime_ul", x0, top + glyphH - 1f, x1 - x0, 2f, 0xFF3B82F6);
            text(out, key, "_ime_txt", x0, top, x1 - x0, glyphH, st.compositionText, fgColor, style.fontSizePx(), lineH, fontFamily, textProps);
        }
        if (rel < line.length() && x1 < right) {
            text(out, key, "_ime_rem", x1, top, right - x1, glyphH, line.substring(rel), fgColor, style.fontSizePx(), lineH, fontFamily, textProps);
        }
        int cur = Math.max(0, Math.min(st.compositionText.length(), st.compositionCursor));
        return Math.min(right, x0 + (cur < pre.length ? pre[cur] : preW));
    }

    private static void text(OverlayOps out, String key, String part, float x, float y, float w, float h, String text, int fgColor,
                             float fontPx, float lineH, String fontFamily, io.github.bulixengine.core.paint.model.TextProps textProps) {
        int left = Math.round(x), top = Math.round(y);
        int color = (fgColor >>> 24) == 0 ? 0xFF000000 : (fgColor | 0xFF000000);
        out.text(key + part, left, top, Math.max(1, Math.round(x + w) - left), Math.max(1, Math.round(y + h) - top), text, color,
                fontPx, lineH, fontFamily, textProps);
    }

    private static void rect(OverlayOps out, String key, String part, float x, float y, float w, float h, int argb) {
        int left = Math.round(x), top = Math.round(y);
        out.rect(key + part, left, top, Math.max(1, Math.round(x + w) - left), Math.max(1, Math.round(y + h) - top), argb);
    }
}
