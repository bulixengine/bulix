package io.github.bulixengine.core.l1_base.raster.awt_decoder;

import io.github.bulixengine.core.l1_base.raster.image_decoding.DecodedBitmap;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.ComponentColorModel;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** JDK の ImageIO による {@link ImageDecoder}（L1）。AWT への依存はこのクラスに閉じる。 */
public final class AwtImageDecoder implements ImageDecoder {

    @Override
    public DecodedBitmap decode(byte[] bytes) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (in == null) return null;
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) return null;
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                // ヘッダの寸法だけを読んで、画素を確保する前に断る（ImageIO.read は先に全部を復号する）
                if (!headerFits(reader)) return null;
                BufferedImage img = reader.read(0);
                int w = img.getWidth(), h = img.getHeight();
                return new DecodedBitmap(w, h, argb(img));
            } finally {
                reader.dispose();
            }
        }
    }

    /**
     * 画像の画素（ARGB）。白黒の画像は標本の値をそのまま明るさにする: {@code getRGB} は JDK の白黒の色空間を線形とみなして sRGB へ変換するので、
     * 8・16 bit の白黒の PNG・JPEG が明るくなった（61 が 134。BX-402）。色のプロファイルの付いた画像は、その色空間から変換する。
     */
    static int[] argb(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        ColorModel model = img.getColorModel();
        if (!(model instanceof ComponentColorModel) || model.isAlphaPremultiplied() || model.getColorSpace() != ColorSpace.getInstance(ColorSpace.CS_GRAY)) {
            return img.getRGB(0, 0, w, h, null, 0, w);
        }
        WritableRaster samples = img.getRaster();
        int bands = samples.getNumBands(), extraBits = model.getComponentSize(0) - 8;
        int[] out = new int[w * h], row = new int[w * bands];
        for (int y = 0, at = 0; y < h; y++) {
            samples.getPixels(0, y, w, 1, row);
            for (int x = 0; x < row.length; x += bands) {
                int alpha = bands > 1 ? row[x + 1] >> extraBits : 255;
                out[at++] = alpha << 24 | (row[x] >> extraBits) * 0x010101;
            }
        }
        return out;
    }

    /** 1 枚目の寸法が {@link Pixmap#fits} の内か。ヘッダが読めない（壊れた・寸法が負や桁あふれ）なら false。 */
    private static boolean headerFits(ImageReader reader) {
        try {
            return Pixmap.fits(reader.getWidth(0), reader.getHeight(0));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    @Override
    public GifStream decodeGif(byte[] bytes, int maxFrames, long maxTotalPixels) {
        ImageReader reader = null;
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("gif");
            if (!readers.hasNext()) return null;
            reader = readers.next();
            reader.setInput(in, false, false);
            int count = reader.getNumImages(true);
            if (count <= 0 || count > maxFrames) return null;

            int[] screen = logicalScreen(reader);
            int w = screen[0], h = screen[1];
            // 論理画面の記載が無いときは先頭フレームの大きさに合わせる
            if (w <= 0 || h <= 0) {
                w = reader.getWidth(0);
                h = reader.getHeight(0);
            }
            if (!Pixmap.fits(w, h) || (long) w * h * count > maxTotalPixels) return null;
            // フレームの寸法もヘッダだけで確かめる（論理画面より大きいと名乗るフレームで確保が膨らまないように）
            long framePixels = 0;
            for (int i = 0; i < count; i++) {
                int fw = reader.getWidth(i), fh = reader.getHeight(i);
                if (!Pixmap.fits(fw, fh)) return null;
                framePixels += (long) fw * fh;
            }
            if (framePixels > maxTotalPixels) return null;

            List<GifFrame> frames = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                BufferedImage img = reader.read(i);
                int[] meta = frameMeta(reader.getImageMetadata(i)); // left, top, delayMs, disposal
                int fw = img.getWidth(), fh = img.getHeight();
                frames.add(new GifFrame(meta[0], meta[1], fw, fh, argb(img), meta[2], meta[3]));
            }
            return new GifStream(w, h, frames);
        } catch (IOException | RuntimeException e) {
            return null;
        } finally {
            if (reader != null) reader.dispose();
        }
    }

    private static int[] logicalScreen(ImageReader reader) throws IOException {
        IIOMetadata sm = reader.getStreamMetadata();
        if (sm == null) return new int[]{0, 0};
        Node root = sm.getAsTree("javax_imageio_gif_stream_1.0");
        Node lsd = child(root, "LogicalScreenDescriptor");
        if (lsd == null) return new int[]{0, 0};
        return new int[]{intAttr(lsd, "logicalScreenWidth", 0), intAttr(lsd, "logicalScreenHeight", 0)};
    }

    private static int[] frameMeta(IIOMetadata md) {
        Node root = md.getAsTree("javax_imageio_gif_image_1.0");
        Node desc = child(root, "ImageDescriptor");
        Node gce = child(root, "GraphicControlExtension");
        int left = desc == null ? 0 : intAttr(desc, "imageLeftPosition", 0);
        int top = desc == null ? 0 : intAttr(desc, "imageTopPosition", 0);
        int delay = gce == null ? 0 : intAttr(gce, "delayTime", 0) * 10;
        int disposal = 0;
        if (gce != null) {
            Node d = gce.getAttributes().getNamedItem("disposalMethod");
            String s = d == null ? "none" : d.getNodeValue();
            disposal = switch (s) {
                case "restoreToBackgroundColor" -> 2;
                case "restoreToPrevious" -> 3;
                default -> 0;
            };
        }
        return new int[]{left, top, delay, disposal};
    }

    private static Node child(Node root, String name) {
        if (root instanceof IIOMetadataNode n) {
            for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) {
                if (name.equals(c.getNodeName())) return c;
            }
        }
        return null;
    }

    private static int intAttr(Node n, String name, int fallback) {
        Node a = n.getAttributes().getNamedItem(name);
        if (a == null) return fallback;
        try {
            return Integer.parseInt(a.getNodeValue());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
