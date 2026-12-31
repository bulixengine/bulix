package io.github.bulixengine.core.l2_document.dom.resource_loading;

import io.github.bulixengine.core.l1_base.media.image_request.ImageAnswer;
import io.github.bulixengine.core.l1_base.media.image_request.ImageChoice;
import io.github.bulixengine.core.l1_base.media.image_request.ImageRequest;
import io.github.bulixengine.core.l1_base.media.image_request.ImageResult;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.node_tree.DocumentLink;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

/**
 * {@code <img>} 1 つの読み込み（BX-397）。候補の属性か文書が変わると選び直しを頼み（{@link ResourceLoads#changed}。HTML §4.8.4.3.5 update the image data の、
 * マイクロタスクを待つ所から後ろ）、結果が届いたら {@code load} か {@code error} を受ける。{@code complete}・{@code naturalWidth} もその結果から答える。
 * 描く絵とは別の答え: 箱の無い（表示していない・木の外の）画像も要求し、イベントを受ける。
 */
public final class ImageLoad {

    /** 画像を読む節。 */
    public interface Holder {
        ImageLoad imageLoad();
    }

    /** 要求 1 つ。結果を受け取ったら読み口を手放す（要素を持ち続ける利用者から、ビューの画像の読み手へ届かないように）。 */
    static final class Request extends ResourceLoads.Load {
        final ImageLoad load;
        /** 選んだ候補（候補が 1 つも無ければ {@code url} は空で、結果は失敗）。 */
        final String url;
        final double density;
        final boolean fromHost;
        @Nullable private ImageAnswer answer;
        /** 要素が結果を受け取ったか・読めたか・固有の画素数。 */
        boolean settled, loaded;
        int width, height;

        Request(ImageLoad load, @Nullable ImageRequest asked) {
            super(load.image);
            this.load = load;
            url = asked == null ? "" : asked.choice().url();
            density = asked == null ? 1 : asked.choice().density();
            answer = asked == null ? ImageAnswer.settled(ImageResult.FAILED) : asked.answer();
            fromHost = answer.fromHost();
        }

        @Override boolean current() { return load.request == this && !load.stale; }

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

    final HtmlNode image;
    /** 今の要求（候補の属性が無ければ null）。選び直すまでは前の要求のままで、値はそれから答える。 */
    @Nullable private Request request;
    /** 属性か文書が変わって、まだ選び直していない（前の要求の結果は、もう誰にも知らせない）。 */
    private boolean stale;

    public ImageLoad(HtmlNode image) { this.image = image; }

    /** 候補の属性 {@code name} を書いたか消した（同じ値でも読み直す）。 */
    public void attributeWritten(String name) {
        if (!name.equals("src") && !name.equals("srcset") && !(name.equals("sizes") && image.hasAttribute("srcset"))) return;
        entered(DocumentContext.of(image));
    }

    /** この要素の文書が {@code doc} になった（解析・複製・{@code adoptNode}）か、候補の属性が変わった。 */
    public void entered(@Nullable DocumentContext doc) {
        stale = image.hasAttribute("src") || image.hasAttribute("srcset");
        if (!stale) {
            if (request != null && doc != null) ResourceLoads.of(doc).moved(this);
            request = null;
        } else if (doc != null) {
            ResourceLoads.of(doc).changed(this);
        }
    }

    /** 木に入った・木から外れた（{@code doc} の索引から。BX-404）。 */
    public void connectionChanged(DocumentContext doc) {
        if (request != null) ResourceLoads.of(doc).moved(this);
    }

    /**
     * 文書 {@code doc} の中で、要求が使っている画像の名前（無ければ null。BX-404）: 木の中の {@code <img>} は、箱が無くても今の要求の画像を使っている。木の外では、
     * 結果を待つ間だけ（箱を持つ所へ入れば、箱が数える）。
     */
    @Nullable
    String used(DocumentContext doc) {
        if (request == null || request.url.isEmpty() || DocumentLink.find(image) != doc) return null;
        return !request.settled || image.isConnected() ? request.url : null;
    }

    /** 候補を選び、前と違えば（属性が変わったなら、同じでも）要求する。 */
    void select(ResourceLoads loads) {
        boolean asked = stale;
        stale = false;
        String src = image.getAttribute("src"), srcset = image.getAttribute("srcset");
        loads.responsive(this, srcset != null && !srcset.isBlank());
        if (src == null && srcset == null) return; // 選び直しを頼んだ後に消した
        ImageChoice before = request != null && !request.url.isEmpty() ? new ImageChoice(request.url, request.density) : null;
        ImageRequest next = DocumentContext.of(image).owner().image(src, srcset, image.getAttribute("sizes"), asked ? null : before);
        if (!asked && next == null) return; // 画面の大きさが変わっても、同じ候補
        ask(loads, next);
    }

    /** ホストが画像の中身を替えた: 待っていた・失敗した画像は聞き直して結果を知らせ、読めていた画像は寸法だけを黙って替える。 */
    void hostChanged(ResourceLoads loads) {
        if (stale || request == null || request.url.isEmpty()) return;
        ImageAnswer again = DocumentContext.of(image).owner().imageAgain(request.url, request.fromHost);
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

    /** 選んだ候補の URL（結果を受け取るまでは空）。 */
    public String currentSrc() { return request != null && request.settled ? request.url : ""; }

    /** 読み終えたか、読むものが無いか（{@code complete}）。 */
    public boolean isComplete() {
        if (!image.hasAttribute("srcset") && image.getAttributeOr("src", "").isEmpty()) return true;
        return !stale && request != null && request.settled;
    }

    /** 固有の幅（CSS の px。まだ読めていなければ 0）。 */
    public int naturalWidth() { return request != null ? natural(request.width) : 0; }

    /** 固有の高さ（CSS の px。まだ読めていなければ 0）。 */
    public int naturalHeight() { return request != null ? natural(request.height) : 0; }

    private int natural(int pixels) { return (int) Math.round(pixels / (request.density > 0 ? request.density : 1)); }
}
