package io.github.bulixengine.core.l5_host.frame_handoff;

/** フレームを組むたびに、論理の側で呼ばれる者（読み上げの木を見張る {@code AccessibilityPort}。BX-222A）。いなければ、フレームは何も払わない。 */
public interface FrameFollower {

    /**
     * 次に {@link #framed} を呼ばれたい時刻（ビューの時計のミリ秒。今すぐなら {@code Double#NEGATIVE_INFINITY}、変わったものが無ければ
     * {@code Double#POSITIVE_INFINITY}）。ほかに理由が無くても、この時刻にフレームが来る。
     */
    double dueMs();

    /** フレームを組んだ（見た目が変わらず、確定しなかったときも呼ぶ）。 */
    void framed();
}
