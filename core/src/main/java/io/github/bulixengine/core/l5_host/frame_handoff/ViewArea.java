package io.github.bulixengine.core.l5_host.frame_handoff;

import io.github.bulixengine.core.l5_host.live_view.EngineView;

/**
 * 表示領域の大きさ（CSS px）と面の DPR（1 CSS px の画素数）の受け渡し（BX-408）。描く側が {@link #set} で替えた値は、その場で読め、論理の側は次に動く
 * 初めに {@link #receive} で受け取る。まだ受け取っていない間に文書を読み込むと、読み込みが新しい大きさを受け取る（{@link #take}。1 度で組む）。
 *
 * <p>替えるのと受け取るのは錠の中で行う（論理の側が、新しい幅と前の高さを混ぜて受け取らない）。</p>
 */
public final class ViewArea {

    /** ビュー（{@code @media (resolution)}・{@code srcset}）と描画器の大きさが読む唯一の値（BX-351）。 */
    private volatile int width, height;
    private volatile float devicePixelRatio;
    /** 論理の側が最後に受け取った大きさ（論理の側だけが触る。最初の文書の前は 0）。 */
    private int takenWidth, takenHeight;

    public ViewArea(int width, int height, float devicePixelRatio) {
        if (!(devicePixelRatio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        this.width = width;
        this.height = height;
        this.devicePixelRatio = devicePixelRatio;
    }

    public int width() { return width; }

    public int height() { return height; }

    public float devicePixelRatio() { return devicePixelRatio; }

    /** 描く側: 新しい大きさと DPR。前と同じか、大きさにならない値なら何もせず false。 */
    public synchronized boolean set(int newWidth, int newHeight, float newDevicePixelRatio) {
        if (newWidth <= 0 || newHeight <= 0 || !(newDevicePixelRatio > 0f)) return false;
        if (newWidth == width && newHeight == height && newDevicePixelRatio == devicePixelRatio) return false;
        width = newWidth;
        height = newHeight;
        devicePixelRatio = newDevicePixelRatio;
        return true;
    }

    /** 論理の側: 今の大きさを受け取る（{@link #takenWidth()}・{@link #takenHeight()}）。返り値は同じ時の DPR。 */
    public synchronized float take() {
        takenWidth = width;
        takenHeight = height;
        return devicePixelRatio;
    }

    public int takenWidth() { return takenWidth; }

    public int takenHeight() { return takenHeight; }

    /** 論理の側: 今の値をビューへ渡す。大きさが変わっていたら true（呼び手は、大きさの変化を入力の部品へ知らせる）。 */
    public boolean receive(EngineView ui) {
        int w = takenWidth, h = takenHeight;
        ui.setDevicePixelRatio(take());
        if (w == takenWidth && h == takenHeight) return false;
        ui.requestResize(takenWidth, takenHeight);
        return true;
    }
}
