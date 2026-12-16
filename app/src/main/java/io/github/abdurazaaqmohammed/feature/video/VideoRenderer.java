package io.github.abdurazaaqmohammed.feature.video;

import android.content.ContentResolver;
import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes the edit to a real MP4 file.
 *
 * It trims and joins without re-encoding, which is why it is fast and why it can be trusted: the
 * samples are copied, so the picture the phone shot is the picture that comes out. The price is that
 * every clip must have the same shape as the first one; a set that does not is refused with the
 * reason instead of being silently mangled.
 *
 * Nothing is handed back until it has been reopened and measured: duration, tracks and size are read
 * from the written file, and a file that fails that check is deleted.
 */
public final class VideoRenderer {

    /** Reported on the caller's thread through its own posting; this class never touches views. */
    public interface Listener {
        void onStage(String arabicMessage);
    }

    /** A refusal with the sentence the screen shows as it is. */
    public static final class Refused extends Exception {
        public Refused(String message) {
            super(message);
        }
    }

    /** What was actually written, measured from the file. */
    public static final class Output {
        public final File file;
        public final long durationUs;
        public final long bytes;
        public final int segments;

        Output(File file, long durationUs, long bytes, int segments) {
            this.file = file;
            this.durationUs = durationUs;
            this.bytes = bytes;
            this.segments = segments;
        }
    }

    private static final int BUFFER_FLOOR = 4 << 20;
    private static final long JOIN_GAP_US = 1000L;

    private VideoRenderer() {
    }

    /**
     * Render {@code timeline} from {@code plan} into {@code out}. Blocking: call it off the main thread.
     */
    public static Output render(Context context, EditPlan plan, Timeline.Result timeline, File out,
                                Listener listener) throws IOException, Refused {
        if (plan == null || timeline == null || !timeline.ok()) {
            throw new Refused("ما كاينش خطة صالحة باش نصايبو الفيديو.");
        }
        if (timeline.segments.isEmpty()) {
            throw new Refused("ما كاين حتى مقطع فالفيديو.");
        }
        if (out == null) {
            throw new Refused("ما كاين حتى مكان نحفظ فيه.");
        }

        ContentResolver resolver = context.getContentResolver();
        Shape base = null;
        MediaMuxer muxer = null;
        long offset = 0;
        int written = 0;
        try {
            muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int videoOut = -1;
            int audioOut = -1;
            ByteBuffer buffer = ByteBuffer.allocateDirect(BUFFER_FLOOR);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

            for (int i = 0; i < timeline.segments.size(); i++) {
                Timeline.Segment segment = timeline.segments.get(i);
                EditPlan.Clip clip = plan.clips.get(segment.clipIndex);
                if (listener != null) {
                    listener.onStage("كنقرا المقطع " + (i + 1) + " من " + timeline.segments.size());
                }
                try (ParcelFileDescriptor pfd = resolver.openFileDescriptor(Uri.parse(clip.source), "r")) {
                    if (pfd == null) {
                        throw new Refused("ما قدرناش نقراو «" + clip.name + "».");
                    }
                    FileDescriptor fd = pfd.getFileDescriptor();
                    Shape shape = probe(fd);
                    if (shape.videoTrack < 0) {
                        throw new Refused("«" + clip.name + "» ما فيهش فيديو.");
                    }
                    if (base == null) {
                        base = shape;
                        videoOut = muxer.addTrack(shape.videoFormat);
                        if (shape.audioTrack >= 0) audioOut = muxer.addTrack(shape.audioFormat);
                        muxer.start();
                    } else if (!shape.sameAs(base)) {
                        throw new Refused("«" + clip.name + "» ماشي بنفس شكل «" + plan.clips.get(
                                timeline.segments.get(0).clipIndex).name + "» (الترميز أو الحجم أو الدوران مختلف). "
                                + "اختار مقاطع من نفس الكاميرا أو نفس التطبيق.");
                    }

                    MediaExtractor extractor = new MediaExtractor();
                    try {
                        extractor.setDataSource(fd);
                        extractor.selectTrack(shape.videoTrack);
                        if (shape.audioTrack >= 0) extractor.selectTrack(shape.audioTrack);
                        extractor.seekTo(segment.inUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                        long first = extractor.getSampleTime();
                        if (first < 0) {
                            throw new Refused("ما لقيناش بداية ف«" + clip.name + "».");
                        }
                        int needed = Math.max(BUFFER_FLOOR, shape.maxInputSize);
                        if (buffer.capacity() < needed) {
                            buffer = ByteBuffer.allocateDirect(needed);
                        }
                        while (true) {
                            long t = extractor.getSampleTime();
                            if (t < 0 || t >= segment.outUs) break;
                            int track = extractor.getSampleTrackIndex();
                            if (track != shape.videoTrack && track != shape.audioTrack) {
                                extractor.advance();
                                continue;
                            }
                            buffer.clear();
                            int size = extractor.readSampleData(buffer, 0);
                            if (size > 0) {
                                long pts = offset + (t - first);
                                if (pts >= 0) {
                                    info.set(0, size, pts, extractor.getSampleFlags());
                                    muxer.writeSampleData(track == shape.videoTrack ? videoOut : audioOut, buffer, info);
                                    written++;
                                }
                            }
                            extractor.advance();
                        }
                    } finally {
                        extractor.release();
                    }
                }
                offset += segment.durationUs() + JOIN_GAP_US;
            }
            if (written == 0) {
                throw new Refused("ما تصاوب حتى شي صورة فالفيديو.");
            }
        } finally {
            if (muxer != null) {
                try {
                    muxer.stop();
                } catch (RuntimeException ignored) {
                    // Nothing was written; the check below reports it instead of guessing.
                }
                muxer.release();
            }
        }

        long measured = verify(out, offset);
        return new Output(out, measured, out.length(), timeline.segments.size());
    }

    /** What one source file is, so a mismatch can be refused before anything is written. */
    private static final class Shape {
        int videoTrack = -1;
        int audioTrack = -1;
        MediaFormat videoFormat;
        MediaFormat audioFormat;
        String videoMime;
        int width;
        int height;
        int rotation;
        String audioMime;
        int sampleRate;
        int channels;
        int maxInputSize;

        boolean sameAs(Shape other) {
            if (other == null) return false;
            if (videoMime == null || !videoMime.equals(other.videoMime)) return false;
            if (width != other.width || height != other.height || rotation != other.rotation) return false;
            if ((audioTrack >= 0) != (other.audioTrack >= 0)) return false;
            if (audioTrack >= 0) {
                if (audioMime == null || !audioMime.equals(other.audioMime)) return false;
                if (sampleRate != other.sampleRate || channels != other.channels) return false;
            }
            return true;
        }
    }

    private static Shape probe(FileDescriptor fd) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(fd);
            Shape shape = new Shape();
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                if (mime.startsWith("video/") && shape.videoTrack < 0) {
                    shape.videoTrack = i;
                    shape.videoFormat = format;
                    shape.videoMime = mime;
                    shape.width = format.containsKey(MediaFormat.KEY_WIDTH) ? format.getInteger(MediaFormat.KEY_WIDTH) : 0;
                    shape.height = format.containsKey(MediaFormat.KEY_HEIGHT) ? format.getInteger(MediaFormat.KEY_HEIGHT) : 0;
                    shape.rotation = format.containsKey(MediaFormat.KEY_ROTATION) ? format.getInteger(MediaFormat.KEY_ROTATION) : 0;
                } else if (mime.startsWith("audio/") && shape.audioTrack < 0) {
                    shape.audioTrack = i;
                    shape.audioFormat = format;
                    shape.audioMime = mime;
                    shape.sampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 0;
                    shape.channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 0;
                }
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    shape.maxInputSize = Math.max(shape.maxInputSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE));
                }
            }
            return shape;
        } finally {
            extractor.release();
        }
    }

    /**
     * Read the written file back. Returns its measured length, or refuses: a file that cannot be
     * measured, has no video, or is nowhere near the length that was asked for is deleted.
     */
    private static long verify(File file, long expectedUs) throws IOException, Refused {
        if (file == null || !file.isFile() || file.length() < 2048) {
            if (file != null) {
                if (!file.delete()) file.deleteOnExit();
            }
            throw new Refused("الملف اللي تصايب خاوي، ما كنعطيوهش.");
        }
        long measuredUs = 0;
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(file.getAbsolutePath());
            String duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            String hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO);
            if (duration != null) {
                try {
                    measuredUs = Long.parseLong(duration) * 1000L;
                } catch (NumberFormatException ignored) {
                    measuredUs = 0;
                }
            }
            if (hasVideo == null || !"yes".equals(hasVideo)) {
                if (!file.delete()) file.deleteOnExit();
                throw new Refused("الملف اللي تصايب ما فيهش فيديو، ما كنعطيوهش.");
            }
        } finally {
            retriever.release();
        }
        if (measuredUs <= 0) {
            if (!file.delete()) file.deleteOnExit();
            throw new Refused("ما قدرناش نقراو الملف اللي تصايب، ما كنعطيوهش.");
        }
        long tolerance = Math.max(2_000_000L, expectedUs / 5);
        if (Math.abs(measuredUs - expectedUs) > tolerance) {
            if (!file.delete()) file.deleteOnExit();
            throw new Refused("الملف اللي تصايب مدّتو ماشي هي (" + Timeline.formatUs(measuredUs)
                    + " بدل " + Timeline.formatUs(expectedUs) + ")، ما كنعطيوهش.");
        }
        return measuredUs;
    }
}
