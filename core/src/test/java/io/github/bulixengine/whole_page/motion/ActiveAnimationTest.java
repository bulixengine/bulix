package io.github.bulixengine.whole_page.motion;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 「動いているアニメがあるか」の判定（ビューの補間の状態から。BX-245A で描画器の口からビューへ移した）。 */
class ActiveAnimationTest {

    private static final String STATIC = "<html><body style='margin:0'>"
            + "<div style='width:40px;height:40px;background:#f00'></div></body></html>";
    private static final String LOOP = "<html><head><style>@keyframes k{from{opacity:0}to{opacity:1}}"
            + "#b{width:40px;height:40px;background:#f00;animation:k 500ms infinite}</style></head>"
            + "<body style='margin:0'><div id='b'></div></body></html>";
    private static final String HOVER = "<html><head><style>"
            + "#b{width:40px;height:40px;background:#000;transition:background-color 200ms linear}"
            + "#b:hover{background:#fff}</style></head><body style='margin:0'><div id='b'></div></body></html>";

    @Test
    void staticDocumentIsSettled() {
        StandaloneHost v = new StandaloneHost(STATIC, 60, 60);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(60, 60, 1f)) {
            v.frame(1000, cpu, true);
            assertFalse(v.ui().hasActiveAnimation(1000));
            assertFalse(v.ui().hasActiveAnimation(60_000));
        }
    }

    @Test
    void infiniteAnimationNeverSettles() {
        StandaloneHost v = new StandaloneHost(LOOP, 60, 60);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(60, 60, 1f)) {
            v.frame(1000, cpu, true);
            assertTrue(v.ui().hasActiveAnimation(1000));
            assertTrue(v.ui().hasActiveAnimation(600_000));
        }
    }

    @Test
    void transitionIsActiveUntilItEnds() {
        StandaloneHost v = new StandaloneHost(HOVER, 60, 60);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(60, 60, 1f)) {
            v.frame(1000, cpu, true);
            v.mouseMove(10, 10);
            v.frame(1016, cpu, false);
            assertTrue(v.ui().hasActiveAnimation(1016));
            assertFalse(v.ui().hasActiveAnimation(2000));
        }
    }
}
