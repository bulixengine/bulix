package io.github.bulixengine.core.l5_host.live_view;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.SheetLoader;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.stylesheet.SourceSizes;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentOwner;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.document_context.LayoutQuery;
import io.github.bulixengine.core.l2_document.dom.resource_loading.ResourceLoads;
import io.github.bulixengine.core.l1_base.media.image_request.ImageAnswer;
import io.github.bulixengine.core.l1_base.media.image_request.ImageChoice;
import io.github.bulixengine.core.l1_base.media.image_request.ImageRequest;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.CommittedFrame;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.PropertyTreesMemo;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.V3Frame;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.ViewMotion;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.BoxLayoutQuery;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.DomEdits;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.Scene3DWorlds;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.ViewNodes;
import io.github.bulixengine.core.l5_host.live_view.pointer_state.InputSessionState;
import io.github.bulixengine.core.l5_host.live_view.pointer_state.UiHitSupport;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.SmoothScrolls;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.UiTimers;
import io.github.bulixengine.api.event.Event;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.function.Function;

/**
 * ビューに入っている文書 1 つと、その文書の間だけ要る状態（BX-382）: 対話状態と変更台帳・スクロール量・1 フレームの組み立て・補間・3D の世界・タイマー・
 * 入力の途中経過・次のフレームの予約・確定したフレームと描いたフレーム。
 *
 * <p>ビューは文書を入れるたびにこれを新しく作り、文書が替わる・ビューが閉じるときに丸ごと手放す。欄ごとに消す口は持たない（足した欄を消し忘れると、
 * 前の文書がビューに残る）。文書の無いビューは、{@link #document} が null のこれを 1 つ持つ。文書が替わっても続く設定は {@link ViewSettings} から読む。
 * 論理の側の物で、ほかのスレッドは {@link #committed}・{@link #drawn} と予約だけに触る。</p>
 */
final class LiveDocument implements DocumentOwner {
    /** 入っている文書（無ければ null）と、その世代（無ければ 0）。 */
    @Nullable
    final Document document;
    final long generation;

    final InteractionState interaction = new InteractionState();
    final ScrollState scroll = new ScrollState();
    /** このビューの 1 フレームの組み立て（箱の木 → 断片木 → シーン）。 */
    final V3Frame v3 = new V3Frame();
    /**
     * 補間の表（{@link InteractionState#motionTable}。書き手 {@code StyleAnimator} の 1 つが、スタイルの解決の段が見たスタイルの変化から始める。
     * BX-329 ⑦）から、時刻ごとの property tree の動いている値と走っている補間の重ねの文脈を作る読み口。
     */
    final ViewMotion motion = new ViewMotion();
    final PropertyTreesMemo trees = new PropertyTreesMemo();
    final UiHitSupport hits = new UiHitSupport(interaction);
    /** 次のフレームの予約（無効化の段階・位置の決め直し・リサイズとその間引き）。 */
    final FrameRequests requests;
    /** 減速して近づけるスクロール（ホイール・アンカー・scroll-behavior: smooth）。フレームがビューの時刻で進める。 */
    final SmoothScrolls smooth;
    final Scene3DWorlds scene3d;
    final DomEdits edits;
    final UiTimers timers;
    final InputSessionState input;
    /** {@code scroll} イベントを送る箱をフレームごとに移す列（使い回す。BX-356）。 */
    final ArrayList<HtmlNode> scrolledNow = new ArrayList<>(2);

    /** 利用者の描画上の平行移動（要素の id が鍵。不変の表で、変えるたびに差し替える。BX-273）。 */
    volatile PaintOffsets offsets = PaintOffsets.EMPTY;
    /** 論理の側が最後に確定したフレーム（BX-273）と、外へ渡した写し。描画の側はどのスレッドからでもこれだけを読む。 */
    final CommittedFrame committed = new CommittedFrame();
    /**
     * 描画の側が最後に描いたフレーム（描いた時刻とその時刻の変形の木を持つ不変の値。BX-329 ⑥）。描くスレッドが書き、当たり判定が読む。描くホストが
     * 知らせなければ null。
     */
    @Nullable
    volatile RenderFrame drawn;
    /** 画像が届いた後、まだ組み直していないか（次のフレームが使う画像の大きさを全て引き直す）。 */
    boolean imagesReasked;
    /** 問いの前に組んだシーンの知らせを、まだ観測者へ渡していないか（次のフレームが渡す。BX-352）。 */
    boolean layoutUnnotified;
    /** 問いの前に組んだ結果を、まだフレームに出していないか（ホストの起床の条件。BX-352）。 */
    volatile boolean builtAhead;

    private final ViewSettings settings;
    private final BoxLayoutQuery query;
    /** {@code <link rel=stylesheet>} の中身の読み口（文書を入れたときの、ビューの資源の範囲。CSSOM の問いは文脈の外からも来る）。文書が無ければ null。 */
    @Nullable
    private final Function<String, String> resourceText;

    LiveDocument(ViewSettings settings, ViewNodes view, @Nullable Document document, long generation) {
        this.document = document;
        this.generation = generation;
        this.settings = settings;
        this.resourceText = document != null ? SheetLoader.effectiveResourceTextResolver() : null;
        ViewHost host = settings.host;
        interaction.canvasFonts(host::fontResolver); // <canvas> の文字もビューの書体で（BX-366B）
        interaction.bindStyleLookup(v3::styleOf); // CSSOM の算出スタイルは箱の木から
        interaction.bindClock(() -> settings.clock.now()); // イベントの時刻もビューの時計で読む
        interaction.bindRemoval(this::removed);
        v3.images(settings.layoutImages());
        v3.profiler(settings.profiler);
        v3.viewportScrollbars(settings.viewportScrollbars);
        this.requests = new FrameRequests(host, interaction.changeLedger());
        this.smooth = new SmoothScrolls(scroll, requests::reposition);
        this.scene3d = new Scene3DWorlds(view, settings.ids, interaction.changeLedger());
        this.edits = new DomEdits(view, interaction);
        this.timers = new UiTimers(settings.sessionId, settings.ids, () -> settings.clock.now(), () -> settings.errors);
        this.input = new InputSessionState(settings.pointer, settings.answers, EventScope.over(root()));
        // スクロールの口はスクロール量だけの更新（ホイールと同じ）。面は問いのスレッドで選ぶ（BX-352）
        this.query = new BoxLayoutQuery(scroll, requests::reposition, view::queryFrame, smooth, view, settings.answers);
    }

    /** 文書の DOM（文書が無い・DOM でないときは null）。 */
    @Nullable
    HtmlDocument dom() {
        return document != null && document.root instanceof HtmlDocument d ? d : null;
    }

    /** 文書の根（文書が無ければ null）。 */
    @Nullable
    HtmlNode root() {
        return document != null ? document.root : null;
    }

    /** DOM をこの状態に結ぶ（ビューがこれを今の文書にした直後）。 */
    void attach() {
        HtmlDocument dom = dom();
        if (dom == null) return;
        dom.setInteractionState(interaction);
        dom.owner(this);
        dom.window().errors(settings.errors);
    }

    /**
     * 文書の寿命を終える: 前の Window へ {@code pagehide} を知らせ（Java UI の Mount はここで閉じる。BX-364A）、要素の振る舞いを切り、DOM からここへの道を
     * 外す。続けて 3D の世界を終える（確定したフレームの写しは世界ごと終わるので、返さずに手放してよい）。ビューは、知らせが済むまでこれを今の文書と
     * して持つ。
     */
    void end() {
        try {
            HtmlDocument dom = dom();
            if (dom != null) dom.endLifetime();
        } finally {
            scene3d.close();
        }
    }

    /**
     * 部分木 {@code subtree} が文書から外れた（{@link InteractionState#removed} の続き。BX-386）。文書の間だけ生きる物が節を持つなら、ここで放す: 後から
     * {@code isConnected} で気づく形にすると、戻した節・別のビューへ移した節に、前の操作が効き続ける。
     */
    private void removed(HtmlNode subtree) {
        scroll.removed(subtree);
        smooth.removed(subtree);
        v3.removed(subtree);
        input.removed(subtree);
        settings.host.removed(subtree);
    }

    // ---- DOM から（DocumentOwner）

    @Override
    public void domChanged(HtmlNode node, @Nullable String attributeName) {
        edits.changed();
    }

    @Override
    public void focusLeaves() {
        settings.host.focusLeaves();
    }

    @Override
    public boolean visible() {
        return settings.visible;
    }

    @Nullable
    @Override
    public ImageRequest image(@Nullable String src, @Nullable String srcset, @Nullable String sizes, @Nullable ImageChoice unless) {
        CssParser.MediaEnvironment env = document.sheet != null ? document.sheet.mediaEnvironment() : CssParser.MediaEnvironment.of(0, 0);
        ImageChoice choice = SourceSizes.forImg(src, srcset, sizes, env.width(), env.height(), env.resolution()); // 箱と同じ選び方（ReplacedInput）
        return choice == null || choice.equals(unless) ? null : new ImageRequest(choice, settings.images.request(choice.url()));
    }

    @Nullable
    @Override
    public ImageAnswer imageAgain(String url, boolean fromHost) {
        return settings.images.again(url, fromHost);
    }

    @Override
    public boolean countsImages() {
        return settings.images.asked() != null;
    }

    @Override
    public String mediaName(String src) {
        return settings.images.mediaName(src);
    }

    /** 画面の大きさか DPR が変わった: 候補をそれで選ぶ画像を選び直す。 */
    void environmentChanged() {
        ResourceLoads l = dom() != null ? ResourceLoads.ifUsed(dom()) : null;
        if (l != null) l.environmentChanged();
    }

    @Override
    public void resourceSettled(HtmlNode element) {
        interaction.changeLedger().append(element, ChangeKind.REPLACED);
    }

    /** {@code :target} の規則が掛かる要素は見た目が変わる（子孫・兄弟の規則にも及ぶので全体を解き直す）。 */
    @Override
    public void targetChanged() {
        interaction.invalidateAll();
        requests.request(InvalidationLevel.RESTYLE);
    }

    @Override
    public void runInlineAction(HtmlNode node, Event event, String action) {
        settings.host.runInlineAction(node, event, action);
    }

    @Override
    public LayoutQuery layoutQuery() {
        return query;
    }

    @Nullable
    @Override
    public Function<String, String> resourceText() {
        return resourceText;
    }
}
