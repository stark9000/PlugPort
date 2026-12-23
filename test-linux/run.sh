#!/bin/sh
# PlugPort - a small serial port library for Java, with plug and unplug detection.
# Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
# Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
# Needs socat and root (it creates /dev/ttyVT0 and /dev/ttyVT1).
set -e
cd "$(dirname "$0")/.."
./build_so.sh
rm -rf /tmp/plugporttest
javac -Xlint:all -d /tmp/plugporttest src/stark/plugport/*.java test-linux/LinuxTest.java
PLUGPORT_EXTRA='/dev/ttyVT*' timeout 90 java -Xcheck:jni -Djava.library.path=dll -cp /tmp/plugporttest LinuxTest
