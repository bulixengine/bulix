package io.github.bulixengine.common.host;

import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.ExcludedNodes;
import io.github.bulixengine.core.paint.model.PaintItem;
import io.github.bulixengine.core.paint.model.VideoContent;
import io.github.bulixengine.core.paint.resource.ImageProvider;
import io.github.bulixengine.host.ElementHandle;
import io.github.bulixengine.platform.media.AudioOutput;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * ホストの音の出口の作り手（公開の {@code View.Builder#audio}）に、動画の要素のハンドルを渡す（M6f-10）。描画の側で、動画を初めて描いた拍に
 * ハンドルを作る。
 *
 * @param handles  ハンドルの持ち主の印
 * @param document 今描いているフレームの文書の世代
 */
record ViewAudio(Object handles, LongSupplier document, Function<? super ElementHandle, ? extends AudioOutput> outputs)
        implements ImageProvider.AudioSinks {

    @Override
    public Supplier<? extends AudioOutput> of(PaintItem video) {
        Object element = video.content() instanceof VideoContent v && v.playback() != null ? v.playback().element() : null;
        if (!(element instanceof HtmlNode node)) return () -> null; // 要素の再生を持たない GIF の画像（音は無い）
        ElementHandle handle = new NodeHandle(handles, document.getAsLong(), ExcludedNodes.ownerOf(video), node);
        return () -> outputs.apply(handle);
    }
}
