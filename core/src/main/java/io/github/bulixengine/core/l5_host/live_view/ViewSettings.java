package io.github.bulixengine.core.l5_host.live_view;

import io.github.bulixengine.core.l2_document.box_tree.box_types.ViewImages;
import io.github.bulixengine.core.l1_base.stage_timing.StageProfiler;
import io.github.bulixengine.core.l2_document.dom.BoundValues;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.InputAnswers;
import io.github.bulixengine.core.l5_host.live_view.pointer_state.PointerTracker;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 文書が替わっても続くビューの設定と持ち物（BX-382）。ビュー（{@link EngineView}）が 1 つ持ち、文書の間だけ要る状態（{@link LiveDocument}）がここから読む。
 * 差し替えられる値（時計・計測器・例外の受け口・画像の読み方）は、読み手が使うたびにここから引く。注釈の無い欄は論理の側だけが読み書きする。
 */
final class ViewSettings {
    final String sessionId;
    final ViewHost host;
    /** ポインタの実際の状態（押しているボタン・修飾キー）。文書が替わっても指とキーは離れない。 */
    final PointerTracker pointer = new PointerTracker();
    /** 入力の部品が答える口（文書が替わっても、入力の部品は同じ）。 */
    final InputAnswers answers = new InputAnswers();
    /**
     * ビューの中で 1 度だけ使う番号（タイマー・3D の世界）の出所。文書をまたいで続けるので、前の文書の番号で新しい文書のタイマーは消えず、描画器が
     * 前の文書の形を新しい世界に使うこともない。
     */
    final AtomicInteger ids = new AtomicInteger(1);
    /** ビューの時計（間引き・レイアウトの所要時間・アニメーション・タイマー。BX-150 ①）。 */
    Clock clock = Clock.SYSTEM;
    /** 段の時間の計測器（既定は無効。公開の口は {@code Inspector.of(view)}。BX-362C）。 */
    StageProfiler profiler = new StageProfiler();
    /** 利用者のコードの例外の受け口（{@code View.Builder#onError}。BX-373）。どのスレッドからも読まれる。 */
    volatile UserErrors errors = UserErrors.LOG;
    /** レイアウトが画像の固有の大きさを引く読み方（BX-290。{@link EngineView#imageProvider}）。 */
    ImageProvider images = ImageProvider.standard();
    /** 今使っている画像の数（ホストが {@link ImageProvider#asked} で知らせを受けるビューだけが、初めに数えるときに作る。文書をまたいで続ける。BX-404）。 */
    @Nullable
    ImageUses uses;
    /** ビューが見えるか（ホストの知らせ。{@link EngineView#setVisible}）。後に入れる文書も、この状態で始まる。 */
    boolean visible = true;
    /** ビューポートのスクロールバーを描くか。 */
    boolean viewportScrollbars = true;
    /** 文書の束縛が読む状態の値（{@link EngineView#applyState}。状態の置き場の無いビューでは null）。 */
    @Nullable
    BoundValues state;

    ViewSettings(String sessionId, ViewHost host) {
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId must not be null");
        this.host = Objects.requireNonNull(host, "host must not be null");
    }

    /**
     * レイアウトが引く画像（いつも今の読み方 {@link #images} で）: 固有の画素数（ホストの画像は公開の {@code View.Builder#images}・拡張のスキーム。
     * BX-366）・画像としての SVG の文書（ホストの SVG は公開の {@code EncodedImage}）・ラスタの画像の画素（inline の SVG の要素のマスクの層が文書の外の
     * 画像を描くのに引く。BX-323B ②。ホストが描く画像は画素を持たない）。
     */
    ViewImages layoutImages() {
        return ViewImages.of(src -> images.intrinsicSize(src), src -> images.svg(src), this::pixels);
    }

    private Pixmap pixels(String src) {
        var img = images.pixels(src);
        return img == null ? null : img.pixmap();
    }
}
