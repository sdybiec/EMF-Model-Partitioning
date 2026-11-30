#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Keeps the docs' code snippets in step with the tested source code they come from.

**In the source** (any file with ``//`` comments), mark the region a doc shows::

    // snippet:start partition
    Partition root = manager.partition(monolith);
    // snippet:end partition

Inside a region, bookkeeping that only a test needs (a counter, a measurement) can be left out of
the docs: a line ending in ``// snippet:hide`` is dropped, and so is everything from a
``// snippet:hide:start`` line to a ``// snippet:hide:end`` line. Regions may overlap.

**In the Markdown**, put a marker on the line above a fenced code block::

    <!-- snippet: ../src/main/java/com/example/Tutorial.java#setup,partition -->
    ```java
    (generated: the regions, dedented, a blank line between them)
    ```

The path is relative to the Markdown file, like a link. GitHub hides the comment and shows the code
block as the file holds it. The docs site renders the block from the source (tools/mkdocs/hooks.py),
and its strict build fails when the file's copy is out of date, so the copy GitHub shows cannot
drift either. A marker inside a code block is text, not a marker.

    python3 tools/mkdocs/snippets.py          # rewrite every marked block from its source
    python3 tools/mkdocs/snippets.py --check  # exit 1 if a block is out of date, 2 if one is broken

Standard library only, so it runs without the docs toolchain.
"""

from __future__ import annotations

import argparse
import os
import re
import sys
import textwrap

MARKER = re.compile(r"^(?P<indent>[ \t]*)<!--\s*snippet:\s*(?P<path>[^#\s]+)#(?P<names>[\w.,-]+)\s*-->[ \t]*$")
FENCE_OPEN = re.compile(r"^(?P<indent>[ \t]*)(?P<fence>`{3,}|~{3,})")
REGION_START = re.compile(r"^\s*//\s*snippet:start\s+(?P<name>[\w.-]+)\s*$")
REGION_END = re.compile(r"^\s*//\s*snippet:end\s+(?P<name>[\w.-]+)\s*$")
HIDE_START = re.compile(r"^\s*//\s*snippet:hide:start\b")
HIDE_END = re.compile(r"^\s*//\s*snippet:hide:end\b")
HIDE_LINE = re.compile(r"//\s*snippet:hide\s*$")

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))


class SnippetError(Exception):
    """A marker that cannot be honoured: a missing file or region, or a malformed block."""


def regions(source_path):
    """The named regions of a source file, as lists of the lines a doc shows."""
    try:
        with open(source_path, encoding="utf-8") as source:
            lines = source.read().split("\n")
    except OSError as error:
        raise SnippetError(f"cannot read {source_path}: {error.strerror}") from error

    found, open_regions, hidden = {}, {}, False
    for number, line in enumerate(lines, 1):
        if start := REGION_START.match(line):
            name = start["name"]
            if name in open_regions or name in found:
                raise SnippetError(f"{source_path}:{number}: region '{name}' starts twice")
            open_regions[name] = []
        elif end := REGION_END.match(line):
            name = end["name"]
            if name not in open_regions:
                raise SnippetError(f"{source_path}:{number}: region '{name}' ends without starting")
            found[name] = open_regions.pop(name)
        elif HIDE_START.match(line):
            if hidden:
                raise SnippetError(f"{source_path}:{number}: snippet:hide:start inside a hidden span")
            hidden = True
        elif HIDE_END.match(line):
            if not hidden:
                raise SnippetError(f"{source_path}:{number}: snippet:hide:end without snippet:hide:start")
            hidden = False
        elif not hidden and not HIDE_LINE.search(line):
            for region in open_regions.values():
                region.append(line)
    if open_regions:
        raise SnippetError(f"{source_path}: region(s) {', '.join(sorted(open_regions))} never end")
    if hidden:
        raise SnippetError(f"{source_path}: a snippet:hide:start span never ends")
    return found


def _tidy(lines):
    """Dedent, collapse runs of blank lines (hidden lines can leave them), trim blank edges."""
    text = textwrap.dedent("\n".join(line.rstrip() for line in lines))
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip("\n")


def snippet(markdown_path, path, names, cache):
    """The code a marker asks for: the named regions of ``path``, relative to the Markdown file."""
    source = os.path.normpath(os.path.join(os.path.dirname(markdown_path), path))
    if os.path.commonpath([source, REPO_ROOT]) != REPO_ROOT:
        raise SnippetError(f"{path} is outside the repository")
    if source not in cache:
        cache[source] = regions(source)
    parts = []
    for name in names:
        if name not in cache[source]:
            raise SnippetError(f"{path} has no region '{name}'")
        parts.append(_tidy(cache[source][name]))
    return "\n\n".join(parts)


def sync(markdown, markdown_path):
    """Regenerates every marked block in ``markdown``.

    Returns ``(markdown, stale, errors)``: the text with every block regenerated, a label for each
    block whose copy differed from its source, and a message for each marker that is broken (left
    as it was).
    """
    lines = markdown.split("\n")
    out, stale, errors, cache = [], [], [], {}
    i = 0
    while i < len(lines):
        line = lines[i]
        fence = FENCE_OPEN.match(line)
        marker = MARKER.match(line)
        if fence:  # an unmarked code block: copy it through untouched, markers inside it included
            close = _closing_fence(lines, i, fence)
            out.extend(lines[i:close + 1])
            i = close + 1
            continue
        out.append(line)
        i += 1
        if not marker:
            continue

        label = f"{marker['path']}#{marker['names']}"
        fence = FENCE_OPEN.match(lines[i]) if i < len(lines) else None
        if not fence:
            errors.append(f"the marker for {label} is not directly above a fenced code block")
            continue
        close = _closing_fence(lines, i, fence)
        if close >= len(lines):
            errors.append(f"the code block for {label} never closes")
            out.extend(lines[i:])
            break
        try:
            code = snippet(markdown_path, marker["path"], marker["names"].split(","), cache)
        except SnippetError as error:
            errors.append(str(error))
            out.extend(lines[i:close + 1])
            i = close + 1
            continue
        indent = fence["indent"]
        fresh = [indent + code_line if code_line else "" for code_line in code.split("\n")]
        if lines[i + 1:close] != fresh:
            stale.append(label)
        out.append(lines[i])
        out.extend(fresh)
        out.append(lines[close])
        i = close + 1
    return "\n".join(out), stale, errors


def _closing_fence(lines, open_index, fence):
    """The index of the line closing the fence opened at ``open_index`` (``len(lines)`` if none)."""
    marker = fence["fence"]
    closing = re.compile(r"^[ \t]*" + re.escape(marker[0]) + "{" + str(len(marker)) + r",}[ \t]*$")
    for index in range(open_index + 1, len(lines)):
        if closing.match(lines[index]):
            return index
    return len(lines)


def _markdown_files():
    files = [os.path.join(REPO_ROOT, name) for name in sorted(os.listdir(REPO_ROOT)) if name.endswith(".md")]
    for directory, _, names in os.walk(os.path.join(REPO_ROOT, "docs")):
        files.extend(os.path.join(directory, name) for name in sorted(names) if name.endswith(".md"))
    return files


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--check", action="store_true", help="report out-of-date blocks; change nothing")
    parser.add_argument("files", nargs="*", help="Markdown files (default: the root *.md and docs/**/*.md)")
    args = parser.parse_args(argv)

    stale_count, broken = 0, False
    for path in [os.path.abspath(f) for f in args.files] or _markdown_files():
        with open(path, encoding="utf-8") as markdown_file:
            original = markdown_file.read()
        updated, stale, errors = sync(original, path)
        shown = os.path.relpath(path, REPO_ROOT)
        for error in errors:
            print(f"{shown}: {error}", file=sys.stderr)
        broken |= bool(errors)
        stale_count += len(stale)
        for label in stale:
            print(f"{shown}: {'out of date' if args.check else 'updated'}: {label}")
        if stale and not args.check:
            with open(path, "w", encoding="utf-8") as markdown_file:
                markdown_file.write(updated)
    if broken:
        return 2
    if args.check and stale_count:
        print(f"{stale_count} snippet(s) out of date: run python3 tools/mkdocs/snippets.py", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
