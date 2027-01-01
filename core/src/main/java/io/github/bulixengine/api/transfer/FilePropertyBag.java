package io.github.bulixengine.api.transfer;

import org.jetbrains.annotations.ApiStatus;

/** {@link io.github.bulixengine.api.dom.Window#newFile Window#newFile} の設定（File API §4 {@code dictionary FilePropertyBag}。BX-361F）。 */
@ApiStatus.AvailableSince("2.0")
public final class FilePropertyBag extends BlobPropertyBag {

    private long lastModified;

    public FilePropertyBag() {}

    @Override
    public FilePropertyBag setType(String type) {
        super.setType(type);
        return this;
    }

    @Override
    public FilePropertyBag setEndings(String endings) {
        super.setEndings(endings);
        return this;
    }

    public long getLastModified() {
        return lastModified;
    }

    public FilePropertyBag setLastModified(long lastModified) {
        this.lastModified = lastModified;
        return this;
    }
}
