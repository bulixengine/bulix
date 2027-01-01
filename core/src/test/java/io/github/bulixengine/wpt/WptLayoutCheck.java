package io.github.bulixengine.wpt;

import io.github.bulixengine.api.html.HTMLElement;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.wpt.WptReftestRatchetTest.Verdict;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M6g ①（旧 P7c ②）: {@code check-layout-th.js} を使う WPT のテストを JS なしで判定する。スクリプトが {@code checkLayout('<セレクタ>')}
 * を呼ぶだけ（{@code setup({explicit_done: true})}・{@code document.fonts.ready.then(...)}・{@code done()} の包みは許す）で
 * DOM を組まないものだけを選び、セレクタに合う要素ごとに 1 つの小テストとして、その要素の親と部分木の {@code data-expected-*}・
 * {@code data-offset-*}・{@code data-total-*} の期待値を、エンジンの外から見える値（{@link Element} の CSSOM View と
 * {@code getComputedStyle}）と比べる。比べ方は {@code resources/check-layout-th.js} と同じ（幾何は差が 1 未満、
 * {@code display}・{@code padding}・{@code margin} は文字列で一致）。全ての小テストが合格し、小テストの数が wpt.fyi の数と同じなら合格。
 */
final class WptLayoutCheck {
    private WptLayoutCheck() {}

    private static final Pattern SCRIPT = Pattern.compile("(?is)<script\\b([^>]*)>(.*?)</script\\s*>");
    private static final Pattern SRC = Pattern.compile("(?i)\\bsrc\\s*=\\s*[\"']?([^\"'\\s>]+)");
    private static final Pattern ONLOAD = Pattern.compile("(?i)\\bonload\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
    private static final Pattern CHECK = Pattern.compile("checkLayout\\(\\s*([\"'])([^\"']*)\\1\\s*(?:,\\s*(?:true|false)\\s*)?\\)\\s*;?");
    /** 判定に影響しない包み。順に取り除き、括弧と区切りのほかに何も残らなければ選ぶ。 */
    private static final List<Pattern> WRAPPERS = List.of(
            Pattern.compile("setup\\(\\s*\\{\\s*explicit_done\\s*:\\s*true\\s*}\\s*\\)"),
            Pattern.compile("document\\.fonts\\.ready\\.then\\("),
            Pattern.compile("\\(\\s*\\)\\s*=>|function\\s*\\(\\s*\\)"),
            Pattern.compile("\\bdone\\(\\s*\\)"),
            Pattern.compile("[{}();\\s]"));
    private static final Set<String> HARNESS = Set.of("/resources/testharness.js", "/resources/testharnessreport.js", "/resources/check-layout-th.js");

    /**
     * 文書が JS なしで判定できるなら {@code checkLayout} のセレクタの並び、できなければ null（ほかのスクリプトを読む・DOM を変える・
     * 引数が字面でない）。
     */
    static List<String> selectors(String html) {
        StringBuilder code = new StringBuilder();
        Matcher m = SCRIPT.matcher(html);
        while (m.find()) {
            Matcher src = SRC.matcher(m.group(1));
            if (src.find()) {
                if (!HARNESS.contains(src.group(1))) return null;
                continue;
            }
            if (m.group(1).toLowerCase(java.util.Locale.ROOT).contains("module")) return null;
            code.append(m.group(2)).append(';');
        }
        Matcher on = ONLOAD.matcher(html);
        while (on.find()) code.append(on.group(1) != null ? on.group(1) : on.group(2)).append(';');
        String js = code.toString().replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
        List<String> out = new ArrayList<>();
        Matcher c = CHECK.matcher(js);
        StringBuilder rest = new StringBuilder();
        while (c.find()) {
            out.add(c.group(2));
            c.appendReplacement(rest, ";");
        }
        c.appendTail(rest);
        String left = rest.toString();
        for (Pattern w : WRAPPERS) left = w.matcher(left).replaceAll("");
        return out.isEmpty() || !left.isEmpty() ? null : out;
    }

    /** 木の根からの相対のパスの文書を判定する。JS が要るものは {@link Verdict#UNJUDGED}。 */
    static Verdict judge(WptTierRun.Resources res, String rel, int subtests) throws IOException {
        String raw = Files.readString(res.root.resolve(rel), StandardCharsets.UTF_8);
        List<String> selectors = selectors(raw);
        if (selectors == null) return Verdict.UNJUDGED;
        io.github.bulixengine.core.l1_base.text.font.WebFonts.shared().clear();
        View.Builder b = BulixEngine.html(WptTreeDocument.load(res.root, rel)).size(WptReftestRatchetTest.W, WptReftestRatchetTest.H)
                .manualTime().localImages(res.root).resources(name -> WptTreeDocument.sheet(res.root, name));
        java.nio.file.Path ahem = res.root.resolve("fonts/Ahem.ttf");
        if (Files.isRegularFile(ahem)) b.font("Ahem", ahem);
        try (View surface = b.build()) {
            surface.frame(0, true);
            var doc = surface.window().getDocument();
            int count = 0;
            boolean ok = true;
            for (String sel : selectors) {
                var nodes = doc.querySelectorAll(sel);
                for (int i = 0; i < nodes.getLength(); i++) {
                    if (!(nodes.item(i) instanceof Element e)) continue;
                    count++;
                    if (e.getParentNode() instanceof Element p) ok &= check(doc, p);
                    ok &= subtree(doc, e);
                }
            }
            return ok && count == subtests ? Verdict.PASS : Verdict.MISMATCH;
        }
    }

    private static boolean subtree(io.github.bulixengine.api.dom.Document doc, Element e) {
        boolean ok = check(doc, e);
        var kids = e.getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) {
            Node n = kids.item(i);
            if (n instanceof Element c) ok &= subtree(doc, c);
        }
        return ok;
    }

    /** {@code checkExpectedValues} と同じ並びで比べる（どれか 1 つでも外れたら false）。 */
    static boolean check(io.github.bulixengine.api.dom.Document doc, Element e) {
        boolean ok = near(e, "data-expected-width", ((HTMLElement) e).getOffsetWidth())
                & near(e, "data-expected-height", ((HTMLElement) e).getOffsetHeight())
                & near(e, "data-offset-x", ((HTMLElement) e).getOffsetLeft())
                & near(e, "data-offset-y", ((HTMLElement) e).getOffsetTop())
                & near(e, "data-expected-client-width", e.getClientWidth())
                & near(e, "data-expected-client-height", e.getClientHeight())
                & near(e, "data-expected-scroll-width", e.getScrollWidth())
                & near(e, "data-expected-scroll-height", e.getScrollHeight())
                & near(e, "data-expected-bounding-client-rect-width", e.getBoundingClientRect().getWidth())
                & near(e, "data-expected-bounding-client-rect-height", e.getBoundingClientRect().getHeight())
                & near(e, "data-total-x", e.getClientLeft() + ((HTMLElement) e).getOffsetLeft())
                & near(e, "data-total-y", e.getClientTop() + ((HTMLElement) e).getOffsetTop());
        String[][] styles = {{"data-expected-display", "display"},
                {"data-expected-padding-top", "padding-top"}, {"data-expected-padding-bottom", "padding-bottom"},
                {"data-expected-padding-left", "padding-left"}, {"data-expected-padding-right", "padding-right"},
                {"data-expected-margin-top", "margin-top"}, {"data-expected-margin-bottom", "margin-bottom"},
                {"data-expected-margin-left", "margin-left"}, {"data-expected-margin-right", "margin-right"}};
        CSSStyleDeclaration cs = null;
        for (String[] s : styles) {
            String want = e.getAttribute(s[0]);
            if (want == null || want.isEmpty()) continue;
            if (cs == null) cs = doc.getDefaultView().getComputedStyle(e);
            String got = cs.getPropertyValue(s[1]);
            if (got == null) got = "";
            if (!s[1].equals("display")) got = got.length() >= 2 ? got.substring(0, got.length() - 2) : ""; // "px" を外す
            ok &= got.equals(want);
        }
        return ok;
    }

    /** {@code assert_tolerance}: 期待値が数でない・差が 1 以上なら外れ。属性が無ければ合格。 */
    private static boolean near(Element e, String attr, double actual) {
        String want = e.getAttribute(attr);
        if (want == null || want.isEmpty()) return true;
        try {
            return Math.abs(actual - Double.parseDouble(want.trim())) < 1;
        } catch (NumberFormatException ex) {
            return false;
        }
    }
}
