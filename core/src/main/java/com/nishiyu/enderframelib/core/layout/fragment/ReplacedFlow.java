package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.ReplacedInput;
import com.nishiyu.enderframelib.core.css.CssLength;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.dom.node.CustomElementPainter;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.replaced.ReplacedElements;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;
import com.nishiyu.enderframelib.core.layout.model.LayoutMetrics;
import com.nishiyu.enderframelib.core.text.model.FontFace;
import com.nishiyu.enderframelib.core.text.model.FontStyle;

/**
 * 置換要素とフォーム部品（Engine v3 M2b-1）。中身を整形せず、内在の大きさ（と比）から箱の大きさを決める。供給元は旧経路と同じ
 * （{@link ReplacedElements}・{@code canvas} / {@code svg} の属性・{@code img} の候補と SVG の data URI）で、入力側が
 * {@link ReplacedInput} に写したものだけを読む。計算は旧 {@code BoxMeasurer} / {@code ElementSizing} の移植（箱へ書かず断片で返す）。
 *
 * <ul>
 *   <li>画像類（{@code img} / {@code canvas} / {@code svg} / ホストの画像）: 内在の幅・高さ。分からなければ既定の正方形（読み込み中の
 *       リモート画像は大きめ）。幅だけ指定されたら比で高さ、高さだけなら比で幅（CSS 2 §10.3.2・§10.6.2）。</li>
 *   <li>3D の場面（ホストの {@code SCENE}）: 既定の大きさ、または包含ブロックの幅いっぱい。</li>
 *   <li>部品（{@code input} / {@code select} / {@code progress}）: 既定の幅（{@code size} 属性・選択肢の最長の文字）と、書体から決まる高さ。</li>
 * </ul>
 *
 * <p>範囲外: 外部の画像の大きさの解決（読み込み後の大きさ。旧経路は {@code IntrinsicSizeResolver}。読み込みの完了を台帳へ流す形で
 * M2c に入れる）・{@code object-fit}（描画の側）。{@code video} / {@code iframe} は中身を描かず既定の物体の大きさ 300 x 150
 * （属性の {@code width} / {@code height} があればそれ。旧経路は置換要素として扱っていない）。</p>
 */
final class ReplacedFlow implements FormattingEngine {
    static final ReplacedFlow INSTANCE = new ReplacedFlow();

    private ReplacedFlow() { }

    /** 中身を整形しない置換要素か（入力側が写しを作った箱。{@code button} は中身を持つので含めない）。 */
    static boolean is(BoxNode n) {
        return n.replaced() != null && n.pseudo == BoxNode.Pseudo.NONE;
    }

    /** 幅が auto なら包含ブロックの幅いっぱいに広がる置換要素（ホストの 3D の場面）か。インラインの中でも縮小して合わせない（旧経路と同じ）。 */
    static boolean fillsWidth(BoxNode n) {
        return is(n) && ReplacedElements.isHostScene(n.replaced().tag()) && ReplacedElements.painterOf(n.replaced().tag()).sceneFillsWidth();
    }

    /** {@link #fillsWidth} の箱の幅（使える幅 {@code avail}。最小の幅より狭くしない）。 */
    static float fill(BoxNode n, float avail) {
        return Math.max(ReplacedElements.painterOf(n.replaced().tag()).sceneMinWidth(), avail);
    }

    /** 内容ボックスの内在の {幅, 高さ}、内在の比（画像類だけ。持たなければ NaN）、包含ブロックの幅いっぱいか（3D の場面）。 */
    private record Intrinsic(float w, float h, float ratio, boolean fillsWidth) { }

    /**
     * 写し（{@link ReplacedInput}）とスタイルの書体だけから内在の大きさを決める（生きた DOM は読まない）。縦書きの流れの中では論理の軸
     * （幅はインラインの寸法＝物理の高さ）に入れ替える（M8-2。描画は物理の箱へ正立で描く）。
     */
    private static Intrinsic intrinsic(BoxNode n, LayoutSession s) {
        Intrinsic in = physicalIntrinsic(n, s);
        return com.nishiyu.enderframelib.core.css.WritingModes.isVertical(s.writingMode())
                ? new Intrinsic(in.h(), in.w(), in.ratio() > 0 ? 1 / in.ratio() : Float.NaN, in.fillsWidth()) : in;
    }

    private static Intrinsic physicalIntrinsic(BoxNode n, LayoutSession s) {
        ReplacedInput r = n.replaced();
        String tag = r.tag();
        if (ReplacedElements.isHostScene(tag)) {
            CustomElementPainter p = ReplacedElements.painterOf(tag);
            return new Intrinsic(p.sceneMinWidth(), p.sceneHeight(), Float.NaN, p.sceneFillsWidth());
        }
        if (ElementTraits.isEmbeddedMedia(tag)) return new Intrinsic(r.width(), r.height(), Float.NaN, false); // 読み込み前の既定の大きさ
        if (ElementTraits.isBuiltinReplacedImage(tag) || ReplacedElements.isHostImageLike(tag)) {
            if (r.width() > 0 && r.height() > 0) return new Intrinsic(r.width(), r.height(), r.ratio(), false);
            float fb = r.pending() ? LayoutMetrics.PENDING_IMAGE_SIZE : LayoutMetrics.FALLBACK_REPLACED_SIZE;
            return new Intrinsic(fb, fb, Float.NaN, false);
        }
        return new Intrinsic(controlWidth(n, s), controlHeight(n, s), Float.NaN, false);
    }

    /** 部品の内容の幅: input / progress は 90（{@code size} 属性なら 8 px 倍・チェック類は固定）、select は選択肢の最長の文字。 */
    private static float controlWidth(BoxNode n, LayoutSession s) {
        ReplacedInput r = n.replaced();
        if (ElementTraits.isSelect(r.tag())) {
            FontFace face = s.face(n.style);
            FontStyle fs = n.style.facts.fontStyle;
            float max = face.advance(" ▾", fs);
            for (String label : r.labels()) max = Math.max(max, face.advance(label + " ▾", fs));
            return max;
        }
        if (ElementTraits.isInputTag(r.tag()) && (r.type().equals("checkbox") || r.type().equals("radio"))) {
            return LayoutMetrics.FALLBACK_REPLACED_SIZE;
        }
        return r.size() >= 0 ? r.size() * 8 : 90;
    }

    /**
     * 部品の内容の高さ（Chrome〔Windows〕の実測に合わせた旧経路の値）: 文字の入力欄は {@code line-height} と書体の normal の行の
     * 高さの大きい方、select は ascent + descent + 2、チェック類・range は固定、progress は 12。
     */
    private static float controlHeight(BoxNode n, LayoutSession s) {
        ReplacedInput r = n.replaced();
        if (ElementTraits.isGauge(r.tag())) return 12;
        boolean select = ElementTraits.isSelect(r.tag());
        String type = r.type();
        if (!select && (type.equals("checkbox") || type.equals("radio") || type.equals("range"))) return LayoutMetrics.FALLBACK_REPLACED_SIZE;
        FontFace face = s.face(n.style);
        FontStyle fs = n.style.facts.fontStyle;
        if (select) return face.ascent(fs) + face.descent(fs) + 2;
        return Math.max(InlineFlow.lineHeight(n.style, face), face.normalLineHeight(fs));
    }

    @Override
    public LayoutFragment layout(BoxNode node, ConstraintSpace space, LayoutFragment prior, LayoutSession s) {
        Style st = node.style;
        float cbw = space.availableWidth;
        BoxGeometry g = new BoxGeometry(st, space.edgeBase(), s);
        Intrinsic in = intrinsic(node, s);
        float ratio = BoxSizing.usedRatio(st, in.ratio(), s); // aspect-ratio と内在の比（共通のサイジング核。M8-5 ④）
        float pct = space.percentHeightBase;
        float specH = !Float.isNaN(space.fixedHeight) ? space.fixedHeight : g.specifiedHeight(st, pct, s);
        if (!Float.isNaN(specH) && Float.isNaN(space.fixedHeight)) specH = g.clampHeight(st, specH, pct, s); // 比で幅へ移す前に挟む
        float w, ml = g.mL;
        if (!Float.isNaN(space.fixedWidth)) {
            w = space.fixedWidth;
        } else {
            float spec = g.specifiedWidth(st, cbw, s);
            if (Float.isNaN(spec)) {
                if (!Float.isNaN(specH) && ratio > 0) spec = g.widthFromHeight(st, ratio, specH);
                else if (in.fillsWidth()) spec = fill(node, cbw - g.mL - g.mR);
                else spec = in.w() + g.hdec();
                if (Float.isNaN(specH) && ratio > 0) spec = transferred(g, st, ratio, spec, pct, s);
            }
            w = g.clampWidth(st, spec, cbw, s);
            if (node.kind.blockLevel()) ml = BoxSizing.marginLeft(g, cbw, w, space.containerRtl()); // インラインの原子は行が置く
        }
        w = LayoutUnit.snap(w);
        float h = specH;
        if (Float.isNaN(h)) h = ratio > 0 ? g.heightFromWidth(st, ratio, w) : in.h() + g.vdec();
        if (Float.isNaN(space.fixedHeight)) h = g.clampHeight(st, h, pct, s);
        h = LayoutUnit.snap(h);
        return new LayoutFragment(node, space, w, h, LayoutUnit.snap(ml), Math.max(0, g.mT), Math.min(0, g.mT),
                Math.max(0, g.mB), Math.min(0, g.mB), g.bL + g.pL, g.bT + g.pT, false, null, null, null, null,
                borderBoxBaseline(node) ? h : textBaseline(node, space.writingMode, g.bT + g.pT, h - g.vdec(), s));
    }

    /**
     * 幅も高さも auto の比を持つ置換要素の幅 {@code w}（border-box）を、{@code min/max-height} を比で幅へ移した最小・最大で挟む（CSS Sizing 4
     * §5.2.2 の移した寸法。CSS 2.2 §10.4 の置換要素の表と同じ結果。最小が勝つ）。{@code min/max-width} はこの後に掛かる。
     */
    private static float transferred(BoxGeometry g, Style st, float ratio, float w, float pct, LayoutSession s) {
        float lo = g.widthFromHeight(st, ratio, g.clampHeight(st, 0, pct, s));
        float hi = g.widthFromHeight(st, ratio, g.clampHeight(st, Float.POSITIVE_INFINITY, pct, s));
        return Math.max(lo, Math.min(hi, w));
    }

    /**
     * 文字を描く部品（文字の入力欄・ボタンの入力・select）のベースライン: 内容ボックスの縦の中央に置いた 1 行の文字（{@link Baselines#controlText}。
     * Chrome の部品のベースラインと同じく、行に揃える位置と描く文字の位置が同じ値）。縦書きの流れの中では持たない（描画は部品の文字を
     * 横書きで描くので、論理のブロックの軸の値を描く位置に使えない）。
     */
    private static float textBaseline(BoxNode n, int wm, float insetTop, float contentH, LayoutSession s) {
        if (!n.replaced().drawsTextLine() || com.nishiyu.enderframelib.core.css.WritingModes.isVertical(wm)) return Float.NaN;
        return Baselines.controlText(s.face(n.style), n.style.facts.fontStyle, insetTop, Math.max(0, contentH));
    }

    /**
     * 部品の見た目で描くチェックボックス・ラジオボタンと range は、ベースラインが枠線の箱の下端（下の余白を含めない。WebKit / Blink の
     * {@code RenderTheme::baselinePosition} と旧 {@code BlockLayoutEngine.atomicBaseline} と同じ）。他の置換要素は下の余白の端。
     */
    private static boolean borderBoxBaseline(BoxNode n) {
        ReplacedInput r = n.replaced();
        if (r == null || !ElementTraits.isInputTag(r.tag())) return false;
        String type = r.type().trim().toLowerCase(java.util.Locale.ROOT);
        if (type.equals("range")) return true;
        var appearance = n.style.rare.appearance;
        return (type.equals("checkbox") || type.equals("radio")) && appearance != null && appearance != com.nishiyu.enderframelib.core.css.model.PropertyKeywords.Appearance.NONE;
    }

    /** 内在サイズ: 指定の幅が無ければ内在の幅（高さだけ指定された画像は比から）。min と max は同じ。 */
    @Override
    public MinMaxSizes computeMinMaxSizes(BoxNode node, MinMaxContext ctx, LayoutSession s) {
        Style st = node.style;
        BoxGeometry g = new BoxGeometry(st, Float.NaN, s);
        Intrinsic in = intrinsic(node, s);
        float ratio = BoxSizing.usedRatio(st, in.ratio(), s);
        float specH = g.specifiedHeight(st, ctx.availableBlockSize, s); // % は確定した包含ブロックのブロックの寸法が基準（M8-2b）
        if (!Float.isNaN(specH)) specH = g.clampHeight(st, specH, ctx.availableBlockSize, s);
        float w = !Float.isNaN(specH) && ratio > 0 ? g.widthFromHeight(st, ratio, specH) : in.w() + g.hdec();
        if (Float.isNaN(specH) && ratio > 0 && Float.isNaN(g.specifiedWidth(st, Float.NaN, s))) {
            w = transferred(g, st, ratio, w, ctx.availableBlockSize, s);
        }
        w = LayoutUnit.snap(w);
        // 幅・最大の幅が % の置換要素は縮められる: min-content の寄与は 0（CSS Sizing 3 §5.2.2 compressible replaced elements）
        boolean compressible = CssLength.hasPercent(LogicalBox.width(st, s.writingMode()), st.box.exprs) || CssLength.hasPercent(LogicalBox.maxWidth(st, s.writingMode()), st.box.exprs);
        if (compressible) return new MinMaxSizes(LayoutUnit.snap(g.hdec()), w);
        // 部品（画像でない置換要素）に確定した min-width があれば、min-content はその値（旧 IntrinsicSizing と同じ。G7: min-width: 0 の
        // 入力欄は flex の項目の min-content の和に padding と border の分だけを寄与し、検索欄が細くなれる）
        if (!image(node) && CssLength.isDefinite(LogicalBox.minWidth(st, s.writingMode()), st.box.exprs)) {
            float min = BoxGeometry.len(st, LogicalBox.minWidth(st, s.writingMode()), Float.NaN, s);
            min = st.box.boxSizing == com.nishiyu.enderframelib.core.css.model.CssKeywords.BoxSizing.BORDER_BOX
                    ? Math.max(min, g.hdec()) : min + g.hdec();
            return new MinMaxSizes(Math.min(w, LayoutUnit.snap(min)), w);
        }
        return new MinMaxSizes(w, w);
    }

    /** 画像・映像・ホストの場面（内在の大きさを持つ置換要素）か。部品（input・select ほか）でない。 */
    private static boolean image(BoxNode n) {
        String tag = n.replaced().tag();
        return ReplacedElements.isHostScene(tag) || ElementTraits.isEmbeddedMedia(tag) || ElementTraits.isBuiltinReplacedImage(tag)
                || ReplacedElements.isHostImageLike(tag);
    }
}
