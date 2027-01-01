package io.github.bulixengine.demo.showcase;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.UiTimers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static io.github.bulixengine.demo.Dom.all;
import static io.github.bulixengine.api.ui.UI.className;
import static io.github.bulixengine.api.ui.UI.div;
import static io.github.bulixengine.api.ui.UI.fragment;
import static io.github.bulixengine.api.ui.UI.render;
import static io.github.bulixengine.demo.showcase.ShowcaseApp.fmt;

/**
 * Showcase の神経衰弱（6 組 12 枚）。裏返しは CSS の {@code flip}（横に縮んで戻る）の途中で Java が {@code down} を外して表を見せ、
 * 揃えば {@code matched}、外れれば少し見せてから伏せ直す。全部揃うと紙吹雪（小片ごとに {@code transform} の transition）を散らす。
 */
final class ShowcaseMemory {
    private static final String[] GLYPHS = {"g-circle", "g-square", "g-diamond", "g-ring", "g-tri", "g-pill"};
    private static final String[] CONFETTI = {"#8b5cf6", "#22d3ee", "#f472b6", "#fbbf24", "#34d399", "#ffffff"};
    private static final long FLIP_MS = 340;

    private final Document doc;
    private final UiTimers timers;
    private final ShowcaseLog log;
    private final Random rnd;
    private final Element board;
    private io.github.bulixengine.api.ui.Mount mount;
    private Element first;
    private boolean locked;
    private int moves, pairs, seconds, best = -1, clock = -1;

    private ShowcaseMemory(Document doc, UiTimers timers, ShowcaseLog log, Random rnd) {
        this.doc = doc;
        this.timers = timers;
        this.log = log;
        this.rnd = rnd;
        this.board = doc.getElementById("memory");
    }

    static void wire(Document doc, UiTimers timers, ShowcaseLog log, Random rnd) {
        ShowcaseMemory game = new ShowcaseMemory(doc, timers, log, rnd);
        doc.getElementById("mreset").addEventListener("click", e -> game.deal());
        game.deal();
    }

    /** 札を切って伏せて並べ、数を戻す。 */
    private void deal() {
        List<String> deck = new ArrayList<>();
        for (String g : GLYPHS) {
            deck.add(g);
            deck.add(g);
        }
        Collections.shuffle(deck, rnd);
        if (mount != null) mount.close();
        mount = render(fragment(deck.stream().map(g -> div(className("mcard down"), div(className("glyph " + g)))).toList()), board);
        for (Element card : all(board, ".mcard")) card.addEventListener("click", e -> pick(card));
        if (clock >= 0) timers.clearInterval(clock);
        clock = -1;
        first = null;
        locked = false;
        moves = pairs = seconds = 0;
        text("moves", "0");
        text("mtime", "0s");
        doc.getElementById("mwin").getClassList().remove("on");
    }

    private void pick(Element card) {
        if (locked || card == first || !card.getClassList().contains("down")) return;
        if (clock < 0) clock = timers.setInterval(() -> text("mtime", ++seconds + "s"), 1000);
        flip(card, false);
        if (first == null) {
            first = card;
            return;
        }
        Element a = first, b = card;
        first = null;
        text("moves", String.valueOf(++moves));
        if (glyph(a).equals(glyph(b))) {
            timers.setTimeout(() -> {
                a.getClassList().add("matched");
                b.getClassList().add("matched");
            }, FLIP_MS);
            log.add("match", glyph(a).substring(2) + " pair");
            if (++pairs == GLYPHS.length) win();
        } else {
            locked = true;
            timers.setTimeout(() -> {
                flip(a, true);
                flip(b, true);
            }, 900);
            timers.setTimeout(() -> locked = false, 900 + FLIP_MS);
        }
    }

    /** 札を横に縮めて戻し、縮みきった所で表と裏を入れ替える。 */
    private void flip(Element card, boolean down) {
        card.getClassList().add("flip");
        timers.setTimeout(() -> card.getClassList().toggle("down", down), FLIP_MS / 2);
        timers.setTimeout(() -> card.getClassList().remove("flip"), FLIP_MS);
    }

    private void win() {
        timers.clearInterval(clock);
        clock = -1;
        if (best < 0 || moves < best) best = moves;
        text("mbest", String.valueOf(best));
        Element banner = doc.getElementById("mwin");
        banner.setTextContent("Cleared in " + moves + " moves · " + seconds + "s");
        timers.setTimeout(() -> banner.getClassList().add("on"), FLIP_MS);
        log.add("win", moves + " moves, " + seconds + "s", true);
        confetti();
    }

    /** 盤の中心から小片を散らし、消えたら取り除く。 */
    private void confetti() {
        Element layer = doc.getElementById("confetti");
        for (int i = 0; i < 48; i++) {
            Element bit = doc.createElement("div");
            bit.setClassName("bit");
            bit.getStyle().setProperty("background-color", CONFETTI[i % CONFETTI.length]);
            layer.appendChild(bit);
            double angle = rnd.nextDouble() * Math.PI * 2, dist = 120 + rnd.nextDouble() * 220;
            String to = "translate(" + fmt(Math.cos(angle) * dist) + "px, " + fmt(Math.sin(angle) * dist - 60) + "px) rotate(" + (rnd.nextInt(720) - 360) + "deg)";
            timers.setTimeout(() -> {
                bit.getStyle().setProperty("transform", to);
                bit.getStyle().setProperty("opacity", "0");
            }, 30);
            timers.setTimeout(bit::remove, 1400);
        }
    }

    private static String glyph(Element card) {
        return card.getFirstElementChild().getClassName().replace("glyph", "").trim();
    }

    private void text(String id, String value) {
        doc.getElementById(id).setTextContent(value);
    }
}
