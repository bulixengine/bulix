package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.node.HtmlDocument;
import com.nishiyu.enderframelib.core.dom.node.HtmlElement;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

/**
 * 補間の試験の頁（M9-4 ③④）: 呼び手のスレッドで描く CPU のビューと、時刻を指定した描画・算出値・画素の読み取り。時刻はすべて {@link #frame} が
 * 渡す（実時間を読まない）。
 */
final class MotionTestPage implements AutoCloseable {
    static final int W = 200, H = 120;
    final SoftwareRenderBackend backend = new SoftwareRenderBackend(W, H, 1f);
    final StandaloneHost view;

    /** {@code body} の中身 {@code html} と規則 {@code css} の頁を、時刻 {@code t0} に初めて描く。 */
    MotionTestPage(String css, String html, long t0) {
        view = new StandaloneHost("<html><body style='margin:0'><style>html{background:rgb(255,255,255)}" + css + "</style>" + html + "</body></html>", W, H,
                FontResolver.FALLBACK);
        view.frame(t0, backend, true);
    }

    void frame(long now) {
        view.frame(now, backend, true);
    }

    HtmlElement el(String id) {
        return (HtmlElement) view.root().getNodeById(id);
    }

    String computed(String id, String property) {
        return ((HtmlDocument) view.root()).getComputedStyle(el(id)).getPropertyValue(property);
    }

    float px(String id, String property) {
        return Float.parseFloat(computed(id, property).replace("px", ""));
    }

    /** 画素 {@code (x, y)} の色（{@code 0xRRGGBB}）。 */
    int rgb(int x, int y) {
        return backend.pixmap().pixels()[y * W + x] & 0xFFFFFF;
    }

    /** 行 {@code y} の、赤が 200 を超え緑が 50 未満の画素の数（赤い帯の幅）。 */
    int redWidth(int y) {
        int n = 0;
        for (int x = 0; x < W; x++) {
            int c = rgb(x, y);
            if (((c >> 16) & 0xFF) > 200 && ((c >> 8) & 0xFF) < 50) n++;
        }
        return n;
    }

    @Override
    public void close() {
        view.close();
        backend.close();
    }
}
