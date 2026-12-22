package io.github.bulixengine.wpt;

import io.github.bulixengine.wpt.WptHarness.WptCase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInfo;
import io.github.bulixengine.common.document.Document;
import io.github.bulixengine.core.paint.*;
import io.github.bulixengine.core.text.*;
import io.github.bulixengine.core.text.model.*;
import io.github.bulixengine.common.view.ScrollState;
import io.github.bulixengine.core.layout.model.Viewport;
import io.github.bulixengine.core.layout.model.LayoutMetrics;
import io.github.bulixengine.core.css.model.Overflow;
import io.github.bulixengine.core.css.model.TextAlign;
import io.github.bulixengine.core.css.model.BorderStyle;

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
