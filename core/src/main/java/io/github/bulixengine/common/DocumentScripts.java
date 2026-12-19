package io.github.bulixengine.common;

import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.DomWindow;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.parser.HtmlParser;
import io.github.bulixengine.host.ScriptHost;
import io.github.bulixengine.web.Element;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 文書の読み込みとスクリプトの実行（PUBLIC_API_DESIGN の M6f-3C。{@link ScriptHost} の契約）。ビューの文書を読み込む道は 1 本で、解析を
 * {@code </script>} ごとに止めながら進める（HTML §13.2.6.4.8）。
 *
 * <ul>
 *   <li>スクリプトのホストが無い・文書にスクリプトが無い: 最後まで組んでから文書を入れる（止まらない）。</li>
 *   <li>最初に動かすスクリプトで止まったら、そこまでの木で文書をビューへ入れ（Window・タイマー・算出スタイル・位置の問いが使える）、
 *       後の解析器の挿入を DOM の操作に切り替える（{@link HtmlParser.DocumentParse#goLive}。変更の記録と台帳への知らせ）。止まるたびに、
 *       解析で増えた {@code <style>} を当ててからスクリプトを 1 つのタスクとして動かす（戻ると checkpoint）。</li>
 *   <li>{@code src} と {@code defer}/{@code async} を持つスクリプトは解析の終わりに書いた順に動かす。</li>
 *   <li>最後に文書へ {@code DOMContentLoaded}（泡立つ）、Window へ {@code load} を送る（どの文書でも。HTML §13.2.7 の the end）。</li>
 * </ul>
 *
 * <p>LIMITATION(制約): {@code document.write}・モジュールのスクリプト・{@code readyState} は持たない。最初のスクリプトの後に解析した
 * 部分では独自タグ（{@code TagMacro}・{@code <template component>}）を展開しない。外部の画像や書体の読み込みを {@code load} は待たない。</p>
 */
final class DocumentScripts {

    private static final Logger LOGGER = LoggerFactory.getLogger(DocumentScripts.class);

    /** 古典的なスクリプトとして動かす {@code type}（HTML §4.12.1 の JavaScript の MIME 型の本質。空と無しも）。 */
    private static final Set<String> JAVASCRIPT_TYPES = Set.of("", "text/javascript", "application/javascript", "application/ecmascript",
            "application/x-ecmascript", "application/x-javascript", "text/ecmascript", "text/javascript1.0", "text/javascript1.1",
            "text/javascript1.2", "text/javascript1.3", "text/javascript1.4", "text/javascript1.5", "text/jscript", "text/livescript",
            "text/x-ecmascript", "text/x-javascript");

    private DocumentScripts() {}

    /** {@code html} を読み込んで {@code view} の文書にする（{@code host} が null ならスクリプトを動かさない）。 */
    static void load(EngineView view, @Nullable ScriptHost host, String html, int width, int height) {
        HtmlParser.DocumentParse parse = DocumentLoader.startDocument(html);
        HtmlNode script = parse.nextScript();
        while (script != null && (host == null || !runnable(script))) script = parse.nextScript();
        Document first = DocumentLoader.finishDocument(parse.root(), "", width, height);
        view.installDocument(first.root, first.authorCss, width, height);
        if (!(first.root instanceof HtmlDocument doc)) return;
        DomWindow window = doc.window();
        if (script != null) {
            parse.goLive();
            window.scriptJobs(task -> host.enqueueMicrotask(window, task));
            List<HtmlNode> deferred = new ArrayList<>();
            for (; script != null; script = parse.nextScript()) {
                if (!runnable(script)) continue;
                if (script.hasAttribute("src") && (script.hasAttribute("defer") || script.hasAttribute("async"))) {
                    deferred.add(script);
                    continue;
                }
                view.parsedStylesChanged(authorCss(doc));
                run(host, window, script);
            }
            view.parsedStylesChanged(authorCss(doc));
            for (HtmlNode d : deferred) run(host, window, d);
        }
        doc.dispatchEvent(trusted("DOMContentLoaded", true));
        window.dispatchEvent(trusted("load", false));
    }

    /** UA が送るイベント（{@code isTrusted}。取り消せない）。 */
    private static CoreEvent trusted(String type, boolean bubbles) {
        CoreEvent event = new CoreEvent(type, bubbles, false);
        event.markTrusted(false);
        return event;
    }

    /** 古典的なスクリプトか（{@code type} が無いか JavaScript の MIME 型。{@code module} とほかの種類は動かさない）。 */
    private static boolean runnable(HtmlNode script) {
        String type = script.getAttribute("type");
        if (type == null) return true;
        String essence = type.strip().toLowerCase(Locale.ROOT);
        int semi = essence.indexOf(';');
        if (semi >= 0) essence = essence.substring(0, semi).strip();
        return JAVASCRIPT_TYPES.contains(essence);
    }

    /** スクリプト 1 つを 1 つのタスクとして動かす（戻ると checkpoint。例外は報告して解析を続ける）。 */
    private static void run(ScriptHost host, DomWindow window, HtmlNode script) {
        String src = script.getAttribute("src");
        String text = script.getTextContent();
        if (src != null) {
            Function<String, String> resolver = DocumentLoader.effectiveResourceTextResolver();
            text = resolver != null ? resolver.apply(src) : null;
            // 既定の解決は見つからない名前に空を返す。空のスクリプトは動かしても何もしないので、読めなかったものと同じに扱う
            if (text == null || text.isEmpty()) {
                LOGGER.warn("スクリプト {} を読めないので動かさない（ビューの資源の解決で読む）", src);
                return;
            }
        }
        ScriptHost.Script source = new ScriptHost.Script((Element) script, text, src);
        try {
            window.runCallback(() -> host.runScript(window, source));
        } catch (RuntimeException e) {
            LOGGER.warn("スクリプト {} が例外で終わった", src != null ? src : "(inline)", e);
        }
    }

    /** 今の木の作者スタイル（{@code <style>}・{@code <link rel=stylesheet>}。読み込みと同じ集め方）。 */
    private static String authorCss(HtmlDocument doc) {
        StringBuilder css = new StringBuilder();
        DocumentLoader.collectStyleSheets(doc, css);
        return css.toString();
    }
}
