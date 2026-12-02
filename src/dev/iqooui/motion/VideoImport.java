package dev.iqooui.motion;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Copies one encoded video track into a silent MP4 without decoding any frames. */
final class VideoImport {
    private static final int MAX_SIDE = 1920;
    private static final long MIN_DURATION_US = 200_000, MAX_DURATION_US = 15_000_000;
    private static final String LIMITS = "MP4 须为 0.2–15 秒，长边不超过 1920 像素";

    private VideoImport() { }

    /** Writes to a disposable output file; the caller syncs and publishes it on success. */
    static void remux(File source, File output) throws IOException {
        long sourceSize = source.length();
        if (sourceSize <= 0 || sourceSize > Media.MAX_BYTES)
            throw new IOException("MP4 不能为空或大于 16 MiB");
        checkContainerDuration(source);
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(source.getAbsolutePath());
            for (int track = 0; track < extractor.getTrackCount(); track++) {
                MediaFormat format = extractor.getTrackFormat(track);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (!MediaFormat.MIMETYPE_VIDEO_AVC.equals(mime)
                        && !MediaFormat.MIMETYPE_VIDEO_HEVC.equals(mime)) continue;
                long durationUs = checkLimits(format);
                int rotation = format.containsKey(MediaFormat.KEY_ROTATION)
                        ? format.getInteger(MediaFormat.KEY_ROTATION) : 0;
                if (rotation != 0 && rotation != 90 && rotation != 180 && rotation != 270)
                    throw new IOException("不支持此 MP4 旋转角度");
                extractor.selectTrack(track);
                int audioTrack = selectAudio(extractor);
                writeVideo(extractor, format, rotation, durationUs, audioTrack, output);
                if (output.length() <= 0 || output.length() > Media.MAX_BYTES)
                    throw new IOException("静音 MP4 不能为空或大于 16 MiB");
                return;
            }
            throw new IOException("MP4 须包含 AVC (H.264) 或 HEVC (H.265) 视频");
        } finally {
            extractor.release();
        }
    }

    private static void checkContainerDuration(File source) throws IOException {
        MediaMetadataRetriever metadata = new MediaMetadataRetriever();
        try {
            metadata.setDataSource(source.getAbsolutePath());
            // Retain the previous input duration limit even if a discarded track runs longer.
            long durationMs = Long.parseLong(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if (durationMs < MIN_DURATION_US / 1000 || durationMs > MAX_DURATION_US / 1000)
                throw new IOException(LIMITS);
        } catch (NumberFormatException e) {
            throw new IOException(LIMITS, e);
        } finally {
            metadata.release();
        }
    }

    private static long checkLimits(MediaFormat format) throws IOException {
        if (!format.containsKey(MediaFormat.KEY_WIDTH) || !format.containsKey(MediaFormat.KEY_HEIGHT)
                || !format.containsKey(MediaFormat.KEY_DURATION)) throw new IOException(LIMITS);
        int width = format.getInteger(MediaFormat.KEY_WIDTH);
        int height = format.getInteger(MediaFormat.KEY_HEIGHT);
        long duration = format.getLong(MediaFormat.KEY_DURATION);
        if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE
                || duration < MIN_DURATION_US || duration > MAX_DURATION_US) throw new IOException(LIMITS);
        return duration;
    }

    /** Keeps the first audio track the platform muxer accepts; anything else stays silent. */
    private static int selectAudio(MediaExtractor extractor) {
        for (int track = 0; track < extractor.getTrackCount(); track++) {
            String mime;
            try { mime = extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME); }
            catch (RuntimeException e) { continue; }
            if (mime == null || !mime.startsWith("audio/")) continue;
            extractor.selectTrack(track);
            return track;
        }
        return -1;
    }

    private static void writeVideo(MediaExtractor extractor, MediaFormat format, int rotation,
            long durationUs, int audioTrack, File output) throws IOException {
        MediaMuxer muxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try {
            int track = muxer.addTrack(format);
            int audioOut = -1;
            if (audioTrack >= 0) {
                MediaFormat audioFormat = extractor.getTrackFormat(audioTrack);
                try { audioOut = muxer.addTrack(audioFormat); }
                catch (RuntimeException unsupported) {
                    // Codec the muxer cannot write: keep the video and play silently.
                    audioOut = -1;
                    extractor.unselectTrack(audioTrack);
                }
            }
            muxer.setOrientationHint(rotation);
            muxer.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            ByteBuffer sample = ByteBuffer.allocateDirect(64 * 1024);
            long minTimeUs = Long.MAX_VALUE, maxTimeUs = -1, payloadBytes = 0;
            boolean sync = false;
            while (extractor.getSampleTrackIndex() >= 0) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("已取消");
                final int trackIndex = extractor.getSampleTrackIndex();
                final boolean audio = audioOut >= 0 && trackIndex == audioTrack;
                long size = extractor.getSampleSize();
                long timeUs = extractor.getSampleTime();
                if (size <= 0 || size > Media.MAX_BYTES - payloadBytes) {
                    if (audio) { extractor.advance(); continue; }
                    throw new IOException("MP4 样本为空或视频数据大于 16 MiB");
                }
                if (audio) {
                    // Audio priming timestamps can be negative; drop only those samples.
                    if (timeUs < 0) { extractor.advance(); continue; }
                } else {
                    if (timeUs < 0 || timeUs > Long.MAX_VALUE - MAX_DURATION_US)
                        throw new IOException("MP4 时间戳无效");
                    minTimeUs = Math.min(minTimeUs, timeUs);
                    maxTimeUs = Math.max(maxTimeUs, timeUs);
                    if (maxTimeUs - minTimeUs >= durationUs) throw new IOException("MP4 时间戳超出视频时长");
                }
                int flags = extractor.getSampleFlags();
                boolean key = (flags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0;
                if (!audio && (flags & ~MediaExtractor.SAMPLE_FLAG_SYNC) != 0)
                    throw new IOException("不支持加密或不完整的 MP4 样本");
                if (size > sample.capacity()) sample = ByteBuffer.allocateDirect(
                        Math.max((int) size, sample.capacity() * 2));
                sample.clear();
                int n = extractor.readSampleData(sample, 0);
                if (n != size) throw new IOException("无法读取 MP4 样本");
                if (audio) {
                    info.set(0, n, timeUs, 0);
                    muxer.writeSampleData(audioOut, sample, info);
                } else {
                    sync |= key;
                    info.set(0, n, timeUs, key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                    muxer.writeSampleData(track, sample, info);
                    payloadBytes += n;
                }
                extractor.advance();
            }
            if (!sync) throw new IOException("MP4 没有可播放的关键帧");
            sample.clear();
            info.set(0, 0, minTimeUs + durationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            muxer.writeSampleData(track, sample, info);
            muxer.stop();
        } finally {
            muxer.release();
        }
    }}
