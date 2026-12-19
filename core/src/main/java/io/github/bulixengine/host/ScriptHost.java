package io.github.bulixengine.host;

import io.github.bulixengine.web.Window;
import org.jetbrains.annotations.ApiStatus;

/**
 * 文書の {@code <script>} を動かす口（{@link View.Builder#scripts}。PUBLIC_API_DESIGN の M6f-3C）。エンジンはスクリプトの言語を持たず、
 * 登録が無ければ {@code <script>} を動かさない。スクリプトの実行系（JavaScript など）は利用者が持ち、公開の {@link Window} と DOM の型だけを
 * 渡して呼ぶ。この型はスクリプトの実行系の型を含まない。
 *
 * <p><b>いつ呼ぶか</b>（HTML §13.2.6.4.8・§4.12.1.1 の古典的なスクリプト）: 文書の解析が {@code </script>} に来たところで解析を止め、
 * 論理の側で {@link #runScript} を呼び、戻ってから解析を続ける。スクリプトの時点では後続の要素はまだ木に無い。最初のスクリプトの前に、そこまでの
 * 文書をビューへ入れる（Window・タイマー・算出スタイル・位置の問いが使える。後で解析器が足す節は DOM の変更として知らせる）。{@code src} と
 * {@code defer}（または {@code async}）を持つスクリプトは解析の終わりに書いた順に動かす。全てのスクリプトの後に文書へ
 * {@code DOMContentLoaded}、Window へ {@code load} を送る。動かすのは種類（{@code type}）が無いか JavaScript の MIME 型の古典的な
 * スクリプトだけで、{@code module} とほかの種類は渡さない。{@code src} の中身はビューの資源の解決（{@link View.Builder#resources}）で読み、
 * 読めなければ動かさない。各スクリプトは 1 つのタスクで、戻った後にマイクロタスクの checkpoint を行う。</p>
 */
@ApiStatus.AvailableSince("2.0")
public interface ScriptHost {

    /**
     * スクリプト 1 つを動かす（論理の側で、解析を止めたまま）。投げた例外は報告して解析を続ける（HTML の report the exception）。
     *
     * @param window 文書の Window（文書ごとに 1 つ。スクリプトの大域）
     * @param script 動かすスクリプト（要素・本文・{@code src}）
     */
    void runScript(Window window, Script script);

    /**
     * HTML の 1 本のマイクロタスクの列を実行系と分け合う口。エンジンが DOM のマイクロタスク（{@link Window#queueMicrotask}・
     * {@code MutationObserver} の通知）を入れるたびに呼ぶ。実行系が自分のジョブの列（JavaScript の Promise のジョブの列）へ入れて動かすなら
     * true を返す: Promise のジョブと DOM のマイクロタスクが入れた順に動く（Blink が V8 のマイクロタスクの列を HTML の列に使うのと同じ形）。
     * false ならエンジンの列に入れ、エンジンの checkpoint で動かす。既定は false（実行系がスクリプトを動かしていない間に入った分も false でよい:
     * そのとき実行系のジョブの列は空で、順は変わらない）。
     *
     * @param window マイクロタスクを入れた文書の Window
     * @param microtask 動かす仕事（例外を投げたら実行系が報告して次へ進む）
     */
    default boolean enqueueMicrotask(Window window, Runnable microtask) {
        return false;
    }

    /**
     * 動かすスクリプト 1 つ（HTML の script 要素の「スクリプト」）。
     *
     * @param element 文書の {@code script} 要素（{@code document.currentScript} に当たる）
     * @param text 動かす本文（インラインなら要素の文字、{@code src} なら解決した中身）
     * @param src {@code src} 属性の値（インラインなら null。名前の表示・相対の解決に使う）
     */
    record Script(io.github.bulixengine.web.Element element, String text, @org.jetbrains.annotations.Nullable String src) {}
}
