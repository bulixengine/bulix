package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssWords;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 層の並びのショートハンド {@code background}（CSS Backgrounds 3 §3.10）と {@code mask}（CSS Masking 1 §7.1）の展開（BX-325 ②で
 * {@link ShorthandExpanders} から分けた）。層の語がどの成分か（画像・位置 / 大きさ・繰り返し・添付・箱・合成・読み方・色）は、
 * 各ロングハンドの文法で決める。以前は成分ごとにキーワードの集合を写して持ち、{@code image-set()}・{@code cross-fade()}・
 * {@code light-dark()} の画像を色と読み、{@code mask} の合成と読み方の語を読めなかった。
 *
 * @param image       画像のロングハンド
 * @param position    位置
 * @param size        大きさ（位置の後の {@code /} の後）
 * @param repeat      繰り返し
 * @param attachment  添付（無ければ null）
 * @param origin      1 つ目の箱
 * @param clip        2 つ目の箱（箱が 1 つなら両方）
 * @param composite   合成（無ければ null）
 * @param mode        読み方（無ければ null）
 * @param color       最後の層の色（無ければ null）
 * @param initialOrigin 箱を書かなかった層の 1 つ目の箱
 */
record LayerShorthands(String image, String position, String size, String repeat, String attachment, String origin, String clip,
                       String composite, String mode, String color, String initialOrigin) {

    static final LayerShorthands BACKGROUND = new LayerShorthands("background-image", "background-position", "background-size",
            "background-repeat", "background-attachment", "background-origin", "background-clip", null, null, "background-color",
            "padding-box");
    static final LayerShorthands MASK = new LayerShorthands("mask-image", "mask-position", "mask-size", "mask-repeat", null,
            "mask-origin", "mask-clip", "mask-composite", "mask-mode", null, "border-box");

    private static final ParsedValue NONE = ShorthandExpanders.NONE, AUTO = ShorthandExpanders.AUTO,
            ORIGIN = ParsedValue.constant("0% 0%"), REPEAT = ParsedValue.constant("repeat"), SCROLL = ParsedValue.constant("scroll"),
            ADD = ParsedValue.constant("add"), MATCH_SOURCE = ParsedValue.constant("match-source"), BORDER_BOX = ParsedValue.constant("border-box"),
            PADDING_BOX = ParsedValue.constant("padding-box"), TRANSPARENT = ParsedValue.constant("transparent");

    /** 値 {@code value} を展開した表（ロングハンドごとに層の値をカンマで並べる）。読めなければ空。 */
    Map<String, ParsedValue> expand(ParsedValue value) {
        List<List<ComponentValue>> layers = CssWords.layers(value);
        List<ParsedValue> images = new ArrayList<>(), positions = new ArrayList<>(), sizes = new ArrayList<>(), repeats = new ArrayList<>(),
                attachments = new ArrayList<>(), origins = new ArrayList<>(), clips = new ArrayList<>(), composites = new ArrayList<>(),
                modes = new ArrayList<>();
        ParsedValue finalColor = TRANSPARENT;
        for (int li = 0; li < layers.size(); li++) {
            Layer l = layer(CssWords.wordsWithSlash(CssSyntax.trim(layers.get(li))), li == layers.size() - 1);
            if (l == null) return Map.of();
            images.add(l.image != null ? l.image : NONE);
            positions.add(l.position != null ? l.position : ORIGIN);
            sizes.add(l.size != null ? l.size : AUTO);
            repeats.add(l.repeat != null ? l.repeat : REPEAT);
            attachments.add(l.attachment != null ? l.attachment : SCROLL);
            ParsedValue[] box = boxes(l.boxes);
            if (box == null) return Map.of();
            origins.add(box[0]);
            clips.add(box[1]);
            composites.add(l.composite != null ? l.composite : ADD);
            modes.add(l.mode != null ? l.mode : MATCH_SOURCE);
            if (l.color != null) finalColor = l.color;
        }
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        if (color != null) out.put(color, finalColor);
        out.put(image, CssWords.joinLayers(images));
        out.put(position, CssWords.joinLayers(positions));
        out.put(size, CssWords.joinLayers(sizes));
        out.put(repeat, CssWords.joinLayers(repeats));
        if (attachment != null) out.put(attachment, CssWords.joinLayers(attachments));
        out.put(origin, CssWords.joinLayers(origins));
        out.put(clip, CssWords.joinLayers(clips));
        if (composite != null) out.put(composite, CssWords.joinLayers(composites));
        if (mode != null) out.put(mode, CssWords.joinLayers(modes));
        return out;
    }

    /** 箱を書かなかった層の 1 つ目の箱。 */
    private ParsedValue initialOriginValue() {
        return initialOrigin.equals("padding-box") ? PADDING_BOX : BORDER_BOX;
    }

    /**
     * 層の箱の語（0〜2 個）を {@code [origin, clip]} へ。1 つなら 1 つ目の箱に合えば両方、clip だけの語（{@code text}・{@code border-area}・
     * {@code no-clip}）なら clip だけ。2 つなら 1 つ目の箱に合う方が origin（clip だけの語はどちらの順でも clip）。読めなければ null。
     */
    private ParsedValue[] boxes(List<List<ComponentValue>> b) {
        if (b.isEmpty()) return new ParsedValue[]{initialOriginValue(), BORDER_BOX};
        List<ComponentValue> a = b.getFirst();
        if (b.size() == 1) {
            return new ParsedValue[]{ShorthandWords.fits(origin, a) ? CssWords.value(a) : initialOriginValue(), CssWords.value(a)};
        }
        List<ComponentValue> c = b.get(1);
        if (ShorthandWords.fits(origin, a) && ShorthandWords.fits(clip, c)) return new ParsedValue[]{CssWords.value(a), CssWords.value(c)};
        if (ShorthandWords.fits(origin, c) && !ShorthandWords.fits(origin, a) && ShorthandWords.fits(clip, a)) {
            return new ParsedValue[]{CssWords.value(c), CssWords.value(a)};
        }
        return null;
    }

    /** 1 つの層の成分。 */
    private static final class Layer {
        ParsedValue image, position, size, repeat, attachment, composite, mode, color;
        final List<List<ComponentValue>> boxes = new ArrayList<>(2);
    }

    /** 1 つの層の語 {@code w}（{@code /} は語）を成分へ。{@code last} は最後の層（色を書ける）。読めなければ null。 */
    private Layer layer(List<List<ComponentValue>> w, boolean last) {
        if (w.isEmpty()) return null;
        Layer l = new Layer();
        int i = 0, n = w.size();
        while (i < n) {
            List<ComponentValue> word = w.get(i);
            int end;
            if (CssWords.isDelim(word, '/')) {
                return null; // 大きさは位置の直後だけ
            } else if (l.image == null && (CssWords.isIdent(word, "none") || ShorthandWords.fits(image, word))) {
                l.image = CssWords.value(word);
                i++;
            } else if (l.position == null && (end = ShorthandExpanders.longest(position, w, i, 4)) > i) {
                l.position = CssWords.value(w, i, end);
                i = end;
                if (i < n && CssWords.isDelim(w.get(i), '/')) {
                    int sizeEnd = ShorthandExpanders.longest(size, w, i + 1, 2);
                    if (sizeEnd == i + 1) return null;
                    l.size = CssWords.value(w, i + 1, sizeEnd);
                    i = sizeEnd;
                }
            } else if (l.repeat == null && (end = ShorthandExpanders.longest(repeat, w, i, 2)) > i) {
                l.repeat = CssWords.value(w, i, end);
                i = end;
            } else if (attachment != null && l.attachment == null && ShorthandWords.fits(attachment, word)) {
                l.attachment = CssWords.value(word);
                i++;
            } else if (l.boxes.size() < 2 && (ShorthandWords.fits(clip, word) || ShorthandWords.fits(origin, word))) {
                l.boxes.add(word);
                i++;
            } else if (composite != null && l.composite == null && ShorthandWords.fits(composite, word)) {
                l.composite = CssWords.value(word);
                i++;
            } else if (mode != null && l.mode == null && ShorthandWords.fits(mode, word)) {
                l.mode = CssWords.value(word);
                i++;
            } else if (color != null && last && l.color == null && ShorthandWords.fits(color, word)) {
                l.color = CssWords.value(word);
                i++;
            } else {
                return null;
            }
        }
        return l;
    }
}
