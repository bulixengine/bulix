package io.github.bulixengine.wpt;

import io.github.bulixengine.wpt.WptHarness.WptCase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInfo;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l4_paint.*;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.text_types.*;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.Viewport;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.LayoutMetrics;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;
import io.github.bulixengine.core.l2_document.css.keyword_types.TextAlign;
import io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle;

/**
 * WPT の挙動テストの基底クラス。
 *
 * <p>{@link WptCase} のパスを {@link WptHarness#test(String, org.junit.jupiter.api.function.Executable)}
 * に結び、サブテスト名と台帳（{@code wpt/known-divergences.txt}）を突き合わせられるようにする。
 * これが無いと、台帳に載っている既知差分が「ただの失敗」として落ち、逆に解消済みの行が残る。
 * MOD の WPT の移植（{@code WptUiEventsBehaviorTest}）も継ぐので公開する（M6a-4 でパッケージが MOD と分かれた）。
 */
public abstract class WptBehaviorTest {

    @BeforeEach
    protected void bindWptCase(TestInfo testInfo) {
        testInfo.getTestMethod()
                .map(method -> method.getAnnotation(WptCase.class))
                .ifPresent(wptCase -> WptHarness.bindCase(wptCase.path()));
    }

    @AfterEach
    protected void clearWptCase() {
        WptHarness.clearCase();
    }
}
