package io.github.bulixengine.core.l2_document.box_tree.box_node;

import io.github.bulixengine.core.l2_document.box_tree.box_types.ControlNumbers;
import io.github.bulixengine.core.l2_document.box_tree.box_types.ViewImages;
import io.github.bulixengine.core.l2_document.css.StyleResolver;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.MaskedText;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.form_controls.SelectOptions;
import io.github.bulixengine.core.l1_base.media.MediaPlayback;
import io.github.bulixengine.core.l2_document.svg.SvgSnapshot;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 描画が読む DOM の値の写し（BX-195・決定 F。計画書 §3.4「描画は DOM を読まない」）。不変の値で、{@link BoxNode#values} に載る。
 *
 * <p>描画（{@code core.l4_paint}）は属性（{@code title}・{@code on*}・入力の {@code value}・{@code checked}・画像の {@code src} ほか）・
 * textarea の中身・状態の擬似クラスの規則が掛かるかを読む。生きた DOM を読むと、スタイルも寸法も変えない属性だけの変化で箱が前回と
 * 同じ参照のまま（{@code ==}）になり、描画の記憶が古い値を返す（BX-176 までは台帳に載った節の祖先を使い回さないことで避けていた）。
 * そこで入力側（{@code BoxTreeCompiler}）が箱を作るときに写しを作り、値が前回と同じなら前回の参照を使う。値が変われば最新の箱が
 * 変わる（レイアウトの入力の照合には入れないので、レイアウトの入力の箱は前回のまま）。</p>
 *
 * <p>写さない属性: {@code class}・{@code id}・{@code style}（スタイルと箱の鍵の側で読み、描画は読まない。多くの要素が持つので、
 * 写すと要素ごとに表を作ることになる）。値を伏せる欄（{@code input type=password}）の {@code value} は、伏せ字にしてから写す: 元の文字は箱より先へ渡らず、
 * 同じ長さの別の値は同じ箱になる（BX-410）。</p>
 *
 * @param attrs       写した属性（挿入順・変更不可。無ければ空）
 * <p>子孫の中身で決まる値（select の表示の文字・inline の svg の写し）も写す（BX-330 ②: 以前は描画が箱の DOM の節から
 * select の選択肢と svg の部分木を辿り、svg は文書の {@code authorSheet} を読んでいた。計画書 §1.5 ⑤）。子孫の変化は台帳が祖先を
 * 触れたことにするので、この要素の写しも作り直される。</p>
 *
 * @param text        select の表示の文字（今の値の選択肢の文字）・textarea の中身の文字の箱が持つ、見えている値（{@link BoxNode#source}）。他の箱は null
 * @param interactive 状態の擬似クラス（{@code :hover} など）の規則が掛かり得る要素か（項目に印を付け、背景が透明でも当たり判定の項目を出す）
 * @param svg         inline の {@code svg} 要素の描く写し（部分木と規則の宣言。他の要素は null）
 * @param fraction    数を値に持つ部品（range・progress・meter）の値の位置（0〜1。属性を HTML の数の規則で解いたもの。{@link ControlNumbers}）。
 *                    他の要素は NaN。描画は属性の文字を数へ読み直さない（BX-323B ②）
 * @param color       色の入力（{@code input type=color}）の値の色（不透明の ARGB。HTML の規則で解いたもの。{@link ControlNumbers#color}）。他の要素は 0
 * @param media       {@code <video>}・{@code <audio>} の今の {@code src} の再生の状態（要素が持つ実体の参照。ホストの再生・音の出口・保持の鍵で、
 *                    同じ URL の要素どうし・文書どうしを分ける。BX-367B）。他の要素・{@code src} の無い要素は null
 */
public record DomValues(Map<String, String> attrs, String text, boolean interactive, SvgSnapshot svg, float fraction, int color,
                        MediaPlayback media) {
    /** 写すものが無い箱（文字の節・疑似要素・匿名の箱・規則も属性も無い要素）。 */
    public static final DomValues NONE = new DomValues(Map.of(), null, false, null, ControlNumbers.NONE, 0, null);
    /** 写す属性は無いが、状態の擬似クラスの規則が掛かり得る要素（{@code li:hover} の一覧の行など。要素ごとに作らず共有する）。 */
    public static final DomValues INTERACTIVE_ONLY = new DomValues(Map.of(), null, true, null, ControlNumbers.NONE, 0, null);

    public DomValues {
        Objects.requireNonNull(attrs, "attrs");
    }

    /** 属性 {@code name} の値（無ければ null）。 */
    public String attr(String name) {
        return attrs.get(name);
    }

    /** 属性 {@code name} の値（無ければ {@code def}）。 */
    public String attr(String name, String def) {
        return attrs.getOrDefault(name, def);
    }

    /** 属性 {@code name} を持つか。 */
    public boolean has(String name) {
        return attrs.containsKey(name);
    }

    /** {@code on*} のイベント属性を 1 つでも持つか。 */
    public boolean hasEventHandlers() {
        if (attrs.isEmpty()) return false; // 属性の無い要素（多くの行）で表を巡る口を作らない（当たり判定が層ごとに問う）
        for (String k : attrs.keySet()) if (k != null && k.regionMatches(true, 0, "on", 0, 2)) return true;
        return false;
    }

    /**
     * 要素 {@code n} の写し。{@code matched} はこのコンパイルで要素に掛かる規則を引き直したか（状態の規則が掛かるかはセレクタの照合で
     * 決まるので、引き直したときだけ照合し直し、それ以外は前回の値。親の継承する値だけが変わって継承し直した要素は規則を引き直さない。
     * BX-278）。値が {@code prev} と同じなら {@code prev} を返す（確保しない）。{@code images} はビューの画像の読み方（inline の SVG の要素の
     * マスクの層と {@code <image>} が引く文書の外の画像。{@link ViewImages#externalImage}。null なら {@code data:} の SVG だけ）。{@code sheet} は文書の
     * 規則（inline の SVG の部分木にも当てる）、{@code svgContext} は {@code <svg>} の木が文書から受け取る値（木が使うときだけ聞く。BX-399B）。
     */
    public static DomValues of(HtmlNode n, StyleSheet sheet, boolean matched, ViewImages images, java.util.function.Supplier<SvgContext> svgContext, DomValues prev) {
        if (n.nodeType != NodeType.ELEMENT) return NONE;
        boolean interactive = matched || prev == null ? sheet != null && StyleResolver.hasInteractiveRules(n, sheet) : prev.interactive;
        String text = n.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SELECT) ? SelectOptions.shownLabel(n) : null;
        SvgSnapshot svg = n.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SVG) ? SvgSnapshot.copyOf(n, sheet, svgContext,
                src -> ViewImages.externalImage(images, src), prev != null ? prev.svg : null) : null;
        // 再生の状態は要素が src ごとに持つ実体（無ければここで作る。論理の側の箱の組み立て。BX-367B）
        MediaPlayback media = n.definition().mediaPlayer() && n instanceof io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement el ? el.mediaPlayback() : null;
        boolean secret = n.definition().secret();
        float fraction = ControlNumbers.fraction(n, n.definition()); // range は、書き換える前の value（刻みの始まり）でも決まる
        if (prev != null && prev.interactive == interactive && Objects.equals(prev.text, text) && prev.svg == svg && prev.media == media
                && Float.compare(prev.fraction, fraction) == 0 && sameAttrs(prev.attrs, n, secret)) {
            return prev;
        }
        int color = n.definition().control() == io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind.COLOR ? ControlNumbers.color(n) : 0;
        int count = n.attributeCount(), kept = 0;
        for (int i = 0; i < count; i++) if (!skipped(n.attributeName(i))) kept++;
        if (kept == 0 && text == null && svg == null && Float.isNaN(fraction) && color == 0 && media == null) return interactive ? INTERACTIVE_ONLY : NONE;
        Map<String, String> copy = Map.of();
        if (kept > 0) {
            Map<String, String> m = new LinkedHashMap<>(kept * 2);
            for (int i = 0; i < count; i++) {
                String k = n.attributeName(i);
                if (!skipped(k)) m.put(k, shown(n, i, secret));
            }
            copy = Collections.unmodifiableMap(m);
        }
        return new DomValues(copy, text, interactive, svg, fraction, color, media);
    }

    /** 写した表 {@code copy} が要素 {@code live} の属性（写さない属性を除く）と同じか（確保しない）。 */
    private static boolean sameAttrs(Map<String, String> copy, HtmlNode live, boolean secret) {
        int n = 0;
        for (int i = 0, c = live.attributeCount(); i < c; i++) {
            String k = live.attributeName(i);
            if (skipped(k)) continue;
            n++;
            String v = copy.get(k), lv = shown(live, i, secret);
            if (v == null ? lv != null || !copy.containsKey(k) : !v.equals(lv)) return false;
        }
        return n == copy.size();
    }

    /** 要素 {@code n} の {@code i} 番目の属性の、写す値（{@code secret} なら {@code value} は伏せ字）。 */
    private static String shown(HtmlNode n, int i, boolean secret) {
        String v = n.attributeValue(i);
        return secret && v != null && "value".equals(n.attributeName(i)) ? MaskedText.of(v).text() : v;
    }

    private static boolean skipped(String k) {
        return "class".equals(k) || "id".equals(k) || "style".equals(k);
    }
}
