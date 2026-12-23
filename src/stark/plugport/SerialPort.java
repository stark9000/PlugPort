/*
 * PlugPort - a small serial port library for Java, with plug and unplug detection.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package stark.plugport;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class SerialPort implements AutoCloseable {
    public static final int PARITY_NONE = 0, PARITY_ODD = 1, PARITY_EVEN = 2;
    public static final int STOP_1 = 1, STOP_2 = 2;

    private static final List<SerialPort> openPorts = new CopyOnWriteArrayList<SerialPort>();

    private final String name;
    private final Object readLock = new Object(), writeLock = new Object();
    private long handle;            // 'this' guards abort and free
    private volatile boolean closed, removed;

    private SerialPort(String name, long handle) {
        this.name = name;
        this.handle = handle;
    }

    public static List<PortInfo> list() {
        String[] raw = Native.list();
        List<PortInfo> out = new ArrayList<PortInfo>();
        for (int i = 0; i + 3 < raw.length; i += 4) {
            out.add(new PortInfo(raw[i], raw[i + 1], raw[i + 2], raw[i + 3]));
        }
        Collections.sort(out, (a, b) -> a.name.length() != b.name.length()
                ? a.name.length() - b.name.length() : a.name.compareTo(b.name));
        return out;
    }

    public static SerialPort open(String name, int baud) throws SerialException {
        return open(name, baud, 8, STOP_1, PARITY_NONE);
    }

    public static SerialPort open(String name, int baud, int dataBits, int stopBits, int parity)
            throws SerialException {
        return open(name, baud, dataBits, stopBits, parity, true, true);
    }

    /**
     * Opens with DTR and RTS set as given. Turning DTR on resets an Uno or Nano.
     * The driver may still pulse the lines briefly while the port opens (Linux always does).
     */
    public static SerialPort open(String name, int baud, int dataBits, int stopBits, int parity,
            boolean dtr, boolean rts) throws SerialException {
        if (name == null || name.isEmpty()) throw new IllegalArgumentException("no port name");
        if (baud <= 0) throw new IllegalArgumentException("baud must be above 0: " + baud);
        if (dataBits < 5 || dataBits > 8) throw new IllegalArgumentException("dataBits must be 5 to 8: " + dataBits);
        if (stopBits != STOP_1 && stopBits != STOP_2)
            throw new IllegalArgumentException("stopBits must be 1 or 2: " + stopBits);
        if (parity < PARITY_NONE || parity > PARITY_EVEN)
            throw new IllegalArgumentException("parity must be PARITY_NONE, PARITY_ODD or PARITY_EVEN: " + parity);
        PortWatcher.start();
        // The native side uses the Windows codes: 0 = one stop bit, 2 = two.
        SerialPort p = new SerialPort(name, Native.open(name, baud, dataBits,
                stopBits == STOP_2 ? 2 : 0, parity, dtr, rts));
        openPorts.add(p);
        return p;
    }

    static void deviceRemoved(String name) {
        for (SerialPort p : openPorts) {
            if (!p.name.equalsIgnoreCase(name)) continue;
            synchronized (p) {
                p.removed = true;
                if (p.handle != 0) Native.abort(p.handle);
            }
        }
    }

    public String getName() { return name; }

    private void check() throws SerialException {
        if (removed) throw new SerialException(name + ": device removed");
        if (closed) throw new SerialException(name + ": port closed");
    }

    /** Returns as soon as some bytes arrive, or 0 on timeout. timeoutMs 0 waits forever. */
    public int read(byte[] b, int off, int len, int timeoutMs) throws SerialException {
        if (off < 0 || len < 0 || len > b.length - off) throw new IndexOutOfBoundsException();
        if (timeoutMs < 0) throw new IllegalArgumentException("timeoutMs < 0");
        if (len == 0) return 0;
        synchronized (readLock) {
            while (true) {
                check();
                int n;
                try {
                    n = Native.read(handle, b, off, len, timeoutMs == 0 ? 1000 : timeoutMs);
                } catch (SerialException e) {
                    check();    // "closed" or "removed" explains more than the error code
                    throw e;
                }
                check();
                if (n > 0 || timeoutMs != 0) return n;
            }
        }
    }

    /** Writes all the bytes or throws. timeoutMs 0 waits forever. */
    public void write(byte[] b, int off, int len, int timeoutMs) throws SerialException {
        if (off < 0 || len < 0 || len > b.length - off) throw new IndexOutOfBoundsException();
        if (timeoutMs < 0) throw new IllegalArgumentException("timeoutMs < 0");
        synchronized (writeLock) {
            check();
            try {
                Native.write(handle, b, off, len, timeoutMs);
            } catch (SerialException e) {
                check();
                throw e;
            }
            check();
        }
    }

    /** Bytes that can be read without waiting. */
    public synchronized int available() throws SerialException {
        check();
        return Native.available(handle);
    }

    public synchronized void setDTR(boolean on) throws SerialException {
        check();
        Native.setLine(handle, true, on);
    }

    public synchronized void setRTS(boolean on) throws SerialException {
        check();
        Native.setLine(handle, false, on);
    }

    /** Closing the stream closes the port, as with a Socket. */
    public InputStream getInputStream() {
        return new InputStream() {
            @Override public int read() throws IOException {
                byte[] one = new byte[1];
                SerialPort.this.read(one, 0, 1, 0);
                return one[0] & 0xFF;
            }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                return SerialPort.this.read(b, off, len, 0);
            }
            @Override public int available() throws IOException { return SerialPort.this.available(); }
            @Override public void close() { SerialPort.this.close(); }
        };
    }

    /** Closing the stream closes the port, as with a Socket. */
    public OutputStream getOutputStream() {
        return new OutputStream() {
            @Override public void write(int v) throws IOException {
                SerialPort.this.write(new byte[]{(byte) v}, 0, 1, 0);
            }
            @Override public void write(byte[] b, int off, int len) throws IOException {
                SerialPort.this.write(b, off, len, 0);
            }
            @Override public void close() { SerialPort.this.close(); }
        };
    }

    @Override public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
            Native.abort(handle);   // wakes a blocked read or write
        }
        synchronized (readLock) {
            synchronized (writeLock) {
                synchronized (this) {
                    Native.free(handle);
                    handle = 0;
                }
            }
        }
        openPorts.remove(this);
    }
}
