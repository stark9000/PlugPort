/*
 * PlugPort - a small serial port library for Java, with plug and unplug detection.
 * Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
 * Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
 */
package stark.plugport;

public class SerialException extends java.io.IOException {
    private static final long serialVersionUID = 1L;

    public SerialException(String message) { super(message); }
}
