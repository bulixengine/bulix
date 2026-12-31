package io.github.bulixengine.core.l5_host.host_media;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.resource_loading.ResourceLoads;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * 画像と動画の成否を、読んだスレッドから論理の側の文書へ届ける（BX-397。何を誰へ送るかは文書の {@link ResourceLoads} が決める）。文書が替わっても
 * 使い続け、いつも今の文書の分だけを見る（終わった文書は待つものを手放している）。
 */
public final class LoadNotices {
    private final EngineView ui;
    private final LogicLoop loop;
    private final BooleanSupplier closing;

    public LoadNotices(EngineView ui, LogicLoop loop, BooleanSupplier closing) {
        this.ui = ui;
        this.loop = loop;
        this.closing = closing;
    }

    /** 今の文書の待つ列（使っていなければ null。どのスレッドからでも）。 */
    @Nullable
    private ResourceLoads loads() {
        Document d = ui.document();
        return d != null && d.root instanceof HtmlDocument dom ? ResourceLoads.ifUsed(dom) : null;
    }

    private boolean waiting() {
        ResourceLoads l = loads();
        return l != null && l.isWaiting();
    }

    /** 知らせられる結果があるか（論理の側）。 */
    public boolean ready() {
        ResourceLoads l = loads();
        return l != null && l.landed();
    }

    /** 届いた結果の {@code load}・{@code error} を送る（論理の側）。送ったか。 */
    public boolean deliver() {
        ResourceLoads l = loads();
        return l != null && !closing.getAsBoolean() && l.deliver();
    }

    /** ホストの画像の中身が替わった（論理の側）: 大きさを引き直し、待っていた・失敗した画像を聞き直す。 */
    public void hostImagesChanged() {
        ui.imagesArrived();
        ResourceLoads l = loads();
        if (l != null) l.hostImagesChanged();
    }

    /**
     * 論理の側が仕事を片付け終えた: 待ち始めた時にはもう分かっていた結果があれば、ワーカーの論理では、ここで {@link #deliver} を頼む。読んだスレッドは
     * 結果を書いてから待つものを探し（{@link #landed}）、論理の側は待つ列に入れてからここで結果を見るので、どちらかが必ず気付く（不具合 56。以前は、
     * 要素が待ち始める前に読み終えると、次のフレームまで誰も送らなかった）。
     */
    public void afterDrain() {
        if (!loop.runsOnCaller() && !closing.getAsBoolean() && ready()) loop.post(this::deliver);
    }

    /**
     * 結果が 1 つ分かった（読んだスレッドで）: ワーカーの論理なら、その場で {@link #deliver} を頼む。呼び手の論理では、次のフレームが送る。
     *
     * @return ホストを起こしてよいか（閉じたビューへ遅れて届いたなら false）
     */
    public boolean landed() {
        if (loop.runsOnCaller() || !waiting()) return true;
        try {
            loop.post(this::deliver);
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    /**
     * 読み終えるのを待った後で（描画の側）: 届いた結果を送り、受け手が替えた所と新しく分かった大きさ（{@code arrived}）を {@code rebuild} で同じ時刻の
     * フレームに入れる。呼び手の論理なら、済むまで待つ。
     *
     * @return イベントを送ったか
     */
    public boolean settle(boolean arrived, Runnable rebuild) {
        if (!arrived && (!waiting() || loop.runsOnCaller() && !loop.readWhenFree(this::ready))) return false; // 送る物が無ければ、論理の側を動かさない
        AtomicBoolean told = new AtomicBoolean();
        loop.post(() -> {
            told.set(deliver());
            if (arrived) ui.imagesArrived();
            if (arrived || told.get()) rebuild.run();
        });
        loop.awaitCaller();
        return told.get();
    }
}
