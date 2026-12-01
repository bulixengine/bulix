package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M4-1: コアのビューが文書を入れる 2 つの口。{@link EngineView#installDocument} は前の文書の状態を全て捨て、
 * {@link EngineView#reloadDocumentInPlace} はホストが中身を差し替えた同じ文書を、状態（タイマー・補間・スクロール）を残して組み直す。
 * どちらも Minecraft のサーバー同期を知らない（同期の状態は MOD の {@code SessionContext}）。
 */
class UiViewDocumentReloadTest {

    private static final String CSS = "#a{position:absolute;left:0;top:0;width:100px;height:20px}"
            + "#b{position:absolute;left:0;top:40px;width:30px;height:20px}"
            + "@media (min-width:400px){#a{width:160px}}";
    private static final String HTML = "<html><head><style>" + CSS + "</style></head><body><div id=\"a\"></div></body></html>";

    private static EngineView load() {
        EngineView view = new EngineView("reload");
        view.loadLocalHtml(HTML, 320, 240);
        return view;
    }

    /** ホストの採用の代わり: 生きている文書の body の子を、別に読んだ木の子へ入れ替える。 */
    private static void replaceBody(EngineView view, String bodyHtml) {
        HtmlNode fresh = new UiDocumentCompiler().parseDocument("<html><body>" + bodyHtml + "</body></html>", "", 320, 240).root;
        HtmlNode liveBody = view.rootNode().querySelector("body");
        HtmlNode freshBody = fresh.querySelector("body");
        for (HtmlNode stale : new ArrayList<>(liveBody.children())) liveBody.removeChild(stale);
        for (HtmlNode child : new ArrayList<>(freshBody.children())) liveBody.appendChild(child);
    }

    @Test
    void reloadInPlaceKeepsTheDocumentHandleTimersAndRebuildsTheScene() {
        try (EngineView view = load()) {
            Document before = view.document();
            HtmlNode root = view.rootNode();
            view.timers().setTimeout(() -> { }, 10_000);

            replaceBody(view, "<div id=\"b\"></div>");
            view.reloadDocumentInPlace(view.document().authorCss(), 320, 240);

            assertSame(before, view.document(), "文書の値は差し替えない");
            assertSame(root, view.rootNode(), "文書のハンドルは変えない");
            assertFalse(view.timers().isEmpty(), "閉じないのでタイマーは残る");
            assertNull(view.locate("a"), "古い木の要素はシーンに残らない");
            assertNotNull(view.locate("b"), "差し替えた木の要素がシーンに出る");
            assertEquals(30f, view.locate("b").w(), 0.5f);
        }
    }

    @Test
    void installDocumentDropsTheStateOfThePreviousDocument() {
        try (EngineView view = load()) {
            HtmlNode root = view.rootNode();
            view.timers().setTimeout(() -> { }, 10_000);

            view.loadLocalHtml(HTML, 320, 240);

            assertNotSame(root, view.rootNode(), "新しい文書になる");
            assertTrue(view.timers().isEmpty(), "前の文書のタイマーは捨てる");
        }
    }

    @Test
    void reloadInPlaceReadsNewCssAndNewViewportSize() {
        try (EngineView view = load()) {
            assertEquals(100f, view.locate("a").w(), 0.5f);

            // CSS が同じで大きさだけ変わった: @media の条件を評価し直す
            view.reloadDocumentInPlace(view.document().authorCss(), 480, 240);
            assertEquals(480, view.rootW());
            assertEquals(160f, view.locate("a").w(), 0.5f, "@media (min-width:400px) が掛かる");

            // CSS が変わった: シートを読み直す
            String css = "#a{position:absolute;left:0;top:0;width:55px;height:20px}";
            view.reloadDocumentInPlace(css, 480, 240);
            assertEquals(css, view.document().authorCss());
            assertEquals(55f, view.locate("a").w(), 0.5f);
        }
    }

    @Test
    void reloadInPlaceWithoutADocumentDoesNothing() {
        try (EngineView view = new EngineView("empty")) {
            view.reloadDocumentInPlace("", 100, 100);
            assertNull(view.document());
            assertNull(view.scene());
        }
    }
}
