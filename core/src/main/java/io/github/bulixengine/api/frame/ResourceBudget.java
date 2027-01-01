package io.github.bulixengine.api.frame;

import org.jetbrains.annotations.ApiStatus;

/**
 * エンジンの全てのビューが描画のために持つ画素の資源の予算（計画書 BX-313J・BX-360）。エンジンが 1 つ持ち（{@link io.github.bulixengine.api.BulixEngine#budget BulixEngine#budget}。上限は
 * {@link io.github.bulixengine.api.BulixEngine.Builder#resourceBudget BulixEngine.Builder#resourceBudget}、既定は上限なし）、そのエンジンのビューの合計を CPU のヒープの画素と GPU の論理容量の 2 つの上限で
 * 抑える。ビューごとの使用量は {@link io.github.bulixengine.api.View#resourceUsage View#resourceUsage} で見える。別の上限で抑えたいビューは別のエンジンに置く。
 *
 * <p><b>数えるもの</b>: ビューごとの描画先・保つ層・作業用の層・字形のアトラスと、ビューの間で分け合う復号した画像とそのテクスチャなど、エンジンが確保して持つ画素の資源のバイト
 * （物理寸法の RGBA8 換算）。ドライバの実使用量・GPU が使い終えるのを待つ閉じた資源・レイアウトや書体のヒープは含まない。</p>
 *
 * <p><b>守り方</b>: 上限は再生成できる資源（作業用の層と保つ層）の量で守る。描画先・アトラス・今描いている画像など、描くのに要る資源は上限を超えても減らさない
 * （見えないと知らせたビュー〈{@link io.github.bulixengine.api.View#setVisible View#setVisible}〉は、描くのに要らないので、これも返す）。
 * 今は描いていない画像（画面の外など）は、上限を超えたら最後に描いたのが古い順に手放し、次に描くときに復号し直す。
 * 1 フレームに要る作業用の層（ぼかしなどの効果）は上限を超えても使い、描き終えたら上限まで返す。足りないビューは層を保たずに描き直すので、絵は上限に依らず同じ。
 * 上限が 1 フレームに要る量より小さいと、作業用の層を毎フレーム作り直すので遅くなる。複数のビューが取り合うと、上限をビューの数で割った取り分を超えて
 * 持つビューが次のフレームで返す。回収は各ビューの描くスレッドでだけ行い（使っている資源を別のスレッドが壊さない）、{@link #limits} を縮めた・
 * {@link #trim} を呼んだ後に描かないビューも、{@link io.github.bulixengine.api.View#untilNextFrameMs View#untilNextFrameMs} が 0 になり、次の {@link io.github.bulixengine.api.View#frame View#frame} で返す。</p>
 *
 * <p>スレッドセーフ。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ResourceBudget {
    /** 上限の無い値（{@link #limits} に渡す）。 */
    long UNLIMITED = Long.MAX_VALUE;

    /** CPU のヒープの画素のバイトの上限。 */
    long cpuLimit();

    /** GPU の論理容量のバイトの上限。 */
    long gpuLimit();

    /**
     * 上限を変える（{@link #UNLIMITED} は上限なし。0 なら再生成できる資源を持たない）。縮めると、超えたビューは次のフレームの初めに空きの作業用の層、保つ層の順に返す。
     * 戻すと、次に描くフレームから保ち直す。
     *
     * @throws IllegalArgumentException 負の値
     */
    void limits(long cpuBytes, long gpuBytes);

    /**
     * 低メモリの知らせ: 全てのビューが、次のフレームの初めに空きの作業用の層と保つ層と、今は描いていない画像（再生成できる資源）を全て返す。
     * 見えないビュー（{@link io.github.bulixengine.api.View#setVisible View#setVisible}）は、描画先も含めて全て返す。上限は変えないので、その後に
     * 描くフレームは上限の中でまた保つ。保たせ続けたくなければ {@link #limits} を縮める。今どの文字も使っていない書体のファイルもすぐに閉じる
     * （書体の中身はプロセスで分け合うので、他のエンジンの分も。次に使うときに開き直し、絵は変わらない。BX-366D）。
     */
    void trim();

    /** この予算の今の使用量（全てのビューの合計。共有する資源は 1 度だけ数える）。 */
    ResourceUsage usage();
}
