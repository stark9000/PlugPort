/*
 * PlugPort - a small serial port library for Java, with plug and unplug detection.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package stark.plugport;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One COM port. Strings are empty and numbers -1 when Windows has no value. */
public final class PortInfo {
    public final String name, description, instanceId, serialNumber;
    public final int vid, pid;

    PortInfo(String name, String description, String instanceId, String parentId) {
        this.name = name;
        this.description = description;
        this.instanceId = instanceId;
        this.vid = hex(instanceId, "VID_([0-9A-Fa-f]{4})");
        this.pid = hex(instanceId, "PID_([0-9A-Fa-f]{4})");
        String own = serial(instanceId);
        // A multi-function device keeps its serial number on the parent.
        this.serialNumber = own.isEmpty() ? serial(parentId) : own;
    }

    /** From USB\VID&PID\serial or FTDIBUS\VID+PID+serial+port letter\0000. */
    private static String serial(String id) {
        String[] p = id.split("\\\\");
        String s = "";
        if (p.length == 3 && p[0].equalsIgnoreCase("USB")) {
            s = p[2];
        } else if (p.length == 3 && p[0].equalsIgnoreCase("FTDIBUS")) {
            String[] f = p[1].split("\\+");
            if (f.length == 3 && f[2].length() > 1) s = f[2].substring(0, f[2].length() - 1);
        }
        return s.indexOf('&') < 0 ? s : "";   // '&' means Windows made it up
    }

    private static int hex(String s, String regex) {
        Matcher m = Pattern.compile(regex).matcher(s);
        return m.find() ? Integer.parseInt(m.group(1), 16) : -1;
    }

    @Override public boolean equals(Object o) {
        return o instanceof PortInfo && ((PortInfo) o).name.equals(name)
                && ((PortInfo) o).instanceId.equals(instanceId);
    }

    @Override public int hashCode() { return name.hashCode() * 31 + instanceId.hashCode(); }

    @Override public String toString() {
        return description.isEmpty() ? name : name + " - " + description;
    }
}
