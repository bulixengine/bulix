package io.github.bulixengine.core.box;

import io.github.bulixengine.core.css.StyleResolver;
import io.github.bulixengine.core.css.StyleSheet;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.NodeType;
import io.github.bulixengine.core.media.MediaPlayback;
import io.github.bulixengine.core.raster.svg.SvgSnapshot;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 描画が読む DOM の値の写し（M3b-1・決定 F。計画書 §3.4「描画は DOM を読まない」）。不変の値で、{@link BoxNode#values} に載る。
 *
 * <p>描画（{@code core.paint}）は属性（{@code title}・{@code on*}・入力の {@code value}・{@code checked}・画像の {@code src} ほか）・
 * textarea の中身・状態の擬似クラスの規則が掛かるかを読む。生きた DOM を読むと、スタイルも寸法も変えない属性だけの変化で箱が前回と
 * 同じ参照のまま（{@code ==}）になり、描画の記憶が古い値を返す（M2c までは台帳に載った節の祖先を使い回さないことで避けていた）。
 * そこで入力側（{@link BoxTreeCompiler}）が箱を作るときに写しを作り、値が前回と同じなら前回の参照を使う。値が変われば最新の箱が
 * 変わる（レイアウトの入力の照合には入れないので、レイアウトの入力の箱は前回のまま）。</p>
 *
 * <p>写さない属性: {@code class}・{@code id}・{@code style}（スタイルと箱の鍵の側で読み、描画は読まない。多くの要素が持つので、
 * 写すと要素ごとに表を作ることになる）。</p>
 *
 * @param attrs       写した属性（挿入順・変更不可。無ければ空）
 * <p>子孫の中身で決まる値（textarea の中身・select の表示の文字・inline の svg の写し）も写す（M8-8 ②: 以前は描画が箱の DOM の節から
 * select の選択肢と svg の部分木を辿り、svg は文書の {@code authorSheet} を読んでいた。計画書 §1.5 ⑤）。子孫の変化は台帳が祖先を
 * 触れたことにするので、この要素の写しも作り直される。</p>
 *
 * @param text        textarea の中身（{@code value} 属性が無いときの既定の値）・select の表示の文字（今の値の選択肢の文字。他の要素は null）
 * @param interactive 状態の擬似クラス（{@code :hover} など）の規則が掛かり得る要素か（項目に印を付け、背景が透明でも当たり判定の項目を出す）
 * @param svg         inline の {@code svg} 要素の描く写し（部分木と規則の宣言。他の要素は null）
 * @param fraction    数を値に持つ部品（range・progress・meter）の値の位置（0〜1。属性を HTML の数の規則で解いたもの。{@link ControlNumbers}）。
 *                    他の要素は NaN。描画は属性の文字を数へ読み直さない（M9-3B ②）
 * @param color       色の入力（{@code input type=color}）の値の色（不透明の ARGB。HTML の規則で解いたもの。{@link ControlNumbers#color}）。他の要素は 0
 * @param media       {@code <video>}・{@code <audio>} の今の {@code src} の再生の状態（要素が持つ実体の参照。ホストの再生・音の出口・保持の鍵で、
 *                    同じ URL の要素どうし・文書どうしを分ける。M6f-7H-2）。他の要素・{@code src} の無い要素は null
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
     * M3d-2）。値が {@code prev} と同じなら {@code prev} を返す（確保しない）。{@code images} はビューの画像の読み方（inline の SVG の要素の
     * マスクの層と {@code <image>} が引く文書の外の画像。{@link ViewImages#externalImage}。null なら {@code data:} の SVG だけ）。
     */
    static DomValues of(HtmlNode n, StyleSheet sheet, boolean matched, ViewImages images, DomValues prev) {
        if (n.nodeType != NodeType.ELEMENT) return NONE;
        boolean interactive = matched || prev == null ? sheet != null && StyleResolver.hasInteractiveRules(n, sheet) : prev.interactive;
        String text = n.is(io.github.bulixengine.core.dom.element.ElementRole.TEXTAREA) ? n.getTextContent() : n.is(io.github.bulixengine.core.dom.element.ElementRole.SELECT) ? selectLabel(n) : null;
        SvgSnapshot svg = n.is(io.github.bulixengine.core.dom.element.ElementRole.SVG) ? SvgSnapshot.copyOf(n, authorSheet(n),
                src -> ViewImages.externalImage(images, src), prev != null ? prev.svg : null) : null;
        // 再生の状態は要素が src ごとに持つ実体（無ければここで作る。論理の側の箱の組み立て。M6f-7H-2）
        MediaPlayback media = n.definition().mediaPlayer() && n instanceof io.github.bulixengine.core.dom.node.HtmlElement el ? el.mediaPlayback() : null;
        if (prev != null && prev.interactive == interactive && Objects.equals(prev.text, text) && prev.svg == svg && prev.media == media
                && sameAttrs(prev.attrs, n)) {
            return prev; // 値の位置は属性だけで決まる（属性が同じなら同じ）
        }
        float fraction = ControlNumbers.fraction(n, n.definition());
        int color = n.definition().control() == io.github.bulixengine.core.dom.element.ControlKind.COLOR ? ControlNumbers.color(n) : 0;
        int count = n.attributeCount(), kept = 0;
        for (int i = 0; i < count; i++) if (!skipped(n.attributeName(i))) kept++;
        if (kept == 0 && text == null && svg == null && Float.isNaN(fraction) && color == 0 && media == null) return interactive ? INTERACTIVE_ONLY : NONE;
        Map<String, String> copy = Map.of();
        if (kept > 0) {
            Map<String, String> m = new LinkedHashMap<>(kept * 2);
            for (int i = 0; i < count; i++) {
                String k = n.attributeName(i);
                if (!skipped(k)) m.put(k, n.attributeValue(i));
            }
            copy = Collections.unmodifiableMap(m);
        }
        return new DomValues(copy, text, interactive, svg, fraction, color, media);
    }

    /**
     * {@code select} の表示の文字: 今の値（{@code value} 属性）の選択肢の文字（空なら選択肢の値）。値が無いか合う選択肢が無ければ最初の
     * 選択肢の文字、選択肢が無ければ値（M8-8 ②。以前は描画が {@code DomUtils.resolveSelectDisplayLabel} で毎回辿った）。
     */
    static String selectLabel(HtmlNode select) {
        String val = select.getAttributeOr("value", "");
        String firstLabel = null;
        for (HtmlNode child : select.children()) {
            if (child.nodeType != NodeType.ELEMENT || !child.is(io.github.bulixengine.core.dom.element.ElementRole.OPTION)) continue;
            String text = child.getTextContent().trim();
            String optVal = child.getAttributeOr("value", text);
            String optLabel = text.isEmpty() ? optVal : text;
            if (firstLabel == null) firstLabel = optLabel;
            if (val.isEmpty() || val.equals(optVal)) return optLabel;
        }
        return firstLabel != null ? firstLabel : val;
    }

    /** 文書の作者のスタイルシート（inline の svg に当てる。文書に属さなければ null）。 */
    private static StyleSheet authorSheet(HtmlNode n) {
        return n.getOwnerDocument() instanceof io.github.bulixengine.core.dom.node.HtmlDocument hd
                && hd.authorSheet instanceof StyleSheet sheet ? sheet : null;
    }

    /** 写した表 {@code copy} が要素 {@code live} の属性（写さない属性を除く）と同じか（確保しない）。 */
    private static boolean sameAttrs(Map<String, String> copy, HtmlNode live) {
        int n = 0;
        for (int i = 0, c = live.attributeCount(); i < c; i++) {
            String k = live.attributeName(i);
            if (skipped(k)) continue;
            n++;
            String v = copy.get(k), lv = live.attributeValue(i);
            if (v == null ? lv != null || !copy.containsKey(k) : !v.equals(lv)) return false;
        }
        return n == copy.size();
    }

    private static boolean skipped(String k) {
        return "class".equals(k) || "id".equals(k) || "style".equals(k);
    }
}
