package io.github.bulixengine.architecture_guards.folders_and_layers;

import java.util.function.Supplier;

/**
 * 描画の側の番人（{@link PaintPipelineGuardTest#drawSideViolations}）が、口から別のメソッドとラムダを通した読みも数えることを確かめる見本（呼ばない）。
 */
final class DrawSideFixture {
    static final class View {
        Object committed() { return null; }

        Object live() { return null; }
    }

    static final class Router {
        int pointer() { return 0; }
    }

    private final View view = new View();
    private final Router router = new Router();
    private int drawn;
    private int logic;
    private final int[] pixels = new int[64];

    /** 良い口: 確定した値と、描画の側だけが書く欄だけを読む。 */
    Object drawWell() {
        drawn = drawn + 1;
        return view.committed();
    }

    /** 悪い口: 読むのは全て別のメソッドとラムダの中。 */
    Object drawBadly() {
        return helper(1);
    }

    private Object helper(int n) {
        Supplier<Object> later = () -> view.live();
        return logic + n > 0 ? later.get() : Integer.valueOf(router.pointer() + pixels[0]);
    }

    /** 論理の側。 */
    void tick(int n) {
        switch (n) { // 揃えの要る命令を挟む
            case 1 -> logic = 1000;
            case 2 -> logic = 2;
            case 900 -> logic = new int[256].length;
            default -> logic = router.pointer();
        }
    }
}
