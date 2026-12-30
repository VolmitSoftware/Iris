#!/bin/sh
# Refresh the bundled library on an Apple Silicon build host with JDK 25 and a macOS 15+ SDK.
set -eu
cd "$(dirname "$0")/../.."
home=${JAVA_HOME:-$(/usr/libexec/java_home -v 25)}
xcrun clang -dynamiclib -O2 -Wall -Werror -arch arm64 -mmacosx-version-min=13.0 \
  -fobjc-arc -framework Metal -framework Foundation -I"$home/include" -I"$home/include/darwin" \
  -install_name @rpath/libIrisMetal.dylib tools/terrain/MetalBridge.m \
  -o core/src/main/resources/iris/terrain/libIrisMetal.dylib
