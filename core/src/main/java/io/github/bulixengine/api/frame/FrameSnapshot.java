package io.github.bulixengine.api.frame;

import io.github.bulixengine.api.dom.DOMRect;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;

/**
 * ビューの 1 つのフレームの不変の写し（計画書 §2.5 の BX-362）。{@link ViewFrames#committed} は論理の側が最後に確定したフレーム、
 * {@link ViewFrames#drawn} は描画の側が最後に描いたフレーム（描いた時刻の姿勢）。問いは全て、そのフレームのシーンを、描画と同じ変形・
 * 切り抜き・重なりの順で読んで答える（描いたフレームなら画素と同じ位置）。座標はビューの左上を原点にした CSS px で、装置の画素
 * （{@link io.github.bulixengine.api.View.Builder#devicePixelRatio View.Builder#devicePixelRatio}）には依らない。
 *
 * <p>DOM を読まず、どのスレッドからでも問える（論理の側が次の変更を組んでいる最中・ワーカーが止まっている間も、そのフレームの答えを
 * すぐ返す）。ハンドルの要素がこのフレームに無い（他のビュー・別の文書の世代・表示されていない）なら空。{@code inert}・画像の透明な所は
 * 論理の側の入力だけが見る（ここでは見ない）。利用者は実装しない。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface FrameSnapshot {

    /** ビューがフレームを確定した順の番号（1 から。同じ確定したフレームを何度描いても同じ番号）。 */
    long frameNumber();

    /** 組んだ文書の世代（{@link ElementHandle#documentGeneration} と同じ数え方。{@link io.github.bulixengine.api.View#load View#load} のたびに 1 つ進む）。 */
    long documentGeneration();

    /** 評価した時刻（ミリ秒。確定したフレームは確定した時刻、描いたフレームは描いた時刻。補間はこの時刻の値）。 */
    double timeMs();

    /**
     * 描き直した範囲（CSS px の矩形の列）。描いたフレームは前に描いたフレームから描き直した範囲（全面なら 1 つのビュー全体の矩形、
     * 同じ画素なら空）。確定したフレームはまだ描いていないので、ビュー全体の矩形 1 つ。
     */
    List<DOMRect> damage();

    /** 要素の枠の箱を、要素と祖先の変形（補間の途中の姿勢を含む）で写した外接矩形。このフレームに無ければ空。 */
    Optional<DOMRect> bounds(ElementHandle element);

    /**
     * {@link #bounds} を、祖先の切り抜き（{@code overflow}・{@code clip-path}）とビューの端で切った、見える範囲の外接矩形。切り抜きも外接矩形で扱うので、
     * 角の丸い・回した切り抜きでは、見える画素を必ず含む少し大きい矩形になる。丸ごと切られていれば幅と高さが 0、このフレームに無ければ空。
     * {@code IntersectionObserver} の {@code intersectionRect} と同じ式で、ほかの要素に隠れているか・不透明度は見ない。ホストの場面を要素の見える
     * 所だけに描く（はさみの矩形）のに使う。
     */
    @ApiStatus.AvailableSince("2.0")
    Optional<DOMRect> visibleBounds(ElementHandle element);

    /** 点の下のいちばん手前の要素（{@code pointer-events: none}・見えない要素は通り抜ける。何も無ければ空）。 */
    Optional<HitResult> hitTest(double x, double y);

    /** 点を要素の局所の座標へ戻した答え（要素がこのフレームに無ければ空。点が要素の外でも答える）。 */
    Optional<HitResult> localCoords(ElementHandle element, double x, double y);

    /** 点の下のスクロールできる箱を手前から順に（最後はビューポートで、要素は文書の根の要素）。 */
    List<HitResult> scrollContainersAt(double x, double y);

    /**
     * 点の下の窓の役（CSS の {@code app-region}。BX-365A）: 点の下で {@code app-region} を持つ最も手前の箱が {@code drag} なら
     * {@link WindowRegion#CAPTION}、{@code no-drag} か持つ箱が無ければ {@link WindowRegion#CLIENT}。値を持たない箱は
     * 通り抜けるので、ボタンの中の文字や子の箱もボタンの役。窓の枠を自前で描くホストが OS の当たり判定に使う（最大化のボタンの役は窓の
     * 操作の口が示すもので、ここでは答えない）。
     */
    @ApiStatus.AvailableSince("2.0")
    WindowRegion regionAt(double x, double y);
}
