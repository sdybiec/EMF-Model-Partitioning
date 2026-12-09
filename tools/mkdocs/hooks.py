# SPDX-License-Identifier: EPL-2.0
"""MkDocs hooks for the Tessera documentation site (wired in by ``hooks:`` in mkdocs.yml).

The Markdown in this repository is written to be read on GitHub first: it links to the
repository's own files (``../src/...``, ``../pom.xml``) and to the root README, CONTRIBUTING and
RELEASING files, and ``architecture.md`` shows each diagram as a PNG with its mermaid source folded
below it. These hooks build a site from the same files without changing how they read on GitHub:

1. **Root pages.** README.md, CONTRIBUTING.md and RELEASING.md are mounted as the site pages
   ``overview``, ``contributing`` and ``releasing``, and LICENSE as ``license``, so nothing is
   copied into docs/. Their "edit" buttons point at the real files.
2. **Repository links.** Every relative link and image is resolved against the file's real place
   in the repository. A target the site serves (a page or asset under docs/, or a mounted root
   page) becomes a site link, which MkDocs then validates. Any other repository file (sources,
   POMs, workflows) becomes a link to it on GitHub, and a target that does not exist is a build
   warning, so ``mkdocs build --strict`` fails on it.
3. **Live diagrams.** A PNG followed by its folded "Mermaid source" becomes the mermaid block
   itself, which the site renders in the browser and themes for light and dark. GitHub keeps
   showing the PNGs.
4. **API reference.** The Javadoc that ``mvn javadoc:javadoc`` writes to target/reports/apidocs is
   published under api/. Without it, api/ is a placeholder page that says how to build it.
5. **Version.** ``{{ tessera_version }}`` in a page becomes the project version from pom.xml, so a
   version shown on the site cannot drift from the build.
6. **Self-hosted Mermaid.** Material for MkDocs renders diagrams with Mermaid, which it otherwise
   loads from unpkg in the reader's browser, at a floating version. The site ships a pinned
   release instead: the npm tarball is downloaded once into a cache, checked against npm's
   integrity hash on every build, and its ``mermaid.min.js`` (with its LICENSE) published under
   javascripts/. Pages that draw a diagram load it, and Material then finds Mermaid already
   present and fetches nothing.
7. **Snippets from tested code.** A code block marked ``<!-- snippet: path#region -->`` is
   rendered from that region of the source (tools/mkdocs/snippets.py), and a block whose copy in
   the Markdown has fallen behind its source is a build warning, so GitHub's view cannot drift.
"""

from __future__ import annotations

import base64
import hashlib
import html
import importlib.util
import io
import logging
import os
import posixpath
import re
import tarfile
import urllib.request
import xml.etree.ElementTree as ElementTree
from urllib.parse import quote, unquote, urlsplit, urlunsplit

from markdown import Extension
from markdown.treeprocessors import Treeprocessor
from mkdocs.exceptions import PluginError
from mkdocs.structure.files import File
from mkdocs.utils import get_relative_url

log = logging.getLogger("mkdocs.hooks.tessera")


def _load_snippets():
    """tools/mkdocs/snippets.py, loaded by path: the hooks' folder is not on sys.path."""
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "snippets.py")
    spec = importlib.util.spec_from_file_location("tessera_docs_snippets", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


snippets = _load_snippets()

# Repository files mounted as site pages: repo path -> page path under the site root.
ROOT_PAGES = {
    "README.md": "overview.md",
    "CONTRIBUTING.md": "contributing.md",
    "RELEASING.md": "releasing.md",
}
LICENSE_FILE = "LICENSE"
LICENSE_PAGE = "license.md"

APIDOCS = "target/reports/apidocs"  # where maven-javadoc-plugin 3.x writes javadoc:javadoc
API_DIR = "api"

VERSION_TOKEN = "{{ tessera_version }}"

# Mermaid, self-hosted. Material for MkDocs 9.x drives the Mermaid 11 API (its own fallback loads
# mermaid@11), so stay on 11.x. To upgrade, change the version and paste npm's integrity for it:
#   npm view mermaid@<version> dist.integrity
MERMAID_VERSION = "11.17.2"
MERMAID_INTEGRITY = "sha512-V6K3C8EBdEsPFZXSKMJe6ppQOENxuHARr9GvHX4hh47lAbhMRD9qf4oEK7LoaRQxULMa80/qt5gHO73aCleBBg=="
MERMAID_TARBALL = f"https://registry.npmjs.org/mermaid/-/mermaid-{MERMAID_VERSION}.tgz"
MERMAID_SCRIPT = f"javascripts/mermaid-{MERMAID_VERSION}.min.js"
MERMAID_LICENSE = f"javascripts/mermaid-{MERMAID_VERSION}.LICENSE.txt"

# "[![alt](x.png)](x.png)", a blank line, then <details><summary>Mermaid source</summary> holding a
# ```mermaid fence: the GitHub-first way architecture.md embeds a diagram.
_FOLDED_DIAGRAM = re.compile(
    r"^\[!\[[^\]]*\]\((?P<png>[^)\s]+\.png)\)\]\((?P=png)\)[ \t]*\n[ \t]*\n"
    r"<details>[ \t]*\n<summary>Mermaid source</summary>[ \t]*\n[ \t]*\n"
    r"(?P<fence>```mermaid\n.*?\n```)[ \t]*\n[ \t]*\n</details>[ \t]*$",
    re.MULTILINE | re.DOTALL,
)
_FENCE = re.compile(r"^[ \t]*(`{3,}|~{3,})")
_RAW_IMAGE_URL = re.compile(r"(<(?:img|source)\b[^>]*?\b(?:src|srcset)=\")([^\"]+)(\")", re.IGNORECASE)

_PLACEHOLDER = """<!doctype html>
<html lang="en"><head><meta charset="utf-8"><title>Tessera API reference (not built)</title>
<meta name="viewport" content="width=device-width, initial-scale=1"></head>
<body style="font-family: system-ui, sans-serif; max-width: 40rem; margin: 3rem auto; padding: 0 1rem">
<h1>API reference not built</h1>
<p>This build of the site has no Javadoc. Generate it, then rebuild the site:</p>
<pre>mvn -q javadoc:javadoc
mkdocs build</pre>
</body></html>
"""


class _JavadocFile(File):
    """A Javadoc file, copied as is. Javadoc ships some .md files (the bundled libraries' license
    notices under legal/), which MkDocs would otherwise render as documentation pages."""

    def is_documentation_page(self):
        return False


class _State:
    """What the hooks share across one build. MkDocs renders pages one at a time."""

    repo_root = ""
    docs_rel = "docs"
    blob_base = ""
    tree_base = ""
    edit_base = ""
    version = ""
    page_repo_path = ""  # repository path of the page being rendered
    page_src_uri = ""  # its path in the site


_state = _State()


# --- MkDocs events --------------------------------------------------------------------------


def on_config(config):
    _state.repo_root = os.path.dirname(os.path.abspath(config.config_file_path))
    _state.docs_rel = os.path.relpath(config.docs_dir, _state.repo_root).replace(os.sep, "/")

    match = re.fullmatch(r"(?:edit|blob)/(.+)/" + re.escape(_state.docs_rel) + "/", config.edit_uri or "")
    if not config.repo_url or not match:
        raise PluginError(
            "tools/mkdocs/hooks.py needs repo_url and an edit_uri of the form "
            f"'edit/<branch>/{_state.docs_rel}/' in mkdocs.yml"
        )
    base = config.repo_url.rstrip("/")
    ref = match.group(1)
    _state.blob_base = f"{base}/blob/{ref}/"
    _state.tree_base = f"{base}/tree/{ref}/"
    _state.edit_base = f"{base}/edit/{ref}/"
    _state.version = _pom_version(os.path.join(_state.repo_root, "pom.xml"))

    config.markdown_extensions.append(_RepoLinkExtension())
    return config


def on_files(files, config):
    for repo_path, page in ROOT_PAGES.items():
        files.append(File.generated(config, page, abs_src_path=os.path.join(_state.repo_root, repo_path)))

    with open(os.path.join(_state.repo_root, LICENSE_FILE), encoding="utf-8") as license_file:
        license_text = license_file.read().rstrip("\n")
    files.append(File.generated(
        config,
        LICENSE_PAGE,
        content=(
            "# License\n\nTessera is licensed under the **Eclipse Public License 2.0** "
            "(SPDX identifier `EPL-2.0`), the same license as Eclipse EMF.\n\n"
            f"```text\n{license_text}\n```\n"
        ),
    ))

    apidocs = os.path.join(_state.repo_root, APIDOCS)
    if os.path.isfile(os.path.join(apidocs, "index.html")):
        count = 0
        for directory, _, names in os.walk(apidocs):
            for name in names:
                path = os.path.join(directory, name)
                relative = os.path.relpath(path, apidocs).replace(os.sep, "/")
                files.append(_JavadocFile.generated(config, f"{API_DIR}/{relative}", abs_src_path=path))
                count += 1
        log.info("API reference: publishing %d Javadoc files from %s under %s/", count, APIDOCS, API_DIR)
    else:
        files.append(File.generated(config, f"{API_DIR}/index.html", content=_PLACEHOLDER))
        log.info("API reference: no %s, so %s/ is a placeholder (run `mvn javadoc:javadoc` first)", APIDOCS, API_DIR)

    script, license_text = _mermaid_package()
    files.append(File.generated(config, MERMAID_SCRIPT, content=script))
    files.append(File.generated(config, MERMAID_LICENSE, content=license_text))
    return files


def on_page_markdown(markdown, page, config, files):
    src_uri = page.file.src_uri
    if markdown.startswith("---\n"):
        # MkDocs takes the YAML block off the top of a page before this hook runs; one still here did not
        # parse, and the page would render it as text. The home page shipped that way for five days after a
        # list reformat indented the block's closing "---".
        log.warning("%s: the YAML front matter at the top does not parse (is its closing --- at the start "
                    "of a line?), so the page would show it as text", src_uri)
    _state.page_src_uri = src_uri
    _state.page_repo_path = _repo_path(src_uri)
    if _state.page_repo_path != f"{_state.docs_rel}/{src_uri}":
        page.edit_url = _state.edit_base + _state.page_repo_path  # a mounted root page

    markdown, stale, errors = snippets.sync(markdown, os.path.join(_state.repo_root, _state.page_repo_path))
    for label in stale:
        log.warning("%s: the snippet from %s is out of date with its source; run "
                    "`python3 tools/mkdocs/snippets.py` to regenerate it", _state.page_repo_path, label)
    for error in errors:
        log.warning("%s: %s", _state.page_repo_path, error)

    markdown = markdown.replace(VERSION_TOKEN, _state.version)
    markdown = _outside_fences(markdown, lambda text: _raw_image_urls(text, page, files))
    return _live_diagrams(markdown, src_uri)


def on_post_page(output, page, config):
    # Like Material's own loader, load Mermaid only where a diagram is drawn. With
    # navigation.instant, pages are swapped without a reload, so every page must carry it.
    instant = "navigation.instant" in (config.theme.get("features") or [])
    if not instant and 'class="mermaid"' not in output:
        return output
    end = output.rfind("</body>")
    if end < 0:
        log.warning("%s draws a diagram but has no </body> to load Mermaid before", page.file.src_uri)
        return output
    script = f'<script src="{get_relative_url(MERMAID_SCRIPT, page.url)}"></script>\n'
    return output[:end] + script + output[end:]


# --- Self-hosted Mermaid ----------------------------------------------------------------------

_mermaid_cache = {}


def _mermaid_package():
    """The pinned release's ``(mermaid.min.js, LICENSE)``, from a cached, integrity-checked tarball."""
    if MERMAID_VERSION in _mermaid_cache:
        return _mermaid_cache[MERMAID_VERSION]
    cache_dir = os.path.join(os.environ.get("XDG_CACHE_HOME") or os.path.expanduser("~/.cache"), "tessera-docs")
    tarball = os.path.join(cache_dir, f"mermaid-{MERMAID_VERSION}.tgz")

    data = None
    if os.path.isfile(tarball):
        with open(tarball, "rb") as cached:
            data = cached.read()
        if not _mermaid_integrity_ok(data):
            log.info("Mermaid: the cached %s fails its integrity check; downloading it again", tarball)
            data = None
    if data is None:
        log.info("Mermaid: downloading %s", MERMAID_TARBALL)
        try:
            with urllib.request.urlopen(MERMAID_TARBALL, timeout=120) as response:
                data = response.read()
        except OSError as error:
            raise PluginError(
                f"cannot download {MERMAID_TARBALL} ({error}). The site self-hosts Mermaid, so the "
                f"first build needs the npm registry; later builds use the copy cached in {cache_dir}."
            ) from error
        if not _mermaid_integrity_ok(data):
            raise PluginError(f"{MERMAID_TARBALL} does not match the pinned integrity {MERMAID_INTEGRITY}")
        os.makedirs(cache_dir, exist_ok=True)
        partial = tarball + ".part"
        with open(partial, "wb") as out:
            out.write(data)
        os.replace(partial, tarball)

    # Verified above, and read in memory: nothing from the archive is written to disk.
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as archive:
        package = (archive.extractfile("package/dist/mermaid.min.js").read(),
                   archive.extractfile("package/LICENSE").read())
    _mermaid_cache[MERMAID_VERSION] = package
    return package


def _mermaid_integrity_ok(data):
    algorithm, _, expected = MERMAID_INTEGRITY.partition("-")
    return base64.b64encode(hashlib.new(algorithm, data).digest()).decode("ascii") == expected


# --- Repository links -----------------------------------------------------------------------


class _RepoLinks(Treeprocessor):
    """Rewrites <a href> and <img src> before MkDocs resolves and validates relative links."""

    def run(self, root):
        for element in root.iter():
            attribute = {"a": "href", "img": "src"}.get(element.tag)
            if attribute and element.get(attribute):
                element.set(attribute, _site_link(element.get(attribute)))


class _RepoLinkExtension(Extension):
    def extendMarkdown(self, md):
        # After inline parsing (priority 20) has made the elements, before MkDocs' own relative-path
        # processor (priority 0) resolves them.
        md.treeprocessors.register(_RepoLinks(md), "tessera_repo_links", 5)


def _site_link(url):
    parts = urlsplit(url)
    if parts.scheme or parts.netloc or not parts.path or url.startswith("/"):
        return url  # external, absolute, or a same-page #anchor
    target = posixpath.normpath(posixpath.join(posixpath.dirname(_state.page_repo_path), unquote(parts.path)))
    if target == ".." or target.startswith("../"):
        log.warning("%s links to %s, which is outside the repository", _state.page_repo_path, parts.path)
        return url

    served = _served_path(target)
    if served is not None:
        relative = posixpath.relpath(served, posixpath.dirname(_state.page_src_uri) or ".")
        return urlunsplit(("", "", quote(relative), parts.query, parts.fragment))

    on_disk = os.path.join(_state.repo_root, target)
    if not os.path.exists(on_disk):
        # Warn here, and still hand MkDocs the GitHub URL so it does not warn a second time.
        log.warning("%s links to %s, which does not exist in the repository", _state.page_repo_path, target)
    base = _state.tree_base if os.path.isdir(on_disk) else _state.blob_base
    return base + quote(target) + (f"#{parts.fragment}" if parts.fragment else "")


def _served_path(target):
    """The site path serving repository path ``target``, or None if the site does not serve it."""
    if target in ROOT_PAGES:
        return ROOT_PAGES[target]
    if target == LICENSE_FILE:
        return LICENSE_PAGE
    if target != _state.docs_rel and not target.startswith(_state.docs_rel + "/"):
        return None
    inner = target[len(_state.docs_rel) + 1:]
    on_disk = os.path.join(_state.repo_root, target)
    if os.path.isdir(on_disk):
        for index in ("index.md", "README.md"):
            if os.path.isfile(os.path.join(on_disk, index)):
                return posixpath.join(inner, index)
        return None  # a folder with no index page: link to it on GitHub
    return inner


def _repo_path(src_uri):
    for repo_path, page in ROOT_PAGES.items():
        if page == src_uri:
            return repo_path
    if src_uri == LICENSE_PAGE:
        return LICENSE_FILE
    return f"{_state.docs_rel}/{src_uri}"


def _raw_image_urls(text, page, files):
    """Raw <img>/<source> URLs (e.g. the README's <picture> logo) are not seen by MkDocs, so give
    them the URL relative to the rendered page."""

    def rewrite(match):
        url = html.unescape(match.group(2))
        parts = urlsplit(url)
        if parts.scheme or parts.netloc or url.startswith("/"):
            return match.group(0)
        target = posixpath.normpath(posixpath.join(posixpath.dirname(_state.page_repo_path), parts.path))
        served = _served_path(target)
        file = files.get_file_from_path(served) if served else None
        if file is None:
            log.warning("%s shows image %s, which the site does not serve", _state.page_repo_path, target)
            return match.group(0)
        return match.group(1) + html.escape(get_relative_url(file.url, page.url)) + match.group(3)

    return _RAW_IMAGE_URL.sub(rewrite, text)


# --- Diagrams, fences, version ---------------------------------------------------------------


def _live_diagrams(markdown, src_uri):
    markdown = _FOLDED_DIAGRAM.sub(lambda match: match.group("fence"), markdown)
    if "<summary>Mermaid source</summary>" in markdown:
        log.warning("%s: a folded mermaid diagram does not match the PNG + <details> layout, so the "
                    "site shows its PNG", src_uri)
    return markdown


def _outside_fences(markdown, transform):
    """Applies ``transform`` to the text outside fenced code blocks only."""
    out, chunk, fence = [], [], None
    for line in markdown.split("\n"):
        match = _FENCE.match(line)
        if fence is None and match:
            out.append(transform("\n".join(chunk)))
            chunk, fence = [line], match.group(1)
        elif fence is not None:
            chunk.append(line)
            if match and match.group(1)[0] == fence[0] and len(match.group(1)) >= len(fence) \
                    and not line.strip()[len(match.group(1)):]:
                out.append("\n".join(chunk))
                chunk, fence = [], None
        else:
            chunk.append(line)
    out.append("\n".join(chunk) if fence is not None else transform("\n".join(chunk)))
    return "\n".join(out)


def _pom_version(pom_path):
    namespace = {"m": "http://maven.apache.org/POM/4.0.0"}
    version = ElementTree.parse(pom_path).getroot().find("m:version", namespace)
    if version is None or not (version.text or "").strip():
        raise PluginError(f"cannot read the project <version> from {pom_path}")
    return version.text.strip()
