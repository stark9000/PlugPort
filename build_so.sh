#!/bin/sh
# PlugPort - a small serial port library for Java, with plug and unplug detection.
# Copyright 2026 Saliya Ruchiranga. Sponsored by digimetz (https://digimetz.com).
# Licensed under the Apache License, Version 2.0; see the LICENSE and NOTICE files.
# Builds dll/libplugport.so. Needs gcc and a JDK.
set -e
cd "$(dirname "$0")"
# Use JAVA_HOME if it has the headers, otherwise the JDK behind javac.
if [ ! -f "${JAVA_HOME:-}/include/jni.h" ]; then
    JAVA_HOME=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
fi
mkdir -p dll
gcc -O2 -Wall -Wextra -fPIC -shared -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
    native/serial_linux.c -o dll/libplugport.so
echo "Built dll/libplugport.so"
