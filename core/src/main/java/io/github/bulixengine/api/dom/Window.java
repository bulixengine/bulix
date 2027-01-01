package io.github.bulixengine.api.dom;

import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.api.cssom.MediaQueryList;
import io.github.bulixengine.api.event.AbortController;
import io.github.bulixengine.api.event.CustomEvent;
import io.github.bulixengine.api.event.CustomEventInit;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.event.EventInit;
import io.github.bulixengine.api.event.EventTarget;
import io.github.bulixengine.api.observer.IntersectionObserver;
import io.github.bulixengine.api.observer.IntersectionObserverCallback;
import io.github.bulixengine.api.observer.IntersectionObserverInit;
import io.github.bulixengine.api.observer.MutationCallback;
import io.github.bulixengine.api.observer.MutationObserver;
import io.github.bulixengine.api.observer.ResizeObserver;
import io.github.bulixengine.api.observer.ResizeObserverCallback;
import io.github.bulixengine.api.transfer.Blob;
import io.github.bulixengine.api.transfer.BlobPropertyBag;
import io.github.bulixengine.api.transfer.ClipboardEvent;
import io.github.bulixengine.api.transfer.ClipboardEventInit;
import io.github.bulixengine.api.transfer.DataTransfer;
import io.github.bulixengine.api.transfer.DragEvent;
import io.github.bulixengine.api.transfer.DragEventInit;
import io.github.bulixengine.api.transfer.File;
import io.github.bulixengine.api.transfer.FilePropertyBag;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;

/**
 * 文書 1 つの {@code Window}（HTML §7.2 Window と、CSSOM View §4 の拡張）。文書ごとに 1 つあり、ビューの {@code load} のたびに新しい文書と
 * Window に替わる。前の Window は前の文書を指したまま残り、替わる時に {@code pagehide} を受ける（前の文書へ向けた遅れた知らせは届かない）。
 *
 * <p>節へ送ったイベントは文書の後にこの Window へ伝わる（{@code load} を除く）。Web IDL のコンストラクタ（{@code new Event(…)} など）は、その
 * 型の realm（大域のオブジェクト）である Window の {@code newX} で作る（Web IDL との対応表 {@code web-idl-mapping.txt} の「Java の表記差」）。</p>
 *
 * <p>論理の側（ビューの {@code post} の中、または呼び手方式の呼び手）だけから使う。タイマーと {@code requestAnimationFrame} は文書をビューに
 * 読み込んでいる間だけ使え、それ以外は {@link IllegalStateException}。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Window extends EventTarget {

    /** この Window の文書（{@code document}）。 */
    Document getDocument();

    // ---- タイマー（HTML §8.6。ビューの時計のミリ秒） ----

    /** {@code timeout} ミリ秒後に 1 回 {@code handler} を動かす（{@code setTimeout}）。戻り値は取り消し用の番号（1 以上）。 */
    int setTimeout(Runnable handler, long timeout);

    /** {@code setTimeout} の取り消し（{@code clearTimeout}）。知らない番号は何もしない。 */
    void clearTimeout(int id);

    /** {@code timeout} ミリ秒ごとに {@code handler} を動かす（{@code setInterval}）。 */
    int setInterval(Runnable handler, long timeout);

    void clearInterval(int id);

    /** 次の描画の機会の直前に 1 回、フレームの時刻つきで呼ぶ（{@code requestAnimationFrame}。HTML §8.11）。 */
    int requestAnimationFrame(FrameRequestCallback callback);

    void cancelAnimationFrame(int handle);

    /**
     * {@code callback} をマイクロタスクとして入れる（{@code queueMicrotask}。HTML §8.6）。今のタスク（エンジンが呼んだ利用者のコールバック:
     * イベントのリスナー・タイマー・rAF・観測者・{@code View#post} の仕事）が終わったところで、入れた順に動く。{@code MutationObserver} の
     * 通知も同じ列に入る。コールバックの外（ホストのスレッドから直に）入れた分は、次のタスクの終わりかフレームの初めに動く。例外は報告して
     * 次のマイクロタスクへ進む。
     */
    void queueMicrotask(Runnable callback);

    // ---- CSSOM View §4 ----

    /** ビューポートの幅（{@code innerWidth}。CSS px）。レイアウト前は 0。 */
    int getInnerWidth();

    int getInnerHeight();

    /** 1 CSS px が何画素か（{@code devicePixelRatio}）。メディア特性 {@code resolution} と同じ値。レイアウト前は 1。 */
    double getDevicePixelRatio();

    /** ビューポートの横のスクロール量（{@code scrollX}。CSS px）。 */
    double getScrollX();

    double getScrollY();

    /** ビューポートをスクロールする（{@code scrollTo(x, y)}）。範囲は 0 〜 最大値に丸め、ルート要素の {@code scroll-behavior: smooth} なら減速して動く。 */
    void scrollTo(double x, double y);

    /** ビューポートを今の位置から動かす（{@code scrollBy(x, y)}）。 */
    void scrollBy(double x, double y);

    /** メディアクエリ（{@code matchMedia}）。結果の {@link MediaQueryList#isMatches()} は読むたびに今の環境で評価する。 */
    MediaQueryList matchMedia(String query);

    /**
     * 要素の算出スタイル（{@code getComputedStyle}。読み取り専用）。未反映の変更を解いてから読み、{@code width}・{@code height}・余白は
     * レイアウト済みなら使用値（px）。
     */
    CSSStyleDeclaration getComputedStyle(Element element);

    // ---- この Window の realm のコンストラクタ（Web IDL の constructor） ----

    /** {@code new Event(type)}。 */
    Event newEvent(String type);

    /** {@code new Event(type, eventInitDict)}。 */
    Event newEvent(String type, EventInit eventInitDict);

    /** {@code new CustomEvent(type)}（{@code detail} は null）。 */
    CustomEvent newCustomEvent(String type);

    /** {@code new CustomEvent(type, eventInitDict)}。 */
    CustomEvent newCustomEvent(String type, CustomEventInit eventInitDict);

    /** {@code new AbortController()}。 */
    AbortController newAbortController();

    /** {@code new DOMParser()}（このビューの拡張の独自要素を展開する。BX-365E）。 */
    DOMParser newDOMParser();

    /** {@code new MutationObserver(callback)}。 */
    MutationObserver newMutationObserver(MutationCallback callback);

    /** {@code new ResizeObserver(callback)}。 */
    ResizeObserver newResizeObserver(ResizeObserverCallback callback);

    /** {@code new IntersectionObserver(callback)}（根はビューポート、境目は 0）。 */
    IntersectionObserver newIntersectionObserver(IntersectionObserverCallback callback);

    /** {@code new IntersectionObserver(callback, options)}。 */
    IntersectionObserver newIntersectionObserver(IntersectionObserverCallback callback, IntersectionObserverInit options);

    /** {@code new CSSStyleSheet()}（空の構築されたシート。{@link Document#setAdoptedStyleSheets} で採用する）。 */
    CSSStyleSheet newCSSStyleSheet();

    /** {@code new DataTransfer()}（読み書き可能で空の {@link DataTransfer}。BX-361F）。 */
    DataTransfer newDataTransfer();

    /** {@code new DragEvent(type)}。 */
    DragEvent newDragEvent(String type);

    /** {@code new DragEvent(type, eventInitDict)}。 */
    DragEvent newDragEvent(String type, DragEventInit eventInitDict);

    /** {@code new ClipboardEvent(type)}（{@code clipboardData} は null）。 */
    ClipboardEvent newClipboardEvent(String type);

    /** {@code new ClipboardEvent(type, eventInitDict)}。送っても、本物のクリップボードの操作は起きない。 */
    ClipboardEvent newClipboardEvent(String type, ClipboardEventInit eventInitDict);

    /** {@code new Blob()}（空の {@link Blob}）。 */
    Blob newBlob();

    /** {@code new Blob(blobParts)}。 */
    Blob newBlob(List<Object> blobParts);

    /** {@code new Blob(blobParts, options)}。 */
    Blob newBlob(List<Object> blobParts, BlobPropertyBag options);

    /** {@code new File(fileBits, fileName)}。 */
    File newFile(List<Object> fileBits, String fileName);

    /** {@code new File(fileBits, fileName, options)}。 */
    File newFile(List<Object> fileBits, String fileName, FilePropertyBag options);
}
