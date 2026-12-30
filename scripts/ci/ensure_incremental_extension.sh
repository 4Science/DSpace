#!/usr/bin/env bash
set -euo pipefail

extension_version="1.0.0-SNAPSHOT"
extension_jar="$HOME/.m2/repository/eu/munier/maven/extensions/incremental-compiler-maven-extension/${extension_version}/incremental-compiler-maven-extension-${extension_version}.jar"
patch_marker="${extension_jar}.dspace-jvm-args-v1"

if [[ -f "$extension_jar" && -f "$patch_marker" ]]; then
  exit 0
fi

tmp_dir="/tmp/incremental-compiler-extension"
rm -rf "$tmp_dir"
git clone --depth 1 https://github.com/cmunier/incremental-compiler-maven-extension "$tmp_dir"

# The extension compiles in-process with ToolProvider.getSystemJavaCompiler(), which rejects
# javac launcher-only -J flags (used by DSpace Error Prone configuration). The JVM exports are
# supplied by .mvn/jvm.config instead.
compiler_file="$tmp_dir/src/main/java/eu/munier/maven/incremental/engine/JavacBackendCompiler.java"
sed -i '/^                if ("-sourcepath"\.equals(key)/i\
                if (key.startsWith("-J")) {\
                    continue;\
                }' "$compiler_file"
grep -q 'key.startsWith("-J")' "$compiler_file"

(
  cd "$tmp_dir"
  mvn -q -DskipTests install
)
test -f "$extension_jar"
touch "$patch_marker"
