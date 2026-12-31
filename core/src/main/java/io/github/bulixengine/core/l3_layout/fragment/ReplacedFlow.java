package io.github.bulixengine.core.l3_layout.fragment;

import io.github.bulixengine.core.l2_document.dom.element.ReplacedContent;
import io.github.bulixengine.core.l2_document.box.BoxNode;
import io.github.bulixengine.core.l2_document.box.ReplacedInput;
import io.github.bulixengine.core.l2_document.css.value.CssLength;
import io.github.bulixengine.core.l2_document.css.style.Style;
import io.github.bulixengine.core.l1_base.kernel.LayoutUnit;
import io.github.bulixengine.core.l3_layout.model.LayoutMetrics;
import io.github.bulixengine.core.l1_base.text.model.FontFace;
import io.github.bulixengine.core.l1_base.text.model.FontStyle;

/**
 * 置換要素とフォーム部品（Engine v3 BX-181）。中身を整形せず、内在の大きさ（と比）から箱の大きさを決める。供給元は旧経路と同じ
 * （要素の定義の置換の種類・{@code canvas} / {@code svg} の属性・{@code img} の候補と SVG の data URI）で、入力側が
 * {@link ReplacedInput} に写したものだけを読む。計算は旧 {@code BoxMeasurer} / {@code ElementSizing} の移植（箱へ書かず断片で返す）。
 *
 * <ul>
 *   <li>画像類（{@code img} / {@code canvas} / {@code svg} / ホストの画像）: 内在の幅・高さ。分からなければ既定の正方形（読み込み中の
 *       リモート画像は大きめ）。幅だけ指定されたら比で高さ、高さだけなら比で幅（CSS 2 §10.3.2・§10.6.2）。SVG の固有の寸法の欠けた分は
 *       比と既定の物の大きさ 300 x 150 で補い（CSS Images 3 §5.2）、比だけを持つなら包含ブロックの幅いっぱいに広がる（CSS 2 §10.3.2。
 *       内在サイズは min-content 0・max-content 300。BX-323B ②）。</li>
 *   <li>3D の場面（ホストの {@code SCENE}）: 既定の大きさ、または包含ブロックの幅いっぱい。</li>
 *   <li>部品（{@code input} / {@code select} / {@code progress}）: 既定の幅（{@code size} 属性・選択肢の最長の文字）と、書体から決まる高さ。</li>
 * </ul>
 *
 * <p>範囲外: 外部の画像の大きさの解決（読み込み後の大きさ。旧経路は {@code IntrinsicSizeResolver}。読み込みの完了を台帳へ流す形で
 * BX-176 に入れる）・{@code object-fit}（描画の側）。{@code video} / {@code iframe} は中身を描かず既定の物体の大きさ 300 x 150
 * （属性の {@code width} / {@code height} があればそれ。旧経路は置換要素として扱っていない）。</p>
 */
final class ReplacedFlow implements FormattingEngine {
    static final ReplacedFlow INSTANCE = new ReplacedFlow();

    private ReplacedFlow() { }

    /** 中身を整形しない置換要素か（入力側が写しを作った箱。{@code button} は中身を持つので含めない）。 */
    static boolean is(BoxNode n) {
        return n.replaced() != null && n.pseudo == BoxNode.Pseudo.NONE;
    }

    /** 既定の物の大きさ（CSS Images 3 §4.1。固有の寸法も比も無い置換要素の大きさ）。 */
    private static final float DEFAULT_W = 300, DEFAULT_H = 150;

    /**
     * 幅が auto なら包含ブロックの幅いっぱいに広がる置換要素（ホストの 3D の場面と、比だけを持つ SVG）か。インラインの中でも縮小して
     * 合わせない（旧経路と同じ。比だけの置換要素は CSS 2 §10.3.2 の「包含ブロックの幅が置換要素の幅に依らないなら、流れの中のブロックの
     * 式で決める」）。
     */
    static boolean fillsWidth(BoxNode n) {
        if (!is(n)) return false;
        ReplacedInput r = n.replaced();
        return r.kind() == ReplacedContent.HOST_SCENE ? r.fills() : ratioOnly(r);
    }

    /** {@link #fillsWidth} の箱の幅（使える幅 {@code avail}。3D の場面は最小の幅より狭くしない）。 */
    private static float fill(BoxNode n, float avail) {
        ReplacedInput r = n.replaced();
        return r.kind() == ReplacedContent.HOST_SCENE ? Math.max(r.width(), avail) : avail;
    }

    /** 固有の寸法を部分的に持ち得る画像（文書の中の {@code svg} と画像としての SVG。読めた文書）か。 */
    private static boolean vector(ReplacedInput r) {
        return r.kind() == ReplacedContent.SVG || r.svg() != null;
    }

    /** 固有の比だけを持ち、固有の幅も高さも持たない SVG か（{@code viewBox} だけの SVG）。 */
    private static boolean ratioOnly(ReplacedInput r) {
        return vector(r) && !(r.width() >= 0) && !(r.height() >= 0) && r.ratio() > 0;
    }

    /** 内容ボックスの内在の {幅, 高さ}、内在の比（画像類だけ。持たなければ NaN）、包含ブロックの幅いっぱいか（3D の場面）。 */
    private record Intrinsic(float w, float h, float ratio, boolean fillsWidth) { }

    /**
     * 写し（{@link ReplacedInput}）とスタイルの書体だけから内在の大きさを決める（生きた DOM は読まない）。縦書きの流れの中では論理の軸
     * （幅はインラインの寸法＝物理の高さ）に入れ替える（BX-307。描画は物理の箱へ正立で描く）。
     */
    private static Intrinsic intrinsic(BoxNode n, LayoutSession s) {
        Intrinsic in = physicalIntrinsic(n, s);
        return io.github.bulixengine.core.l2_document.css.style.WritingModes.isVertical(s.writingMode())
                ? new Intrinsic(in.h(), in.w(), in.ratio() > 0 ? 1 / in.ratio() : Float.NaN, in.fillsWidth()) : in;
    }

    private static Intrinsic physicalIntrinsic(BoxNode n, LayoutSession s) {
        ReplacedInput r = n.replaced();
        if (r.kind() == ReplacedContent.HOST_SCENE) return new Intrinsic(r.width(), r.height(), r.ratio(), r.fills()); // 拡張が属性から決めた（BX-363C）
        if (r.kind() == ReplacedContent.EMBED) return new Intrinsic(r.width(), r.height(), Float.NaN, false); // 読み込み前の既定の大きさ
        if (r.kind().image() || r.kind() == ReplacedContent.HOST_IMAGE) {
            // ラスタの画像は image-orientation: from-image ならファイルの向き（EXIF）で幅と高さを入れ替える（CSS Images 3 §5.4。BX-323B ②）
            if (r.width() > 0 && r.height() > 0) return new Intrinsic(r.naturalWidth(n.style), r.naturalHeight(n.style), r.naturalRatio(n.style), false);
            if (vector(r)) return defaultSized(r);
            // 何も指さない img は場所を取らない（HTML §15.4.2。src を後で入れる img が文字の間に 16px の隙間を空けていた。BX-345 ㉓）
            if (r.kind() == ReplacedContent.IMAGE && r.source().isBlank()) return new Intrinsic(0, 0, Float.NaN, false);
            float fb = r.pending() ? LayoutMetrics.PENDING_IMAGE_SIZE : LayoutMetrics.FALLBACK_REPLACED_SIZE;
            return new Intrinsic(fb, fb, Float.NaN, false);
        }
        return new Intrinsic(controlWidth(n, s), controlHeight(n, s), Float.NaN, false);
    }

    /**
     * 固有の寸法の欠けた SVG の大きさ（CSS Images 3 §5.2 の既定の大きさの決め方で、指定の寸法が無いとき）: 片方の寸法があれば比で他方を、
     * 比が無ければ既定の物の大きさ 300 x 150 の側で補う。比だけなら包含ブロックの幅に広がる印を立てる（幅はレイアウトが使える幅で決め、
     * 内在サイズの問い合わせには既定の幅 300 を答える）。どれも無ければ 300 x 150。以前は文書の中の svg と画像としての SVG の欠けた寸法を
     * 300 x 150 で埋め、{@code viewBox} だけの svg が包含ブロックの幅に広がらなかった（WPT {@code align-items-007} ほか）。寸法 0 は欠けた寸法では
     * ない（{@code <svg height="0">} は高さ 0。以前は 150 で埋めた。BX-323B ②）。
     */
    private static Intrinsic defaultSized(ReplacedInput r) {
        float w = r.width(), h = r.height(), ratio = r.ratio();
        boolean hasRatio = ratio > 0;
        if (w >= 0 && h >= 0) return new Intrinsic(w, h, r.ratio(), false);
        if (w >= 0) return new Intrinsic(w, hasRatio ? w / ratio : DEFAULT_H, r.ratio(), false);
        if (h >= 0) return new Intrinsic(hasRatio ? h * ratio : DEFAULT_W, h, r.ratio(), false);
        if (hasRatio) return new Intrinsic(DEFAULT_W, DEFAULT_W / ratio, ratio, true);
        return new Intrinsic(DEFAULT_W, DEFAULT_H, Float.NaN, false);
    }

    /** 部品の内容の幅: input / progress は 90（{@code size} 属性なら 8 px 倍・チェック類は固定）、select は選択肢の最長の文字。 */
    private static float controlWidth(BoxNode n, LayoutSession s) {
        ReplacedInput r = n.replaced();
        if (r.kind() == ReplacedContent.SELECT) {
            FontFace face = s.face(n.style);
            FontStyle fs = n.style.facts.fontStyle;
            float max = face.advance(" ▾", fs);
            for (String label : r.labels()) max = Math.max(max, face.advance(label.concat(" ▾"), fs));
            return max;
        }
        if (r.kind() == ReplacedContent.CHECK) return LayoutMetrics.FALLBACK_REPLACED_SIZE;
        return r.size() >= 0 ? r.size() * 8 : 90;
    }

    /**
     * 部品の内容の高さ（Chrome〔Windows〕の実測に合わせた旧経路の値）: 文字の入力欄は {@code line-height} と書体の normal の行の
     * 高さの大きい方、select は ascent + descent + 2、チェック類・range は固定、progress は 12。
     */
    private static float controlHeight(BoxNode n, LayoutSession s) {
        ReplacedInput r = n.replaced();
        switch (r.kind()) {
            case GAUGE -> { return 12; }
            case CHECK, RANGE -> { return LayoutMetrics.FALLBACK_REPLACED_SIZE; }
            default -> { }
        }
        boolean select = r.kind() == ReplacedContent.SELECT;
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
        float ratio = BoxSizing.usedRatio(st, in.ratio(), s); // aspect-ratio と内在の比（共通のサイジング核。BX-326 ④）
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
        return s.fragment(node, space, w, h).box(g, LayoutUnit.snap(ml)).inset(g.bL + g.pL, g.bT + g.pT)
                .baseline(borderBoxBaseline(node) ? h : textBaseline(node, space.writingMode, g.bT + g.pT, h - g.vdec(), s)).build();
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
        if (!n.replaced().drawsTextLine() || io.github.bulixengine.core.l2_document.css.style.WritingModes.isVertical(wm)) return Float.NaN;
        return Baselines.controlText(s.face(n.style), n.style.facts.fontStyle, insetTop, Math.max(0, contentH));
    }

    /**
     * 部品の見た目で描くチェックボックス・ラジオボタンと range は、ベースラインが枠線の箱の下端（下の余白を含めない。WebKit / Blink の
     * {@code RenderTheme::baselinePosition} と旧 {@code BlockLayoutEngine.atomicBaseline} と同じ）。他の置換要素は下の余白の端。
     */
    private static boolean borderBoxBaseline(BoxNode n) {
        ReplacedInput r = n.replaced();
        if (r == null) return false;
        if (r.kind() == ReplacedContent.RANGE) return true;
        var appearance = n.style.rare.appearance;
        return r.kind() == ReplacedContent.CHECK && appearance != null && appearance != io.github.bulixengine.core.l2_document.css.model.PropertyKeywords.Appearance.NONE;
    }

    /** 内在サイズ: 指定の幅が無ければ内在の幅（高さだけ指定された画像は比から）。min と max は同じ。 */
    @Override
    public MinMaxSizes computeMinMaxSizes(BoxNode node, MinMaxContext ctx, LayoutSession s) {
        Style st = node.style;
        BoxGeometry g = new BoxGeometry(st, Float.NaN, s);
        Intrinsic in = intrinsic(node, s);
        float ratio = BoxSizing.usedRatio(st, in.ratio(), s);
        float specH = g.specifiedHeight(st, ctx.availableBlockSize, s); // % は確定した包含ブロックのブロックの寸法が基準（BX-307B）
        if (!Float.isNaN(specH)) specH = g.clampHeight(st, specH, ctx.availableBlockSize, s);
        float w = !Float.isNaN(specH) && ratio > 0 ? g.widthFromHeight(st, ratio, specH) : in.w() + g.hdec();
        if (Float.isNaN(specH) && ratio > 0 && Float.isNaN(g.specifiedWidth(st, Float.NaN, s))) {
            w = transferred(g, st, ratio, w, ctx.availableBlockSize, s);
        }
        w = LayoutUnit.snap(w);
        // 比だけの SVG（幅も高さも指定が無い）: 幅は包含ブロックで決まるので min-content は縁だけ、max-content は既定の幅（CSS 2 §10.3.2 の
        // 包含ブロックが置換要素の幅に依る場合の 300px）。縮小して合わせる箱の中では使える幅までに収まる（WPT align-items-007）
        if (ratioOnly(node.replaced()) && Float.isNaN(specH) && Float.isNaN(g.specifiedWidth(st, Float.NaN, s))) {
            return new MinMaxSizes(LayoutUnit.snap(g.hdec()), w);
        }
        // 幅・最大の幅が % の置換要素は縮められる: min-content の寄与は 0（CSS Sizing 3 §5.2.2 compressible replaced elements）
        boolean compressible = CssLength.hasPercent(LogicalBox.width(st, s.writingMode()), st.box.exprs) || CssLength.hasPercent(LogicalBox.maxWidth(st, s.writingMode()), st.box.exprs);
        if (compressible) return new MinMaxSizes(LayoutUnit.snap(g.hdec()), w);
        // 部品（画像でない置換要素）に確定した min-width があれば、min-content はその値（旧 IntrinsicSizing と同じ。G7: min-width: 0 の
        // 入力欄は flex の項目の min-content の和に padding と border の分だけを寄与し、検索欄が細くなれる）
        if (!image(node) && CssLength.isDefinite(LogicalBox.minWidth(st, s.writingMode()), st.box.exprs)) {
            float min = BoxGeometry.len(st, LogicalBox.minWidth(st, s.writingMode()), Float.NaN, s);
            min = st.box.boxSizing == io.github.bulixengine.core.l2_document.css.model.CssKeywords.BoxSizing.BORDER_BOX
                    ? Math.max(min, g.hdec()) : min + g.hdec();
            return new MinMaxSizes(Math.min(w, LayoutUnit.snap(min)), w);
        }
        return new MinMaxSizes(w, w);
    }

    /** 画像・映像・ホストの場面（内在の大きさを持つ置換要素）か。部品（input・select ほか）でない。 */
    private static boolean image(BoxNode n) {
        ReplacedInput r = n.replaced();
        return r.kind() == ReplacedContent.EMBED || r.kind().image() || r.kind().host();
    }
}
