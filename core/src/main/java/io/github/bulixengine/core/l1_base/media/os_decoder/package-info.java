/**
 * OS のデコーダ（Windows の Media Foundation・Linux の GStreamer）で復号し、時計に合わせてコマと音を出す。
 *
 * <p><b>入口</b>: {@link OsDecoders}・{@link OsVideoSource}・{@link DemuxFeed}。<b>次に読む</b>: {@code l1_base.media.video_frames}。</p>
 */
package io.github.bulixengine.core.l1_base.media.os_decoder;
