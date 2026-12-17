#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
# Regenerates the tracker's model, edit and editor plug-ins with ModelForge and Tessera's editor templates.
# Generated Java goes to each plug-in's src/; MANIFEST.MF, plugin.xml and plugin.properties are replaced; each
# plug-in's build.properties is kept, since the generated one has no source folder.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
mvn -q -B -f "$here/generator/pom.xml" -Dtessera.root="$(cd "$here/../.." && pwd)" generate-sources
for p in tracker tracker.edit tracker.editor; do
    out="$here/generator/target/$p"
    rm -rf "${here:?}/$p/src" "${here:?}/$p/META-INF" "${here:?}/$p/icons"
    mkdir -p "$here/$p/src"
    cp -r "$out/com" "$here/$p/src/"
    cp -r "$out/META-INF" "$here/$p/"
    [ -d "$out/icons" ] && cp -r "$out/icons" "$here/$p/"
    for f in plugin.xml plugin.properties; do cp "$out/$f" "$here/$p/"; done
done
echo "Regenerated tracker, tracker.edit and tracker.editor."
