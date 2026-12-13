package com.nishiyu.enderframelib.core.dom.element;

import com.nishiyu.enderframelib.core.dom.element.ControlKind;
import com.nishiyu.enderframelib.core.dom.element.ElementDefinition.Focus;
import com.nishiyu.enderframelib.core.dom.element.ElementPart;
import com.nishiyu.enderframelib.core.dom.element.ReplacedContent;
import com.nishiyu.enderframelib.core.dom.element.ElementRole;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 標準の要素の定義の表（M9-3C・決定 DM）。不変の表で、プロセスに 1 つの可変の登録表は持たない（ホストの要素は文脈の
 * {@code HostServices} と SPI が同じ形の定義を持ち、{@code ElementRegistry} が引く）。標準の要素を足す・直すときは、この表の 1 行と
 * {@code ua.css} だけを書く（部品の見た目は {@link Part} の関数、CSS の既定は {@code ua.css}）。
 *
 * <p>表に無い要素は {@link #GENERIC}（性質を持たない要素。{@code div}・{@code span} と同じ扱い）。{@code input} は {@code type} 属性の値
 * （ASCII の大文字小文字を区別せず、前後の空白を除く）ごとの変種を持ち、省略は文字の入力、読めない値は {@link Control#OTHER}。</p>
 */
public final class StandardElements {
    private StandardElements() {}

    /** 性質を持たない要素（表に無い要素・生成した箱の {@code span}・{@code div}）。 */
    public static final ElementDefinition GENERIC = plain("", ElementRole.NONE);
    /** 文字の節。 */
    public static final ElementDefinition TEXT = new ElementDefinition("#text", ElementRole.TEXT, ReplacedContent.NONE, false, false, false, false,
            Focus.NONE, false, false, ControlKind.NONE, false, false, ElementPart.NONE, null);
    /** 文書の根（親の無い節。初期包含ブロックの箱）。 */
    public static final ElementDefinition DOCUMENT = plain("root", ElementRole.DOCUMENT);

    /**
     * 3D のビューポート {@code <scene-3d>}: 固有サイズ 300×150 の場面（幅は親へ広がらない）。名前と大きさは {@code Scene3DTags} と同じ値
     * （{@code core.dom} は 3D の層へ依存しないので写して持つ。一致は {@code ElementDefinitionTest} が確かめる）。
     */
    public static final String SCENE_3D_NAME = "scene-3d";
    private static final CustomElementPainter SCENE_3D = new CustomElementPainter() {
        @Override public ReplacedKind kind() { return ReplacedKind.SCENE; }
        @Override public boolean sceneFillsWidth() { return false; }
        @Override public int sceneMinWidth() { return 300; }
        @Override public int sceneHeight() { return 150; }
    };

    private static final Map<String, ElementDefinition> BY_NAME;
    private static final Map<String, ElementDefinition> INPUT_BY_TYPE;
    /** {@code type} が省略・文字の入力の {@code input}。 */
    private static final ElementDefinition INPUT_TEXT;
    /** {@code type} が読めない {@code input}。 */
    private static final ElementDefinition INPUT_OTHER;

    static {
        Map<String, ElementDefinition> m = new HashMap<>();
        // 構造の役割だけを持つ要素
        put(m, plain("html", ElementRole.HTML));
        put(m, plain("body", ElementRole.BODY));
        put(m, plain("form", ElementRole.FORM));
        put(m, plain("legend", ElementRole.LEGEND));
        put(m, plain("option", ElementRole.OPTION));
        put(m, plain("details", ElementRole.DETAILS));
        put(m, plain("ol", ElementRole.ORDERED_LIST));
        put(m, plain("q", ElementRole.QUOTE));
        put(m, plain("area", ElementRole.AREA));
        put(m, plain("meter", ElementRole.METER).withPart(ElementPart.GAUGE).withFragmented(false));
        put(m, plain("fieldset", ElementRole.FIELDSET).withPart(ElementPart.FIELDSET));
        put(m, plain("audio", ElementRole.AUDIO).withPart(ElementPart.MEDIA).withHitTarget());
        put(m, plain("label", ElementRole.LABEL).withForwardsClick());
        put(m, plain("summary", ElementRole.SUMMARY).withFocus(Focus.ALWAYS).withClickActivated().withHitTarget());
        put(m, plain("a", ElementRole.LINK).withFocus(Focus.WITH_HREF).withHitTarget().withInlineFormatting());
        for (String f : new String[]{"span", "b", "i", "em"}) put(m, plain(f, ElementRole.NONE).withInlineFormatting());
        put(m, plain("br", ElementRole.BR).withoutPseudos());
        put(m, plain("wbr", ElementRole.WBR).withoutPseudos());
        // 部品
        put(m, plain("button", ElementRole.BUTTON).withControl(ControlKind.BUTTON).withAtomic().withFragmented(false)
                .withFocus(Focus.ALWAYS).withClickActivated().withHitTarget());
        put(m, replaced("select", ElementRole.SELECT, ReplacedContent.SELECT, ElementPart.SELECT).withControl(ControlKind.SELECT).withFocus(Focus.ALWAYS)
                .withClickActivated().withCapturesPress());
        put(m, plain("textarea", ElementRole.TEXTAREA).withControl(ControlKind.TEXTAREA).withFragmented(false).withoutPseudos()
                .withFocus(Focus.ALWAYS).withPart(ElementPart.TEXTAREA).withHitTarget().withCapturesPress());
        put(m, replaced("progress", ElementRole.PROGRESS, ReplacedContent.GAUGE, ElementPart.GAUGE).withPseudos().withoutHitTarget());
        // 置換の画像とメディア
        put(m, replaced("img", ElementRole.IMG, ReplacedContent.IMAGE, ElementPart.MEDIA));
        put(m, replaced("canvas", ElementRole.CANVAS, ReplacedContent.CANVAS, ElementPart.CANVAS));
        put(m, replaced("svg", ElementRole.SVG, ReplacedContent.SVG, ElementPart.SVG));
        put(m, replaced("video", ElementRole.VIDEO, ReplacedContent.EMBED, ElementPart.MEDIA));
        put(m, replaced("iframe", ElementRole.IFRAME, ReplacedContent.EMBED, ElementPart.NONE));
        put(m, new ElementDefinition(SCENE_3D_NAME, ElementRole.SCENE, ReplacedContent.HOST_SCENE, true, false, true, false, Focus.NONE, false, false,
                ControlKind.NONE, true, true, ElementPart.SCENE, SCENE_3D));
        BY_NAME = Map.copyOf(m);

        Map<String, ElementDefinition> in = new HashMap<>();
        INPUT_TEXT = input(ControlKind.TEXT, ReplacedContent.FIELD);
        for (String t : new String[]{"text", "search", "url", "email", "password", "tel", "number", ""}) in.put(t, INPUT_TEXT);
        in.put("checkbox", input(ControlKind.CHECKBOX, ReplacedContent.CHECK).withoutCapturesPress());
        in.put("radio", input(ControlKind.RADIO, ReplacedContent.CHECK).withoutCapturesPress());
        in.put("range", input(ControlKind.RANGE, ReplacedContent.RANGE));
        in.put("color", input(ControlKind.COLOR, ReplacedContent.COLOR));
        in.put("hidden", input(ControlKind.HIDDEN, ReplacedContent.FIELD).withFocus(Focus.NONE));
        INPUT_OTHER = input(ControlKind.OTHER, ReplacedContent.FIELD);
        INPUT_BY_TYPE = Map.copyOf(in);
    }

    /**
     * 名前 {@code name}（小文字）・{@code type} 属性 {@code type}（null は省略）の標準の要素の定義。表に無ければ null（ホストの要素か
     * {@link #GENERIC}。{@code ElementRegistry} が決める）。確保しない（{@code type} が小文字で空白の無いとき）。
     */
    public static ElementDefinition get(String name, String type) {
        if ("input".equals(name)) {
            if (type == null) return INPUT_TEXT;
            ElementDefinition d = INPUT_BY_TYPE.get(type);
            if (d == null) d = INPUT_BY_TYPE.get(type.strip().toLowerCase(Locale.ROOT));
            return d != null ? d : INPUT_OTHER;
        }
        return BY_NAME.get(name);
    }

    /** 標準の要素の名前の数（{@code input} の変種は 1 つ。表の網羅を確かめる試験が読む）。 */
    public static int size() {
        return BY_NAME.size() + 1;
    }

    private static void put(Map<String, ElementDefinition> m, ElementDefinition d) {
        if (m.put(d.name(), d) != null) throw new IllegalStateException("標準の要素の定義が重なる: " + d.name());
    }

    private static ElementDefinition plain(String name, ElementRole role) {
        return new ElementDefinition(name, role, ReplacedContent.NONE, false, true, true, false, Focus.NONE, false, false, ControlKind.NONE, false, false,
                ElementPart.NONE, null);
    }

    /** 置換要素（原子で、箱 1 つで描き、{@code ::before}・{@code ::after} を作らず、当たり判定の候補）。 */
    private static ElementDefinition replaced(String name, ElementRole role, ReplacedContent kind, ElementPart part) {
        return new ElementDefinition(name, role, kind, true, false, false, false, Focus.NONE, false, false, ControlKind.NONE, true, false, part, null);
    }

    private static ElementDefinition input(ControlKind control, ReplacedContent kind) {
        return replaced("input", ElementRole.INPUT, kind, ElementPart.INPUT).withControl(control).withFocus(Focus.ALWAYS).withCapturesPress();
    }
}
