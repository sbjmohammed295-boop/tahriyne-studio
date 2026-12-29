package io.github.abdurazaaqmohammed.linux;

/** Filesystem primitives that Java cannot do on Android (symlink, hardlink, chmod) but the tests can. */
public interface Fs {

    void symlink(String target, String linkPath) throws Exception;

    void link(String existingPath, String newPath) throws Exception;

    void chmod(String path, int mode) throws Exception;

    void setMtime(String path, long millis) throws Exception;
}
