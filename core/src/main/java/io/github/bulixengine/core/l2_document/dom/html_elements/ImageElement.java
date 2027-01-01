package io.github.bulixengine.core.l2_document.dom.html_elements;

import io.github.bulixengine.api.html.HTMLImageElement;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeDocument;
import io.github.bulixengine.core.l2_document.dom.resource_loading.ImageLoad;
import org.jetbrains.annotations.Nullable;

/** {@code <img>}。読み込みと答えは {@link ImageLoad} が持ち、ここは属性の変化と文書の出入りを渡して、公開の型を足すだけ。 */
final class ImageElement extends HtmlElement implements HTMLImageElement, ImageLoad.Holder {
    private final ImageLoad load = new ImageLoad(this);

    ImageElement(String tag) { super(tag); }

    @Override public ImageLoad imageLoad() { return load; }

    @Override
    protected void attributeWritten(String name, @Nullable String value) {
        super.attributeWritten(name, value);
        load.attributeWritten(name);
    }

    @Override protected void documentEntered(@Nullable NodeDocument document) { load.entered((DocumentContext) document); }

    // ---- HTMLImageElement

    @Override public String getSrc() { return HtmlElementKinds.reflect(this, "src"); }

    @Override public void setSrc(String src) { setAttribute("src", src == null ? "" : src); }

    @Override public String getSrcset() { return HtmlElementKinds.reflect(this, "srcset"); }

    @Override public void setSrcset(String srcset) { setAttribute("srcset", srcset == null ? "" : srcset); }

    @Override public String getSizes() { return HtmlElementKinds.reflect(this, "sizes"); }

    @Override public void setSizes(String sizes) { setAttribute("sizes", sizes == null ? "" : sizes); }

    @Override public String getAlt() { return HtmlElementKinds.reflect(this, "alt"); }

    @Override public void setAlt(String alt) { setAttribute("alt", alt == null ? "" : alt); }

    @Override public String getCurrentSrc() { return load.currentSrc(); }

    @Override public boolean isComplete() { return load.isComplete(); }

    @Override public int getNaturalWidth() { return load.naturalWidth(); }

    @Override public int getNaturalHeight() { return load.naturalHeight(); }
}
