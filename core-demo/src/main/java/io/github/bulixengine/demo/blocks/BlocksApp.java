package io.github.bulixengine.demo.blocks;

import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.demo.DemoLaunch;
import java.util.List;

/**
 * ブロックを並べて亀に絵を描かせる見本。ドラッグ＆ドロップを手で確かめるための頁（BX-361F・BX-361G）。
 * <ul>
 *   <li>ビューの中: 置き場からスクリプトへ（コピー）・スクリプトの中の並べ替え（移動）・置き場へ戻して消す</li>
 *   <li>OS からビューへ: テキストファイル・選んだ文字をスクリプトへ落とすと 1 行 1 命令で読み込む
 *       （{@code core-demo/src/main/resources/blocks/square.txt} ほか）</li>
 *   <li>ビューから OS へ: 「書き出す」の取っ手やブロックをメモ帳などへドラッグすると命令の文字を渡す</li>
 * </ul>
 * <pre>
 * ./gradlew :core-desktop:runBlocks
 * </pre>
 */
public final class BlocksApp {
    public static final String PAGE = "core-demo/src/main/resources/blocks/blocks.html";
    public static final int WIDTH = 1000, HEIGHT = 600;
    /** 1 手の間（ミリ秒）。 */
    static final int STEP_MS = 120;

    private final BlockEditor editor;
    private final Turtle turtle;
    private final Window window;
    private final Element run;
    private int timer;

    private BlocksApp(Window window) {
        this.window = window;
        this.turtle = new Turtle(window.getDocument());
        this.editor = new BlockEditor(window, () -> { });
        this.run = window.getDocument().getElementById("run");
        run.addEventListener("click", e -> start());
        window.getDocument().getElementById("clear-stage").addEventListener("click", e -> {
            stop();
            turtle.reset();
        });
        window.getDocument().getElementById("clear-script").addEventListener("click", e -> {
            stop();
            editor.clear();
            editor.say("ブロックを全部消した");
        });
    }

    public static void main(String[] args) throws Exception {
        DemoLaunch.open(PAGE, WIDTH, HEIGHT, args, view -> wire(view.document().getDefaultView()));
    }

    /** 頁の部品をつなぐ（論理の側から呼ぶ。試験も使う）。 */
    public static BlocksApp wire(Window window) {
        return new BlocksApp(window);
    }

    /** スクリプトを最初から動かす（亀は真ん中から）。 */
    void start() {
        stop();
        turtle.reset();
        List<Program.Command> commands = editor.commands();
        List<Element> blocks = editor.blocks();
        List<Integer> order = Program.expand(commands);
        if (order.isEmpty()) {
            editor.say("動かす命令が無い");
            return;
        }
        run.setAttribute("disabled", "");
        int[] at = {0};
        timer = window.setInterval(() -> {
            for (Element b : blocks) b.getClassList().remove("running");
            if (at[0] >= order.size()) {
                stop();
                editor.say(order.size() + " 手を動かした（線 " + turtle.segments() + " 本）"
                        + (order.size() >= Program.MAX_STEPS ? "。手が多すぎるので打ち切った" : ""));
                return;
            }
            int i = order.get(at[0]++);
            blocks.get(i).getClassList().add("running");
            turtle.step(commands.get(i));
        }, STEP_MS);
    }

    private void stop() {
        if (timer != 0) window.clearInterval(timer);
        timer = 0;
        run.removeAttribute("disabled");
        for (Element b : editor.blocks()) b.getClassList().remove("running");
    }

    BlockEditor editor() {
        return editor;
    }

    Turtle turtle() {
        return turtle;
    }
}
