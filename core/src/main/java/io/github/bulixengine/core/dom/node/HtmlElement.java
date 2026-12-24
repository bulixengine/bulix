package io.github.bulixengine.core.dom.node;


import io.github.bulixengine.web.CSSStyleDeclaration;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.DOMTokenList;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLElement;
import io.github.bulixengine.web.HTMLCollection;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.NodeList;
import io.github.bulixengine.web.ValidityState;
import io.github.bulixengine.core.dom.element.CustomElementPainter;
import io.github.bulixengine.core.dom.element.HostDrawer;
import io.github.bulixengine.core.dom.node.HtmlDocument.HtmlDocumentFragment;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * WHATWG DOM Standard の {@link Element} インターフェースを実装したクラス。
 *
 * <p>{@code classList} は {@link HtmlDOMTokenList}、{@code style} は {@link HtmlCSSStyleDeclaration}、dialog / popover の
 * Top Layer の操作は {@link TopLayerOps}、制約の検証とフォームは {@link ConstraintValidator} / {@link FormController}、
 * CSSOM View（箱の位置・大きさ・スクロール）は {@link CssomView} にある（M5-3b で上位クラスから委譲の部品にした）。</p>
 */
public class HtmlElement extends HtmlNode implements ReflectedAttributes {

    private HtmlDOMTokenList classList = null;
    private HtmlCSSStyleDeclaration style = null;
    private String customValidityMessage = "";
    /** {@code <template>} の不活性な中身。テンプレート以外では {@code null}。 */
    private HtmlDocumentFragment templateContent = null;

    /** 種類を決めずに作る（{@link #create} の既定の型と、種類ごとの型の上位）。外からは {@link #create} で作る。 */
    protected HtmlElement(String tag) {
        super(NodeType.ELEMENT, tag);
    }

    /**
     * 名前 {@code tag} の要素を作る（解析・{@code createElement}・複製の共通の入口。M6f-3A）。種類の決まった要素は種類ごとの公開の型
     * （{@code input} なら {@link io.github.bulixengine.web.HTMLInputElement}）を実装する型で作る。
     */
    public static HtmlElement create(String tag) {
        return HtmlElementKinds.create(tag);
    }

    // ---- CSSOM View（CssomView） ----

    @Override public DOMRect getBoundingClientRect() { return CssomView.boundingClientRect(this); }

    @Override public List<DOMRect> getClientRects() { return CssomView.clientRects(this); }

    @Override public int getOffsetWidth() { return CssomView.metric(this, CssomView.Metric.OFFSET_WIDTH); }

    @Override public int getOffsetHeight() { return CssomView.metric(this, CssomView.Metric.OFFSET_HEIGHT); }

    @Override public int getOffsetLeft() { return CssomView.offsetFromParent(this, true); }

    @Override public int getOffsetTop() { return CssomView.offsetFromParent(this, false); }

    @Nullable @Override public Element getOffsetParent() { return CssomView.offsetParent(this); }

    @Override public int getClientWidth() { return CssomView.metric(this, CssomView.Metric.CLIENT_WIDTH); }

    @Override public int getClientHeight() { return CssomView.metric(this, CssomView.Metric.CLIENT_HEIGHT); }

    @Override public int getClientLeft() { return CssomView.metric(this, CssomView.Metric.CLIENT_LEFT); }

    @Override public int getClientTop() { return CssomView.metric(this, CssomView.Metric.CLIENT_TOP); }

    @Override public int getScrollWidth() { return CssomView.metric(this, CssomView.Metric.SCROLL_WIDTH); }

    @Override public int getScrollHeight() { return CssomView.metric(this, CssomView.Metric.SCROLL_HEIGHT); }

    @Override public double getScrollLeft() { return CssomView.scroll(this, true); }

    @Override public double getScrollTop() { return CssomView.scroll(this, false); }

    @Override public void setScrollLeft(double x) { CssomView.scrollAxis(this, true, (float) x); }

    @Override public void setScrollTop(double y) { CssomView.scrollAxis(this, false, (float) y); }

    @Override public void scrollTo(double x, double y) { CssomView.scrollTo(this, (float) x, (float) y); }

    /** 内部の呼び手向けの float の口（スクロールの箱は float で持つ）。 */
    public void scrollTo(float x, float y) { CssomView.scrollTo(this, x, y); }

    @Override public void requestPointerLock() { if (getOwnerDocument() instanceof HtmlDocument doc) doc.window().pointerLock.request(this); }
    @Override public void scrollIntoView() { CssomView.scrollIntoView(this); }

    /** ResizeObserver が読む content box（padding box の左上が原点）。レイアウトされていなければ null（内部の口。M6f-4 で inspect の断片の照会へ）。 */
    @Nullable public DOMRect contentRect() { return CssomView.contentRect(this); }

    /** IntersectionObserver が読む見えている部分（祖先の切り取りと {@code root}・ビューポートで切る。内部の口。M6f-4 で inspect へ）。 */
    public DOMRect visibleClientRect(@Nullable HtmlElement root) { return CssomView.visibleClientRect(this, root); }

    /** {@code template} 要素か。{@code cloneNode} と直列化が中身の置き場を切り替える。 */
    public boolean isTemplateElement() {
        return "template".equalsIgnoreCase(tag);
    }

    /**
     * {@code <template>} の中身（HTML §4.12.3 の template contents）。
     * 文書の木には入らず、{@code document.querySelector} も見つけない。テンプレート以外では {@code null}。
     */
    @Nullable
    public HtmlDocumentFragment getContent() {
        if (!isTemplateElement()) return null;
        if (templateContent == null) {
            templateContent = new HtmlDocumentFragment();
        }
        HtmlDocument owner = getOwnerDocument() instanceof HtmlDocument doc ? doc : null;
        if (templateContent.ownerDocument != owner) templateContent.ownerDocument = owner;
        return templateContent;
    }

    /** 中身を作らずに読む（クローンと直列化のための内部用）。 */
    @Nullable
    HtmlDocumentFragment peekTemplateContent() {
        return isTemplateElement() ? templateContent : null;
    }

    @Override
    public String getTagName() {
        return inForeignContent() ? tag : tag.toUpperCase(java.util.Locale.ROOT); // DOM §4.9: HTML の要素は大文字の修飾名
    }

    @Override
    public String getLocalName() {
        return tag;
    }

    /** 自分か祖先が {@code svg}（名前空間を持たないので、外来の内容の木を要素の定義でたどる。MathML は描かないので HTML の要素として扱う）。 */
    private boolean inForeignContent() {
        for (HtmlNode n = this; n != null; n = n.parent) {
            if (n.nodeType == NodeType.ELEMENT && n.definition().role() == io.github.bulixengine.core.dom.element.ElementRole.SVG) return true;
        }
        return false;
    }

    @Override
    public String getClassName() {
        String val = getAttribute("class");
        return val != null ? val : "";
    }

    @Override
    public void setClassName(@Nullable String className) {
        if (className == null || className.isEmpty()) {
            removeAttribute("class");
        } else {
            setAttribute("class", className);
        }
    }

    @Override
    public DOMTokenList getClassList() {
        if (classList == null) {
            classList = new HtmlDOMTokenList(this, "class");
        }
        return classList;
    }

    @Override
    public CSSStyleDeclaration getStyle() {
        if (style == null) {
            style = new HtmlCSSStyleDeclaration(this);
        }
        return style;
    }

    void syncStyleFromAttribute(String styleText) {
        if (style != null) {
            style.syncFromAttribute(styleText);
        }
    }

    // ==========================================
    // innerHTML / outerHTML
    // ==========================================

    @Override
    public String getInnerHTML() {
        return DomUtils.getInnerHTML(this);
    }

    @Override
    public void setInnerHTML(String html) {
        // template の innerHTML は中身（content）を書き換える。要素の子ではない
        HtmlNode container = isTemplateElement() ? getContent() : this;
        // 先に解析して深さの上限を確かめる（断るなら今の子を残す。M6a-6）
        HtmlNode parsedRoot = html == null || html.trim().isEmpty() ? null : DomUtils.parseFragment(this, html, this.tag);
        if (parsedRoot != null) TreeOps.ensureDepth(container, parsedRoot.children);
        // 既存の子をすべて removeChild で切り離す（MutationObserver通知と idMap 解除のため）
        List<HtmlNode> currentChildren = new ArrayList<>(container.children);
        for (HtmlNode child : currentChildren) {
            container.removeChild(child);
        }
        if (parsedRoot != null) {
            for (HtmlNode child : new ArrayList<>(parsedRoot.children)) container.appendChild(child);
        }
    }

    @Override
    public String getOuterHTML() {
        return DomUtils.getOuterHTML(this);
    }

    @Override
    public void setOuterHTML(String html) {
        // DOM Parsing §3.3 の outerHTML の設定: 親が無ければ何もしない、親が文書なら NoModificationAllowedError、親が断片なら body の文脈で解析する
        HtmlNode p = this.parent;
        if (p == null) return;
        if (p instanceof HtmlDocument) {
            throw new DOMException("The element's parent is a document.", "NoModificationAllowedError");
        }
        String context = p instanceof HtmlDocument.HtmlDocumentFragment ? "body" : p.tag;
        Node next = this.getNextSibling();
        p.removeChild(this);
        if (html != null && !html.trim().isEmpty()) {
            HtmlNode parsedRoot = DomUtils.parseFragment(p, html, context);
            if (parsedRoot != null) {
                for (HtmlNode child : new ArrayList<>(parsedRoot.children)) {
                    p.insertBefore(child, next);
                }
            }
        }
    }

    // ==========================================
    // ParentNode & Element 走査
    // ==========================================

    @Override
    public HTMLCollection getChildren() {
        return HtmlCollections.forChildren(this);
    }

    @Nullable
    @Override
    public Element getFirstElementChild() {
        return TreeOps.firstElementChild(this);
    }

    @Nullable
    @Override
    public Element getLastElementChild() {
        return TreeOps.lastElementChild(this);
    }

    @Override
    public int getChildElementCount() {
        return TreeOps.childElementCount(this);
    }

    @Nullable
    @Override
    public Element getPreviousElementSibling() {
        return TreeOps.siblingElement(this, -1);
    }

    @Nullable
    @Override
    public Element getNextElementSibling() {
        return TreeOps.siblingElement(this, 1);
    }

    @Override
    public void remove() {
        super.remove();
    }

    @Override
    public void prepend(Node... nodes) {
        TreeOps.prepend(this, nodes);
    }

    @Override
    public void append(Node... nodes) {
        TreeOps.append(this, nodes);
    }

    @Override
    public void replaceChildren(Node... nodes) {
        TreeOps.replaceChildren(this, nodes);
    }

    // ==========================================
    // 検索・マッチング
    // ==========================================

    @Nullable
    @Override
    public HtmlElement querySelector(String selectors) {
        return HtmlCollections.querySelector(this, selectors);
    }

    @Override
    public NodeList querySelectorAll(String selectors) {
        return HtmlCollections.querySelectorAll(this, selectors);
    }

    @Override
    public boolean matches(String selectors) {
        return NodeServices.get().matches(this, selectors);
    }

    @Nullable
    @Override
    public Element closest(String selectors) {
        for (HtmlNode cur = this; cur != null; cur = cur.parent) {
            if (cur instanceof Element el && el.matches(selectors)) {
                return el;
            }
        }
        return null;
    }

    @Override
    public HTMLCollection getElementsByTagName(String qualifiedName) {
        return HtmlCollections.byTagName(this, qualifiedName);
    }

    @Override
    public HTMLCollection getElementsByClassName(String classNames) {
        return HtmlCollections.byClassName(this, classNames);
    }

    private String defaultValue = null;
    private boolean defaultValueInitialized = false;
    private Boolean defaultChecked = null;

    public String getDefaultValue() {
        if (!defaultValueInitialized) {
            defaultValue = attrs.get("value");
            defaultValueInitialized = true;
        }
        return defaultValue != null ? defaultValue : "";
    }

    public boolean isDefaultChecked() {
        if (defaultChecked == null) {
            defaultChecked = attrs.containsKey("checked");
        }
        return defaultChecked;
    }

    /**
     * 部品の既定の値・既定のチェック（フォームの {@code reset} が戻す先）を、利用者の操作や {@code value}・{@code checked} の IDL の設定が
     * 属性を書き換える前に記録する（何度呼んでも最初の記録のまま）。この版は今の値を属性に持つので、書き換えの前に記録しないと既定が失われる。
     */
    public void captureFormDefaults() {
        getDefaultValue();
        isDefaultChecked();
    }

    // ---- Top Layer（HTML §4.11 dialog / §6.12 popover。中身は TopLayerOps） ----

    /** {@code dialog.show()}: モードレスで開く（{@code open} 属性だけ）。 */
    public void show() { TopLayerOps.show(this); }

    /** {@code dialog.showModal()}: Top Layer に載せて開く（{@code :modal}）。すでに開いていれば何もしない。 */
    public void showModal() { TopLayerOps.showModal(this); }

    /**
     * この要素が今、不活性（{@code inert} 属性の配下、またはモーダル {@code <dialog>} の外側）か。IDL の {@code inert}（{@link #isInert()}）は
     * 属性の有無を映すだけで、こちらは状態。
     */
    public boolean isInertState() { return TopLayerOps.isInert(this); }

    /** {@code dialog.close()}。閉じたら {@code close} イベントを送る。 */
    public void close() { TopLayerOps.close(this); }

    /** {@code showModal()} で開いていて、まだ閉じていないか（{@code :modal}）。 */
    public boolean isModalOpen() { return TopLayerOps.isModalOpen(this); }

    /** {@code popover} 属性を持ち、表示中か（{@code :popover-open}）。 */
    public boolean isPopoverOpen() { return TopLayerOps.isPopoverOpen(this); }

    @Override public void showPopover() { TopLayerOps.setPopoverOpen(this, true); }

    @Override public void hidePopover() { TopLayerOps.setPopoverOpen(this, false); }

    @Override public boolean togglePopover() { return TopLayerOps.togglePopover(this); }

    @Override
    public boolean togglePopover(boolean force) {
        if (force != isPopoverOpen()) TopLayerOps.setPopoverOpen(this, force);
        return isPopoverOpen();
    }

    /** {@code click()} の途中か（自分への再帰の {@code click()} を止める。HTML §6.4.4 の click in progress flag）。 */
    private boolean clickInProgress;

    @Override
    public void click() {
        if (definition().formControl() && hasAttribute("disabled") || clickInProgress) return;
        clickInProgress = true;
        try {
            dispatchEvent(new CoreEvent.CoreMouseEvent("click", true, true, 0, 0, 0, 0, 0,
                    false, false, false, false, (short) 0, (short) 0, null));
        } finally {
            clickInProgress = false;
        }
    }

    @Override
    public void focus() {
        if (hasAttribute("disabled") || isInertState()) return;
        io.github.bulixengine.web.Document ownerDoc = getOwnerDocument();
        if (ownerDoc instanceof HtmlDocument doc) {
            doc.setFocusedElement(this, false);
            return;
        }
        HtmlDocument doc = DocumentLink.connected(this);
        if (doc != null) doc.setFocusedElement(this, false);
    }

    @Override
    public void blur() {
        io.github.bulixengine.web.Document ownerDoc = getOwnerDocument();
        if (ownerDoc instanceof HtmlDocument doc) {
            if (doc.getActiveElement() == this) {
                doc.setFocusedElement(null, false);
            }
            return;
        }
        HtmlDocument doc = DocumentLink.connected(this);
        if (doc != null && doc.getActiveElement() == this) doc.setFocusedElement(null, false);
    }

    // ---- フォームと制約の検証（§4.10） ----

    public ValidityState getValidity() {
        return ConstraintValidator.computeValidity(this, customValidityMessage);
    }

    public boolean checkValidity() {
        if ("form".equalsIgnoreCase(this.tag)) {
            return FormController.checkFormValidity(this);
        }
        if (!isWillValidate()) return true; // 検証に加わらない部品は常に満たす（HTML §4.10.20.3）
        ValidityState state = getValidity();
        if (!state.isValid()) {
            dispatchEvent(new CoreEvent("invalid", false, true));
            return false;
        }
        return true;
    }

    public boolean reportValidity() {
        if ("form".equalsIgnoreCase(this.tag)) {
            return FormController.reportFormValidity(this);
        }
        boolean valid = checkValidity();
        if (!valid) {
            focus();
        }
        return valid;
    }

    public void setCustomValidity(String error) {
        this.customValidityMessage = error != null ? error : "";
    }

    public boolean isWillValidate() {
        return ConstraintValidator.willValidate(this);
    }

    public String getValidationMessage() {
        if (!isWillValidate()) return "";
        return ConstraintValidator.getValidationMessage(this, getValidity(), customValidityMessage);
    }

    public void requestSubmit() {
        FormController.requestSubmit(this, null);
    }

    public void requestSubmit(@Nullable HTMLElement submitter) {
        HtmlElement sub = submitter instanceof HtmlElement el ? el : null;
        FormController.requestSubmit(this, sub);
    }

    public void reset() {
        FormController.resetForm(this);
    }

    // ---- 再生の操作（HTMLMediaElement。M6i ⑤。状態は要素が今の src ごとに持つ MediaPlayback。M6f-7H-2） ----

    /**
     * 今の {@code src} の再生の操作と様子（無ければ作る。{@code src} が替わっていれば新しい実体）。{@code video}・{@code audio} でない・
     * {@code src} の無い要素は null。箱を作るときに描画の値の写しへ参照を写す（ホストの再生の鍵。M6f-7H-2）。
     */
    public io.github.bulixengine.core.media.MediaPlayback mediaPlayback() { return MediaElementOps.playback(this, true); }

    /**
     * ホストの場面の要素の描き手（無ければ作る。描き手の無い要素・終わった文書では null）。描いた画素は描き手の中にあるので、要素を手放せば一緒に消え、
     * 文書が終われば要素を持ち続けても残らない（M6a-10）。箱を作るときに参照を写し、描画の側はそれを呼ぶ。
     */
    public HostDrawer hostDrawer() {
        CustomElementPainter host = definition().host();
        HtmlDocument doc = host != null ? DocumentLink.find(this) : null;
        if (doc == null || doc.lent.isClosed()) return null;
        NodeRare r = rare;
        if (r != null && doc.lent.holds(r.drawer)) return r.drawer.get();
        HostDrawer made = host.drawer();
        if (made != null) rare().drawer = doc.lent.lend(made);
        return made;
    }

    public java.util.concurrent.CompletionStage<Void> play() {
        if (getAttribute("src") == null || getAttribute("src").isEmpty()) {
            return java.util.concurrent.CompletableFuture.failedFuture(new DOMException("The element has no supported source.", "NotSupportedError"));
        }
        MediaElementOps.play(this);
        return java.util.concurrent.CompletableFuture.completedFuture(null);
    }

    public void pause() { MediaElementOps.pause(this); }

    public boolean isPaused() { return MediaElementOps.isPaused(this); }

    public double getCurrentTime() { return MediaElementOps.currentTime(this); }

    public void setCurrentTime(double seconds) { MediaElementOps.setCurrentTime(this, seconds); }

    public double getDuration() { return MediaElementOps.duration(this); }

    public double getPlaybackRate() { return MediaElementOps.playbackRate(this); }

    public void setPlaybackRate(double rate) { MediaElementOps.setPlaybackRate(this, rate); }

    public boolean isEnded() { return MediaElementOps.isEnded(this); }
}
