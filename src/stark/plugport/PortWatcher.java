/*
 * PlugPort - a small serial port library for Java, with plug and unplug detection.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package stark.plugport;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/** Reports ports plugged in or removed, on a daemon thread. */
public final class PortWatcher {
    private static final List<PortListener> listeners = new CopyOnWriteArrayList<PortListener>();
    private static boolean started;

    public static void addListener(PortListener l) {
        listeners.add(l);
        start();
    }

    public static void removeListener(PortListener l) { listeners.remove(l); }

    static synchronized void start() {
        if (started) return;
        Native.watchStart();
        final List<PortInfo> first = SerialPort.list();
        Thread t = new Thread(() -> watch(first), "serial-port-watcher");
        t.setDaemon(true);
        t.start();
        started = true;
    }

    private static void watch(List<PortInfo> known) {
        Set<String> ghosts = new HashSet<String>();
        while (true) {
            Native.watchWait(2000);   // Windows event, with a 2 s poll as backup
            Diff d = new Diff(known, SerialPort.list(), ghosts);
            known = d.now;
            for (PortInfo p : d.removed) {
                SerialPort.deviceRemoved(p.name);
                for (PortListener l : listeners) {
                    try { l.portRemoved(p); } catch (RuntimeException e) { e.printStackTrace(); }
                }
            }
            for (PortInfo p : d.changed) {
                for (PortListener l : listeners) {
                    try { l.portChanged(p); } catch (RuntimeException e) { e.printStackTrace(); }
                }
            }
            for (PortInfo p : d.added) {
                for (PortListener l : listeners) {
                    try { l.portAdded(p); } catch (RuntimeException e) { e.printStackTrace(); }
                }
            }
        }
    }

    /**
     * Compares two port lists. The port name and its details come from different places
     * in Windows and do not always appear or disappear together:
     * details arriving late is a change, not a new port. Details vanishing is an unplug,
     * and the leftover name (a ghost, kept while the port is still open) is hidden.
     */
    static final class Diff {
        final List<PortInfo> now = new ArrayList<PortInfo>(), added = new ArrayList<PortInfo>(),
                removed = new ArrayList<PortInfo>(), changed = new ArrayList<PortInfo>();

        Diff(List<PortInfo> known, List<PortInfo> listed, Set<String> ghosts) {
            Set<String> stillGhosts = new HashSet<String>();
            for (PortInfo p : listed) {
                PortInfo old = find(known, p.name);
                boolean bare = p.instanceId.isEmpty();
                if (bare && (ghosts.contains(p.name) || old != null && !old.instanceId.isEmpty())) {
                    stillGhosts.add(p.name);
                    continue;
                }
                now.add(p);
                if (old == null) added.add(p);
                else if (!old.equals(p)) {
                    if (old.instanceId.isEmpty()) changed.add(p);
                    else added.add(p);      // another device took over the name
                }
            }
            for (PortInfo old : known) {
                PortInfo p = find(now, old.name);
                if (p == null || !p.equals(old) && !old.instanceId.isEmpty()) removed.add(old);
            }
            ghosts.clear();
            ghosts.addAll(stillGhosts);
        }

        private static PortInfo find(List<PortInfo> list, String name) {
            for (PortInfo p : list) if (p.name.equals(name)) return p;
            return null;
        }
    }
}
