#!/usr/bin/env bash
# SPDX-License-Identifier: EPL-2.0
# Regenerates the tracker's model, edit and editor plug-ins with ModelForge and Tessera's editor templates.
# Generated Java goes to each plug-in's src/; MANIFEST.MF, plugin.xml and plugin.properties are replaced; each
# plug-in's build.properties is kept, since the generated one has no source folder.
#
# With --check, it changes nothing: it generates into generator/target and fails if any generated file differs from
# the checked-in one other than in whitespace (the code formatter can lay out a line differently on another machine).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
check=false
[ "${1:-}" = "--check" ] && check=true
mvn -q -B -f "$here/generator/pom.xml" -Dtessera.root="$(cd "$here/../.." && pwd)" generate-sources
if $check; then
    python3 - "$here" <<'PY'
import os, sys
here = sys.argv[1]
def files(root, sub):
    out = {}
    for d, _, names in os.walk(os.path.join(root, sub)):
        for n in names:
            p = os.path.join(d, n)
            out[os.path.relpath(p, root)] = p
    return out
def norm(p):
    with open(p, 'rb') as f:
        return b''.join(f.read().split())
bad = []
for plugin in ('tracker', 'tracker.edit', 'tracker.editor'):
    gen = os.path.join(here, 'generator', 'target', plugin)
    made = {}
    for sub in ('com', 'META-INF'):
        made.update({os.path.join('src', k) if sub == 'com' else k: v for k, v in files(gen, sub).items()})
    for f in ('plugin.xml', 'plugin.properties'):
        made[f] = os.path.join(gen, f)
    kept = {}
    for sub in ('src', 'META-INF'):
        kept.update(files(os.path.join(here, plugin), sub))
    for f in ('plugin.xml', 'plugin.properties'):
        kept[f] = os.path.join(here, plugin, f)
    for k in sorted(set(made) | set(kept)):
        if k not in made or k not in kept or norm(made[k]) != norm(kept[k]):
            bad.append(os.path.join(plugin, k))
if bad:
    print('Generated code differs from what is checked in (run regenerate.sh):')
    print('\n'.join('  ' + b for b in bad))
    sys.exit(1)
print('The checked-in code is what the templates make.')
PY
    exit 0
fi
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
