package io.github.bulixengine.whole_page.text_composition;

import io.github.bulixengine.api.input.MouseButton;

import io.github.bulixengine.api.input.EditState;
import io.github.bulixengine.test_support.Inputs;
import io.github.bulixengine.api.event.CompositionEvent;
import io.github.bulixengine.api.transfer.InputEvent;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * IME（日本語・多言語入力 / Preedit Composition）のテスト。
 * compositionstart -> compositionupdate -> compositionend のライフサイクルと
 * イベント発火、未確定文字列の描画オーバーレイ、キャレット座標取得を検証する。
 */
class ImeCompositionTest {

    private static final String PAGE = """
            <html>
              <body style="margin:0; padding:10px;">
                <input id="txt" type="text" value="abc" style="width:200px; height:30px; font-size:16px;" />
              </body>
            </html>
            """;

    @Test
    void imeCompositionFlowUpdatesValueAndDispatchesEvents() {
        try (View surface = BulixEngine.html(PAGE).size(300, 150).build()) {
            surface.frame(0, true);

            // input にフォーカスを当てる（(20, 20) をクリック）
            Inputs.move(surface, 20, 20);
            Inputs.button(surface, MouseButton.LEFT, true);
            Inputs.button(surface, MouseButton.LEFT, false);
            surface.frame(16, false);

            assertEquals("txt", Inputs.focusedId(surface), "テキスト欄にフォーカスが当たる");

            List<String> eventLog = new ArrayList<>();
            assertNotNull(surface.window().getDocument());
            surface.window().getDocument().getElementById("txt").addEventListener("compositionstart", ev -> {
                eventLog.add("start:" + ((CompositionEvent) ev).getData());
            });
            surface.window().getDocument().getElementById("txt").addEventListener("compositionupdate", ev -> {
                eventLog.add("update:" + ((CompositionEvent) ev).getData());
            });
            surface.window().getDocument().getElementById("txt").addEventListener("compositionend", ev -> {
                eventLog.add("end:" + ((CompositionEvent) ev).getData());
            });
            surface.window().getDocument().getElementById("txt").addEventListener("input", ev -> {
                eventLog.add("input:" + ((InputEvent) ev).getData());
            });

            // 1. IME 開始
            Inputs.send(surface, io.github.bulixengine.api.input.HostInput.compositionStart());
            assertEquals(List.of("start:"), eventLog);

            // 2. IME 未確定文字列の更新（"にほんご"）
            Inputs.send(surface, io.github.bulixengine.api.input.HostInput.compositionUpdate("にほんご", 2));
            surface.frame(32, true);
            assertEquals(List.of("start:", "update:にほんご"), eventLog);

            // 3. IME 候補窓用の座標と変換中の状態（EditState）
            EditState edit = surface.input().edit().orElseThrow();
            assertTrue(edit.composing());
            assertEquals("にほんご", edit.composition());
            assertEquals(2, edit.compositionCursor());
            assertEquals(1, edit.selectionStart(), "変換はキャレット（'a' の直後）の位置で");
            assertEquals("txt", surface.elements().resolve(edit.element()).orElseThrow().getId());
            assertTrue(edit.caret().getX() > 0, "X 座標は正");
            assertTrue(edit.caret().getY() > 0, "Y 座標は正");
            assertTrue(edit.caret().getWidth() >= 1, "幅は 1 以上");
            assertTrue(edit.caret().getHeight() > 0, "高さは正");

            // 4. 変換確定（"日本語"）
            Inputs.send(surface, io.github.bulixengine.api.input.HostInput.compositionEnd("日本語"));
            surface.frame(48, true);

            assertTrue(eventLog.contains("end:日本語"), "compositionend が発火");
            assertTrue(eventLog.stream().anyMatch(e -> e.startsWith("input:")), "input イベントが発火");

            // 5. DOM の値が更新されたことを確認（キャレット位置 'a' の直後 (index 1) に挿入される）
            assertEquals("a日本語bc", surface.window().getDocument().getElementById("txt").getAttribute("value"),
                    "確定した文字列がキャレット位置の input の値に反映される");
        }
    }

    @Test
    void editStateIsEmptyWhenNoFocusedControl() {
        try (View surface = BulixEngine.html("<div>Not editable</div>").size(200, 100).build()) {
            surface.frame(0, true);
            assertTrue(surface.input().edit().isEmpty(), "フォーカスがない場合は空");
        }
    }
}
