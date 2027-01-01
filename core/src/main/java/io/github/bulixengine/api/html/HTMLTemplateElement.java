package io.github.bulixengine.api.html;

import io.github.bulixengine.api.dom.DocumentFragment;
import org.jetbrains.annotations.ApiStatus;

/** {@code <template>}（HTML §4.12.3 HTMLTemplateElement）。中身は文書に描かれない不活性な {@link DocumentFragment}。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface HTMLTemplateElement extends HTMLElement {

    /** 不活性な中身（{@code content}。解析した子はここに入り、要素の子にはならない）。 */
    DocumentFragment getContent();
}
