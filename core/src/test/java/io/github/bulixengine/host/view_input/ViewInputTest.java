package io.github.bulixengine.host.view_input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.EditState;
import io.github.bulixengine.host.ElementHandle;
import io.github.bulixengine.host.FocusInfo;
import io.github.bulixengine.host.FrameSnapshot;
import io.github.bulixengine.host.HitResult;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.InputResult;
import io.github.bulixengine.host.KeyMods;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.KeyboardEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * 入力の口 {@code view.input()}（計画書 §2.5 の BX-362B）: キーの名前・処理の結果・押下を握る要素・フォーカスと編集の状態・
 * 当たりの対話の種別・外の入力の変化の知らせ・フレームの要求。公開 API だけを使う。
 */
class ViewInputTest {

    /** 上に押せるボタンと文字の欄、下は何も描かない（地は透明）。 */
    private static final String PAGE = "<html><body style='margin:0'>"
            + "<button id='b' style='position:absolute;left:0;top:0;width:100px;height:40px'><span id='s'>OK</span></button>"
            + "<input id='t' type='text' value='hello' style='position:absolute;left:0;top:50px;width:150px;height:30px'>"
            + "<div id='d' style='position:absolute;left:0;top:90px;width:100px;height:20px;background:#ccc'>plain</div>"
            + "<div id='sc' style='position:absolute;left:200px;top:0;width:100px;height:100px;overflow-y:scroll'>"
            + "<div style='height:400px'></div></div>"
            + "</body></html>";

    private static View view() {
        View v = BulixEngine.html(PAGE).size(400, 200).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static InputResult send(View v, HostInput e) {
        CompletableFuture<InputResult> f = v.input().dispatch(e).toCompletableFuture();
        assertTrue(f.isDone(), "呼び手方式で論理の側が空いていれば、戻る前に結果が出る");
        return f.join();
    }

    private static Element byId(View v, String id) {
        return v.window().getDocument().getElementById(id);
    }

    private static ElementHandle handle(View v, String id) {
        return v.elements().handle(byId(v, id));
    }

    private static void click(View v, double x, double y) {
        send(v, HostInput.pointerMove(x, y));
        send(v, HostInput.pointerButton(MouseButton.LEFT, true));
        send(v, HostInput.pointerButton(MouseButton.LEFT, false));
    }

    /** キーは渡した key・code の名前のまま DOM へ届き、既定動作は配列の文字（key）で決まる。取り消しと消費は分かれる。 */
    @Test
    void keysReachTheDomByNameAndReportPreventionAndUseSeparately() {
        try (View v = view()) {
            List<String> seen = new ArrayList<>();
            byId(v, "t").addEventListener("keydown", e -> {
                KeyboardEvent k = (KeyboardEvent) e;
                seen.add(k.getKey() + "/" + k.getCode() + (k.isRepeat() ? "/repeat" : ""));
                if (k.getKey().equals("x")) e.preventDefault();
            });
            assertEquals(InputResult.IGNORED, send(v, HostInput.keyDown("w", "KeyW", 0)), "フォーカスが無ければゲームへ渡してよい");
            click(v, 20, 60);
            assertEquals(new InputResult(true, true), send(v, HostInput.keyDown("x", "KeyX", 0)), "取り消されたキー");
            assertEquals(new InputResult(false, true), send(v, HostInput.keyUp("x", "KeyX", 0)), "使った押下の解放も使った");
            // AZERTY の A（物理の位置は Q）: 全選択は配列の文字で決まる
            assertEquals(new InputResult(false, true), send(v, HostInput.keyDown("a", "KeyQ", KeyMods.CONTROL)));
            send(v, HostInput.key(true, "a", "KeyQ", KeyMods.CONTROL, true));
            assertEquals(List.of("x/KeyX", "a/KeyQ", "a/KeyQ/repeat"), seen);
            EditState e = v.input().edit().orElseThrow();
            assertEquals(0, e.selectionStart());
            assertEquals(5, e.selectionEnd(), "Ctrl+A で値の全体");
            assertThrows(IllegalArgumentException.class, () -> HostInput.keyDown("", "KeyA", 0));
        }
    }

    /** 文字は欄が受けたかを返し、サロゲートの組も 1 文字として入る。編集の状態は値の UTF-16 の位置で、選択の向きも返す。 */
    @Test
    void textAndEditStateUseUtf16Positions() {
        try (View v = view()) {
            assertFalse(send(v, HostInput.text("z")).consumed(), "欄にフォーカスが無い");
            click(v, 20, 60);
            send(v, HostInput.keyDown("End", "End", 0));
            assertTrue(send(v, HostInput.text("\uD834\uDD1E!")).consumed());
            assertEquals("hello\uD834\uDD1E!", byId(v, "t").getAttribute("value"));
            EditState e = v.input().edit().orElseThrow();
            assertEquals(8, e.selectionStart(), "サロゲートの組は 2 単位");
            assertEquals(8, e.selectionEnd());
            send(v, HostInput.keyDown("ArrowLeft", "ArrowLeft", KeyMods.SHIFT));
            send(v, HostInput.keyDown("ArrowLeft", "ArrowLeft", KeyMods.SHIFT));
            e = v.input().edit().orElseThrow();
            assertTrue(e.backward(), "キャレットが始めの側");
            assertEquals(8, e.selectionEnd());
            assertTrue(e.selectionStart() < 8);
            assertFalse(e.composing());
            assertEquals(handle(v, "t"), e.element());
        }
    }

    /** フォーカスはハンドルで返し、キーボードで移したときだけ :focus-visible。テキスト欄かも返す。 */
    @Test
    void focusIsReportedByHandle() {
        try (View v = view()) {
            assertTrue(v.input().focus().isEmpty());
            click(v, 20, 60);
            FocusInfo f = v.input().focus().orElseThrow();
            assertEquals(handle(v, "t"), f.element());
            assertTrue(f.textEntry());
            assertFalse(f.focusVisible(), "ポインターで移したフォーカス");
            send(v, HostInput.keyDown("Tab", "Tab", KeyMods.SHIFT));
            f = v.input().focus().orElseThrow();
            assertEquals(handle(v, "b"), f.element());
            assertFalse(f.textEntry());
            assertTrue(f.focusVisible(), "キーボードで移したフォーカス");
            assertTrue(v.input().edit().isEmpty(), "テキスト欄でなければ編集の状態は無い");
        }
    }

    /** 押下は押した要素が握り、外へ動いても解放まで使った入力。何も描かない所の押下は握らず、使わない。 */
    @Test
    void aPressIsHeldByTheElementPressedUntilRelease() {
        try (View v = view()) {
            assertTrue(send(v, HostInput.pointerMove(20, 20)).consumed(), "ボタンの上");
            assertTrue(send(v, HostInput.pointerButton(MouseButton.LEFT, true)).consumed());
            assertEquals(handle(v, "b"), v.input().pointerCapture().orElseThrow(), "ボタンの中の文字を押すとボタンが握る");
            assertTrue(send(v, HostInput.pointerMove(150, 170)).consumed(), "握った押下のドラッグは、描いていない所でも使う");
            assertTrue(send(v, HostInput.pointerButton(MouseButton.LEFT, false)).consumed());
            assertTrue(v.input().pointerCapture().isEmpty());
            assertFalse(send(v, HostInput.pointerMove(150, 170)).consumed(), "何も描いていない所");
            assertFalse(send(v, HostInput.pointerButton(MouseButton.RIGHT, true)).consumed(), "ゲームへ渡す押下");
            assertTrue(v.input().pointerCapture().isEmpty());
            assertFalse(send(v, HostInput.pointerButton(MouseButton.RIGHT, false)).consumed());
            assertFalse(send(v, HostInput.pointerLeave()).consumed());
        }
    }

    /** 押している間に押した要素を文書から外す: 握りは外れ、解放は外した要素へ click を送らず、次の押下は普通に動く。 */
    @Test
    void removingThePressedElementReleasesTheHold() {
        try (View v = view()) {
            List<String> clicks = new ArrayList<>();
            byId(v, "b").addEventListener("click", e -> clicks.add("b"));
            byId(v, "d").addEventListener("click", e -> clicks.add("d"));
            send(v, HostInput.pointerMove(20, 20));
            send(v, HostInput.pointerButton(MouseButton.LEFT, true));
            Element b = byId(v, "b");
            b.getParentNode().removeChild(b);
            v.frame(16, false);
            assertTrue(v.input().pointerCapture().isEmpty(), "外した要素は握らない");
            send(v, HostInput.pointerButton(MouseButton.LEFT, false));
            assertEquals(List.of(), clicks, "外した要素へ click を送らない");
            click(v, 20, 100);
            assertEquals(List.of("d"), clicks);
        }
    }

    /** ホイールは取り消されたら取り消しと消費、スクロールしたら消費、何も無い所では使わない。 */
    @Test
    void wheelResultsSeparateCancellationFromScrolling() {
        try (View v = view()) {
            send(v, HostInput.pointerMove(250, 50));
            assertEquals(new InputResult(false, true), send(v, HostInput.wheel(0, -1)), "スクロールする箱");
            byId(v, "d").addEventListener("wheel", e -> e.preventDefault());
            send(v, HostInput.pointerMove(20, 100));
            assertEquals(new InputResult(true, true), send(v, HostInput.wheel(0, -1)));
            send(v, HostInput.pointerMove(150, 170));
            assertFalse(send(v, HostInput.wheel(0, -1)).consumed());
        }
    }

    /** 描いたフレームの当たりは、押せる・編集できる・ただの中身・スクロールバーを区別する（中身は最も近い祖先の種類）。 */
    @Test
    void hitsTellWhatAPressWouldDo() {
        try (View v = view()) {
            FrameSnapshot d = v.frames().drawn().orElseThrow();
            assertEquals(HitResult.Interaction.ACTIVATE, d.hitTest(20, 20).orElseThrow().interaction(), "ボタンの中の文字");
            assertEquals(HitResult.Interaction.EDIT, d.hitTest(20, 60).orElseThrow().interaction());
            assertEquals(HitResult.Interaction.NONE, d.hitTest(20, 100).orElseThrow().interaction());
            assertEquals(HitResult.Interaction.SCROLLBAR, d.hitTest(296, 50).orElseThrow().interaction(), "縦のスクロールバー");
            assertTrue(d.hitTest(150, 170).isEmpty());
        }
    }

    /** 外の入力の変化: layout は台帳から組み直して確定し、paint は組み直さずに描き直す。古い・外した要素は何もせず、他のビューは断る。 */
    @Test
    void invalidationJoinsTheChangeLedger() {
        try (View v = view(); View other = view()) {
            long committed = v.frames().committed().orElseThrow().frameNumber();
            ElementHandle d = handle(v, "d");
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs(), "何も待っていない");
            v.invalidate().paint(d);
            assertEquals(0, v.untilNextFrameMs(), "描き直しを待つ");
            assertTrue(v.frame(16, false), "描き直す");
            assertEquals(committed, v.frames().drawn().orElseThrow().frameNumber(), "組み直さない");
            v.invalidate().layout(d);
            assertEquals(0, v.untilNextFrameMs());
            v.frame(32, false);
            assertNotEquals(committed, v.frames().committed().orElseThrow().frameNumber(), "台帳から組み直して確定した");
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs());
            Element el = byId(v, "d");
            el.getParentNode().removeChild(el);
            v.frame(48, false);
            long after = v.frames().committed().orElseThrow().frameNumber();
            v.invalidate().layout(d);
            v.frame(64, false);
            assertEquals(after, v.frames().committed().orElseThrow().frameNumber(), "外した要素のハンドルは何もしない");
            assertThrows(IllegalArgumentException.class, () -> other.invalidate().paint(d));
            v.requestFrame();
            assertEquals(0, v.untilNextFrameMs());
            assertTrue(v.frame(80, false), "頼んだフレームは描く");
        }
    }

    /** タイマーだけが待っていれば、その期限までのミリ秒。 */
    @Test
    void aPendingTimerSetsTheNextFrameDelay() {
        try (View v = view()) {
            v.window().setTimeout(() -> { }, 500);
            v.frame(16, false);
            double wait = v.untilNextFrameMs();
            assertTrue(wait > 0 && wait <= 500, "期限まで: " + wait);
        }
    }

    /** ワーカー方式: 論理の側が塞がっている間は結果を待たずに戻り、処理し終えたら完了する。閉じたビューは使わない。 */
    @Test
    void resultsCompleteWhenTheLogicSideHasRunThem() throws Exception {
        View v = BulixEngine.html(PAGE).size(400, 200).manualTime().workerThread().build();
        try (v) {
            v.frame(0, true);
            CountDownLatch hold = new CountDownLatch(1), holding = new CountDownLatch(1);
            v.post(w -> {
                holding.countDown();
                try {
                    hold.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(holding.await(5, TimeUnit.SECONDS));
            CompletableFuture<InputResult> f = v.input().dispatch(HostInput.pointerMove(20, 20)).toCompletableFuture();
            assertFalse(f.isDone(), "論理の側を待たない");
            hold.countDown();
            assertTrue(f.get(5, TimeUnit.SECONDS).consumed());
        }
        assertEquals(InputResult.IGNORED, v.input().dispatch(HostInput.pointerMove(20, 20)).toCompletableFuture().join());
        assertTrue(v.input().focus().isEmpty());
        assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs());
    }
}
