package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l3_layout.FormattingEngines;
import io.github.bulixengine.core.l3_layout.FragmentLayout;
import io.github.bulixengine.core.l3_layout.FragmentPipeline;
import io.github.bulixengine.core.l3_layout.flow_placement.WritingModeConverter;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.table_layout.ScrollableOverflow;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.BoxTreeCompiler;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * BX-170 の縦割りスパイクのハーネス（テスト用）。実 DOM（{@code HtmlDocument}）＋ BX-160 の実 {@code Style} を、旧 {@code LayoutBox} の経路を
 * 通さずに {@link BoxTreeCompiler} → {@link FragmentLayout} へ直接つなぐ。1 フレーム = 台帳の凍結 → コンパイル → 整形。
 */
public final class SpikeView {
    public final Document doc;
    public final InteractionState state = new InteractionState();
    final StyleSource styles;
    final FragmentPipeline pipeline;
    public final BoxTreeCompiler compiler;
    public final FragmentLayout layout;
    public final int vw, vh;
    BoxNode boxRoot;

    public BoxNode boxRoot() { return boxRoot; }
    private final FontResolver fonts;

    /** 読み込んだ HTML。 */
    public final String html;

    public SpikeView(String html, int vw, int vh) {
        this(html, vw, vh, FontResolver.FALLBACK);
    }

    public SpikeView(String html, int vw, int vh, FontResolver fonts) {
        this.html = html;
        this.vw = vw;
        this.vh = vh;
        this.fonts = fonts;
        this.doc = DocumentLoader.parseDocument(html, null, vw, vh);
        ((HtmlDocument) doc.root).setInteractionState(state);
        this.styles = new StyleSource(doc.sheet, state, null, vw, vh, fonts);
        this.pipeline = new FragmentPipeline(styles, FormattingEngines.session(fonts));
        this.compiler = pipeline.compiler();
        this.layout = pipeline.layout();
    }

    public ChangeLedger ledger() {
        return state.changeLedger();
    }

    /** 1 フレーム: 動いている節を台帳へ足し、台帳を凍結し、箱の木を増分で作り、整形する。 */
    public LayoutFragment frame() {
        styles.appendAnimating(ledger());
        ledger().freeze();
        LayoutFragment f = pipeline.frame(doc.root, ledger(), vw, vh);
        boxRoot = pipeline.boxRoot();
        return f;
    }

    /** 箱の木だけを作る（計測用）。 */
    public BoxNode compileOnly() {
        ledger().freeze();
        boxRoot = compiler.compile(doc.root, ledger());
        return boxRoot;
    }

    public HtmlNode byId(String id) {
        return doc.root.getNodeById(id);
    }

    public LayoutCache.Stats cacheStats() {
        return layout.session().cache().stats();
    }

    /** 同じ DOM をゼロから（前回の木もキャッシュも無しで）作った結果（FrameOracle 相当の独立の面）。 */
    public LayoutFragment scratch() {
        return new FragmentPipeline(new StyleSource(doc.sheet, state, null, vw, vh, fonts), FormattingEngines.session(fonts))
                .frame(doc.root, null, vw, vh);
    }

    /** 旧経路（{@code StandaloneHost}）を描画なしで回すためのバックエンド（比較・A/B 用）。 */
    static final class NullBackend implements io.github.bulixengine.core.l4_paint.RenderBackend {
        @Override public void render(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame frame) { }
        @Override public io.github.bulixengine.core.l1_base.raster.Pixmap pixmap() { throw new UnsupportedOperationException(); }
        @Override public float devicePixelRatio() { return 1f; }
    }

    // ---- ダンプ（絶対座標） ----

    /** 断片木を絶対座標の行の列にする（全再計算との比較用）。 */
    public static List<String> dump(LayoutFragment root) {
        List<String> out = new ArrayList<>();
        dump(root, 0, 0, 0, out);
        return out;
    }

    private static void dump(LayoutFragment f, float x, float y, int depth, List<String> out) {
        String name = f.box == null ? "(anon)" : f.box.node.tag + idOf(f.box.node);
        out.add(String.format(Locale.ROOT, "%s%s %.3f,%.3f %.3fx%.3f%s", "  ".repeat(depth), name, x, y, f.width, f.height,
                Float.isNaN(f.firstBaseline) ? "" : String.format(Locale.ROOT, " B%.3f", f.firstBaseline)));
        float cx = x + f.insetLeft, cy = y + f.insetTop;
        if (f.lines != null) {
            for (LineFragment l : f.lines) {
                StringBuilder sb = new StringBuilder();
                for (LinePiece p : l.pieces()) sb.append('[').append(p.string()).append('@').append(fmt(p.x())).append(']');
                for (LineFragment.Span sp : l.spans()) {
                    sb.append('{').append(sp.box().node.tag).append(idOf(sp.box().node)).append('@').append(fmt(sp.x())).append(',').append(fmt(sp.y()))
                            .append(' ').append(fmt(sp.width())).append('x').append(fmt(sp.height())).append(sp.startEdge() ? "<" : "").append(sp.endEdge() ? ">" : "").append('}');
                }
                out.add(String.format(Locale.ROOT, "%s| %.3f,%.3f %.3fx%.3f b%.3f %s", "  ".repeat(depth + 1), cx + l.x(), cy + l.y(), l.width(), l.height(), l.baseline(), sb));
                for (PlacedFragment a : l.atoms()) dump(a.frag(), cx + l.x() + a.x(), cy + l.y() + a.y(), depth + 2, out);
            }
        }
        if (f.flow != null) f.flow.forEach((c, x1, y1) -> dump(c, cx + x1, cy + y1, depth + 1, out));
        if (f.oof != null) for (PlacedFragment p : f.oof) dump(p.frag(), x + p.x(), y + p.y(), depth + 1, out);
    }

    private static String fmt(float v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    private static String idOf(HtmlNode n) {
        String id = n.getAttribute("id");
        return id != null ? "#" + id : "";
    }

    /**
     * {@code id} の要素の断片の物理の絶対位置 {x, y, w, h}（無ければ null）。断片は自分の書字方向の論理の軸で持つので、描画の出口と同じ
     * 写し（{@link WritingModeConverter}）で物理へ写して積む（BX-307）。
     */
    public static float[] find(LayoutFragment root, String id) {
        float[][] hit = {null};
        find(root, 0, 0, id, hit);
        return hit[0];
    }

    /** 断片 {@code f}（書字方向の根の外の断片なら中の断片）の物理の左上が {@code (x, y)}。 */
    private static void find(LayoutFragment f, float x, float y, String id, float[][] hit) {
        if (hit[0] != null) return;
        f = WritingModeConverter.content(f);
        int wm = f.space.writingMode;
        if (f.box != null && id.equals(f.box.node.getAttribute("id"))) {
            hit[0] = new float[]{x, y, WritingModeConverter.width(wm, f.width, f.height), WritingModeConverter.height(wm, f.width, f.height)};
            return;
        }
        LayoutFragment g = f;
        float cx = f.insetLeft, cy = f.insetTop;
        if (f.lines != null) {
            for (LineFragment l : f.lines) {
                for (PlacedFragment a : l.atoms()) {
                    float[] r = WritingModeConverter.rect(wm, cx + l.x() + a.x(), cy + l.y() + a.y(), a.frag().width, a.frag().height, g.width, g.height);
                    find(a.frag(), x + r[0], y + r[1], id, hit);
                }
            }
        }
        if (f.flow != null) f.flow.forEach((c, x1, y1) -> {
            float[] r = WritingModeConverter.rect(wm, cx + x1, cy + y1, c.width, c.height, g.width, g.height);
            find(c, x + r[0], y + r[1], id, hit);
        });
        if (f.oof != null) {
            for (PlacedFragment p : f.oof) {
                float[] r = WritingModeConverter.rect(wm, p.x(), p.y(), p.frag().width, p.frag().height, g.width, g.height);
                find(p.frag(), x + r[0], y + r[1], id, hit);
            }
        }
    }

    /** {@code id} の要素が class の {@code o} を持つなら、中身の到達範囲 {幅, 高さ}（{@link ScrollableOverflow}。無ければ null）。 */
    public float[] scrollRange(LayoutFragment root, String id) {
        LayoutFragment[] hit = {null};
        root.flow.forEach((c, x, y) -> scroller(c, id, hit));
        if (hit[0] == null) return null;
        ScrollableOverflow.Reach r = ScrollableOverflow.of(hit[0], new java.util.IdentityHashMap<>(), layout.session());
        return new float[]{r.scrollW(), r.scrollH()};
    }

    private static void scroller(LayoutFragment f, String id, LayoutFragment[] hit) {
        if (f.box != null && id.equals(f.box.node.getAttribute("id")) && "o".equals(f.box.node.getAttribute("class"))) hit[0] = f;
        if (hit[0] == null && f.flow != null) f.flow.forEach((c, x, y) -> scroller(c, id, hit));
    }

    /** {@code id} のインライン要素の行ごとの箱の絶対位置 {x, y, w, h, 開始端, 終了端}（行の順）。 */
    public static List<float[]> spans(LayoutFragment root, String id) {
        List<float[]> out = new ArrayList<>();
        spans(root, 0, 0, id, out);
        return out;
    }

    private static void spans(LayoutFragment f, float x, float y, String id, List<float[]> out) {
        float cx = x + f.insetLeft, cy = y + f.insetTop;
        if (f.lines != null) {
            for (LineFragment l : f.lines) {
                for (LineFragment.Span sp : l.spans()) {
                    if (id.equals(sp.box().node.getAttribute("id"))) {
                        out.add(new float[]{cx + l.x() + sp.x(), cy + l.y() + sp.y(), sp.width(), sp.height(), sp.startEdge() ? 1 : 0, sp.endEdge() ? 1 : 0});
                    }
                }
                for (PlacedFragment a : l.atoms()) spans(a.frag(), cx + l.x() + a.x(), cy + l.y() + a.y(), id, out);
            }
        }
        if (f.flow != null) f.flow.forEach((c, x1, y1) -> spans(c, cx + x1, cy + y1, id, out));
        if (f.oof != null) for (PlacedFragment p : f.oof) spans(p.frag(), x + p.x(), y + p.y(), id, out);
    }

    // ---- 文書 ----

    /** 文字の規則を混ぜた段落の並び（BX-181 のインライン・文字の変異用）。 */
    public static String inlineText(int count) {
        StringBuilder sb = new StringBuilder("<html><head><style>body{margin:8px;width:420px} p{margin:6px 0} .w{width:180px}</style></head><body>");
        String[] words = {"alpha", "beta", "東京", "へ", "gamma\tdelta", "eps", "行きましょう。", "zeta"};
        for (int i = 0; i < count; i++) {
            sb.append("<p id=\"p").append(i).append("\"").append(i % 3 == 0 ? " class=\"w\"" : "").append(">");
            for (int k = 0; k < 6 + i % 5; k++) {
                String w = words[(i * 7 + k * 3) % words.length];
                switch ((i + k) % 6) {
                    case 0 -> sb.append("<span>").append(w).append("</span> ");
                    case 1 -> sb.append("<b style=\"letter-spacing:1px\">").append(w).append("</b>");
                    case 2 -> sb.append(w).append("<wbr>");
                    case 3 -> sb.append("<span style=\"white-space:nowrap\">").append(w).append(" ").append(w).append("</span> ");
                    case 4 -> sb.append("<span style=\"display:inline-block;padding:1px\">").append(w).append("</span>");
                    default -> sb.append(w).append(i % 2 == 0 ? " " : "<br>");
                }
            }
            sb.append("</p>");
        }
        return sb.append("</body></html>").toString();
    }

    public static String largeList(int count) {
        StringBuilder sb = new StringBuilder(count * 80 + 256);
        sb.append("<html><head><style>body { margin: 8px; } ul { list-style: none; padding: 0; } li { padding: 4px; border-bottom: 1px solid #ccc; }</style></head><body>");
        sb.append("<div id=\"scroller\" style=\"height: 400px; overflow-y: auto;\"><ul id=\"list\">");
        for (int i = 1; i <= count; i++) {
            sb.append("<li id=\"item-").append(i).append("\">Row item #").append(i).append(" with description text</li>");
        }
        return sb.append("</ul></div></body></html>").toString();
    }

    private static final String[] PALETTE = {"#fff", "#eef", "#fee", "#efe", "#ffe", "#eff", "#fef", "#dde", "#edd", "#ded", "#eed"};
    private static final String[] BORDER = {"#ccc", "#99c", "#c99", "#9c9", "#cc9", "#9cc", "#c9c", "#888"};
    private static final String LOREM = "alpha beta gamma delta epsilon zeta eta theta iota kappa ";

    /** {@code MemoryAndLatencyGate.variedList} と同じ構造。 */
    public static String variedList(int count) {
        StringBuilder sb = new StringBuilder(count * 240 + 256);
        sb.append("<html><head><style>body { margin: 8px; } ul { list-style: none; padding: 0; } li { border-bottom: 1px solid #ccc; } li:hover { color: #c00 !important; }</style></head><body>");
        sb.append("<div id=\"scroller\" style=\"height: 400px; overflow-y: auto;\"><ul id=\"list\">");
        for (int i = 1; i <= count; i++) {
            int pad = 2 + (i * 7) % 9, mb = i % 5, bl = (i * 3) % 5, fs = 80 + (i * 5) % 6 * 10;
            sb.append("<li id=\"item-").append(i).append("\" style=\"padding:").append(pad).append("px ").append(pad + (i % 4)).append("px;margin-bottom:")
                    .append(mb).append("px;background:").append(PALETTE[(i * 3) % PALETTE.length]).append(";border-left:").append(bl).append("px solid ")
                    .append(BORDER[i % BORDER.length]).append(";border-bottom:").append(1 + i % 3).append("px solid ").append(BORDER[(i * 5) % BORDER.length])
                    .append(";font-size:").append(fs).append("%").append(i % 6 == 0 ? ";color:#224" : "").append("\">");
            sb.append("Row item #").append(i).append(" ").append(LOREM.repeat(1 + (i * 13) % 6));
            if (i % 3 == 0) sb.append("<span style=\"background:").append(PALETTE[i % PALETTE.length]).append(";padding:1px ").append(2 + i % 5).append("px;border-radius:").append(i % 4).append("px\">tag").append(i % 7).append("</span>");
            if (i % 4 == 0) sb.append(" <b>bold ").append(i % 10).append("</b>");
            if (i % 7 == 0) sb.append("<div style=\"margin-top:").append(i % 5).append("px;padding-left:").append(4 + i % 11).append("px;color:#666;font-size:").append(70 + i % 4 * 10).append("%\">sub ").append(i).append(" ").append(LOREM.repeat(1 + i % 3)).append("</div>");
            sb.append("</li>");
        }
        return sb.append("</ul></div></body></html>").toString();
    }

    /**
     * 深さ {@code depth} の入れ子 flex（各段: row・{@code flex-grow}・{@code flex-wrap}・内容基準の基準の大きさ）。
     * 葉は {@code leaf-<段>-<番号>}、各段の容器は {@code f<段>-<番号>}。
     */
    public static String nestedFlex(int depth, int fanout) {
        return nestedFlex(depth, fanout, false);
    }

    /**
     * {@code uneven} なら、番号の末尾が 1 の葉に経路ごとに違う高さを与えて兄弟の部分木の高さを不ぞろいにする。各段の row が短い項目を stretch で
     * 測り直し（pass 2）、伸びた column がさらに中の項目を flex-grow で測り直す、という 2 パスが段ごとに連鎖する。
     */
    public static String nestedFlex(int depth, int fanout, boolean uneven) {
        StringBuilder sb = new StringBuilder("<html><head><style>body{margin:0} .f{display:flex;flex-wrap:wrap;padding:2px;border:1px solid #888}"
                + " .c{display:flex;flex-direction:column;padding:1px} .g{flex-grow:1} .leaf{padding:1px 3px}</style></head><body>");
        nest(sb, depth, fanout, "0", uneven);
        return sb.append("</body></html>").toString();
    }

    private static void nest(StringBuilder sb, int depth, int fanout, String path, boolean uneven) {
        if (depth == 0) {
            String h = uneven && path.endsWith("1") ? " style=\"height:" + (12 + (path.hashCode() & 0x7fff) % 23) + "px\"" : "";
            sb.append("<span class=\"leaf\" id=\"leaf-").append(path).append("\"").append(h).append(">leaf ").append(path).append(" text</span>");
            return;
        }
        String cls = depth % 2 == 0 ? "f" : "c";
        sb.append("<div class=\"").append(cls).append(" g\" id=\"f").append(path).append("\">");
        for (int i = 0; i < fanout; i++) nest(sb, depth - 1, fanout, path + i, uneven);
        sb.append("</div>");
    }
}
