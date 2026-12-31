package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l1_base.media.image_request.ImageAnswer;
import io.github.bulixengine.core.l1_base.media.image_request.ImageChoice;
import io.github.bulixengine.core.l1_base.media.image_request.ImageRequest;
import io.github.bulixengine.core.l1_base.media.image_request.ImageResult;
import io.github.bulixengine.web.HTMLImageElement;
import org.jetbrains.annotations.Nullable;

/**
 * {@code <img>}（BX-397）。候補の属性か文書が変わると選び直しを頼み（{@link ResourceLoads#changed}。HTML §4.8.4.3.5 update the image data の、マイクロタスクを
 * 待つ所から後ろ）、結果が届いたら {@code load} か {@code error} を受ける。{@code complete}・{@code naturalWidth} もその結果から答える。
 * 描く絵とは別の答え: 箱の無い（表示していない・木の外の）画像も要求し、イベントを受ける。
 */
final class ImageElement extends HtmlElement implements HTMLImageElement {

    /** 要求 1 つ。結果を受け取ったら読み口を手放す（要素を持ち続ける利用者から、ビューの画像の読み手へ届かないように）。 */
    private static final class Request extends ResourceLoads.Load {
        final ImageElement img;
        /** 選んだ候補（候補が 1 つも無ければ {@code url} は空で、結果は失敗）。 */
        final String url;
        final double density;
        final boolean fromHost;
        @Nullable private ImageAnswer answer;
        /** 要素が結果を受け取ったか・読めたか・固有の画素数。 */
        boolean settled, loaded;
        int width, height;

        Request(ImageElement img, @Nullable ImageRequest asked) {
            super(img);
            this.img = img;
            url = asked == null ? "" : asked.choice().url();
            density = asked == null ? 1 : asked.choice().density();
            answer = asked == null ? ImageAnswer.settled(ImageResult.FAILED) : asked.answer();
            fromHost = answer.fromHost();
        }

        @Override boolean current() { return img.request == this && !img.stale; }

        @Override boolean ready() { return answer != null && answer.get() != null; }

        @Override
        String settle() {
            settled = true;
            take(answer.get());
            release();
            return loaded ? "load" : "error";
        }

        void take(ImageResult r) {
            loaded = r.loaded();
            width = loaded ? r.width() : 0;
            height = loaded ? r.height() : 0;
        }

        @Override void release() { answer = null; }
    }

    /** 今の要求（候補の属性が無ければ null）。選び直すまでは前の要求のままで、値はそれから答える。 */
    @Nullable private Request request;
    /** 属性か文書が変わって、まだ選び直していない（前の要求の結果は、もう誰にも知らせない）。 */
    private boolean stale;

    ImageElement(String tag) { super(tag); }

    /** 候補の属性 {@code name} を書いたか消した（同じ値でも読み直す）。 */
    void attributeWritten(String name) {
        if (!name.equals("src") && !name.equals("srcset") && !(name.equals("sizes") && hasAttribute("srcset"))) return;
        entered(DocumentLink.find(this));
    }

    /** この要素の文書が {@code doc} になった（解析・複製・{@code adoptNode}）か、候補の属性が変わった。 */
    void entered(@Nullable HtmlDocument doc) {
        stale = hasAttribute("src") || hasAttribute("srcset");
        if (!stale) {
            if (request != null && doc != null) doc.loads().moved(this);
            request = null;
        } else if (doc != null) {
            doc.loads().changed(this);
        }
    }

    /** 木に入った・木から外れた（{@code doc} の索引から。BX-404）。 */
    void connectionChanged(HtmlDocument doc) {
        if (request != null) doc.loads().moved(this);
    }

    /**
     * 文書 {@code doc} の中で、要求が使っている画像の名前（無ければ null。BX-404）: 木の中の {@code <img>} は、箱が無くても今の要求の画像を使っている。木の外では、
     * 結果を待つ間だけ（箱を持つ所へ入れば、箱が数える）。
     */
    @Nullable
    String used(HtmlDocument doc) {
        if (request == null || request.url.isEmpty() || DocumentLink.find(this) != doc) return null;
        return !request.settled || isConnected() ? request.url : null;
    }

    /** 候補を選び、前と違えば（属性が変わったなら、同じでも）要求する。 */
    void select(ResourceLoads loads) {
        boolean asked = stale;
        stale = false;
        String src = getAttribute("src"), srcset = getAttribute("srcset");
        loads.responsive(this, srcset != null && !srcset.isBlank());
        if (src == null && srcset == null) return; // 選び直しを頼んだ後に消した
        ImageChoice before = request != null && !request.url.isEmpty() ? new ImageChoice(request.url, request.density) : null;
        ImageRequest next = ownerDocument.owner().image(src, srcset, getAttribute("sizes"), asked ? null : before);
        if (!asked && next == null) return; // 画面の大きさが変わっても、同じ候補
        ask(loads, next);
    }

    /** ホストが画像の中身を替えた: 待っていた・失敗した画像は聞き直して結果を知らせ、読めていた画像は寸法だけを黙って替える。 */
    void hostChanged(ResourceLoads loads) {
        if (stale || request == null || request.url.isEmpty()) return;
        ImageAnswer again = ownerDocument.owner().imageAgain(request.url, request.fromHost);
        if (again == null) return;
        ImageResult now = again.get();
        if (request.loaded) {
            if (now != null && now.loaded()) request.take(now);
        } else if (!request.settled || now != ImageResult.FAILED) {
            ask(loads, new ImageRequest(new ImageChoice(request.url, request.density), again));
        }
    }

    private void ask(ResourceLoads loads, @Nullable ImageRequest next) {
        request = new Request(this, next);
        loads.await(request);
        loads.moved(this);
    }

    // ---- HTMLImageElement

    @Override public String getSrc() { return HtmlElementKinds.reflect(this, "src"); }

    @Override public void setSrc(String src) { setAttribute("src", src == null ? "" : src); }

    @Override public String getSrcset() { return HtmlElementKinds.reflect(this, "srcset"); }

    @Override public void setSrcset(String srcset) { setAttribute("srcset", srcset == null ? "" : srcset); }

    @Override public String getSizes() { return HtmlElementKinds.reflect(this, "sizes"); }

    @Override public void setSizes(String sizes) { setAttribute("sizes", sizes == null ? "" : sizes); }

    @Override public String getAlt() { return HtmlElementKinds.reflect(this, "alt"); }

    @Override public void setAlt(String alt) { setAttribute("alt", alt == null ? "" : alt); }

    @Override
    public String getCurrentSrc() {
        return request != null && request.settled ? request.url : "";
    }

    @Override
    public boolean isComplete() {
        if (!hasAttribute("srcset") && getSrc().isEmpty()) return true;
        return !stale && request != null && request.settled;
    }

    @Override public int getNaturalWidth() { return request != null ? natural(request.width) : 0; }

    @Override public int getNaturalHeight() { return request != null ? natural(request.height) : 0; }

    private int natural(int pixels) {
        return (int) Math.round(pixels / (request.density > 0 ? request.density : 1));
    }
}
