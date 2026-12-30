#!/usr/bin/env bash
set -euo pipefail

extension_version="1.0.0-SNAPSHOT"
extension_jar="$HOME/.m2/repository/eu/munier/maven/extensions/incremental-compiler-maven-extension/${extension_version}/incremental-compiler-maven-extension-${extension_version}.jar"

if [[ -f "$extension_jar" ]]; then
  exit 0
fi

tmp_dir="/tmp/incremental-compiler-extension"
rm -rf "$tmp_dir"
git clone --depth 1 https://github.com/cmunier/incremental-compiler-maven-extension "$tmp_dir"
(
  cd "$tmp_dir"
  mvn -q -DskipTests install
)
test -f "$extension_jar"
