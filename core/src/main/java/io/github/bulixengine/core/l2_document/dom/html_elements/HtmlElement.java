package io.github.bulixengine.core.l2_document.dom.html_elements;

import io.github.bulixengine.core.l2_document.dom.document_context.CssomView;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.document_context.NodeServices;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.ClickActivation;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.StandardDefaultActions;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.TopLayerOps;
import io.github.bulixengine.core.l2_document.dom.form_controls.ConstraintValidator;
import io.github.bulixengine.core.l2_document.dom.form_controls.ControlState;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormController;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeSlot;
import io.github.bulixengine.core.l2_document.dom.node_tree.TreeOps;
import io.github.bulixengine.core.l2_document.dom.resource_loading.MediaElementOps;
import java.util.Map;
import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.DOMTokenList;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.dom.HTMLCollection;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.cssom.ScrollIntoViewOptions;
import io.github.bulixengine.api.form.ValidityState;
import io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter;
import io.github.bulixengine.core.l2_document.dom.element_definitions.HostDrawer;
import io.github.bulixengine.api.html.MediaError;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * WHATWG DOM Standard の {@link Element} インターフェースを実装したクラス。
 *
 * <p>{@code classList} は {@link HtmlDOMTokenList}、{@code style} は {@link HtmlCSSStyleDeclaration}、dialog / popover の
 * Top Layer の操作は {@link TopLayerOps}、制約の検証とフォームは {@link ConstraintValidator} / {@link FormController}、
 * CSSOM View（箱の位置・大きさ・スクロール）は {@link CssomView} にある（BX-164B で上位クラスから委譲の部品にした）。</p>
 */
public class HtmlElement extends HtmlNode implements ReflectedAttributes {

    /** ホストの場面の要素の描き手（文書から借りる。{@link #hostDrawer}。BX-382）。 */
    private static final NodeSlot<Lease<HostDrawer>> DRAWER = NodeSlot.lasting();

    private HtmlDOMTokenList classList = null;
    private HtmlCSSStyleDeclaration style = null;

    /** 種類を決めずに作る（{@link #create} の既定の型と、種類ごとの型の上位）。外からは {@link #create} で作る。 */
    protected HtmlElement(String tag) {
        super(NodeType.ELEMENT, tag);
    }

    /**
     * 名前 {@code tag} の要素を作る（解析・{@code createElement}・複製の共通の入口。BX-361A）。種類の決まった要素は種類ごとの公開の型
     * （{@code input} なら {@link io.github.bulixengine.api.form.HTMLInputElement}）を実装する型で作る。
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

    @Override public void requestPointerLock() { if (getOwnerDocument() instanceof DocumentContext doc) doc.requestPointerLock(this); }
    @Override public void scrollIntoView() { scrollIntoView(new ScrollIntoViewOptions()); }

    @Override public void scrollIntoView(boolean alignToTop) { scrollIntoView(new ScrollIntoViewOptions().setBlock(alignToTop ? "start" : "end")); }

    @Override public void scrollIntoView(ScrollIntoViewOptions options) { CssomView.scrollIntoView(this, options != null ? options : new ScrollIntoViewOptions()); }

    /** ResizeObserver が読む content box（padding box の左上が原点）。レイアウトされていなければ null（内部の口。BX-362 で inspect の断片の照会へ）。 */
    @Nullable public DOMRect contentRect() { return CssomView.contentRect(this); }

    /** IntersectionObserver が読む見えている部分（祖先の切り取りと {@code root}・ビューポートで切る。内部の口。BX-362 で inspect へ）。 */
    public DOMRect visibleClientRect(@Nullable HtmlElement root) { return CssomView.visibleClientRect(this, root); }

    /** {@code <template>} の中身の断片（{@code <template>} でなければ null）。 */
    @Nullable public HtmlDocumentFragment getContent() { return null; }

    @Override protected HtmlNode emptyCopy() { return create(tag); }

    @Override
    protected void attributeWritten(String name, @Nullable String value) {
        if (name.equals("style")) syncStyleFromAttribute(value);
        else if (name.equals("src")) MediaElementOps.sourceWritten(this, value != null);
    }

    /** 頁のコードが送ったクリックは、押す動作も行う。 */
    @Override protected EventScope.DefaultAction scriptedAction() { return StandardDefaultActions::scripted; }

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
        for (HtmlNode n = this; n != null; n = n.parent()) {
            if (n.nodeType == NodeType.ELEMENT && n.definition().role() == io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SVG) return true;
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
        return HtmlMarkup.getInnerHTML(this);
    }

    @Override
    public String getOuterHTML() {
        return HtmlMarkup.getOuterHTML(this);
    }

    @Override
    public void setOuterHTML(String html) { HtmlMarkup.replaceOuter(this, html); }

    @Override
    public void setInnerHTML(String html) { HtmlMarkup.replaceInner(this, html); }

    @Override
    public Map<String, String> getDataset() { return new DatasetMap(this); }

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
        return (HtmlElement) super.querySelector(selectors);
    }

    @Nullable
    @Override
    public HtmlElement getElementById(String id) { return (HtmlElement) super.getElementById(id); }

    @Override
    public boolean matches(String selectors) {
        return NodeServices.get().matches(this, selectors);
    }

    @Nullable
    @Override
    public Element closest(String selectors) {
        return (Element) NodeServices.get().closest(this, selectors);
    }

    @Override
    public HTMLCollection getElementsByTagName(String qualifiedName) {
        return HtmlCollections.byTagName(this, qualifiedName);
    }

    @Override
    public HTMLCollection getElementsByClassName(String classNames) {
        return HtmlCollections.byClassName(this, classNames);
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
    public void close() { TopLayerOps.close(EventScope.of(this), this); }

    /** {@code showModal()} で開いていて、まだ閉じていないか（{@code :modal}）。 */
    public boolean isModalOpen() { return TopLayerOps.isModalOpen(this); }

    /** {@code popover} 属性を持ち、表示中か（{@code :popover-open}）。 */
    public boolean isPopoverOpen() { return TopLayerOps.isPopoverOpen(this); }

    @Override public void showPopover() { TopLayerOps.showOrHidePopover(this, true); }

    @Override public void hidePopover() { TopLayerOps.showOrHidePopover(this, false); }

    @Override public boolean togglePopover() { return TopLayerOps.togglePopover(this); }

    @Override
    public boolean togglePopover(boolean force) {
        if (force != isPopoverOpen()) TopLayerOps.showOrHidePopover(this, force);
        return isPopoverOpen();
    }

    @Override public void click() { ClickActivation.click(EventScope.of(this), this); }

    @Override
    public void focus() {
        DocumentContext doc = DocumentContext.connected(this);
        if (doc != null && !isInertState()) doc.setFocusedElement(this, false);
    }

    @Override
    public void blur() {
        DocumentContext doc = DocumentContext.connected(this);
        if (doc != null && doc.interactionState().focusedNode() == this) doc.setFocusedElement(null, false);
    }

    // ---- フォームと制約の検証（§4.10） ----

    public ValidityState getValidity() { return ConstraintValidator.validity(this); }

    public boolean checkValidity() { return FormController.validate(EventScope.of(this), this, false); }

    public boolean reportValidity() { return FormController.validate(EventScope.of(this), this, true); }

    public void setCustomValidity(String error) { ControlState.reportCustomMessage(this, error); }

    public boolean isWillValidate() { return ConstraintValidator.willValidate(this); }

    public String getValidationMessage() { return ConstraintValidator.message(this); }

    public void requestSubmit() { submitFrom(null); }

    public void requestSubmit(@Nullable HTMLElement submitter) { submitFrom(submitter instanceof HtmlElement el ? el : null); }

    private void submitFrom(@Nullable HtmlElement submitter) { FormController.requestSubmit(EventScope.of(this), this, submitter); }

    public void reset() {
        FormController.reset(EventScope.of(this), this);
    }

    // ---- 再生の操作（HTMLMediaElement。BX-216 ⑤。状態は要素が今の src ごとに持つ MediaPlayback。BX-367B） ----

    /**
     * 今の {@code src} の再生の操作と様子（無ければ作る。{@code src} が替わっていれば新しい実体）。{@code video}・{@code audio} でない・
     * {@code src} の無い要素は null。箱を作るときに描画の値の写しへ参照を写す（ホストの再生の鍵。BX-367B）。
     */
    public io.github.bulixengine.core.l1_base.media.MediaPlayback mediaPlayback() { return MediaElementOps.shown(this); }

    /**
     * ホストの場面の要素の描き手（無ければ作る。描き手の無い要素・終わった文書では null）。描いた画素は描き手の中にあるので、要素を手放せば一緒に消え、
     * 文書が終われば要素を持ち続けても残らない（BX-382）。箱を作るときに参照を写し、描画の側はそれを呼ぶ。
     */
    public HostDrawer hostDrawer() {
        CustomElementPainter host = definition().host();
        DocumentContext doc = host != null ? DocumentContext.of(this) : null;
        if (doc == null || doc.lent().isClosed()) return null;
        Lease<HostDrawer> kept = DRAWER.get(this);
        if (doc.lent().holds(kept)) return kept.get();
        HostDrawer made = host.drawer();
        if (made != null) DRAWER.set(this, doc.lent().lend(made));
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

    public void setCurrentTime(double seconds) { MediaElementOps.seek(this, seconds); }

    public double getDuration() { return MediaElementOps.duration(this); }

    public double getPlaybackRate() { return MediaElementOps.playbackRate(this); }

    public void setPlaybackRate(double rate) { MediaElementOps.changeRate(this, rate); }

    public boolean isEnded() { return MediaElementOps.isEnded(this); }

    @Nullable public MediaError getError() { return MediaElementOps.error(this); }
}
