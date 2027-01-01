package io.github.bulixengine.demo.dnd;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.transfer.DataTransfer;
import io.github.bulixengine.api.transfer.DragEvent;
import io.github.bulixengine.api.transfer.File;
import io.github.bulixengine.api.transfer.FileList;
import io.github.bulixengine.api.transfer.FilePropertyBag;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.demo.DemoLaunch;
import java.util.List;

/**
 * ビュー内ドラッグ＆ドロップの見本（BX-361F）: 並べ替え可能なリストとファイルの置き場。
 * <pre>
 * ./gradlew :core-desktop:runDragDrop
 * </pre>
 */
public final class DragDropApp {
    private DragDropApp() {}

    public static final String PAGE = "core-demo/src/main/resources/dnd/dnd.html";
    public static final int WIDTH = 540, HEIGHT = 280;

    public static void main(String[] args) throws Exception {
        DemoLaunch.open(PAGE, WIDTH, HEIGHT, args, (StandaloneHost view) -> {
            if (view.ui().domDocument() instanceof io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument hd) {
                wire(hd.window());
            }
        });
    }

    /** 公開 API の {@link Window} だけで並べ替えリストとファイル置き場のイベントを配線する（テストからも共有）。 */
    public static void wire(Window window) {
        Document doc = window.getDocument();
        Element list = doc.getElementById("list");
        String[] draggedId = {null};

        if (list != null) {
            for (Node n : list.querySelectorAll(".item")) {
                Element item = (Element) n;
                item.addEventListener("dragstart", ev -> {
                    DragEvent de = (DragEvent) ev;
                    draggedId[0] = item.getId();
                    DataTransfer dt = de.getDataTransfer();
                    if (dt != null) {
                        dt.setEffectAllowed("move");
                        dt.setData("text/plain", item.getId());
                    }
                });
                item.addEventListener("dragenter", ev -> {
                    if (draggedId[0] != null && !draggedId[0].equals(item.getId())) {
                        item.getClassList().add("drag-over");
                        ev.preventDefault();
                    }
                });
                item.addEventListener("dragover", ev -> {
                    if (draggedId[0] != null && !draggedId[0].equals(item.getId())) {
                        DragEvent de = (DragEvent) ev;
                        if (de.getDataTransfer() != null) de.getDataTransfer().setDropEffect("move");
                        ev.preventDefault();
                    }
                });
                item.addEventListener("dragleave", ev -> item.getClassList().remove("drag-over"));
                item.addEventListener("drop", ev -> {
                    item.getClassList().remove("drag-over");
                    DragEvent de = (DragEvent) ev;
                    DataTransfer dt = de.getDataTransfer();
                    String id = dt != null ? dt.getData("text/plain") : draggedId[0];
                    Element src = id == null || id.isEmpty() ? null : doc.getElementById(id);
                    if (src != null && src != item && src.getParentNode() == list) {
                        list.insertBefore(src, item);
                        ev.preventDefault();
                    }
                });
                item.addEventListener("dragend", ev -> {
                    draggedId[0] = null;
                    for (Node other : list.querySelectorAll(".item")) {
                        ((Element) other).getClassList().remove("drag-over");
                    }
                });
            }
        }

        Element sampleFile = doc.getElementById("sample-file");
        Element dropZone = doc.getElementById("drop-zone");
        Element output = doc.getElementById("dropped-files");

        if (sampleFile != null) {
            sampleFile.addEventListener("dragstart", ev -> {
                DragEvent de = (DragEvent) ev;
                DataTransfer dt = de.getDataTransfer();
                if (dt != null) {
                    File f = window.newFile(List.of("hello world\n"), "report.txt",
                            new FilePropertyBag().setType("text/plain").setLastModified(1000L));
                    dt.setEffectAllowed("copy");
                    dt.getItems().add(f);
                }
            });
        }

        if (dropZone != null && output != null) {
            dropZone.addEventListener("dragenter", ev -> {
                DragEvent de = (DragEvent) ev;
                if (de.getDataTransfer() != null && de.getDataTransfer().getTypes().contains("Files")) {
                    dropZone.getClassList().add("drag-over");
                    ev.preventDefault();
                }
            });
            dropZone.addEventListener("dragover", ev -> {
                DragEvent de = (DragEvent) ev;
                DataTransfer dt = de.getDataTransfer();
                if (dt != null && dt.getTypes().contains("Files")) {
                    dt.setDropEffect("copy");
                    ev.preventDefault();
                }
            });
            dropZone.addEventListener("dragleave", ev -> dropZone.getClassList().remove("drag-over"));
            dropZone.addEventListener("drop", ev -> {
                dropZone.getClassList().remove("drag-over");
                DragEvent de = (DragEvent) ev;
                DataTransfer dt = de.getDataTransfer();
                if (dt == null) return;
                FileList files = dt.getFiles();
                for (int i = 0; i < files.getLength(); i++) {
                    File f = files.item(i);
                    if (f == null) continue;
                    Element row = doc.createElement("div");
                    row.setAttribute("class", "dropped-entry");
                    row.setTextContent(f.getName() + " (" + f.getSize() + " B, " + f.getType() + ")");
                    output.appendChild(row);
                }
                ev.preventDefault();
            });
        }
    }
}
