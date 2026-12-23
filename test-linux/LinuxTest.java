/*
 * PlugPort - a small serial port library for Java, with plug and unplug detection.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import stark.plugport.*;

public class LinuxTest {
    static final String PORT = "/dev/ttyVT0", PEER = "/dev/ttyVT1";
    static final BlockingQueue<String> events = new LinkedBlockingQueue<>();
    static int passed, failed;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "PASS  " : "FAIL  ") + what);
        if (ok) passed++; else failed++;
    }

    static Process plug() throws Exception {
        Process p = new ProcessBuilder("socat", "pty,raw,echo=0,link=" + PORT,
                "pty,raw,echo=0,link=" + PEER).inheritIO().start();
        for (int i = 0; i < 100 && !(new File(PORT).exists() && new File(PEER).exists()); i++) Thread.sleep(50);
        return p;
    }

    static boolean event(String wanted) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            if (wanted.equals(events.poll(100, TimeUnit.MILLISECONDS))) return true;
        }
        return false;
    }

    static byte[] readFully(SerialPort p, int n) throws Exception {
        byte[] b = new byte[n];
        for (int got = 0; got < n; ) {
            int r = p.read(b, got, n - got, 3000);
            if (r == 0) throw new IOException("timeout after " + got);
            got += r;
        }
        return b;
    }

    /** Runs a blocking read, then the action, and returns the read's error message. */
    static String blockedRead(SerialPort p, Callable<Void> action) throws Exception {
        ExecutorService ex = Executors.newSingleThreadExecutor();
        Future<String> f = ex.submit(() -> {
            try { while (true) p.read(new byte[16], 0, 16, 0); }
            catch (SerialException e) { return e.getMessage(); }
        });
        Thread.sleep(300);
        action.call();
        try { return f.get(5, TimeUnit.SECONDS); }
        finally { ex.shutdownNow(); }
    }

    static boolean rejected(String name, int baud, int bits, int stop, int parity) throws Exception {
        try { SerialPort.open(name, baud, bits, stop, parity).close(); return false; }
        catch (IllegalArgumentException e) { return true; }
    }

    static boolean openFails(String name) {
        try { SerialPort.open(name, 9600).close(); return false; }
        catch (SerialException e) { return true; }
    }

    public static void main(String[] args) throws Exception {
        PortWatcher.addListener(new PortListener() {
            public void portAdded(PortInfo p)   { events.add("+" + p.name); }
            public void portRemoved(PortInfo p) { events.add("-" + p.name); }
        });
        Process socat = plug();
        try {
            check("plug event", event("+" + PORT));
            check("port is listed", SerialPort.list().stream().anyMatch(i -> i.name.equals(PORT)));
            check("missing port fails to open", openFails("/dev/ttyNOPE"));

            SerialPort a = SerialPort.open(PORT, 115200);
            SerialPort b = SerialPort.open(PEER, 115200);
            check("second open of a busy port fails", openFails(PORT));
            check("bad settings are rejected", rejected(null, 9600, 8, 1, 0) && rejected(PORT, 0, 8, 1, 0)
                    && rejected(PORT, -5, 8, 1, 0) && rejected(PORT, 9600, 9, 1, 0)
                    && rejected(PORT, 9600, 8, 0, 0) && rejected(PORT, 9600, 8, 1, 7));
            b.write(new byte[]{1, 2, 3}, 0, 3, 1000);
            Thread.sleep(100);
            check("available counts waiting bytes", a.available() == 3 && a.getInputStream().available() == 3);
            readFully(a, 3);

            a.write("hello".getBytes(), 0, 5, 1000);
            check("a to b", new String(readFully(b, 5)).equals("hello"));
            b.getOutputStream().write("world".getBytes());
            check("b to a", new String(readFully(a, 5)).equals("world"));

            byte[] big = new byte[2_000_000];
            new Random(1).nextBytes(big);
            Thread w = new Thread(() -> {
                try { a.write(big, 0, big.length, 0); } catch (SerialException e) { e.printStackTrace(); }
            });
            w.start();
            check("2 MB of binary data intact", Arrays.equals(big, readFully(b, big.length)));
            w.join();

            long t0 = System.currentTimeMillis();
            int n = a.read(new byte[8], 0, 8, 500);
            long took = System.currentTimeMillis() - t0;
            check("read timeout returns 0 (" + took + " ms)", n == 0 && took >= 450 && took < 1500);

            String msg = null;
            t0 = System.currentTimeMillis();
            try { a.write(big, 0, big.length, 700); } catch (SerialException e) { msg = e.getMessage(); }
            took = System.currentTimeMillis() - t0;
            check("write timeout when peer stops reading (" + took + " ms)", msg != null && took < 2000);
            a.close();
            b.close();

            SerialPort c = SerialPort.open(PORT, 250000);
            check("non-standard baud 250000 accepted", true);
            msg = blockedRead(c, () -> { c.close(); return null; });
            check("close wakes a blocked read: " + msg, msg.contains("closed"));

            SerialPort.open(PORT, 9600, 8, 2, 2, false, false).getInputStream().close();
            check("closing the stream closes the port", !openFails(PORT));

            SerialPort d = SerialPort.open(PORT, 9600);
            Process current = socat;
            msg = blockedRead(d, () -> { current.destroy(); return null; });
            check("unplug wakes a blocked read: " + msg, msg.contains("removed"));
            check("unplug event", event("-" + PORT));
            d.close();

            socat.waitFor();
            events.clear();
            socat = plug();
            check("replug event", event("+" + PORT));
            for (int i = 0; i < 50; i++) {
                SerialPort.open(PORT, 9600).close();
            }
            check("50 open/close cycles", true);
        } finally {
            socat.destroy();
        }
        System.out.println(passed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
