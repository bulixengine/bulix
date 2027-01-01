package io.github.bulixengine.core.l1_base.media.container_demux;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * ffmpeg が書いた包みの一覧（{@code ffmpeg -i X -map 0 -c copy -f framemd5}）を読む。分離器の正しさは、独立に作られた ffmpeg の分離器が
 * 同じファイルから出す包み（トラックごとの復号の時刻・表示の時刻・大きさ・中身の MD5）と比べて確かめる（計画書 §5 運用ルール 6）。
 * 見本と一覧は {@code core/src/test/resources/media/}（{@code scripts/file-generation/make-demux-fixtures.sh} が作る。dev だけ）。
 */
public record FrameMd5(Map<Integer, Long> timebaseDen, Map<Integer, String> extradataMd5, Map<Integer, List<Packet>> packets) {

    public record Packet(long dts, long pts, long duration, int size, String md5) {}

    public static FrameMd5 load(String resource) throws IOException {
        Map<Integer, Long> tb = new TreeMap<>();
        Map<Integer, String> extra = new TreeMap<>();
        Map<Integer, List<Packet>> packets = new TreeMap<>();
        for (String line : new String(bytes(resource), StandardCharsets.UTF_8).split("\n")) {
            line = line.trim();
            if (line.startsWith("#tb ")) {
                String[] kv = line.substring(4).split(":");
                String[] frac = kv[1].trim().split("/");
                if (!frac[0].equals("1")) throw new IllegalStateException("時刻の単位が 1/N でない: " + line);
                tb.put(Integer.parseInt(kv[0].trim()), Long.parseLong(frac[1]));
            } else if (line.startsWith("#extradata ")) {
                String[] f = line.substring(11).split(",");
                extra.put(Integer.parseInt(f[0].trim()), f[2].trim());
            } else if (!line.isEmpty() && !line.startsWith("#")) {
                String[] f = line.split(",");
                int stream = Integer.parseInt(f[0].trim());
                packets.computeIfAbsent(stream, k -> new ArrayList<>()).add(new Packet(Long.parseLong(f[1].trim()), Long.parseLong(f[2].trim()),
                        Long.parseLong(f[3].trim()), Integer.parseInt(f[4].trim()), f[5].trim()));
            }
        }
        return new FrameMd5(tb, extra, packets);
    }

    public static byte[] bytes(String resource) throws IOException {
        try (InputStream in = FrameMd5.class.getResourceAsStream("/media/" + resource)) {
            if (in == null) throw new IOException("資源が無い: " + resource);
            return in.readAllBytes();
        }
    }

    public static byte[] bytesUnchecked(String resource) {
        try {
            return bytes(resource);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    public static String md5(byte[] data, int off, int len) {
        try {
            MessageDigest d = MessageDigest.getInstance("MD5");
            d.update(data, off, len);
            return HexFormat.of().formatHex(d.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
