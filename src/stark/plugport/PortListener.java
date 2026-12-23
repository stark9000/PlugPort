/*
 * PlugPort - a small serial port library for Java, with plug and unplug detection.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package stark.plugport;

/** Called on the watcher thread. Swing apps must use SwingUtilities.invokeLater. */
public interface PortListener {
    void portAdded(PortInfo port);
    void portRemoved(PortInfo port);
    /** Same port, but Windows has now supplied its description and ID. */
    default void portChanged(PortInfo port) { }
}
