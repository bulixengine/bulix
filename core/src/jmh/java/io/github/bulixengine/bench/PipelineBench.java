package io.github.bulixengine.bench;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.openjdk.jmh.annotations.*;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 1 フレームのマイクロベンチ（JMH。BX-188 で一本化した経路）: 文書を一から組んで描く {@link #fullFrame} と、同じビューで
 * {@code :hover} を切り替えた増分の 1 フレーム {@link #hoverFrame}。描画まで含めて測る（計画書 §1.3 決定 G）。
 *
 * <p>JUnit 内の平均と違い、フォークした JVM で JIT のウォームアップと外れ値を分けて測る。
 * {@code -prof gc} を付ければ 1 操作あたりの割り当て量（B/op）も出る（{@code ./gradlew :core:jmh -Pjmh.args="-prof gc"}）。
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 8, time = 1)
@Fork(value = 2, jvmArgsAppend = {"-Xmx1g"})
@State(Scope.Thread)
public class PipelineBench {

    @Param({Workloads.SHOWCASE, Workloads.GUIDEBOOK, Workloads.LARGE_LIST})
    public String doc;

    private Document document;
    private StandaloneHost view;
    private HtmlNode hoverTarget;
    private boolean hoverOn;
    private long now = 1000;

    private static final RenderBackend NO_DRAW = new RenderBackend() {
        @Override public void render(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame frame) { }
        @Override public io.github.bulixengine.core.l1_base.raster.Pixmap pixmap() { throw new UnsupportedOperationException(); }
        @Override public float devicePixelRatio() { return 1f; }
    };

    private static HtmlNode firstButton(HtmlNode n) {
        if ("button".equals(n.tag)) return n;
        for (HtmlNode c : n.children()) {
            HtmlNode r = firstButton(c);
            if (r != null) return r;
        }
        return null;
    }

    @Setup(Level.Trial)
    public void setUp() {
        document = DocumentLoader.parseDocument(Workloads.html(doc), "", Workloads.VIEWPORT_W, Workloads.VIEWPORT_H);
        view = new StandaloneHost(Workloads.html(doc), Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, FontResolver.FALLBACK);
        hoverTarget = firstButton(view.root());
        for (int i = 0; i < 4; i++) hoverFrame();
    }

    @TearDown(Level.Trial)
    public void tearDown() {
        view.close();
    }

    /** 文書を一から組んで描く（前回の木も記憶も無い 1 回だけのフレーム）。 */
    @Benchmark
    public List<TestItem> fullFrame() {
        return TestItems.of(FrameRender.document(document, Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, FontResolver.FALLBACK));
    }

    /** {@code :hover} を 1 回切り替えた増分の 1 フレーム（{@code <button>} が無い文書は何もしない）。 */
    @Benchmark
    public Object hoverFrame() {
        if (hoverTarget == null) return null;
        hoverOn = !hoverOn;
        view.ui().edits().hover(hoverOn ? hoverTarget : null);
        view.frame(now += 16, NO_DRAW, true);
        return TestItems.of(view.ui());
    }
}
