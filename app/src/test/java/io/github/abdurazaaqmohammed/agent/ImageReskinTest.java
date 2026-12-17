package io.github.abdurazaaqmohammed.agent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.graphics.Bitmap;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The one thing an image replacement must never do is change the box: the density folder and the
 * pixel size are what the rest of the app assumes, so the new picture has to land in exactly it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ImageReskinTest {

    @Test
    public void theNewPictureIsScaledAndCroppedToTheOldPixelSize() {
        Bitmap wide = Bitmap.createBitmap(400, 100, Bitmap.Config.ARGB_8888);
        Bitmap fitted = ImageReskinActivity.fit(wide, 48, 48);
        assertNotNull(fitted);
        assertEquals("width is the resource width", 48, fitted.getWidth());
        assertEquals("height is the resource height", 48, fitted.getHeight());

        Bitmap tall = Bitmap.createBitmap(64, 256, Bitmap.Config.ARGB_8888);
        Bitmap icon = ImageReskinActivity.fit(tall, 192, 192);
        assertEquals(192, icon.getWidth());
        assertEquals(192, icon.getHeight());

        Bitmap exact = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        Bitmap same = ImageReskinActivity.fit(exact, 96, 96);
        assertEquals(96, same.getWidth());
        assertEquals(96, same.getHeight());
    }
}
