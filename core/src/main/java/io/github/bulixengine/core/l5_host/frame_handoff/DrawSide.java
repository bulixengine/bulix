package io.github.bulixengine.core.l5_host.frame_handoff;

import io.github.bulixengine.core.l5_host.host_media.HostMedia;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.ExcludedNodes;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.image_resources.ImageFetcher;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.OverrideImages;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicLong;

/**
 * ホストの描画の側が持つ物: 前に描いたもの・画像の読み方・描き直しの求め。描画のスレッドだけが読み書きし、起床の判定（{@link #needsFrame}）と
 * 求め（{@link #redrawn}・{@link #fontsSwapped}）だけはどのスレッドからでもよい。ビューを閉じ終えると丸ごと手放す（BX-382）。
 */
public final class DrawSide {
    /** 画像の読み方と、そのビューの部分（背景で読む。無ければ null）・前に見た届いた数（組み直し・描き直し）・到着の知らせを外す口・聞いた画像の知らせ。 */
    private static final class Images {
        static final Images NONE = new Images(null, () -> { }, null);
        final ImageProvider provider;
        final ImageProvider.Web web;
        final Runnable unhook;
        @Nullable final Runnable asked;
        volatile int seen, painted;

        Images(@Nullable ImageProvider provider, Runnable arrived, @Nullable Runnable asked) {
            this.provider = provider;
            this.asked = asked;
            this.web = provider instanceof ImageProvider.Web w ? w : provider instanceof OverrideImages o ? o.web() : null;
            // 読み方を替えた時点までの到着は数えない（数えると、何も届いていないのに最初の描画の後に 1 度組み直して描き直していた。BX-366C）
            this.seen = web != null ? web.arrivals() : -1;
            this.painted = web != null ? web.repaints() : -1;
            this.unhook = web != null ? web.onArrival(arrived) : () -> { };
        }

        boolean landed() {
            return web.arrivals() != seen || web.repaints() != painted;
        }

        /** 前に見てから届いたもの。見たことにする。 */
        Notice take() {
            int done = web.arrivals(), drawn = web.repaints();
            Notice n = done != seen ? Notice.ARRIVED : drawn != painted ? Notice.REDRAW : Notice.NONE;
            seen = done;
            painted = drawn;
            return n;
        }
    }

    private volatile Images images = Images.NONE;
    /** ビューの描画器が前に描いたもの（追加の出力はそれぞれ自分の {@link DrawTarget} を持つ。BX-365B）。 */
    private final DrawTarget main = new DrawTarget();
    /** どれかの描画先が描き終えた見た目（起床の判定）。 */
    private final DrawnState drawn = new DrawnState();
    /** 前に描いたフレームのシーンの根と、そのシーンの補間（{@code @keyframes}・層の命令の補間）を描き続ける終わりの時刻（BX-287）。 */
    private final DrawnMotion motion = new DrawnMotion();
    /** 今描いている（最後に描いた）フレームの文書の世代。 */
    private volatile long document;
    /** 外の事情（画像の取得・書体）で同じフレームでも描き直す求めの回数（描画先ごとに見た回数と比べる。BX-365B）。 */
    private final AtomicLong redraws = new AtomicLong();
    /** ホストが書体の中身を差し替えた回数（公開の {@code invalidate().fonts()}。違えば全面を描き直す。BX-365B）。 */
    private final AtomicLong fontSwaps = new AtomicLong();

    /**
     * 画像の読み方を替える（{@code arrived} は取得が済んだときの知らせ、{@code asked} は、使い終えた知らせをホストが受けるビューで、描くときにホストへ聞いた画像を
     * 論理の側がまだ数えていないときの知らせ。受けないビューでは null。BX-404）。
     */
    public void images(@Nullable ImageProvider provider, Runnable arrived, @Nullable Runnable asked) {
        Images was = images;
        images = new Images(provider, arrived, asked);
        was.unhook.run();
    }

    /** 画像の取得の到着を、もう知らせない（閉じ始めた）。 */
    public void unhookImages() {
        images.unhook.run();
    }

    @Nullable
    public ImageProvider images() {
        return images.provider;
    }

    @Nullable
    public ImageProvider.Web webImages() {
        return images.web;
    }

    /** 同じフレームでも描き直す求め。 */
    public void redrawn() {
        redraws.incrementAndGet();
    }

    /** 書体の中身が替わった: 全ての描画先が次に全面を描き直す。 */
    public void fontsSwapped() {
        fontSwaps.incrementAndGet();
    }

    /** ビューの描画器が最後に描いたもの（まだ何も描いていなければ {@link DrawTarget#frame} が null）。 */
    public DrawTarget main() {
        return main;
    }

    /** 今描いている（最後に描いた）フレームの文書の世代。 */
    public long document() {
        return document;
    }

    /** 描画の側にフレームが要るか（まだ描いていない確定したフレーム・外の事情の描き直し・補間・画像の到着と画像のアニメーション）。 */
    public boolean needsFrame(@Nullable RenderFrame committed) {
        if (drawn.stale(committed, redraws.get(), motion)) return true;
        Images i = images;
        return i.web != null && (i.landed() || i.web.hasAnimation());
    }

    /** {@link #noticeImages} の答え: 変わりは無い・描き直しが要る・取れた画像がある（論理の側が大きさを引き直す）。 */
    public enum Notice { NONE, REDRAW, ARRIVED }

    /** 画像の取得と画像のアニメーションを見る（描画の側が描く前に）。 */
    public Notice noticeImages() {
        Images i = images;
        if (i.web == null) return Notice.NONE;
        Notice n = i.take();
        return n == Notice.NONE && i.web.hasAnimation() ? Notice.REDRAW : n;
    }

    /**
     * 今までに引かれた画像のうち、取得を待たないもの（ローカル・ホスト）の復号が済むまで待ち、届いたものを見る（{@link #noticeImages} の答え。
     * 画像のアニメーションは見ない）。{@link Notice#NONE} なら、描いた絵にはもう全ての画像がある。描画の側で呼ぶ（BX-396）。
     */
    public Notice settleImages() {
        Images i = images;
        return i.web == null || !i.web.fetcher().awaitLocal() ? Notice.NONE : i.take();
    }

    /**
     * フレーム {@code f}（読めるよう確保済み）を {@code target}（null ならビューの描画器）へ描く。前に描いたものと同じ見た目が描画先に残っていて、{@code force} でも
     * 外の事情の描き直しでもなければ描かずに null。
     */
    @Nullable
    public PreparedFrame draw(EngineView ui, RenderBackend backend, @Nullable DrawTarget target, RenderFrame f, ExcludedNodes exclude, double nowMs, boolean force) {
        DrawTarget to = target != null ? target : main;
        long seen = redraws.get(), swaps = fontSwaps.get();
        boolean again = seen != to.redraws;
        if (swaps != to.fonts) backend.invalidate(); // 字形が変わった: この描画先は全面を描き直す
        double at = Math.max(nowMs, f.nowMs());
        if (f != to.frame) see(f);
        HostMedia.pump(images.web); // 画面の外の動画も音を流す（描く拍ごと。描き直さない拍も。BX-368 の実機の操作）
        if (!force && !again && backend.holdsPicture() && to.shows(f, at, exclude, motion)) {
            drawn.note(to, ui.committedFrame());
            return null;
        }
        document = f.document();
        RenderFrame shown = f.at(at).withExclude(exclude); // 描く時刻の値（変形の木もこの時刻。当たり判定とカーソルが読む。BX-329 ⑥）
        ImageFetcher table = images.web != null ? images.web.fetcher() : null;
        if (table != null) table.beginDraw();
        PreparedFrame prepared = DrawTarget.paint(backend, shown, ui.profiler());
        if (table != null) table.endDraw();
        Images read = images;
        if (read.asked != null && read.provider.asked().hasFresh()) read.asked.run();
        if (to == main) ui.noteDrawn(shown);
        to.drew(f, at, exclude, seen, swaps);
        drawn.note(to, ui.committedFrame());
        return prepared;
    }

    /** 描かずに動画の音だけを進める。文書から外れた動画は描いたときと同じく先に閉じる。 */
    public void stepMedia(RenderFrame latest) {
        see(latest);
        HostMedia.pump(images.web);
    }

    /** フレーム {@code f} のシーンが前に描いたものと違えば、補間を描き続ける終わりの時刻を求め直す（論理の側の {@code tick} と同じ規則）。 */
    private void see(RenderFrame f) {
        if (motion.see(f)) HostMedia.retain(images.web, f);
    }

    /** ビューの描画器の大きさを変えた: 前に描いたものを忘れ、同じフレームでも次の描画で全面を描く。 */
    public void targetReplaced() {
        main.reset();
        drawn.forget();
    }

    /** 描画先が増えた・減った・大きさが変わった。 */
    public void targetsChanged() {
        drawn.forget();
    }
}
