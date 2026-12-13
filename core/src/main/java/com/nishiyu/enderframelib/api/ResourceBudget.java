package com.nishiyu.enderframelib.api;

import org.jetbrains.annotations.ApiStatus;

/**
 * 面（ビュー）が描画のために持つ画素の資源の予算（計画書 M9-2J）。ホストが {@link EnderEngine#resourceBudget} で作り、
 * {@link EnderEngine.Builder#resourceBudget} で複数の面に渡すと、それらの面の合計を CPU のヒープの画素と GPU の論理容量の 2 つの上限で抑える。
 * 渡さない面はそれぞれ上限の無い自分だけの予算を持つ（使用量は {@link WebViewSurface#resourceUsage} で見える）。
 *
 * <p><b>数えるもの</b>: 面ごとの描画先・保つ層・作業用の層・字形のアトラス・画像のテクスチャなど、エンジンが確保して持つ画素の資源のバイト
 * （物理寸法の RGBA8 換算）。ドライバの実使用量・GPU が使い終えるのを待つ閉じた資源・レイアウトや書体のヒープは含まない。</p>
 *
 * <p><b>守り方</b>: 上限は再生成できる資源（作業用の層と保つ層）の量で守る。描画先・アトラスなど描くのに要る資源は上限を超えても減らさない。
 * 足りない面は層を保たずに描き直すか効果を CPU で描くので、絵は上限に依らず同じ。複数の面が取り合うと、上限を面の数で割った取り分を超えて
 * 持つ面が次のフレームで返す。回収は各面の描くスレッドでだけ行い（使っている資源を別のスレッドが壊さない）、{@link #limits} を縮めた・
 * {@link #trim} を呼んだ後に描かない面も、{@link WebViewSurface#needsFrame} を真にして次の {@link WebViewSurface#frame} で返す。</p>
 *
 * <p>スレッドセーフ。</p>
 */
@ApiStatus.AvailableSince("2.0")
public interface ResourceBudget {
    /** 上限の無い値（{@link #limits} に渡す）。 */
    long UNLIMITED = Long.MAX_VALUE;

    /** CPU のヒープの画素のバイトの上限。 */
    long cpuLimit();

    /** GPU の論理容量のバイトの上限。 */
    long gpuLimit();

    /**
     * 上限を変える（負は 0。{@link #UNLIMITED} は上限なし）。縮めると、超えた面は次のフレームの初めに空きの作業用の層、保つ層の順に返す。
     * 戻すと、次に描くフレームから保ち直す。
     */
    void limits(long cpuBytes, long gpuBytes);

    /**
     * 低メモリの知らせ: 全ての面が、次のフレームの初めに空きの作業用の層と保つ層（再生成できる資源）を全て返す。上限は変えないので、その後に
     * 描くフレームは上限の中でまた保つ。保たせ続けたくなければ {@link #limits} を縮める。
     */
    void trim();

    /** この予算の今の使用量（全ての面の合計。共有する資源は 1 度だけ数える）。 */
    ResourceUsage usage();
}
