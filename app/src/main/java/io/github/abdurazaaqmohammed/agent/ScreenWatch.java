package io.github.abdurazaaqmohammed.agent;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;

/**
 * The screen as a short recording, not one frame.
 *
 * <p>One consent, then a frame every interval until the cap, written to the cache as JPEG. Each
 * frame is handed back with its index, so the caller can attach the newest one to the turn and say
 * how many times the screen changed. The projection is released by {@link #stop()}, which the chat
 * calls when the turn ends, so nothing keeps recording behind his back.</p>
 */
public final class ScreenWatch {

    public interface Listener {
        /** A new frame, already written to disk. Called on the main thread. */
        void onFrame(File jpeg, int index, int width, int height);

        /** The watch stopped on its own: the cap was reached or the system ended the projection. */
        void onStopped(String reason);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final MediaProjection projection;
    private final VirtualDisplay display;
    private final ImageReader reader;
    private final File dir;
    private final int intervalMs;
    private final int maxFrames;
    private final Listener listener;

    private int index;
    private boolean stopped;
    private String lastSignature = "";

    private ScreenWatch(MediaProjection projection, VirtualDisplay display, ImageReader reader,
                        File dir, int intervalMs, int maxFrames, Listener listener) {
        this.projection = projection;
        this.display = display;
        this.reader = reader;
        this.dir = dir;
        this.intervalMs = intervalMs;
        this.maxFrames = maxFrames;
        this.listener = listener;
    }

    /** Starts watching. Returns null and reports why when the consent or the display is missing. */
    public static ScreenWatch start(Context context, Intent consent, int intervalMs, int maxFrames, Listener listener) {
        if (context == null || consent == null || listener == null) return null;
        MediaProjectionManager manager =
                (MediaProjectionManager) context.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (manager == null) return null;
        final MediaProjection projection;
        try {
            projection = manager.getMediaProjection(Activity.RESULT_OK, consent);
        } catch (Throwable error) {
            return null;
        }
        if (projection == null) return null;

        DisplayMetrics metrics = new DisplayMetrics();
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (wm != null) {
            //noinspection deprecation
            wm.getDefaultDisplay().getRealMetrics(metrics);
        }
        int width = metrics.widthPixels > 0 ? metrics.widthPixels : 720;
        int height = metrics.heightPixels > 0 ? metrics.heightPixels : 1600;

        ImageReader reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3);
        VirtualDisplay display = projection.createVirtualDisplay("studio-watch",
                width, height, metrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(), null, MAIN);

        File dir = new File(context.getCacheDir(), "watch");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();

        ScreenWatch watch = new ScreenWatch(projection, display, reader, dir,
                Math.max(400, intervalMs), Math.max(1, maxFrames), listener);
        watch.tick();
        return watch;
    }

    private void tick() {
        if (stopped) return;
        if (index >= maxFrames) {
            stop();
            listener.onStopped("cap");
            return;
        }
        MAIN.postDelayed(() -> {
            if (stopped) return;
            captureOne();
            tick();
        }, index == 0 ? 250 : intervalMs);
    }

    private void captureOne() {
        Image image = null;
        try {
            image = reader.acquireLatestImage();
            if (image == null) return;
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int width = image.getWidth();
            int height = image.getHeight();
            int rowPadding = rowStride - pixelStride * width;
            Bitmap bitmap = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888);
            bitmap.copyPixelsFromBuffer(buffer);
            Bitmap cropped = Bitmap.createBitmap(bitmap, 0, 0, width, height);
            if (bitmap != cropped) bitmap.recycle();

            // A cheap signature: same size and same few sampled pixels means the screen is still.
            String signature = signature(cropped);
            boolean changed = !signature.equals(lastSignature);
            lastSignature = signature;

            File out = new File(dir, "watch-" + index + ".jpg");
            try (FileOutputStream stream = new FileOutputStream(out)) {
                cropped.compress(Bitmap.CompressFormat.JPEG, 62, stream);
            }
            int w = cropped.getWidth();
            int h = cropped.getHeight();
            cropped.recycle();
            index++;
            if (changed || index == 1) listener.onFrame(out, index, w, h);
        } catch (Throwable ignored) {
            // A frame the system refuses is not worth ending the watch for.
        } finally {
            if (image != null) {
                try { image.close(); } catch (Throwable ignored) { }
            }
        }
    }

    private static String signature(Bitmap bitmap) {
        StringBuilder sb = new StringBuilder();
        sb.append(bitmap.getWidth()).append('x').append(bitmap.getHeight());
        int stepX = Math.max(1, bitmap.getWidth() / 9);
        int stepY = Math.max(1, bitmap.getHeight() / 16);
        for (int y = 0; y < bitmap.getHeight(); y += stepY) {
            for (int x = 0; x < bitmap.getWidth(); x += stepX) {
                sb.append(Integer.toHexString(bitmap.getPixel(x, y) & 0x00FFFFFF));
            }
        }
        return sb.toString();
    }

    /** Frames written so far, newest last. */
    public int frames() {
        return index;
    }

    public void stop() {
        if (stopped) return;
        stopped = true;
        try { if (display != null) display.release(); } catch (Throwable ignored) { }
        try { if (reader != null) reader.close(); } catch (Throwable ignored) { }
        try { if (projection != null) projection.stop(); } catch (Throwable ignored) { }
    }
}
