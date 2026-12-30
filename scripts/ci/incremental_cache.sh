#!/usr/bin/env bash
set -euo pipefail

mode="${1:-}"
cache_dir=".ci-cache/incremental"
archive="${cache_dir}/incremental-state.tar.gz"

case "$mode" in
  restore)
    if [[ -f "$archive" ]]; then
      echo "Restoring incremental Maven cache from ${archive}"
      tar -xzf "$archive"
    else
      echo "No incremental Maven cache archive found"
    fi
    ;;
  save)
    mkdir -p "$cache_dir"
    mapfile -t dirs < <(find . -type d \
      \( -path '*/target/classes' -o -path '*/target/test-classes' -o -path '*/target/incremental-compiler' \) \
      -not -path './target/*' -not -path './.ci-cache/*' -print | sort)
    if (( ${#dirs[@]} == 0 )); then
      echo "No incremental Maven directories to cache"
      exit 0
    fi
    tar -czf "$archive" "${dirs[@]}"
    echo "Saved incremental Maven cache (${#dirs[@]} directories): $(du -h "$archive" | cut -f1)"
    ;;
  *)
    echo "Usage: $0 restore|save" >&2
    exit 2
    ;;
esac
