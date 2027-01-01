package io.github.bulixengine.api;

import io.github.bulixengine.api.accessibility.ViewAccessibility;
import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.api.frame.FrameSnapshot;
import io.github.bulixengine.api.frame.PixelSink;
import io.github.bulixengine.api.frame.ResourceUsage;
import io.github.bulixengine.api.frame.TextureHandle;
import io.github.bulixengine.api.frame.ViewFrames;
import io.github.bulixengine.api.input.ViewInput;
import io.github.bulixengine.spi.image.ImageSource;
import io.github.bulixengine.api_bridge.EnginePlatform;
import io.github.bulixengine.api_bridge.ViewSpec;
import io.github.bulixengine.api.frame.GpuApi;
import io.github.bulixengine.spi.gpu.HostGpu;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.api.dom.Window;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * HTML/CSS を「生きた画面」として動かすビュー 1 つ（ウィンドウ・オフスクリーン・ヘッドレス・カスタムホストのどこにマウントされていても同じ API）。
 * {@link BulixEngine#createView} か {@link BulixEngine#html} で作る。寸法・DPR・入力・描画先・時計・資源の解決・翻訳・書体はビューごとに持ち、
 * 作業スレッドと画素の資源の予算はエンジンのものを分け合う。座標はすべて CSS px（文書の左上が原点）、キーは DOM の {@code key}・{@code code} の名前。内部の DOM・
 * レイアウト型はこの API に現れない。
 *
 * <p><b>実行順（計画書 §2.5 の BX-360）</b>: ビューは論理の実行列を 1 本持ち、DOM・タイマー・イベントのハンドラはその上で 1 つずつ
 * 順に動く。既定（{@link Builder#workerThread} を呼ばない）は呼び手が直列に駆動し、呼んだスレッドがそのまま論理の側になる。ワーカー方式では
 * 論理の側はビューが持つスレッドで動き、DOM は {@link #post} の中から触る。</p>
 * <ul>
 *   <li><b>どのスレッドからでもよい</b>: {@link #post}・入力（{@link #input}）・{@link #requestFrame}・{@link #invalidate}・{@link #load}・
 *       {@link #stepLogic}・{@link #untilNextFrameMs}・{@link #frames}・{@link #extensions}・{@link #state}・寿命の購読・{@link #close}。
 *       入れた順に論理の側で動く。</li>
 *   <li><b>論理の側だけ</b>: {@link #window}（と Window の文書・タイマー）・{@link #elements}・拡張のサービス（{@link #extensions}。公式の 3D 拡張の {@code Scene3D} ほか）。
 *       呼び手方式では、ほかのスレッドが論理の側を動かしていない間の呼び手も論理の側。違反は {@link IllegalStateException}。</li>
 *   <li><b>描画の側だけ</b>（論理の側から呼ぶと {@link IllegalStateException}）: {@link #frame}・{@link #render}・{@link #pixels}・
 *       {@link #writePng}・{@link #texture}・{@link #resize}。</li>
 * </ul>
 * <p>呼び手方式では、仕事を入れたスレッドがその仕事を動かす。描画の側だけの口と、値を読むだけの口（{@link #untilNextFrameMs}・{@link #input} の読み口）は、
 * ほかのスレッドが {@link #post} で入れた仕事を引き受けない（BX-408）。例外は 2 つ: 論理の側の 1 フレームも動かす {@link #frame} と、待っていた画像が
 * 届いて組み直す描画（{@link #pixels}・{@link #writePng}・{@link Builder#manualTime} のビューの描画）。</p>
 *
 * <p><b>フレーム（BX-362）</b>: {@link #frame} は論理の側の 1 フレーム（{@link #stepLogic}）と、確定したフレームを描くこと（{@link #render}）を
 * 続けて行う簡易の入口。論理と描画を別々に駆動するホストは、論理の側で {@link #stepLogic} を呼んで不変のフレームを確定し、描画の側で
 * {@code frames().committed()} の最新を {@link #render} で描く（新しい確定を待たず、補間は描く時刻で引く）。どちらも同じ経路で組み・描く。
 * 確定したフレームと描いたフレームの写しは {@link #frames}、要素とハンドルの行き来は {@link #elements}。</p>
 *
 * <p><b>寿命</b>: {@link #load} は前の文書のタイマー・{@code requestAnimationFrame}・購読・要素の状態・文書の書体（{@code @font-face}）を
 * 終え、新しい {@link Window} と文書に替える。前の文書へ向けた遅れた知らせは届かない。ビューの設定と {@link #state} は残す。{@link #close} は
 * 何度呼んでもよく、閉じた後は寿命の通知・タイマー・{@link #post} の仕事が動かない。</p>
 *
 * <p><b>終わった後に持っている物</b>: 閉じたビューと前の文書は、中身（文書・画素・3D の場面・拡張・渡されたリスナー）を手放す。このビュー・
 * {@link Window}・要素・状態・3D の物などの取っ手を利用者が持ち続けても、メモリに残るのは取っ手だけになる。閉じたビューでは、読んで意味のある値
 * （大きさ・{@link #state} の最後の値）はそのまま読め、{@link #texture} は空、{@link #resourceUsage} は 0、リスナーの追加と {@link #onNavigate} は
 * 何もしない。{@link #pixels}・{@link #writePng} と拡張のサービスは {@link IllegalStateException}。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface View extends AutoCloseable {

    /** このビューを作ったエンジン（{@link BulixEngine#html} で作ったビューなら、閉じると一緒に閉じる専用のエンジン）。 */
    BulixEngine engine();

    /**
     * 今の文書の {@link Window}（論理の側だけ）。{@link #load} のたびに新しい Window に替わる。
     *
     * @throws IllegalStateException 論理の側でないスレッドから呼んだ・閉じた
     */
    Window window();

    /**
     * 論理の側で {@code task} を動かす（どのスレッドからでもよい。入れた順に、その時の {@link #window} を渡して動く）。戻り値は仕事が
     * 終わると完了し、仕事の例外で失敗する（仕事が投げた {@link java.util.concurrent.CancellationException} も失敗として
     * {@link java.util.concurrent.CompletionException} で包む）。取り消して返すのは、閉じたビューへ入れて動かさなかった仕事だけ。
     *
     * <p>完了した時には、その仕事が変えた入力の状態（{@link #input} の読み口）と、次にフレームが要る時（{@link #untilNextFrameMs}）が、
     * 結果を受け取ったスレッドから見える。</p>
     *
     * <p>呼び手方式で論理の側の外から呼べば、呼び手がそのまま動かしてから戻る。ただし、ほかのスレッドが論理の側を動かしている間に呼べば、動かしている
     * スレッドが続けて動かし、呼び手は待たずに戻る（戻った時にはまだ完了していないことがある）。どちらの方式でも、論理の側の仕事の中から呼んだときは、今の仕事が
     * 終わった後に動く（戻った時にはまだ完了していない）。だから論理の側の仕事の中で戻り値を待たない（{@code join()}・{@code get()} は
     * 自分が終わるのを待って止まる）。後に続けるなら {@code thenRun} などでつなぐ。</p>
     */
    CompletableFuture<Void> post(Consumer<? super Window> task);

    /**
     * 直近のフレームの結果を GPU のテクスチャのまま返す（コピーなし）。GPU 描画（{@link BulixEngine.Target#GPU}）の面だけ。
     * ソフトウェア描画の面は空。GPU の面も、描いた絵が無い間は空: まだ {@link #frame}・{@link #render} で描いていない（描画先は初めて描くときに作る）、
     * {@link #resize} の後にまだ描いていない、見えない間に低メモリの知らせで描画先を返した（{@link #setVisible}）。
     */
    default java.util.Optional<TextureHandle> texture() {
        return java.util.Optional.empty();
    }

    /** 面の幅（CSS px）。 */
    int width();

    /** 面の高さ（CSS px）。 */
    int height();

    /**
     * 大きさを変える（{@link #width}・{@link #height} はすぐ変わり、論理の側が次に動く初めに受け取って、次の {@link #frame} で再レイアウトされる）。描画先は次に描くときに作り直すので（それまで {@link #texture} は空）、組み直す前に
     * {@link #render} を呼べば、前に確定したフレームを新しい描画先へ描く。
     */
    void resize(int width, int height);

    /**
     * 大きさと DPR を変える（描画の側だけ。次の {@link #frame} で再レイアウトし、DPR が変われば {@code @media (resolution)}・
     * {@code srcset} を解き直して、その倍率の画素で描く）。窓が別の DPI の画面へ移ったとき・ホストの UI の倍率が変わったときに使う（BX-365A）。
     */
    @ApiStatus.AvailableSince("2.0")
    void resize(int width, int height, float devicePixelRatio);

    /**
     * ビューの時計の今の時刻（{@code performance.now()} と同じ、単調なミリ秒。端数つき。どのスレッドからでもよい）。イベントの {@code timeStamp} と
     * タイマーがこの時計で動くので、自分の時計を持たないホストは {@code view.frame(view.now(), false)} と渡せば
     * {@code requestAnimationFrame} の時刻とも起点がそろう。{@link Builder#manualTime} のビューでは最後に渡した時刻。
     */
    @ApiStatus.AvailableSince("2.0")
    double now();

    /**
     * 時刻 {@code nowMs}（ミリ秒、端数つき・単調増加。144 Hz なら 1 フレーム 6.944…）まで進めて、必要なら面へ描く。タイマー・アニメーション・
     * 再レイアウトもここで進む。起点はホストが決めてよい（差だけに意味がある。{@link #now} を渡すのが簡単）。壁時計
     * （{@code System.currentTimeMillis()}）は時計合わせで戻りうるので渡さない。
     * {@link Builder#manualTime} のビューでは、この {@code nowMs} が面の時計そのものになる。
     *
     * @param force 変化が無くても描き直す
     * @return 描いたか
     * @throws IllegalArgumentException {@code nowMs} が有限でない
     */
    boolean frame(double nowMs, boolean force);

    /**
     * 論理の側の 1 フレーム: 時刻 {@code nowMs}（ミリ秒、単調増加）まで進め（タイマー・{@code requestAnimationFrame}・補間・再スタイル・
     * 再レイアウト）、見た目が変わっていれば不変のフレームを確定する（{@code frames().committed()}）。どのスレッドからでもよく、呼び手方式では
     * 戻る前に確定し、ワーカー方式では論理の側へ頼んで待たずに戻る（まだ組んでいない頼みは時刻を進めて 1 回にまとめる）。
     * {@link Builder#manualTime} のビューでは、この時刻がビューの時計になる。描かない（描くのは {@link #render}）。
     */
    void stepLogic(double nowMs);

    /**
     * 描かずに、開いている動画の音だけを今の時刻まで進める（描画の側。{@link #render} と同じスレッドから）。面が見えない間も音を続けたいホストが、
     * 描かない拍ごとに {@link #render} の代わりに呼ぶ（例: ゲームの世界に置いた画面にプレイヤーが背を向けている間）。絵の変換・描画・GPU への
     * 転送はしない。最後に確定したフレームから外れた動画は、描いたときと同じく閉じて止める。呼ばない間は音が途切れ、次に呼ぶか描いたときに
     * 今の位置から続く。動画はその要素を 1 度描いたときに開くので、まだ描いていない動画の音は始まらない。
     */
    @ApiStatus.AvailableSince("2.0")
    void stepMedia();

    /**
     * 確定したフレームの写し {@code frame}（このビューの {@code frames().committed()} が返したもの）を、時刻 {@code drawTimeMs} の補間の値で
     * 描く（描画の側だけ。確定した時刻より前なら確定した時刻で描く）。前に描いたものと同じフレームで、補間も止まっていて、外の事情の描き直しも
     * 無ければ描かない。描き終えると {@code frames().drawn()} がこの時刻の写しになる（描かなかった・失敗したら進めない）。
     *
     * @return 描いたか
     * @throws IllegalArgumentException 他のビューのフレーム
     */
    default boolean render(FrameSnapshot frame, double drawTimeMs) {
        return render(frame, drawTimeMs, java.util.Set.of());
    }

    /**
     * {@link #render(FrameSnapshot, double)} と同じく描き、要素 {@code hidden} が自分で塗るもの（背景・枠線・影・文字・置換要素の中身）は
     * 描かない。子の要素と兄弟は描き、レイアウトも当たり判定も変えない（ホストが同じ要素を別の場所に描くとき。例: ゲームの HUD の要素を世界の
     * 中の実体の上に描く）。フレームごとに違ってよく、前に描いたときと違えば全面を描き直す（同じなら変わった範囲だけ）。前の文書の世代の
     * ハンドルと、{@code frame} に居ない要素（もう外した・まだ組んでいない）のハンドルは無視する。
     *
     * @return 描いたか
     * @throws IllegalArgumentException 他のビューのフレームか、他のビューの要素のハンドル
     */
    @ApiStatus.AvailableSince("2.0")
    boolean render(FrameSnapshot frame, double drawTimeMs, java.util.Collection<? extends ElementHandle> hidden);

    /** 確定したフレームと描いたフレームの写しの読み口（どのスレッドからでもよい。BX-362）。 */
    ViewFrames frames();

    /**
     * 確定したフレームを、ビューとは別の細かさ {@code devicePixelRatio} で描く追加の出力を開く（BX-365B）。大きさはビューに従い、ビューを閉じれば
     * 閉じる。描画の側から呼ぶ。
     *
     * @throws IllegalArgumentException {@code devicePixelRatio} が 0 以下
     * @throws IllegalStateException 閉じたビュー
     */
    @ApiStatus.AvailableSince("2.0")
    ViewOutput openOutput(float devicePixelRatio);

    /** 要素とハンドルの行き来（論理の側だけ。BX-362）。 */
    ViewElements elements();

    /** 入れた拡張と、拡張が置いたホストの値（どのスレッドからでもよい。BX-363）。 */
    ViewExtensions extensions();

    // ---- 入力 ----

    /**
     * 入力の口（どのスレッドからでもよい。BX-362）: {@code input().dispatch(HostInput.keyDown("a", "KeyA", 0))} のように入れ、結果
     * {@link io.github.bulixengine.api.input.InputResult InputResult} を受ける。フォーカス・編集の状態・押下を握っている要素もここから読む。
     */
    ViewInput input();

    /** リンクの遷移要求（{@code href}）を受け取る。 */
    void onNavigate(Consumer<String> handler);

    // ---- ライフサイクル ----

    /**
     * 文書を別の HTML に差し替える。前の文書のタイマー・{@code requestAnimationFrame}・購読・要素の状態・文書の書体を終え、新しい
     * {@link Window} と文書に替える。ビューの設定（大きさ・翻訳・資源・持ち込んだ書体・遷移の受け手）と {@link #state()} は保たれ、新しい
     * 文書へ当て直される。
     */
    void load(String html);

    /**
     * 独自の構文で書いた {@code source} を、解析の前に {@code transform} で標準の HTML へ直してから {@link #load(String)} と同じに差し替える
     * （Markdown は {@link DocumentTransform#markdown()}）。変換は論理の側で 1 回呼ぶ。変換が例外を投げるか {@code null} を返すと、今の文書を
     * 保ち {@link ViewLifecycleListener#onLoadFailed} へ知らせる。通常の {@link #load(String)}・{@code innerHTML} は独自の構文を解かない。
     */
    @ApiStatus.AvailableSince("2.0")
    void load(String source, DocumentTransform transform);

    /** 変化が無くても次のフレームで描き直す（ホストの事情。どのスレッドからでもよい）。 */
    void requestFrame();

    /**
     * このビューが見えるかを知らせる（既定は見える。どのスレッドからでもよい。Page Visibility）。見えないと知らせると、頁の {@code document.isHidden()} が真になって
     * {@code visibilitychange} が届き、見えるまで次のように休む。文書を {@link #load} で替えても、この状態は続く。
     * <ul>
     *   <li>描画の更新（{@code requestAnimationFrame}・補間・再レイアウト・観測者・フレームの確定）は止まり、見えた後の最初のフレームで、溜まった変化を
     *       まとめて出す。頁の Java が大きさや位置を問えば、その場で組んで今の値を答える。</li>
     *   <li>タイマーは 1 秒に 1 度まで（期限から 1 秒以内）に間引く。{@link #post} の仕事と入力は、そのまま動く。</li>
     *   <li>{@link #untilNextFrameMs} は次のタイマーまでの時間（無ければ無限）になり、{@link #frame} は {@code force} でなければ描かない。
     *       {@link #render} はフレームを指すので、見えなくても描く。音を続けるなら {@link #stepMedia} を呼ぶ。</li>
     *   <li>低メモリの知らせ（{@link io.github.bulixengine.api.frame.ResourceBudget#trim ResourceBudget#trim}）か予算の超過の後の {@link #frame} で、描画先を含む画素の資源を全て返す（それまでは、すぐ見せられるよう
     *       持っておく）。{@link #texture} は空になり、渡したハンドルは無効になる。頁の状態はそのままで、次に描くか {@link #pixels} を呼ぶと、作り直して
     *       同じ絵を描く。メモリのために頁を閉じなくてよい。</li>
     * </ul>
     * 窓に出したビュー（{@link Builder#openWindow}）には、窓の最小化と復帰を窓が知らせる。
     */
    @ApiStatus.AvailableSince("2.0")
    void setVisible(boolean visible);

    /** 外の入力が変わった要素の知らせ（{@code invalidate().paint(handle)}・{@code layout(handle)}。どのスレッドからでもよい）。 */
    Invalidation invalidate();

    /**
     * 次にフレームが要るまでのミリ秒（読むだけで論理の側に仕事を入れない。どのスレッドからでもよい）: 0 は今（入力の反映待ち・補間・
     * まだ描いていない確定したフレーム・{@link #requestFrame}）、期限のあるタイマーだけが待っていればその時刻まで（1 ミリ秒より細かい端数を含む）、
     * 何も無ければ {@link Double#POSITIVE_INFINITY}（入力が来るまで眠ってよい）。見えないビュー（{@link #setVisible}）は、間引いたタイマーだけで
     * 起きる。整数のミリ秒を取る口で眠るときは
     * {@code (long) Math.ceil(ms)} にする（切り捨てると期限の直前に 0 で回り続ける。無限は {@link Long#MAX_VALUE} になる）。
     *
     * <p>確定したフレームは、ビュー自身の描画器か開いている追加の出力（{@link #openOutput}）のどれか 1 つが描き終えれば、描いたとみなす。
     * 追加の出力だけで描くビューも休める。2 つ以上へ描くホストは、0 のときに見えている描画先の全てへ描く。</p>
     */
    double untilNextFrameMs();

    /**
     * この面の画素の資源の使用量（計画書 BX-313J。描画先・保つ層・作業用の層・アトラスなど。予算を共有していてもこの面の分だけ。
     * ビューの間で分け合う画像と、ホストの場所で描くビューの作業用の層は、エンジンの {@link io.github.bulixengine.api.frame.ResourceBudget#usage ResourceBudget#usage} にだけ入る）。
     * 予算はエンジンの {@link BulixEngine#budget}。
     */
    ResourceUsage resourceUsage();

    /** リアクティブな状態。 */
    ViewState state();

    /**
     * 読み上げの口（計画書 BX-222A）: 頁の役割・名前・状態の木と、変わったことの知らせ、利用者の代わりの操作。OS のスクリーンリーダーへは渡さない（ホストが、
     * 自分の読み上げの仕組みへ渡す）。使わなければ何も払わない。
     */
    @ApiStatus.AvailableSince("2.0")
    ViewAccessibility accessibility();

    /** 生存期間の通知を購読する。 */
    void addLifecycleListener(ViewLifecycleListener listener);

    void removeLifecycleListener(ViewLifecycleListener listener);

    /** {@link #close} を呼んだか（解放を終える前から true。以後の仕事・入力・フレームは動かない）。 */
    boolean isClosed();

    // ---- 出力 ----

    /**
     * 直近のフレームの画素（事前乗算の ARGB、左上原点、{@link #pixelWidth()} × {@link #pixelHeight()}）。次の {@link #frame} まで有効。
     * その絵が引いた手元の画像（ローカル・クラスパス・{@code data:}・ホストの {@link io.github.bulixengine.spi.image.ImageSource}）の復号がまだなら、
     * 済むのを待って描き直してから返す（取得中の HTTP の画像は待たない）。毎フレーム出すホストは、待たない {@link Builder#sink} か {@link #texture} を使う。
     *
     * @throws IllegalStateException 閉じたビュー
     */
    int[] pixels();

    int pixelWidth();

    int pixelHeight();

    /**
     * 直近のフレームを PNG として書き出す（親のフォルダは作る。手元の画像を待つのは {@link #pixels} と同じ）。
     *
     * @throws IllegalStateException 閉じたビュー
     */
    void writePng(Path file) throws IOException;

    /**
     * 閉じて保持している資源を解放する（何度呼んでもよい。{@link BulixEngine#html} で作ったビューなら専用のエンジンも閉じる）。
     *
     * <p>どのスレッドからでもよいが、このビューの論理の側の仕事（{@link #post} の中・寿命の通知・イベントのハンドラ）の中からは呼ばない
     * （自分の仕事が終わるのを待てないので {@link IllegalStateException} で断り、何も変えない）。順は {@link ViewLifecycleListener#onClosed}
     * → 今動いている論理の側の仕事の終わり → {@link ViewLifecycleListener#onDocumentDetached}（1 度）→ 描画器・画像・動画と音の出口・
     * 書体・論理のスレッドの解放 → 戻る。戻った後に通知は来ない。描画の側の仕事（{@link #frame}・{@link #render}）と通知
     * （{@link ViewLifecycleListener#onFrame}）が動いていれば、それが終わってから解放する。</p>
     *
     * <p>{@link ViewLifecycleListener#onFrame}・{@link ViewLifecycleListener#onResized} の中から閉じてもよい（残りの購読へは届かない）。描く途中で
     * 呼ばれるホストのコード（要素の描き手・{@code HostFont#draw}・画像の出所）の中から閉じてもよく、解放はそのフレームを描き終えてから行う。
     * そのとき別のスレッドがもう閉じている最中なら、待たずに戻る（解放は閉じる側が続ける）。</p>
     *
     * <p>論理の側の仕事が終わるのを待つ時間に上限は無い。待つ間にこのスレッドが割り込まれたら、資源を解放せずに
     * {@link IllegalStateException} を投げる（割り込みの印は戻す。{@link #isClosed} は true のまま）。その後に呼び直すと続きを待って解放を
     * 終える。通知先と各資源の解放が投げた例外は残りの通知と解放を止めず、全て試した後に最初の例外へ後続を
     * {@linkplain Throwable#getSuppressed() 添えて} 投げる。</p>
     */
    @Override
    void close();

    /** ビューの組み立て（{@link BulixEngine#createView}・{@link BulixEngine#html}）。 */
    final class Builder {
        /** null なら {@link #build} で専用のエンジンを作り、ビューを閉じると一緒に閉じる。 */
        private final @Nullable BulixEngine engine;
        private String html;
        private int width = 800;
        private int height = 600;
        private float dpr = 1f;
        private int clearColor = 0x00000000;
        private BulixEngine.Target target = BulixEngine.Target.SOFTWARE;
        private PixelSink sink;
        private final java.util.List<ViewFont> fonts = new java.util.ArrayList<>();
        private boolean systemFonts = true;
        private ImageSource images;
        private boolean webImages;
        private boolean videos;
        private java.util.function.Function<? super ElementHandle, ? extends io.github.bulixengine.spi.media.AudioOutput> audio;
        private java.util.function.Function<String, String> mediaNames;
        private Path localImages;
        private GpuApi gpuApi = GpuApi.AUTO;
        private HostGpu hostGpu;
        private java.util.function.Function<String, String> i18n;
        private java.util.function.Function<String, String> resources;
        private java.util.function.Function<String, java.io.InputStream> classpathResources;
        private boolean manualTime;
        private boolean workerThread;
        private ScriptHost scripts;
        private final java.util.List<io.github.bulixengine.spi.Extension> extensions = new java.util.ArrayList<>();
        private boolean noDefaultExtensions;
        private final java.util.Set<Class<?>> withoutDefaults = new java.util.HashSet<>();
        private final java.util.List<ViewLifecycleListener> lifecycle = new java.util.ArrayList<>();
        private java.util.function.Consumer<? super ErrorReport> onError;

        Builder(@Nullable BulixEngine engine, String html) {
            this.engine = engine;
            this.html = html;
        }

        /** 最初の文書（HTML 文字列）。 */
        public Builder html(String html) {
            this.html = java.util.Objects.requireNonNull(html, "html");
            return this;
        }

        /** ビューの大きさ（CSS px）。既定 800×600。 */
        public Builder size(int widthCss, int heightCss) {
            if (widthCss <= 0 || heightCss <= 0) throw new IllegalArgumentException("size must be positive");
            this.width = widthCss;
            this.height = heightCss;
            return this;
        }

        /** 1 CSS px あたりの画素数。既定 1。 */
        public Builder devicePixelRatio(float ratio) {
            if (!(ratio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
            this.dpr = ratio;
            return this;
        }

        /** 背景を塗る色（{@code 0xAARRGGBB}。上の 8 ビットが不透明度なので、不透明な白は {@code 0xFFFFFFFF}）。既定は透明。 */
        public Builder clearColor(int argb) {
            this.clearColor = argb;
            return this;
        }

        /** 描画先を選ぶ。 */
        public Builder target(BulixEngine.Target target) {
            this.target = java.util.Objects.requireNonNull(target, "target");
            return this;
        }

        /** {@link BulixEngine.Target#GPU} で使うグラフィックス API。既定 {@link GpuApi#AUTO}。 */
        public Builder gpu(GpuApi api) {
            this.gpuApi = java.util.Objects.requireNonNull(api, "api");
            return this;
        }

        /**
         * ホストが持つ GPU（GL の文脈・Vulkan の装置とキュー・ホストの描画エンジンの上の装置。{@link HostGpu}）で描く。結果は
         * {@link View#texture()} でコピーなしに受け取れる。{@link BulixEngine.Target#GPU} で使い、{@link #gpu} が {@link GpuApi#AUTO} なら
         * {@code host.api()} の実装が選ばれる。{@link #gpu} がホストの API と食い違えば {@link #build} が {@link IllegalStateException} にする。
         * {@link #build} もホストの描画スレッドから呼ぶ。ホストの文脈・装置はエンジンが閉じない。
         */
        public Builder hostDevice(HostGpu host) {
            this.hostGpu = java.util.Objects.requireNonNull(host, "host");
            return this;
        }

        /**
         * 描くたびに画素を受け取るカスタムホストの窓口を付ける（{@link PixelSink}）。画像は背景で復号し、描画は待たないので、まだ無い画像は
         * 最初のフレームに載らず、届いた後の {@link View#frame} が描き直して渡す。画像の揃った 1 枚だけが要るなら {@link View#pixels}・
         * {@link View#writePng} を使うか、{@link #manualTime} を付ける。
         */
        public Builder sink(PixelSink sink) {
            this.sink = java.util.Objects.requireNonNull(sink, "sink");
            return this;
        }

        /** 書体（TTF / OTF）を持ち込む。同じ名前の OS の書体より先に使われる。読めない書体は {@link #build} が例外にする。 */
        public Builder font(ViewFont font) {
            fonts.add(java.util.Objects.requireNonNull(font, "font"));
            return this;
        }

        /** {@code font(ViewFont.of(family, data))} の近道。 */
        public Builder font(String family, byte[] data) {
            return font(ViewFont.of(family, data));
        }

        /** {@code font(ViewFont.of(family, file))} の近道。 */
        public Builder font(String family, Path file) {
            return font(ViewFont.of(family, file));
        }

        /**
         * OS の書体を使うか。既定 true。false なら文字の配置（送り幅）は持ち込んだ書体と内蔵の標準フォント（幅の表だけ）で決まるが、
         * 描画は、持ち込んだ書体に輪郭のある書体が無いと OS の書体で字を描く。OS をまたいで同じ画素にするには {@link #font} で書体を渡す
         * （同じ書体ファイルなら Windows と Linux で画素が一致する。計画書 BX-384C）。
         */
        public Builder systemFonts(boolean use) {
            this.systemFonts = use;
            return this;
        }

        /**
         * 画像の出所を差し込む（このビューだけ）。{@code null} を返した {@code src} は既定の解決へ回る。CSS の中の相対の名前は、その CSS の名前から
         * 数えた、頁から見た名前で届く（{@code css/a.css} の {@code url(bg.png)} は {@code css/bg.png}。{@link #resources}）。
         */
        public Builder images(ImageSource source) {
            this.images = java.util.Objects.requireNonNull(source, "source");
            return this;
        }

        /**
         * {@code http(s)://} の画像も取得するか（背景スレッドで取得し、取れたら自動で描き直す。ローカル／LAN は断る）。既定 false。
         * true なら {@code <video>} も再生する（{@link #videos}）。
         */
        public Builder webImages(boolean allow) {
            this.webImages = allow;
            return this;
        }

        /**
         * {@code <video>} をエンジンの復号の口（{@link BulixEngine.Builder#videoDecoder}）で再生するか（BX-366C）。既定 false
         * （{@link #webImages} が true なら再生する）。{@code http(s)://} の画像は引かないので、画像の取得をホストが {@link #images} で受け持つ
         * 面に使う。このとき遠くの GIF（{@code <img src="https://….gif">}）もエンジンは取得せず、復号の口へ動画として渡す。
         */
        public Builder videos(boolean play) {
            this.videos = play;
            return this;
        }

        /**
         * 動画の音の出口の作り手（BX-366C。{@link io.github.bulixengine.spi.media.AudioOutput}）。音を持つ {@code <video>} ごとに 1 度、
         * その要素のハンドルを渡して、ビューの描画の側のスレッドで呼ぶ（要素の場所で音の出る所を変える・要素ごとに音量を持つなど。null を返せば
         * その動画は鳴らさない）。要素の属性を読むなら、論理の側で {@link ViewElements#resolve} する。渡さなければ音を読み捨てる（既定）。
         */
        public Builder audio(java.util.function.Function<? super ElementHandle, ? extends io.github.bulixengine.spi.media.AudioOutput> outputs) {
            this.audio = java.util.Objects.requireNonNull(outputs, "outputs");
            return this;
        }

        /**
         * 頁の {@code <video>}・{@code <audio>} の {@code src} から、開く中身の名前を決める口（このビューだけ。BX-404）。エンジンは頁の場所を知らないので、
         * 頁からの相対の名前は、頁の場所を知るホストが読み替える（画像は {@link #images}、CSS は {@link #resources} が同じ役をする）:
         *
         * <pre>{@code
         * // 頁 mymod:pages/intro.html の <video src="clips/a.mp4"> は mymod:pages/clips/a.mp4
         * .mediaNames(src -> src.contains(":") ? null : "mymod:pages/" + src)
         * }</pre>
         *
         * <p>書いたままの {@code src} を全て渡す（{@code https:}・{@code ..} を含む名前も）。{@code null} を返した名前は、書いたまま開く。返した名前にも
         * 書いた名前と同じ規則が掛かる: {@code http(s)} の URL とホストの資源の名前（{@code 名前空間:パス}）は復号の口へ渡り、ローカルのファイルは
         * {@link #localImages} の下だけを読む。</p>
         *
         * <p>再生 1 つに 1 度、初めて箱を作るときに、論理の側のスレッドで呼ぶ（すぐに戻る。中身を読まない）。{@code src} を書き換えた・失敗した再生に同じ
         * {@code src} を書いたときは、また呼ぶ。</p>
         */
        public Builder mediaNames(java.util.function.Function<String, @Nullable String> resolver) {
            this.mediaNames = java.util.Objects.requireNonNull(resolver, "resolver");
            return this;
        }

        /**
         * ローカルのファイルの画像（{@code file:}・絶対パス・相対パス）を、{@code directory} の下に限って読む。相対パスは
         * {@code directory} からの相対。{@code ..} やシンボリックリンクで外へ出るものは読まない。既定ではローカルのファイルを読まない
         * （{@code data:}・クラスパス・{@link #images} で差し込んだ出所は常に引く）。
         *
         * @throws IllegalArgumentException {@code directory} が無い・ディレクトリでない
         */
        public Builder localImages(Path directory) {
            java.util.Objects.requireNonNull(directory, "directory");
            if (!java.nio.file.Files.isDirectory(directory)) throw new IllegalArgumentException("not a directory: " + directory);
            this.localImages = directory;
            return this;
        }

        /** 翻訳（{@code {{i18n:key}}}・{@code data-i18n} など）の解決を差し込む（このビューだけ）。差し込まなければ訳さず、書かれたまま残る。 */
        public Builder i18n(java.util.function.Function<String, String> resolver) {
            this.i18n = java.util.Objects.requireNonNull(resolver, "resolver");
            return this;
        }

        /**
         * リソース（{@code <link href>} / {@code @import} / テンプレート）の本文の解決を差し込む（このビューだけ）。名前を受けて本文を返し、
         * {@code null} を返した名前は既定の解決（組み込みテーマ・クラスパスなど）へ回る。
         *
         * <p>名前は頁から見た名前。{@code <link href>} は書いたまま届き、CSS の中の相対の名前（{@code @import}・{@code url()}・{@code @font-face} の
         * {@code src}）は、ブラウザーと同じに、その CSS の名前から数えて届く（{@code css/a.css} の {@code @import 'b.css'} は {@code css/b.css}。BX-409）。
         * {@code /} と {@code #} で始まる名前と、{@code https:}・{@code data:}・名前空間つきの名前（{@code ns:path}）は、書いたまま届く。</p>
         */
        public Builder resources(java.util.function.Function<String, String> resolver) {
            this.resources = java.util.Objects.requireNonNull(resolver, "resolver");
            return this;
        }

        /**
         * クラスパスの資源（{@code classpath:}・先頭が {@code /} の画像の URL、{@code ns:path} の
         * {@code /assets/<ns>/<path>} の CSS とテンプレート）を、エンジン自身の資源の後に {@code opener} で開く（このビューだけ。BX-367F）。
         * {@code opener} は先頭が {@code /} の絶対の名前を受けて、開いた流れか（無ければ）{@code null} を返す。エンジンが読み終えたら閉じる。
         * 画像は背景のスレッドで読むので、{@code opener} は複数のスレッドから同時に呼ばれうる。
         *
         * <p>渡さなければ、{@link #build}・{@link #openWindow} を呼んだスレッドの文脈のクラスローダー（{@link Thread#getContextClassLoader}。
         * 無ければシステムのクラスローダー）をその時に 1 度読み、その {@link ClassLoader#getResourceAsStream} で探す。クラスパスでは利用者の JAR の
         * 資源がそのまま見える。モジュールパスでは JPMS の規則で、名前のあるモジュールのパッケージ（クラスの無い {@code assets/<ns>/} のような
         * ディレクトリもパッケージになる）の資源は無条件に {@code opens} したものしか見えない。自分のモジュールの資源を {@code opens} せずに
         * 渡すには、自分のクラスから開く口を渡す: {@code .classpathResources(MyApp.class::getResourceAsStream)}（クラスパスでも同じに働く）。
         * 読み手を丸ごと差し替えるには {@link #images}・{@link #resources} を使う。</p>
         */
        @ApiStatus.AvailableSince("2.0")
        public Builder classpathResources(java.util.function.Function<String, java.io.InputStream> opener) {
            this.classpathResources = java.util.Objects.requireNonNull(opener, "opener");
            return this;
        }

        /** 資源を開く口: 渡したもの、無ければ今のスレッドの文脈のクラスローダー（それも無ければシステムのクラスローダー）。 */
        private java.util.function.Function<String, java.io.InputStream> classpathResources() {
            if (classpathResources != null) return classpathResources;
            ClassLoader context = Thread.currentThread().getContextClassLoader();
            ClassLoader loader = context != null ? context : ClassLoader.getSystemClassLoader();
            return name -> loader.getResourceAsStream(name.substring(1));
        }

        /**
         * ビューの時刻を {@link View#frame} に渡した {@code nowMs} だけで進める（実時計を読まない）。タイマー・
         * {@code requestAnimationFrame}・CSS の遷移とアニメーション・ホイールのスクロールの減速・入力の間引き・ダブルクリックの判定・
         * イベントの {@code timeStamp} が、すべてこの時刻で決まる。時刻は 0 から始まり、フレームの間の入力は直前のフレームの時刻に起きたことになる。
         * 同じ文書・同じ入力の列・同じ {@code nowMs} の列なら、何度・どのスレッドで・どちらの実行方式で動かしても同じ画素と同じイベントの順になる
         * （画像は背景で復号するので、このビューの描画は、手元の画像が揃うのを待ってから戻る。取得中の HTTP の画像は待たない）。
         * 既定は実時計（{@code nowMs} はアニメーションの時刻にだけ使う）。
         */
        public Builder manualTime() {
            this.manualTime = true;
            return this;
        }

        /**
         * 論理の側（DOM・タイマー・イベントのハンドラ・スタイルとレイアウトの組み立て）を、ビューが持つスレッド 1 本で動かす（ワーカー方式）。
         * DOM は {@link View#post} の中から触り、{@link View#frame} は論理の側を待たずに確定したフレームを描く。既定は呼び手方式。
         */
        public Builder workerThread() {
            this.workerThread = true;
            return this;
        }

        /**
         * 文書の {@code <script>} を {@code host} で動かす（BX-361C。{@link ScriptHost} に動かす時点と範囲）。最初の文書の解析の前に登録し、
         * 後の {@link View#load} の文書にも使う。登録しなければ {@code <script>} は動かない（既定）。
         */
        public Builder scripts(ScriptHost host) {
            this.scripts = java.util.Objects.requireNonNull(host, "host");
            return this;
        }

        /**
         * このビューに拡張を入れる（BX-363。{@link io.github.bulixengine.spi.Extension}）。足した順に、エンジンの既定の拡張
         * （{@link BulixEngine.Builder#extension}）の後で {@code install} する。重なる登録は {@link #build} が {@link IllegalStateException} にする。
         */
        public Builder extension(io.github.bulixengine.spi.Extension extension) {
            extensions.add(java.util.Objects.requireNonNull(extension, "extension"));
            return this;
        }

        /**
         * 寿命の知らせ {@code listener} を最初の文書より前に登録する（BX-366D）。{@link View#addLifecycleListener} と同じ知らせに加えて、最初の文書の
         * {@link ViewLifecycleListener#onDocumentAttached}（最初の {@code <script>} より前）も届く。足した順に知らせる。
         */
        @ApiStatus.AvailableSince("2.0")
        public Builder lifecycleListener(ViewLifecycleListener listener) {
            lifecycle.add(java.util.Objects.requireNonNull(listener, "listener"));
            return this;
        }

        /**
         * ページの中で動く利用者のコード（リスナー・タイマー・観測者・スクリプト・拡張の描き手など。{@link ErrorReport.Source}）が投げた例外を受け取る。
         * 1 つの例外は 1 度だけ届き、ほかのリスナーとページは続く（HTML の report the exception）。決めなければログに書く。
         *
         * <p>例外が起きたスレッドで呼ぶ（多くは論理の側、描き手の例外は描画の側）。{@code handler} が投げた例外はログに書いて捨てる。
         * {@link View#post} の仕事の例外は、返した {@code CompletableFuture} に入り、ここへは届かない。</p>
         */
        @ApiStatus.AvailableSince("2.0")
        public Builder onError(java.util.function.Consumer<? super ErrorReport> handler) {
            this.onError = java.util.Objects.requireNonNull(handler, "handler");
            return this;
        }

        /** エンジンの既定の拡張を、このビューには入れない。 */
        public Builder withoutDefaultExtensions() {
            this.noDefaultExtensions = true;
            return this;
        }

        /** エンジンの既定の拡張のうち、ファクトリが作った拡張のクラスが {@code type} のものを、このビューには入れない。 */
        public Builder withoutDefaultExtension(Class<? extends io.github.bulixengine.spi.Extension> type) {
            withoutDefaults.add(java.util.Objects.requireNonNull(type, "type"));
            return this;
        }

        /** 入れる拡張（エンジンの既定をファクトリで作り、外すものを除き、ビューで足したものを続ける）。 */
        private java.util.List<io.github.bulixengine.spi.Extension> extensions(BulixEngine owner) {
            java.util.List<io.github.bulixengine.spi.Extension> out = new java.util.ArrayList<>();
            if (!noDefaultExtensions) {
                for (var factory : owner.defaultExtensions()) {
                    var e = java.util.Objects.requireNonNull(factory.get(), "既定の拡張のファクトリが null を返した");
                    if (!withoutDefaults.contains(e.getClass())) out.add(e);
                }
            }
            out.addAll(extensions);
            return java.util.List.copyOf(out);
        }

        /** ビューを作って最初の文書を読み込む。 */
        public View build() {
            BulixEngine owner = engine != null ? engine : BulixEngine.builder().build();
            OwnedResources mine = new OwnedResources();
            if (engine == null) mine.own(owner); // 専用のエンジンは、作れたらビューが閉じる
            try {
                return owner.impl().createView(new ViewSpec(html, width, height, dpr, clearColor, target, sink,
                        java.util.List.copyOf(fonts), systemFonts, images, webImages, videos, audio, mediaNames, localImages, gpuApi, hostGpu, i18n, resources,
                        classpathResources(), manualTime, workerThread, engine == null, scripts, extensions(owner), java.util.List.copyOf(lifecycle), onError));
            } catch (RuntimeException | Error e) {
                mine.closeAfter(e);
                throw e;
            }
        }

        /**
         * 窓に表示する。{@link #openWindow(java.util.function.Consumer)} に何もしない初期化を渡したのと同じ。
         */
        public void openWindow() {
            openWindow(view -> { });
        }

        /**
         * 窓に表示し、初期化 {@code setup} でビューを組む。窓を閉じるまで戻らない（入力・描画ループは内蔵）。窓はクラスパスにある窓の実装で開く
         * （Windows は {@code core-desktop} の Win32 の窓、他の OS は {@code core-lwjgl} の GLFW の窓）。
         *
         * <p>{@code setup} は最初の文書を組んだ後、初めて描く前と入力を渡す前に、論理の側で、窓に出す {@link View} を渡して 1 度だけ呼ぶ
         * （中で {@code view.window()} の DOM を組み・リスナーや Java UI を登録した結果が最初の表示に出る）。大きさの変更・描き直し・
         * {@link View#load} では呼び直さない（文書を替えたときの登録は {@link ViewLifecycleListener#onLoaded}）。</p>
         *
         * <p>窓とビューは同時に用意し、窓はビューと {@code setup} を待たずに出る（BX-407B）。待つ間は {@link #clearColor} の地の色を出して出来事に答え、その間の
         * 入力は {@code setup} の後に順に渡す。ビューは呼んだスレッドとは別のスレッドで作るので、{@link #extension} で足した拡張の {@code install} も
         * そこで呼ぶ（文脈のクラスローダーは、呼んだスレッドと同じ）。Win32 と Wayland の窓は、まず CPU で描いて出し、GPU の用意が済んだら、開いたまま
         * GPU に替わる（BX-407C。用意できなければ CPU のまま）。</p>
         *
         * <p>書体・画像・翻訳・拡張・エンジン・スクリプトの設定は {@link #build} と同じ。窓が決めるもの: 大きさと倍率（{@link #size}・
         * {@link #devicePixelRatio} は最初の窓の大きさと、窓の倍率が分かるまでの値）、描き方（{@link #target}・{@link #gpu} は使わず窓の描画先に
         * 合わせる）、時刻（窓の実時計）、論理のスレッド（常にワーカー。{@link #workerThread} の指定に依らない）。窓は後ろを透かさないので、
         * {@link #clearColor}（既定は透明）は白の上に重ねて塗る。窓の大きさは利用者が変えられない。窓が描くので、ビューの
         * {@link View#frame}・{@link View#render}・{@link View#pixels}・{@link View#resize} は使えない。</p>
         *
         * <p>窓を閉じる・窓を開けない・{@code setup} が投げたときは、ここで作った窓・ビュー・購読・論理のスレッド・描画の資源を閉じる。
         * {@link BulixEngine#html}・{@link BulixEngine#empty} から作った専用のエンジンも閉じ、{@link BulixEngine#createView} のエンジンとその他のビューは残す。
         * {@code setup} の例外はそのまま（検査例外は {@link IllegalStateException} で包んで）投げる。</p>
         *
         * @throws IllegalStateException {@link #manualTime}・{@link #sink}・{@link #hostDevice} を指定した（窓と併用できない）か、窓を開けない
         */
        @ApiStatus.AvailableSince("2.0")
        public void openWindow(java.util.function.Consumer<? super View> setup) {
            openWindow(setup, BulixEngine.platform());
        }

        /** {@link #openWindow(java.util.function.Consumer)} を実装の口 {@code platform} で開く（試験が窓の系と時計を差し込む）。 */
        void openWindow(java.util.function.Consumer<? super View> setup, EnginePlatform platform) {
            java.util.Objects.requireNonNull(setup, "setup");
            if (manualTime) throw new IllegalStateException("openWindow は manualTime と併用できない（窓は実時計で回す。時刻を進めるのは frame の呼び手）");
            if (sink != null) throw new IllegalStateException("openWindow は sink と併用できない（画素は窓へ出す）");
            if (hostGpu != null) throw new IllegalStateException("openWindow は hostDevice と併用できない（描画先は窓が持つ）");
            try (OwnedResources mine = new OwnedResources()) {
                BulixEngine owner = engine != null ? engine : mine.own(BulixEngine.builder().build());
                platform.openWindow(owner.impl(), new ViewSpec(html, width, height, dpr, clearColor,
                        BulixEngine.Target.SOFTWARE, null, java.util.List.copyOf(fonts), systemFonts, images, webImages, videos, audio, mediaNames, localImages,
                        GpuApi.AUTO, null, i18n, resources, classpathResources(), false, true, engine == null, scripts, extensions(owner),
                        java.util.List.copyOf(lifecycle), onError), setup);
            }
        }
    }
}
