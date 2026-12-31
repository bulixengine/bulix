package io.github.bulixengine.platform.gpu;

import org.jetbrains.annotations.ApiStatus;

/**
 * ホストが GPU を使わせる番（{@link HostGpu}。BX-398）。エンジンは GPU に触る仕事（作る・描く・消す）を全てこの口へ渡し、番の外では GPU を呼ばない。
 *
 * <p><b>ホストが守ること</b></p>
 * <ul>
 *   <li>渡された仕事を、渡された順に 1 度ずつ、GPU を使ってよい間だけ動かす（GL なら文脈が現在のスレッドで、Vulkan ならキューと装置をほかの誰も
 *       使わない間に）。描く命令の組の途中（{@code glBeginQuery}・transform feedback・条件つき描画の間など）では動かさない。</li>
 *   <li>呼ばれた所がその場所なら、その場で動かしてから戻る。そうでなければ、後でその場所で動かすよう積んで、<b>待たずに</b>戻る。</li>
 *   <li>もう動かせない（文脈を壊した・終わりかけている）なら、例外を投げて断る。</li>
 *   <li>1 つの口は 1 つの場所（GL なら 1 つの文脈）を指す。同じ場所のビューには同じ口の物を渡す（同じ画像の GPU のメモリを分け合う）。</li>
 * </ul>
 *
 * <pre>{@code
 * HostTurn turn = work -> { if (onRenderThread()) work.run(); else runOnRenderThread(work); };
 * }</pre>
 *
 * <p><b>エンジンが守ること</b>: ビューを作る・描く・大きさを変えるのは、その場で動く所からホストが呼んだときだけ行う（後で動く番だったら、その仕事を
 * 取り消して {@link IllegalStateException}）。後で動いてよいのは、閉じる・手放す仕事だけで、その終わりを待たない。閉じる仕事を断られたら GPU を呼ばず、
 * Java の側だけを片付ける（GPU の物は、ホストの文脈・装置と一緒に消える）。番の中ではホストのコード（描き手・書体・画像の出所）を呼ばず、GL の
 * 状態は番の前のものへ戻す。</p>
 */
@FunctionalInterface
@ApiStatus.AvailableSince("2.0")
public interface HostTurn {
    /** 仕事 {@code work} を GPU を使ってよい所で 1 度動かす（約束は型の説明）。 */
    void run(Runnable work);
}
