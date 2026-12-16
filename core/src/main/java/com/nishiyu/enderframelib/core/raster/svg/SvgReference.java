package com.nishiyu.enderframelib.core.raster.svg;

import com.nishiyu.enderframelib.core.css.StyleSheet;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeType;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Path2D;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 文書の要素の {@code clip-path: url(#id)}・{@code mask-image: url(#id)} が指す文書の中の {@code <clipPath>}・{@code <mask>} の不変の写し
 * （CSS Masking 1 §6.1・§7.1。M9-3B ②）。箱を作るときに 1 度だけ部分木と規則の宣言を写し（{@link SvgSnapshot}）、シーンと描画は写しだけを読む
 * （生きた DOM を読まない。決定 F）。
 *
 * <p>座標は参照する要素の枠の箱が基準（左上が原点、1 単位が CSS px。{@code objectBoundingBox} の 0〜1 は枠の箱の幅と高さ）。長さの割合も
 * 枠の箱に対して解く。何が壊れていたか: 以前は {@code url(#id)} を読まず、{@code clip-path} は切らず、{@code mask-image} は届かない画像として
 * 層を描かなかった（WPT の {@code clip-path-element-userSpaceOnUse-*}・{@code mask-image-3*}）。</p>
 */
public final class SvgReference {

    /** 参照先の種類。{@code <clipPath>}・{@code <mask>} 以外の要素は写さない（{@link #of} が null）。 */
    private enum Kind { CLIP_PATH, MASK }

    /** 曲線を辺にする許容誤差（参照する要素の座標の px）。 */
    private static final double TOLERANCE = 0.2;

    private final Kind kind;
    private final SvgSnapshot snapshot;

    private SvgReference(Kind kind, SvgSnapshot snapshot) {
        this.kind = kind;
        this.snapshot = snapshot;
    }

    /**
     * 要素 {@code target} の写し。{@code <clipPath>}・{@code <mask>} でなければ（null を含む）null。{@code sheet} は文書の作者のスタイルシート、
     * {@code images} は中の要素のマスクの層の文書の外の画像を引く口（{@link SvgSnapshot#copyOf}。null なら引かない）。内容と規則と引いた画像が
     * {@code prev} と同じなら {@code prev}。
     */
    public static SvgReference of(HtmlNode target, StyleSheet sheet, Function<String, SvgSnapshot.Image> images, SvgReference prev) {
        if (target == null || target.nodeType != NodeType.ELEMENT) return null;
        Kind kind = switch (target.tag) {
            case "clippath" -> Kind.CLIP_PATH;
            case "mask" -> Kind.MASK;
            default -> null;
        };
        if (kind == null) return null;
        SvgSnapshot s = SvgSnapshot.copyOf(target, sheet, images, prev != null && prev.kind == kind ? prev.snapshot : null);
        return prev != null && prev.kind == kind && prev.snapshot == s ? prev : new SvgReference(kind, s);
    }

    /** {@code <clipPath>} の写しか。 */
    public boolean isClipPath() {
        return kind == Kind.CLIP_PATH;
    }

    /** {@code <mask>} の写しか。 */
    public boolean isMask() {
        return kind == Kind.MASK;
    }

    /** 中の要素のマスクの層が文書の外の画像を引くか（画像が届いたら参照の表が写し直す。{@link SvgSnapshot#referencesImages}）。 */
    public boolean referencesImages() {
        return snapshot.referencesImages();
    }

    /** 部分木の外を指した id（{@link SvgSnapshot#outsideIds}。参照の表が引いた要素の変化を見る）。 */
    public String[] outsideIds() {
        return snapshot.outsideIds();
    }

    /** 内容の署名（同じ署名・大きさなら同じ形と画素）。 */
    public long signature() {
        return snapshot.signature();
    }

    /** 切る形: 辺の列 {@code [ax, ay, bx, by, ...]}（枠の箱の左上が原点）と、塗りの規則が {@code evenodd} か。辺が無ければ全てを切る。 */
    public record ClipGeometry(float[] edges, boolean evenOdd) {}

    /**
     * {@code <clipPath>} の形を枠の箱 {@code w × h} で解く。子が 1 つならその子の {@code clip-rule}、2 つ以上なら子ごとに向きを内側が正の巻き数に
     * そろえて {@code nonzero} で重ねる（子の和集合。自分と交わる {@code evenodd} の子が 2 つ以上あるときだけ近似）。
     */
    public ClipGeometry clip(float w, float h) {
        if (kind != Kind.CLIP_PATH) return null;
        HtmlNode cp = snapshot.root();
        boolean bbox = "objectboundingbox".equals(SvgClipPaths.prop(cp, "clippathunits", Map.of()));
        Matrix2D toBox = bbox ? Matrix2D.scale(w, h) : Matrix2D.IDENTITY;
        List<SvgClipPaths.Child> kids = SvgClipPaths.children(cp, snapshot.declared(), ids(cp), bbox ? 1 : w, bbox ? 1 : h);
        float[][] parts = new float[kids.size()][];
        int total = 0;
        for (int i = 0; i < parts.length; i++) {
            parts[i] = edges(kids.get(i).path(), toBox, kids.size() > 1);
            total += parts[i].length;
        }
        float[] out = new float[total];
        int at = 0;
        for (float[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return new ClipGeometry(out, kids.size() == 1 && kids.getFirst().evenOdd());
    }

    /** パスを {@code m} で写して辺の列にする。{@code orient} なら囲む面積が負の向き（時計回りでない）を裏返す。 */
    private static float[] edges(Path2D path, Matrix2D m, boolean orient) {
        List<Path2D.Polyline> lines = path.flatten(m, TOLERANCE);
        int n = 0;
        for (Path2D.Polyline l : lines) if (l.count() >= 2) n += l.count();
        float[] e = new float[n * 4];
        int k = 0;
        double area = 0;
        for (Path2D.Polyline l : lines) {
            int c = l.count();
            if (c < 2) continue;
            for (int i = 0; i < c; i++) { // 塗りの形は閉じる（最後の点から最初の点へ）
                int j = (i + 1) % c;
                e[k++] = (float) l.x(i);
                e[k++] = (float) l.y(i);
                e[k++] = (float) l.x(j);
                e[k++] = (float) l.y(j);
                area += l.x(i) * l.y(j) - l.x(j) * l.y(i);
            }
        }
        if (orient && area < 0) {
            for (int i = 0; i < e.length; i += 4) {
                float ax = e[i], ay = e[i + 1];
                e[i] = e[i + 2];
                e[i + 1] = e[i + 3];
                e[i + 2] = ax;
                e[i + 3] = ay;
            }
        }
        return e;
    }

    /**
     * {@code <mask>} の領域 {@code {x, y, w, h}}（枠の箱 {@code w × h} の左上が原点。{@code maskUnits} の既定は {@code objectBoundingBox} の
     * −10%・−10%・120%・120%）。幅か高さが 0 以下なら null（何も通さない）。
     */
    public float[] maskRegion(float w, float h) {
        if (kind != Kind.MASK) return null;
        HtmlNode m = snapshot.root();
        boolean user = "userspaceonuse".equals(SvgClipPaths.prop(m, "maskunits", Map.of()));
        double x = unit(m.getAttribute("x"), -0.1, w, user), y = unit(m.getAttribute("y"), -0.1, h, user);
        double rw = unit(m.getAttribute("width"), 1.2, w, user), rh = unit(m.getAttribute("height"), 1.2, h, user);
        return rw > 0 && rh > 0 ? new float[]{(float) x, (float) y, (float) rw, (float) rh} : null;
    }

    /** {@code objectBoundingBox} なら数と割合（1 に対する）を箱の寸法 {@code ref} に掛け、{@code userSpaceOnUse} なら長さ（割合は {@code ref} に対して）。 */
    private static double unit(String s, double def, double ref, boolean user) {
        return user ? SvgSize.length(s, def * ref, ref, 16) : SvgSize.length(s, def, 1, 16) * ref;
    }

    /** {@code mask-mode: match-source} で明るさを使うか（{@code mask-type} が {@code alpha} でなければ明るさ。CSS Masking 1 §7.4）。 */
    public boolean luminanceType() {
        return kind == Kind.MASK && !"alpha".equals(SvgClipPaths.prop(snapshot.root(), "mask-type", snapshot.declared()));
    }

    /**
     * {@code <mask>} の中身を領域 {@code region}（{@link #maskRegion}）について {@code pxW × pxH} に描き、マスクの値を不透明度に持つ白の画素にする
     * （{@code luminance} なら明るさ × 不透明度、でなければ不透明度）。{@code w × h} は枠の箱（{@code maskContentUnits} の
     * {@code objectBoundingBox} と長さの割合の基準）。
     */
    public Pixmap renderMask(int pxW, int pxH, float[] region, float w, float h, boolean luminance, int currentColor, FontResolver fonts,
                             GradientPainter gradients) {
        if (kind != Kind.MASK) return null;
        HtmlNode m = snapshot.root();
        boolean bbox = "objectboundingbox".equals(SvgClipPaths.prop(m, "maskcontentunits", Map.of()));
        Matrix2D toPixels = Matrix2D.scale(pxW / region[2], pxH / region[3]).multiply(Matrix2D.translate(-region[0], -region[1]));
        if (bbox) toPixels = toPixels.multiply(Matrix2D.scale(w, h));
        Pixmap p = SvgRenderer.renderContent(m, pxW, pxH, toPixels, bbox ? 1 : w, bbox ? 1 : h, currentColor, fonts, gradients, snapshot);
        SvgEffects.toMaskAlpha(p, luminance); // 乗算済みの値の明るさ = 明るさ × 不透明度（SVG の中の mask と同じ式）
        return p;
    }

    /** 写しの木の {@code id} の表（{@code <use>} の参照先）。 */
    private static Map<String, HtmlNode> ids(HtmlNode root) {
        Map<String, HtmlNode> out = new HashMap<>();
        collect(root, out, 0);
        return out;
    }

    private static void collect(HtmlNode n, Map<String, HtmlNode> out, int depth) {
        if (depth > 128 || n.nodeType != NodeType.ELEMENT) return;
        String id = n.getAttribute("id");
        if (id != null && !id.isEmpty()) out.putIfAbsent(id, n);
        for (HtmlNode c : n.children()) collect(c, out, depth + 1);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SvgReference r && r.kind == kind && r.snapshot.equals(snapshot);
    }

    @Override
    public int hashCode() {
        return 31 * kind.hashCode() + snapshot.hashCode();
    }
}
