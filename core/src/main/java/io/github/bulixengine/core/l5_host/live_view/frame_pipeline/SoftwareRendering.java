package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import java.util.List;
import java.util.Map;

/**
 * Minecraft も OpenGL も使わずに、HTML/CSS 文字列から画素までを通す入口。
 * パース → レイアウト → ディスプレイリスト → {@link SoftwareRenderBackend}。
 *
 * <pre>{@code
 * SoftwareRenderBackend img = SoftwareRendering.renderHtml(html, 800, 600, 0);
 * img.writePng(Path.of("out.png"));
 * }</pre>
 */
public final class SoftwareRendering {
    private SoftwareRendering() {}

    /** HTML を 1 回だけ組んだフレーム（シーンつき。表示項目の列はテストの道具 {@code TestItems} がシーンから組む）。 */
    public static FrameRender.Frame frame(String html, int width, int height, FontResolver fonts) {
        Document doc = DocumentLoader.parseDocument(html, "", width, height);
        return FrameRender.document(doc, width, height, Map.of(), new ScrollState(), fonts, new InteractionState());
    }

    /** 描画器へ渡すフレームの値（シーンから描画器が列を組む。列だけのフレームにしない〔BX-230。マスクの印は組む側の階層にある〕）。 */
    private static io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame renderFrame(String html, int width, int height, double nowMs) {
        return frame(html, width, height, SystemFonts.system()).renderFrameAt(nowMs);
    }

    /** HTML を時刻 {@code nowMs} の見た目で描いた {@link SoftwareRenderBackend} を返す（等倍・透明な地）。 */
    public static SoftwareRenderBackend renderHtml(String html, int width, int height, double nowMs) {
        return renderHtml(html, width, height, 1f, nowMs);
    }

    public static SoftwareRenderBackend renderHtml(String html, int width, int height, float devicePixelRatio, double nowMs) {
        SoftwareRenderBackend backend = new SoftwareRenderBackend(width, height, devicePixelRatio);
        backend.render(renderFrame(html, width, height, nowMs));
        return backend;
    }

    /** HTML をレイアウトして、任意の {@link RenderBackend}（CPU でも GPU でも）に時刻 {@code nowMs} の見た目で描く。 */
    public static <B extends RenderBackend> B renderHtml(String html, int width, int height, double nowMs, B backend) {
        backend.render(renderFrame(html, width, height, nowMs));
        return backend;
    }
}
