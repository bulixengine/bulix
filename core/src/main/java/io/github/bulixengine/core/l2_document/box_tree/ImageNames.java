package io.github.bulixengine.core.l2_document.box_tree;

import io.github.bulixengine.core.l2_document.box_tree.generated_content.PseudoBoxes;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxExtras;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_node.LayerImages;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_types.MarkerRules;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.ImageLayers;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.svg.SvgSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 箱 1 つが使う画像の名前（BX-404。使い終えた画像をホストへ知らせるのに数える）: 箱の組み立てと描画がビューの画像の読み方に聞く名前で、まだ読めていない画像も
 * 入る。同じ箱はいつも同じ名前を同じ数だけ渡す（足した数を、同じ箱で引ける）。ビューの読み方に聞く画像を増やしたら、ここにも足す（枠線の画像はまだ聞かない。
 * 計画書 §1.2 の不具合 78）。
 */
public final class ImageNames {
    private ImageNames() { }

    /** 箱 {@code b} が使う画像の名前を {@code out} へ渡す（子の箱と、流れの外のマーカーは含まない。同じ名前が 2 度来ることがある）。 */
    public static void of(BoxNode b, Consumer<String> out) {
        if (b.kind == BoxKind.NONE || b.kind == BoxKind.TEXT) return;
        layers(b.style, out);
        if (MarkerRules.listItem(b.style)) urls(b.style.inherited.listStyleImage, out);
        if (b.pseudo != BoxNode.Pseudo.NONE) PseudoBoxes.imageNames(b.style.rare.content, out);
        SvgSnapshot svg = b.values.svg();
        if (svg != null) svg.imageNames(out);
        BoxExtras e = b.extras;
        if (e == BoxExtras.NONE) return;
        layers(e.firstLine(), out); // ::first-letter は、自分の箱を持つ
        if (e.replaced() != null && !e.replaced().source().isEmpty()) out.accept(e.replaced().source());
        if (e.images() != null) e.images().referencedNames(out);
        if (e.clip() != null) e.clip().imageNames(out);
    }

    private record Generated(HtmlNode node, BoxNode.Pseudo pseudo) { }

    /** 前と今の木で、同じ所の箱を照らす鍵（節か、その疑似要素）。 */
    public static Object place(BoxNode b) {
        return b.pseudo == BoxNode.Pseudo.NONE && b.node != null ? b.node : new Generated(b.node, b.pseudo);
    }

    private static void layers(Style style, Consumer<String> out) {
        if (style == null) return;
        urls(style.visual.backgroundImage, out);
        urls(style.visual.maskImage, out);
    }

    private static void urls(ImageLayers layers, Consumer<String> out) {
        if (!LayerImages.hasUrl(layers)) return;
        List<String> urls = new ArrayList<>(2);
        layers.collectUrls(urls);
        urls.forEach(out);
    }
}
