# PlugPort (NetBeans 8.2, JDK 8 64-bit)

Serial port library for Java, with a small tester window.

**Sponsored by [digimetz](https://digimetz.com)**

1. File > Open Project > PlugPort.
2. Press F6. A ready-built DLL is already in the dll folder.

The library is in src/stark/plugport, the C code in native/serial.c.
The tester window is src/tester/PlugPortTester.java.

To rebuild the DLL: set JAVA_HOME, close the running tester, run build_dll.bat.

## Using the library

    SerialPort p = SerialPort.open("COM5", 115200);
    SerialPort p = SerialPort.open("COM5", 115200, 8, SerialPort.STOP_1,
            SerialPort.PARITY_NONE, false, false);      // DTR and RTS off

- Copy src/stark/plugport and the dll folder together. The Java code and the DLL must be
  from the same version.
- The DLL is looked for in java.library.path, then in a dll folder next to the jar
  or in the project folder.
- Wrong settings (no port name, baud 0, 9 data bits) throw IllegalArgumentException.
- STOP_1 is now 1 (it was 0). Rebuild any code that uses it.
- Closing the input or output stream closes the port.
- DTR and RTS are on by default, which resets an Uno or Nano. With them off, the driver
  may still pulse the lines briefly while the port opens. Linux always does.

## Linux
Needs a JDK and gcc. Build and run from this folder:

    ./build_so.sh
    java -Djava.library.path=dll -cp <classes or jar> tester.PlugPortTester

Your user needs access to the port (usually the dialout or uucp group).
Tests with virtual ports (needs socat and root): sudo ./test-linux/run.sh

## Tested
Windows: real hardware, Java 8.
Linux: virtual ports only.

## Licence
Copyright 2026 Saliya Ruchiranga. Development sponsored by **digimetz** (https://digimetz.com).

Licensed under the Apache License, Version 2.0. You may use, change and share it, also in
your own products. Anything you distribute that is based on it must include the LICENSE,
keep the NOTICE text including the line "Sponsored by digimetz" (in a NOTICE file, the
documentation, or the About / credits screen), keep the header at the top of each source
file, and say in the files you changed that you changed them.

"digimetz" is a trade name of its owner. The licence gives no right to use it beyond saying
where the work comes from; modified versions must not suggest that digimetz made or endorses them.
