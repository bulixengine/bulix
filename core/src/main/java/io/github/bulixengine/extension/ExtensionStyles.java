package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;

/** 拡張の既定の CSS の口（{@link ExtensionContext#styles}）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ExtensionStyles {

    /**
     * 利用者の層（user origin。CSS Cascade 5 §6.2）に CSS を足す: エンジンの既定（UA）より強く、文書の CSS（作者）より弱く、
     * {@code !important} では順が逆になる。登録した拡張の順に重ねる。このビューの文書にだけ効く。
     */
    void addUserSheet(String css);
}
