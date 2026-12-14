package com.nishiyu.enderframelib.demo.showcase;

import com.nishiyu.enderframelib.api.dom.Document;
import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.core.kernel.Clock;

import java.util.Locale;

import static com.nishiyu.enderframelib.api.ui.UI.className;
import static com.nishiyu.enderframelib.api.ui.UI.mount;
import static com.nishiyu.enderframelib.api.ui.UI.span;

/**
 * Showcase の「events.log」の欄と、Java が受けたイベントの数（hero の chip）。各節の仕掛けが {@link #add} で書き足す。
 * 数の表示は {@link ShowcaseApp} のフレームごとの処理が {@link #flushCount} で 1 フレームに 1 回だけ書き換える。
 */
final class ShowcaseLog {
    private static final int ROWS = 9;

    private final Element box;
    private final Element countLabel;
    private final long t0 = Clock.SYSTEM.millis();
    private long count;
    private long shown = -1;

    ShowcaseLog(Document doc) {
        box = doc.getElementById("log");
        countLabel = doc.getElementById("evCount");
    }

    /** 受けたイベントを 1 つ数える（記録には出さない）。 */
    void count() {
        count++;
    }

    /** 記録に 1 行足す（{@code warn} なら色を変える）。 */
    void add(String kind, String detail, boolean warn) {
        count++;
        double s = (Clock.SYSTEM.millis() - t0) / 1000.0;
        String time = String.format(Locale.ROOT, "%02d:%05.2f", (int) (s / 60), s % 60);
        mount(box, span(className("row"),
                span(className("t"), time), "  ",
                span(className(warn ? "w" : "e"), String.format(Locale.ROOT, "%-8s", kind)), "  " + detail));
        while (box.getChildElementCount() > ROWS) box.removeChild(box.getFirstElementChild());
    }

    void add(String kind, String detail) {
        add(kind, detail, false);
    }

    /** 数が変わっていれば chip の文字を書き換える（フレームごとに呼ぶ）。 */
    void flushCount() {
        if (count == shown) return;
        shown = count;
        countLabel.setTextContent(count + (count == 1 ? " event" : " events"));
    }
}
