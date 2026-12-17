package io.github.abdurazaaqmohammed.agent;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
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
 * One frame of the screen, for the assistant to look at.
 *
 * <p>The system asks the user once per capture session; the answer comes back as an Intent that is
 * only valid for that session, so nothing is stored. The frame is written as a PNG in the app's cache
 * and handed to the chat as an ordinary image attachment, which is the path that already sends
 * images to a vision model.</p>
 */
public final class AssistantScreenCapture {

    public interface Callback {
        void onCaptured(File png);

        void onFailed(String reason);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private AssistantScreenCapture() {
    }

    /** The consent dialog the system shows; its result is the only way to start a capture. */
    public static Intent consentIntent(Context context) {
        MediaProjectionManager manager =
                (MediaProjectionManager) context.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        return manager == null ? null : manager.createScreenCaptureIntent();
    }

    /** Captures one frame after a granted consent result, then stops the projection. */
    public static void capture(Context context, Intent consent, Callback callback) {
        if (consent == null) {
            callback.onFailed("no screen capture permission");
            return;
        }
        MediaProjectionManager manager =
                (MediaProjectionManager) context.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (manager == null) {
            callback.onFailed("this device has no screen capture service");
            return;
        }
        final MediaProjection projection;
        try {
            projection = manager.getMediaProjection(Activity.RESULT_OK, consent);
        } catch (Throwable error) {
            callback.onFailed("permission was not granted: " + error.getMessage());
            return;
        }
        if (projection == null) {
            callback.onFailed("the system refused the capture");
            return;
        }

        DisplayMetrics metrics = new DisplayMetrics();
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (wm != null) {
            //noinspection deprecation
            wm.getDefaultDisplay().getRealMetrics(metrics);
        }
        int width = metrics.widthPixels > 0 ? metrics.widthPixels : 720;
        int height = metrics.heightPixels > 0 ? metrics.heightPixels : 1600;
        final int captureWidth = width;
        final int captureHeight = height;

        final ImageReader reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
        final VirtualDisplay display = projection.createVirtualDisplay("studio-assistant",
                width, height, metrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(), null, MAIN);
        final boolean[] done = {false};

        Runnable finish = () -> {
            try {
                display.release();
            } catch (Throwable ignored) {
            }
            try {
                projection.stop();
            } catch (Throwable ignored) {
            }
            try {
                reader.close();
            } catch (Throwable ignored) {
            }
        };

        Runnable timeout = () -> {
            if (done[0]) return;
            done[0] = true;
            finish.run();
            callback.onFailed("the screen produced no frame");
        };
        MAIN.postDelayed(timeout, 6000);

        reader.setOnImageAvailableListener(source -> {
            if (done[0]) return;
            Bitmap shot = null;
            try (Image image = source.acquireLatestImage()) {
                if (image == null) return;
                done[0] = true;
                shot = toBitmap(image);
            } catch (Throwable error) {
                done[0] = true;
                finish.run();
                callback.onFailed("could not read the frame: " + error.getMessage());
                return;
            }
            finish.run();
            File png = null;
            try {
                File dir = new File(context.getCacheDir(), "screens");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                png = new File(dir, "screen_" + System.currentTimeMillis() + ".png");
                try (FileOutputStream out = new FileOutputStream(png)) {
                    shot.compress(Bitmap.CompressFormat.PNG, 90, out);
                }
            } catch (Throwable error) {
                callback.onFailed("could not save the frame: " + error.getMessage());
                return;
            } finally {
                shot.recycle();
            }
            File ready = png;
            MAIN.post(() -> callback.onCaptured(ready));
        }, MAIN);
    }

    /** RGBA_8888 with row padding stripped, so the image is the screen and not a skewed slice. */
    private static Bitmap toBitmap(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer pixels = plane.getBuffer();
        int width = image.getWidth();
        int height = image.getHeight();
        int pixelStride = plane.getPixelStride();
        int rowStride = plane.getRowStride();
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int offset = y * rowStride + x * pixelStride;
                row[x] = Color.argb(255, pixels.get(offset) & 255,
                        pixels.get(offset + 1) & 255, pixels.get(offset + 2) & 255);
            }
            bitmap.setPixels(row, 0, width, 0, y, width, 1);
        }
        return bitmap;
    }
}
