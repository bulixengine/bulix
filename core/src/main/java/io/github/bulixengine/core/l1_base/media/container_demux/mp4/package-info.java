/**
 * MP4（ISO BMFF）の分離器。見出しを読んでから、断片と標本の表をたどる。
 *
 * <p><b>入口</b>: {@link Mp4Demuxer}・{@link Mp4Header}。<b>次に読む</b>: {@code l1_base.media.container_demux.track_and_packet}。</p>
 */
package io.github.bulixengine.core.l1_base.media.container_demux.mp4;
