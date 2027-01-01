package io.github.bulixengine.core.l5_host.view_surface.engine_resources;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.input.HostInput;
import java.util.concurrent.CompletableFuture;

/**
 * 公開の {@link BulixEngine#prewarm()} の実体（BX-070 → BX-376）。新しい JVM の最初の画面は、処理の大半が一度きりの仕事（クラスの読み込み・静的な表・UA の
 * スタイルシートの解析・インタープリタで走る初回の実行）なので、見本の頁を裏で数フレーム描いて済ませておく。
 *
 * <p>見本の頁（見出し・段落・リスト・flex・grid・フォーム・遷移・スクロール）は、利用者と同じ公開の道で開く: エンジンの作成・書体の一覧・CPU の描画も一緒に済む。
 * 残るのは共有のキャッシュ（シートの雛形・語の表・書体の幅）だけで、エンジンとビューは残さない。</p>
 */
public final class EnginePrewarm {
    private EnginePrewarm() { }

    private static final Object LOCK = new Object();
    private static CompletableFuture<Void> started;

    /** 温めを、優先度を下げた daemon のスレッドで始める。2 回目以降は何も始めず、同じ温めの終わりを返す。 */
    public static CompletableFuture<Void> start() {
        synchronized (LOCK) {
            if (started == null) {
                CompletableFuture<Void> f = new CompletableFuture<>();
                Thread t = new Thread(() -> {
                    try {
                        runNow();
                    } catch (Throwable ignored) {
                        // 温めは最適化だけ。失敗しても本体は初回に自分で初期化する
                    } finally {
                        f.complete(null);
                    }
                }, "bulix-prewarm");
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                started = f;
                t.start();
            }
            return started.copy(); // 受け取った側が完了させても、ほかの呼び手には届かない
        }
    }

    /** 呼び出したスレッドで温める。 */
    static void runNow() {
        try (View v = BulixEngine.html(HTML).size(800, 600).manualTime().build()) {
            double t = 0;
            v.frame(t, true);
            v.input().dispatch(HostInput.pointerMove(60, 40));
            for (int i = 0; i < 4; i++) v.frame(t += 16, true);
            v.input().dispatch(HostInput.pointerMove(300, 200));
            for (int i = 0; i < 4; i++) v.frame(t += 16, true);
            v.input().dispatch(HostInput.wheel(0, -3));
            for (int i = 0; i < 2; i++) v.frame(t += 16, true);
        }
    }

    private static final String HTML = """
            <html><head><style>
            body { margin: 8px; font-size: 14px; color: #222; background: #fff; }
            h1 { font-size: 22px; margin: 0 0 8px; } p { margin: 4px 0; line-height: 1.4; }
            .bar { display: flex; gap: 8px; align-items: center; padding: 6px; border: 1px solid #ccc; border-radius: 6px; }
            .bar button { padding: 4px 10px; background: #eef; border: 1px solid #99c; border-radius: 4px; transition: background-color 120ms, transform 120ms; }
            .bar button:hover { background: #cce; transform: translateY(-1px); }
            .grid { display: grid; grid-template-columns: 1fr 1fr 1fr; gap: 6px; margin: 8px 0; }
            .card { padding: 6px; background: #f6f6f6; box-shadow: 0 1px 3px rgba(0,0,0,.2); }
            ul { list-style: none; padding: 0; } li { padding: 3px; border-bottom: 1px solid #ddd; }
            #scroller { height: 120px; overflow-y: auto; }
            </style></head><body>
            <h1>Heading <em>with</em> <strong>inline</strong> text</h1>
            <p>A paragraph of text that wraps over a couple of lines so that line breaking and shaping run, with <a href="#x">a link</a>.</p>
            <div class="bar"><button>One</button><button>Two</button><input type="text" value="field"><select><option>a</option></select></div>
            <div class="grid"><div class="card">A</div><div class="card">B</div><div class="card">C</div></div>
            <div id="scroller"><ul>
            <li>Row 1 with description</li><li>Row 2 with description</li><li>Row 3 with description</li><li>Row 4 with description</li>
            <li>Row 5 with description</li><li>Row 6 with description</li><li>Row 7 with description</li><li>Row 8 with description</li>
            </ul></div>
            </body></html>
            """;
}
