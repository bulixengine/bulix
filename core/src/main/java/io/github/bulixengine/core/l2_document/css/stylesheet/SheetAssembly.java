package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser.MediaEnvironment;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;
import io.github.bulixengine.core.l1_base.text.font.FontFaceRules;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.Condition;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 1 枚ずつ解析した CSS（{@link ParsedSheet}）を並びの順に重ねて、文書のシート（{@link StyleSheet}）を組む（BX-409）。並びの全体で決まる物はここで決める:
 * {@code @layer} の順・同じ名前の規則（後の物が勝つ）・{@code @import} で読む CSS の場所・今の環境で掛かる規則。規則は写しを置くので、組んだ
 * シートを変えても、解析した CSS とほかのシートは変わらない。
 */
public final class SheetAssembly {

    /** {@code @import} の入れ子の上限（名前を作り続けるホストで止まらないように。同じ名前の輪は、名前で止める）。 */
    private static final int MAX_IMPORT_DEPTH = 16;

    private final MediaEnvironment env;
    private final @Nullable Function<String, String> files;
    private final StyleSheet out = new StyleSheet();
    private final List<StyleRule> rules = new ArrayList<>();
    private final List<String> fontFaces = new ArrayList<>(0);
    /** 読んでいる途中の CSS の名前（外側から）。 */
    private final List<String> reading = new ArrayList<>(4);

    /**
     * @param files 頁から見た名前の CSS の字句を読む口（{@code @import}。組むたびに読む。中身が変わり得る）。null なら {@code @import} は読まない
     */
    public SheetAssembly(MediaEnvironment env, @Nullable Function<String, String> files) {
        this.env = env;
        this.files = files;
    }

    /** 幅 {@code width} の画面の、外の CSS を読まない組み立て（画像の SVG の {@code <style>}）。 */
    public static SheetAssembly inline(int width) {
        return new SheetAssembly(MediaEnvironment.of(width, 0), null);
    }

    /** 並びの次の、名前の無い作者の CSS の字句 {@code css} を解析して重ねる（{@code media} と {@code index} は {@link #add} と同じ）。 */
    public SheetAssembly author(String css, @Nullable String media, int index) {
        return add(CssParser.sheet(css, null, CascadeOrigin.AUTHOR), media, index);
    }

    /**
     * 並びの次の CSS を重ねる。
     *
     * @param media 持ち主の {@code media} 属性（無ければ null）
     * @param index 文書の CSS の並びの何枚目か。UA と利用者の層（文書の並びに無い）は負の数
     */
    public SheetAssembly add(ParsedSheet sheet, @Nullable String media, int index) {
        List<Condition<MediaEnvironment>> conditions = media == null || media.isBlank() ? List.of() : List.of(AtRuleProcessor.mediaQuery(media));
        place(sheet, List.of(), conditions, index);
        return this;
    }

    private void place(ParsedSheet sheet, List<String> layer, List<Condition<MediaEnvironment>> media, int index) {
        if (reading.size() > MAX_IMPORT_DEPTH || sheet.name != null && reading.contains(sheet.name)) return;
        reading.add(sheet.name);
        int anonymous = out.layers.reserveAnonymous(sheet.layers);
        Layers in = layer.isEmpty() && anonymous == 0 ? null : new Layers(layer, anonymous); // 無ければ、道筋は書いたまま
        for (ParsedSheet.Import i : sheet.imports) {
            for (List<String> path : i.before()) out.layers.declare(path(in, path));
            List<String> target = path(in, i.layer());
            out.layers.declare(target);
            String text = files == null ? null : files.apply(i.name());
            if (text != null && !text.isEmpty()) place(ParsedSheet.of(sheet.origin, i.name(), text), target, joined(media, i.media()), index);
        }
        for (List<String> path : sheet.layers.paths()) out.layers.declare(path(in, path));
        for (StyleRule rule : sheet.rules) rules.add(rule.placed(path(in, rule.layer), joined(media, rule.mediaQueries), sheet.name, index));
        out.keyframes.putAll(sheet.keyframes);
        out.counterStyles.putAll(sheet.counterStyles);
        out.registeredProperties.putAll(sheet.registeredProperties);
        out.positionTryRules.putAll(sheet.positionTryRules);
        for (ParsedSheet.FontFace f : sheet.fontFaces) if (holds(media) && holds(f.media())) fontFaces.add(f.rule());
        reading.removeLast();
    }

    /**
     * 組み終える: 層の順位を配ってカスケードの順に並べ、今の環境で掛かる規則を決め、条件が真の {@code @font-face} を文脈の受け手へ渡す。
     */
    public StyleSheet build() {
        FontFaceRules.acceptRules(fontFaces);
        out.assembled(rules, fontFaces, env);
        return out;
    }

    private static List<String> path(@Nullable Layers in, List<String> path) {
        return in == null ? path : in.path(path);
    }

    private boolean holds(List<Condition<MediaEnvironment>> media) {
        for (Condition<MediaEnvironment> c : media) if (!c.holds(env)) return false;
        return true;
    }

    private static <T> List<T> joined(List<T> outer, List<T> inner) {
        if (outer.isEmpty()) return inner;
        if (inner.isEmpty()) return outer;
        List<T> all = new ArrayList<>(outer);
        all.addAll(inner);
        return List.copyOf(all);
    }

    /** 1 枚の CSS の中の層の道筋を、文書の道筋にする: 外側の層の下に置き、名前の無い層には文書で重ならない名前を付ける。 */
    private static final class Layers {
        private final List<String> outer;
        private final int anonymous;
        private final Map<List<String>, List<String>> known = new HashMap<>();

        Layers(List<String> outer, int anonymous) {
            this.outer = outer;
            this.anonymous = anonymous;
        }

        List<String> path(List<String> path) {
            if (path.isEmpty()) return outer;
            return known.computeIfAbsent(path, p -> {
                List<String> full = new ArrayList<>(outer);
                for (String name : p) full.add(StyleSheet.LayerTree.shiftAnonymous(name, anonymous));
                return List.copyOf(full);
            });
        }
    }
}
