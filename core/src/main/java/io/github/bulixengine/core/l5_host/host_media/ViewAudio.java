package io.github.bulixengine.core.l5_host.host_media;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.ExcludedNodes;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.VideoContent;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.host.ElementHandle;
import io.github.bulixengine.platform.media.AudioOutput;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * ホストの音の出口の作り手（公開の {@code View.Builder#audio}）に、動画の要素のハンドルを渡す（BX-374）。描画の側で、動画を初めて描いた拍に
 * ハンドルを作る。
 *
 * @param handles  ハンドルの持ち主の印
 * @param document 今描いているフレームの文書の世代
 */
public record ViewAudio(Object handles, LongSupplier document, Function<? super ElementHandle, ? extends AudioOutput> outputs)
        implements ImageProvider.AudioSinks {

    @Override
    public Supplier<? extends AudioOutput> of(PaintItem video) {
        Object element = video.content() instanceof VideoContent v && v.playback() != null ? v.playback().element() : null;
        if (!(element instanceof HtmlNode node)) return () -> null; // 要素の再生を持たない GIF の画像（音は無い）
        ElementHandle handle = new NodeHandle(handles, document.getAsLong(), ExcludedNodes.ownerOf(video), node);
        return () -> outputs.apply(handle);
    }
}
