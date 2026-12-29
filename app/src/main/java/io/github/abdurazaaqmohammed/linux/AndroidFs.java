package io.github.abdurazaaqmohammed.linux;

import android.system.Os;
import android.system.OsConstants;

/** Android implementation of the filesystem primitives, through android.system.Os. */
public class AndroidFs implements Fs {

    @Override
    public void symlink(String target, String linkPath) throws Exception {
        Os.symlink(target, linkPath);
    }

    @Override
    public void link(String existingPath, String newPath) throws Exception {
        Os.link(existingPath, newPath);
    }

    @Override
    public void chmod(String path, int mode) throws Exception {
        Os.chmod(path, mode);
    }

    @Override
    public void setMtime(String path, long millis) throws Exception {
        // android.system.Os has no utimes on every API level: mtimes are not needed.
    }

    public static int S_IFMT() {
        return OsConstants.S_IFMT;
    }
}
