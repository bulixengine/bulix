package io.github.bulixengine.core.l4_paint.scene_building.display_scene;

import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.ImageLayers;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.BoxPaint;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import java.util.Objects;

/**
 * キャンバスの背景（CSS Backgrounds 3 §2.11。BX-399C: 以前は描画と描き直す範囲が、走査のたびに html・body の層からスタイルを読んで決めた）:
 * 背景を譲る要素（背景を持つ html、無ければ背景を持つ body）と、塗る色・画像。{@link DisplayScene} がシーンを作るときに 1 度だけ解く。
 *
 * <p>背景を譲った要素の箱（自分の箱に背景を描かない）と、画像を根のグループの中に描く根の要素の箱は、キャンバスの大きさに依って走査のたびに
 * 命令を作るので、その入力 {@link BoxPaint} もここで持つ。</p>
 */
public final class CanvasBackground {
    /** 背景を譲る要素の層。 */
    public final SceneLayer source;
    /** 根の要素（html）の層。画像の大きさと位置の基準（無ければ null で、{@link #source} が基準）。 */
    public final SceneLayer root;
    /** 塗る色（currentcolor を解いた値）。 */
    public final int color;
    /** 背景の画像の層があるか。 */
    public final boolean images;
    private final BoxPaint sourceBox, rootBox;

    private CanvasBackground(SceneLayer source, SceneLayer root) {
        Style st = source.source().box.style;
        this.source = source;
        this.root = root;
        this.color = st.backgroundColor();
        this.images = !ImageLayers.isNone(st.visual.backgroundImage);
        this.sourceBox = BoxPaint.of(source);
        this.rootBox = root == null || root == source || !images ? sourceBox : BoxPaint.of(root);
    }

    /**
     * 文書の根の層 {@code top} のキャンバスの背景（文書の根でないか、どちらの要素も背景を持たなければ null）。背景を持つかは算出値で決め
     * （{@code html} の {@code background: transparent} は持たない。以前は宣言の有無で決め、body の背景が伝わらなかった。BX-323B の 5）、html か body に
     * {@code contain} があれば body からは譲らない（CSS Contain 2 §3）。
     */
    static CanvasBackground of(SceneLayer top) {
        if (top.def().role() != ElementRole.DOCUMENT) return null;
        SceneLayer html = childWithRole(top, ElementRole.HTML);
        if (html != null && hasBackground(html)) return new CanvasBackground(html, html);
        SceneLayer body = childWithRole(html != null ? html : top, ElementRole.BODY);
        if (body == null || !hasBackground(body) || contained(body) || html != null && contained(html)) return null;
        return new CanvasBackground(body, html);
    }

    private static SceneLayer childWithRole(SceneLayer parent, ElementRole role) {
        for (SceneChunk c : parent.children.chunks) {
            for (SceneLayer child : c.layers) if (child.def().role() == role) return child;
        }
        return null;
    }

    private static boolean hasBackground(SceneLayer l) {
        Style st = l.source().box.style;
        return st.backgroundColor() >>> 24 != 0 || !ImageLayers.isNone(st.visual.backgroundImage);
    }

    private static boolean contained(SceneLayer l) { return l.source().box.style.facts.containment != 0; }

    /** 背景を譲った要素の、命令を作る入力。 */
    public BoxPaint sourceBox() { return sourceBox; }

    /** 画像の基準の根の要素の、命令を作る入力（画像が無いか html が無ければ {@link #sourceBox}）。 */
    public BoxPaint rootBox() { return rootBox; }

    /** 画像を根の要素のグループの中（根の要素の自分の背景として）に描くか: 根の要素が合成の効果を持つ（Compositing 1 §3.3。BX-323B ②）。 */
    public boolean insideRootGroup() { return images && root != null && root.effects() != null; }

    /** 塗る色が同じか（どちらかが null なら、両方が null のときだけ）。 */
    public static boolean sameColor(CanvasBackground a, CanvasBackground b) {
        return a == b || a != null && b != null && a.color == b.color;
    }

    /**
     * 前と今のフレームで画像が同じ所に同じに描かれるか: 画像の書き方と、基準の根の要素の箱（位置・大きさ・枠・余白）と、画像の固有の大きさ
     * （取得が済んだ画像）が同じ（BX-323B ②。画像はキャンバスの全面に敷くので、根の箱だけを描き直しても足りない）。根のグループの中に描くなら、
     * 根の箱だけの描き直しでは足りないので偽。
     */
    public static boolean sameImages(CanvasBackground a, CanvasBackground b) {
        boolean ia = a != null && a.images, ib = b != null && b.images;
        if (!ia && !ib) return true;
        if (ia != ib || b.insideRootGroup()) return false;
        SceneLayer x = a.root, y = b.root;
        if ((x == null) != (y == null)) return false;
        if (x != y && !(x.x == y.x && x.y == y.y && x.w == y.w && x.h == y.h && x.edges().sameInset(y.edges()))) return false;
        return a.sourceBox.style.typed().visual == b.sourceBox.style.typed().visual && a.source.textColor == b.source.textColor
                && Objects.equals(a.sourceBox.box.extras.images(), b.sourceBox.box.extras.images());
    }
}
