package com.nishiyu.enderframelib.desktop.wayland;

import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.common.PresentTarget;
import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.common.WindowEvents;
import com.nishiyu.enderframelib.common.WindowSpec;
import com.nishiyu.enderframelib.core.kernel.Clock;

/**
 * 自前の枠の題の棒（計画書 §3.8 M6j ②）: エンジン自身が小さな文書として描く。棒は {@code app-region: drag}・ボタンは {@code no-drag}
 * で、どこを掴むと窓が動くかは頁と同じ当たり判定（{@link StandaloneHost#regionAt}）で決め、ボタンの押下は文書の {@code click} を
 * Java から受けて窓の操作にする（HTML と CSS には何も足さない。決定 CH）。最大化・前面か・使えるボタンは {@code body} の class で
 * 見た目を替える。CPU で描いた画素（{@link #pixels()}）を枠が窓の面の画素へ合成する。窓の系のスレッドだけが触る（論理の側も呼び手の
 * スレッドで回す）。
 */
final class WaylandTitleBar implements AutoCloseable {
    /** 題の棒の高さ（論理 px）。 */
    static final int HEIGHT = 32;
    /** ボタンの右端からの中心（論理 px。閉じる・最大化・最小化の順）。試験も同じ値で押す。 */
    static final int CLOSE_X = 19, MAXIMIZE_X = 49, MINIMIZE_X = 79;

    private static final String PAGE = """
            <!DOCTYPE html><html><head><style>
            html, body { margin: 0; height: 100%; overflow: hidden; background: transparent }
            #bar { position: absolute; left: 0; top: 0; right: 0; bottom: 0; box-sizing: border-box; app-region: drag;
                   background: #ebebeb; color: #2e2e2e; border-bottom: 1px solid #d6d6d6;
                   font: bold 13px sans-serif; line-height: 31px; text-align: center }
            body.inactive #bar { background: #f6f6f6; color: #8c8c8c }
            #title { position: absolute; left: 96px; right: 96px; top: 0; white-space: nowrap; overflow: hidden; text-overflow: ellipsis }
            .b { position: absolute; top: 4px; width: 24px; height: 24px; border-radius: 12px; app-region: no-drag; color: inherit;
                 background: rgba(0, 0, 0, 0.08) }
            .b:hover { background: rgba(0, 0, 0, 0.16) }
            .b:active { background: rgba(0, 0, 0, 0.26) }
            .b i { position: absolute; display: block; background: currentColor }
            #close { right: 7px } #maximize { right: 37px } #minimize { right: 67px }
            body.no-max #maximize, body.no-min #minimize { display: none }
            #close i { left: 6px; top: 11px; width: 12px; height: 2px }
            #close i.a { transform: rotate(45deg) } #close i.b2 { transform: rotate(-45deg) }
            #minimize i { left: 7px; top: 15px; width: 10px; height: 2px }
            #maximize i { left: 7px; top: 7px; width: 10px; height: 10px; box-sizing: border-box; border: 2px solid; background: none }
            body.max #maximize i { left: 7px; top: 9px; width: 8px; height: 8px }
            body.max #maximize i.r { left: 9px; top: 7px; width: 8px; height: 8px; border-width: 2px 2px 0 0 }
            #maximize i.r { display: none } body.max #maximize i.r { display: block }
            </style></head><body>
            <div id="bar"><div id="title"></div>
            <div class="b" id="minimize"><i></i></div>
            <div class="b" id="maximize"><i></i><i class="r"></i></div>
            <div class="b" id="close"><i class="a"></i><i class="b2"></i></div></div>
            </body></html>
            """;

    /** ボタンの求め（窓の操作）。 */
    interface Actions {
        void minimize();

        void toggleMaximize();

        void close();
    }

    private final Clock clock;
    private final StandaloneHost host;
    private final PresentTarget target;
    private int width, scale;
    private String classes;
    /** 最後に描いた画素（事前乗算 ARGB。{@code pixelWidth × pixelHeight}。次に描くまで変わらない）。 */
    private int[] pixels;
    private int pixelWidth, pixelHeight;
    /** 描いた回（GPU の描画先が題の棒の画素を送り直すかを決める）。 */
    private long drawn;

    WaylandTitleBar(String title, int width, int scale, Clock clock, Actions actions) {
        this.clock = clock;
        this.width = width;
        this.scale = scale;
        this.host = new StandaloneHost(PAGE, width, HEIGHT);
        host.clock(clock);
        this.target = PresentTarget.software(width, HEIGHT, scale, WindowSpec.of(title, width, HEIGHT).clearColor(0),
                (argb, w, h) -> {
                    pixels = argb;
                    pixelWidth = w;
                    pixelHeight = h;
                    drawn++;
                });
        var doc = host.document();
        doc.getElementById("title").setTextContent(title);
        listen(doc.getElementById("minimize"), actions::minimize);
        listen(doc.getElementById("maximize"), actions::toggleMaximize);
        listen(doc.getElementById("close"), actions::close);
    }

    private static void listen(Element button, Runnable action) {
        button.addEventListener("click", e -> {
            if (e instanceof com.nishiyu.enderframelib.api.event.UIEvents.Mouse m && m.getButton() != 0) return;
            action.run();
        });
    }

    /** 大きさ（論理 px の幅）と倍率・見た目の状態を合わせる。変わったら描き直して出したか。 */
    boolean layout(int width, int scale, boolean maximized, boolean activated, boolean canMinimize, boolean canMaximize) {
        String next = (maximized ? "max " : "") + (activated ? "" : "inactive ") + (canMinimize ? "" : "no-min ") + (canMaximize ? "" : "no-max");
        boolean changed = width != this.width || scale != this.scale || !next.equals(classes);
        if (!changed && pixels != null) return false;
        if (!next.equals(classes)) {
            classes = next;
            host.document().getBody().setClassName(next.trim());
        }
        if (width != this.width) host.resize(width, HEIGHT);
        this.width = width;
        this.scale = scale;
        target.resize(width, HEIGHT, scale);
        return draw(true);
    }

    /** 変わった物があれば描いて出す（ポインタの移動の後に呼ぶ）。描いたか。 */
    boolean draw(boolean force) {
        if (!host.frame(clock.millis(), target.backend(), force)) return false;
        target.present();
        return true;
    }

    void mouseMoved(double x, double y) {
        host.mouseMove(x, y);
    }

    void mouseLeft() {
        host.mouseLeave();
    }

    void mouseButton(int button, boolean down) {
        host.mouseButton(down, button);
    }

    /** 点（論理 px）が掴んで窓を動かす所か（ボタンの上でなければそう）。 */
    boolean caption(double x, double y) {
        return host.regionAt(x, y) == WindowEvents.Region.CAPTION;
    }

    int[] pixels() {
        return pixels;
    }

    /** 描いた回（描くたびに増える）。 */
    long drawn() {
        return drawn;
    }

    int pixelWidth() {
        return pixelWidth;
    }

    int pixelHeight() {
        return pixelHeight;
    }

    @Override
    public void close() {
        try {
            target.close();
        } finally {
            host.close();
        }
    }
}
