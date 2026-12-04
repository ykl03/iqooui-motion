package dev.iqooui.motion;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import android.view.Surface;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class HardwareLoop {
    private static final String TAG = "AboutMotion";
    private static final long POLL_US = 10_000;
    private static final long STALL_NS = TimeUnit.SECONDS.toNanos(5);

    interface Listener {
        void onSize(int w, int h);
        void onFrame();
        default void onSubmitted(long ptsUs) { }
        void onError(Exception e);
        default void onEnd(long lastFrameNs) { }
        default void onLoop() { }
    }

    private HardwareLoop() {}

    static void play(Context context, Uri slot, Surface surface, AtomicBoolean stop, Listener listener) {
        play(context, slot, surface, stop, true, listener);
    }

    /** Blocks until stopped, failed, or a single pass completes. Callbacks run on this worker. */
    static void play(Context context, Uri slot, Surface surface, AtomicBoolean stop,
                     boolean loop, Listener listener) {
        play(context, slot, surface, stop, loop, -1, listener);
    }

    static void play(Context context, Uri slot, Surface surface, AtomicBoolean stop,
                     boolean loop, long resumeUs, Listener listener) {
        AboutHook.log("HW play entry stop=" + stop.get() + " surface=" + (surface != null && surface.isValid()) + " uri=" + slot);
        if (stopped(stop)) return;
        long startNs = System.nanoTime();
        MediaExtractor extractor = null;
        MediaCodec codec = null;
        Exception failure = null;
        try {
            requireSurface(surface);
            if (Build.VERSION.SDK_INT < 29) {
                throw new UnsupportedOperationException("Hardware-only decoding requires Android 10 or later");
            }
            Log.i(TAG, "HardwareLoop start; surface=" + surface.isValid() + " uri=" + slot);
            extractor = new MediaExtractor();
            extractor.setDataSource(context, slot, null);
            AboutHook.log("HW source opened tracks=" + extractor.getTrackCount());
            Log.i(TAG, "HardwareLoop source opened; tracks=" + extractor.getTrackCount());
            int track = -1;
            MediaFormat format = null;
            String mime = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String type = candidate.getString(MediaFormat.KEY_MIME);
                if (type != null && type.startsWith("video/")) {
                    track = i;
                    format = candidate;
                    mime = type;
                    break;
                }
            }
            if (track < 0) throw new IOException("No video track in slot");
            extractor.selectTrack(track);
            long originUs = Math.max(0, extractor.getSampleTime());
            if (resumeUs > originUs) extractor.seekTo(resumeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            String decoder = chooseDecoder(format, mime);
            Log.i(TAG, "HardwareLoop chose=" + decoder + " mime=" + mime);
            if (stopped(stop)) return;
            Log.i(TAG, "HardwareLoop selected codec " + decoder + " for " + mime);
            AboutHook.log("HW decoder chosen=" + decoder + " mime=" + mime);
            codec = MediaCodec.createByCodecName(decoder);
            codec.configure(format, surface, null, 0);
            codec.start();
            AboutHook.log("HW codec started");
            Log.i(TAG, "HardwareLoop codec started");
            decode(extractor, codec, format, surface, stop, loop, originUs, resumeUs, listener, startNs, slot.getLastPathSegment());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            failure = e;
            AboutHook.log("HW failure: " + e);
        } finally {
            try {
                // release() also shuts down a started codec and works after a failed configure/start.
                if (codec != null) codec.release();
            } catch (RuntimeException e) {
                Log.w(TAG, "HardwareLoop codec release failed", e);
            } finally {
                if (extractor != null) {
                    try {
                        extractor.release();
                    } catch (RuntimeException e) {
                        Log.w(TAG, "HardwareLoop extractor release failed", e);
                    }
                }
            }
            // The Surface belongs to the caller.
        }
        if (failure != null && !stopped(stop)) listener.onError(failure);
    }

    @android.annotation.TargetApi(29)
    private static String chooseDecoder(MediaFormat format, String mime) throws IOException {
        for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (info.isEncoder() || !info.isHardwareAccelerated() || info.isSoftwareOnly()) continue;
            try {
                if (info.getCapabilitiesForType(mime).isFormatSupported(format)) return info.getName();
            } catch (IllegalArgumentException ignored) {
                // This codec does not advertise the track's MIME type or format.
            }
        }
        throw new IOException("No compatible hardware decoder for " + mime);
    }

    private static void decode(MediaExtractor extractor, MediaCodec codec, MediaFormat input,
                               Surface surface, AtomicBoolean stop, boolean loop, long originUs,
                               long resumeUs, Listener listener, long setupNs, String slot)
            throws IOException, InterruptedException {
        MediaCodec.BufferInfo output = new MediaCodec.BufferInfo();
        int rotation = input.getInteger(MediaFormat.KEY_ROTATION, 0);
        int frameRate = input.getInteger(MediaFormat.KEY_FRAME_RATE, 0);
        long frameUs = frameRate > 0 ? Math.max(1, 1_000_000L / frameRate) : 33_333;
        long durationUs = input.containsKey(MediaFormat.KEY_DURATION)
                ? input.getLong(MediaFormat.KEY_DURATION) : 0;
        int width = 0, height = 0;
        MediaFormat display = input;
        boolean inputEos = false;
        boolean rendered = false, everRendered = false;
        long firstPtsUs = 0, lastPtsUs = 0, startNs = 0, lastDeltaUs = frameUs;
        long lastFrameNs = 0;
        long progressNs = System.nanoTime();
        while (!stopped(stop)) {
            requireSurface(surface);
            boolean fed = false;
            if (!inputEos) {
                int index = codec.dequeueInputBuffer(0);
                if (index >= 0) {
                    inputEos = queueSample(extractor, codec, index);
                    fed = true;
                }
            }

            int index = codec.dequeueOutputBuffer(output, fed ? 0 : POLL_US);
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                display = codec.getOutputFormat();
            } else if (index >= 0) {
                boolean eos = (output.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                boolean frame = output.size > 0 && (output.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0;
                if (frame && (resumeUs < 0 || output.presentationTimeUs >= resumeUs)) {
                    int w = display.getInteger(MediaFormat.KEY_WIDTH, 0);
                    int h = display.getInteger(MediaFormat.KEY_HEIGHT, 0);
                    if (display.containsKey("crop-left") && display.containsKey("crop-right")) {
                        w = display.getInteger("crop-right") - display.getInteger("crop-left") + 1;
                    }
                    if (display.containsKey("crop-top") && display.containsKey("crop-bottom")) {
                        h = display.getInteger("crop-bottom") - display.getInteger("crop-top") + 1;
                    }
                    if (rotation == 90 || rotation == 270) {
                        int swap = w;
                        w = h;
                        h = swap;
                    }
                    if (w > 0 && h > 0 && (w != width || h != height) && !stopped(stop)) {
                        width = w;
                        height = h;
                        listener.onSize(w, h);
                    }
                    long ptsUs = output.presentationTimeUs;
                    if (!rendered) {
                        firstPtsUs = ptsUs;
                        startNs = System.nanoTime();
                    } else if (ptsUs > lastPtsUs) {
                        lastDeltaUs = ptsUs - lastPtsUs;
                    }
                    long targetNs = deadline(startNs, Math.max(0, ptsUs - firstPtsUs));
                    if (!waitUntil(targetNs, surface, stop) || stopped(stop)) {
                        codec.releaseOutputBuffer(index, false);
                        return;
                    }
                    // Keep Surface timestamps on the monotonic clock across loops.
                    lastFrameNs = System.nanoTime();
                    codec.releaseOutputBuffer(index, lastFrameNs);
                    if (!rendered) AboutHook.log("HW first frame queued to surface");
                    if (!everRendered) {
                        everRendered = true;
                        Log.i(TAG, "Video first output slot=" + slot + " ptsUs=" + ptsUs
                                + " elapsedMs=" + TimeUnit.NANOSECONDS.toMillis(lastFrameNs - setupNs));
                    }
                    if (stopped(stop)) return;
                    lastPtsUs = ptsUs;
                    rendered = true;
                    listener.onSubmitted(ptsUs);
                    listener.onFrame(); // Submitted to the Surface, not a compositor acknowledgment.
                } else {
                    codec.releaseOutputBuffer(index, false);
                }
                if (eos && !stopped(stop)) {
                    if (!rendered && resumeUs <= originUs) throw new IOException("Video yielded no frames");
                    // Leave the final frame visible for its share of the video timeline.
                    long elapsedUs = Math.max(0, lastPtsUs - firstPtsUs);
                    long remainingDurationUs = durationUs - Math.max(0, firstPtsUs - originUs);
                    long endUs = remainingDurationUs > elapsedUs ? remainingDurationUs : elapsedUs + lastDeltaUs;
                    if (rendered && !waitUntil(deadline(startNs, endUs), surface, stop)) return;
                    if (!loop) {
                        if (!stopped(stop)) listener.onEnd(lastFrameNs);
                        return;
                    }
                    listener.onLoop();
                    extractor.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                    codec.flush(); // Synchronous mode: no start() needed after flush.
                    inputEos = false;
                    rendered = false;
                    resumeUs = -1;
                    lastDeltaUs = frameUs;
                }
            }
            long now = System.nanoTime();
            if (fed || index != MediaCodec.INFO_TRY_AGAIN_LATER) {
                progressNs = now;
            } else if (now - progressNs >= STALL_NS) {
                throw new IOException("Hardware decoder stopped making progress");
            }
        }
    }

    private static boolean queueSample(MediaExtractor extractor, MediaCodec codec, int index)
            throws IOException {
        ByteBuffer buffer = codec.getInputBuffer(index);
        if (buffer == null) throw new IOException("Hardware decoder has no input buffer");
        buffer.clear();
        long sampleSize = extractor.getSampleSize();
        if (sampleSize < 0) {
            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            return true;
        }
        if (sampleSize > buffer.remaining()) throw new IOException("Video sample exceeds decoder input capacity");
        int sampleFlags = extractor.getSampleFlags();
        if ((sampleFlags & MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0) {
            throw new IOException("Encrypted video is not supported");
        }
        int size = extractor.readSampleData(buffer, 0);
        if (size != sampleSize) throw new IOException("Could not read complete video sample");
        int flags = (sampleFlags & MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0
                ? MediaCodec.BUFFER_FLAG_PARTIAL_FRAME : 0;
        codec.queueInputBuffer(index, 0, size, extractor.getSampleTime(), flags);
        extractor.advance();
        return false;
    }

    private static long deadline(long startNs, long elapsedUs) throws IOException {
        // Keep nanoTime subtraction valid even with a corrupt timestamp or duration.
        if (elapsedUs < 0 || elapsedUs >= Long.MAX_VALUE / 1_000L) {
            throw new IOException("Invalid video timeline");
        }
        return startNs + elapsedUs * 1_000L;
    }

    private static boolean waitUntil(long targetNs, Surface surface, AtomicBoolean stop)
            throws IOException, InterruptedException {
        while (!stopped(stop)) {
            requireSurface(surface);
            long leftNs = targetNs - System.nanoTime();
            if (leftNs <= 0) return true;
            TimeUnit.NANOSECONDS.sleep(Math.min(leftNs, POLL_US * 1_000L));
        }
        return false;
    }

    private static boolean stopped(AtomicBoolean stop) {
        return stop.get() || Thread.currentThread().isInterrupted();
    }

    private static void requireSurface(Surface surface) throws IOException {
        if (surface == null || !surface.isValid()) throw new IOException("Playback Surface is unavailable");
    }
}
