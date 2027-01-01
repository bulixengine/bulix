package io.github.bulixengine.web.forms;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.HTMLInputElement;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** 打鍵の {@code input} の受け手が欄の値を直しても、打鍵の処理が上書きしない（BX-374）。 */
class InputHandlerValueTest {

    private static View view(String html) {
        View v = BulixEngine.html(html).size(200, 80).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static void type(View v, String text) {
        v.input().dispatch(HostInput.text(text)).toCompletableFuture().join();
    }

    /** 受け手が大文字に直した値が残る。 */
    @Test
    void theValueSetByAnInputListenerStays() {
        try (View v = view("<input id=i>")) {
            HTMLInputElement i = (HTMLInputElement) v.window().getDocument().getElementById("i");
            i.addEventListener("input", e -> i.setValue(i.getValue().toUpperCase(java.util.Locale.ROOT)));
            i.focus();
            type(v, "ab");
            assertEquals("AB", i.getValue());
            type(v, "c");
            assertEquals("ABC", i.getValue());
        }
    }

    /** 受け手が欄を空にした後に同じ文字を打っても {@code input} が届く（送信して空にするチャットの欄）。 */
    @Test
    void typingTheSameTextAfterTheListenerClearedTheFieldFiresAgain() {
        try (View v = view("<input id=i>")) {
            HTMLInputElement i = (HTMLInputElement) v.window().getDocument().getElementById("i");
            AtomicInteger seen = new AtomicInteger();
            i.addEventListener("input", e -> {
                seen.incrementAndGet();
                i.setValue("");
            });
            i.focus();
            type(v, "a");
            type(v, "a");
            assertEquals(2, seen.get());
            assertEquals("", i.getValue());
        }
    }
}
