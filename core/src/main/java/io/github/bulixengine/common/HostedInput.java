package io.github.bulixengine.common;

import io.github.bulixengine.core.dom.node.EventForwardDeclaration;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.scene.SceneHit;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.MouseEvent;
import java.util.Locale;

/**
 * MOD のビューの入力（{@link HostedViews}。7D で消す）: インラインの動作名・宣言した転送・押下の効果音・ホバーの印をフックへ渡す。ほかは
 * スタンドアロンのビューと同じ {@link UiInput}。
 */
final class HostedInput extends UiInput {
    private final HostedViews.Hooks hooks;

    HostedInput(EngineView view, HostedViews.Hooks hooks) {
        super(view);
        this.hooks = hooks;
    }

    private static Element element(HtmlNode node) {
        return node instanceof Element e ? e : null;
    }

    @Override
    protected void playElementSound(SceneHit clicked) {
        hooks.pressed(clicked != null ? element(clicked.node()) : null);
    }

    @Override
    protected boolean mutateDomOnHover() {
        return hooks.mutateDomOnHover();
    }

    @Override
    public void runInlineAction(HtmlNode node, Event event, String action) {
        if (action == null || action.isEmpty()) return;
        int button = event instanceof MouseEvent m ? m.getButton() : 0;
        hooks.inlineAction(element(node), "on" + event.getType().toLowerCase(Locale.ROOT), action, inlinePayload(node, event), button);
    }

    @Override
    public void forwardDeclared(HtmlNode node, Event event, EventForwardDeclaration declaration) {
        hooks.forwardDeclared(element(node), "on" + declaration.eventType(), declaration.action(),
                declaredPayload(node, event, declaration.payload()));
    }
}
