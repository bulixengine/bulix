package io.github.bulixengine.api.transfer;

import org.jetbrains.annotations.ApiStatus;

/** ファイルを表す {@link Blob}（File API §4 Interface File。BX-361F）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface File extends Blob {

    /** ファイル名（パスを含まない名前。{@code name}）。 */
    String getName();

    /** 最終更新時刻（UNIX エポックからのミリ秒。{@code lastModified}）。 */
    long getLastModified();
}
