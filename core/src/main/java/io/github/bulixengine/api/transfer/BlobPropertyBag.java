package io.github.bulixengine.api.transfer;

import org.jetbrains.annotations.ApiStatus;

/** {@link io.github.bulixengine.api.dom.Window#newBlob Window#newBlob} の設定（File API §3 {@code dictionary BlobPropertyBag}。BX-361F）。 */
@ApiStatus.AvailableSince("2.0")
public sealed class BlobPropertyBag permits FilePropertyBag {

    private String type = "";
    private String endings = "transparent";

    public BlobPropertyBag() {}

    public String getType() {
        return type;
    }

    public BlobPropertyBag setType(String type) {
        this.type = type != null ? type : "";
        return this;
    }

    public String getEndings() {
        return endings;
    }

    public BlobPropertyBag setEndings(String endings) {
        this.endings = endings != null ? endings : "transparent";
        return this;
    }
}
