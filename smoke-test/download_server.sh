#!/usr/bin/env bash
# Download the newest build of a server for the smoke test. Needs curl and jq.
# Usage: download_server.sh <paper|waterfall|velocity|spongevanilla|bungeecord> <version|latest> <file>
set -euo pipefail

name=$1 version=$2 file=$3
get() { curl --fail --silent --show-error --location --retry 5 --retry-all-errors --user-agent smoke-test/1.0 "$@"; }

case $name in
  paper | waterfall | velocity)
    build=$(get "https://fill.papermc.io/v3/projects/$name/versions/$version/builds/latest" |
      jq --raw-output '.downloads["server:default"] | .checksums.sha256 + " " + .url')
    get "${build#* }" --output "$file"
    echo "${build%% *}  $file" | sha256sum --check
    ;;
  spongevanilla)
    maven=https://repo.spongepowered.org/repository/maven-public/org/spongepowered/spongevanilla
    build=$(get "$maven/maven-metadata.xml" | grep --only-matching "<version>$version-[^<]*" | tail -1)
    build=${build#<version>}
    get "$maven/$build/spongevanilla-$build-universal.jar" --output "$file"
    ;;
  bungeecord)
    get https://ci.md-5.net/job/BungeeCord/lastSuccessfulBuild/artifact/bootstrap/target/BungeeCord.jar --output "$file"
    ;;
  *)
    echo "Unknown server: $name" >&2
    exit 1
    ;;
esac
