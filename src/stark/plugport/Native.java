/*
 * PlugPort - a small serial port library for Java, with plug and unplug detection.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package stark.plugport;

import java.io.File;

final class Native {
    static {
        load("plugport");
    }

    /** Tries java.library.path, then a dll folder near the jar or classes folder. */
    private static void load(String lib) {
        try {
            System.loadLibrary(lib);
            return;
        } catch (UnsatisfiedLinkError first) {
            String file = System.mapLibraryName(lib);
            File dir = home();
            // Next to the jar, then the project folder for dist/ and build/classes/.
            for (int up = 0; dir != null && up < 3; up++, dir = dir.getParentFile()) {
                File f = new File(dir, "dll" + File.separator + file);
                if (f.isFile()) {
                    System.load(f.getAbsolutePath());
                    return;
                }
            }
            // "no plugport in java.library.path" would list the whole PATH, so leave it out.
            String why = String.valueOf(first.getMessage());
            throw new UnsatisfiedLinkError(why.startsWith("no ") ? file + " was not found.\n"
                    + "Keep the dll folder next to the jar, or start Java with -Djava.library.path=dll" : why);
        }
    }

    /** Folder holding the jar, or the classes folder. Null if unknown. */
    private static File home() {
        try {
            File f = new File(Native.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return f.isFile() ? f.getParentFile() : f;
        } catch (Exception e) {
            return null;
        }
    }

    static native String[] list();   // name, description, instance ID, parent ID per port
    static native void watchStart();
    static native void watchWait(int timeoutMs);
    static native long open(String name, int baud, int dataBits, int stopBits, int parity,
            boolean dtr, boolean rts) throws SerialException;
    static native int read(long h, byte[] b, int off, int len, int timeoutMs) throws SerialException;
    static native void write(long h, byte[] b, int off, int len, int timeoutMs) throws SerialException;
    static native int available(long h) throws SerialException;
    static native void setLine(long h, boolean dtr, boolean on) throws SerialException;
    static native void abort(long h);
    static native void free(long h);
}
