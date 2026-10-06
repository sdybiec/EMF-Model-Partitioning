#!/usr/bin/env python3
"""Do the places that state a version agree, and does the tag match?

WHY THIS IS A SCRIPT AND NOT STEPS IN A WORKFLOW
------------------------------------------------
A GitHub Actions workflow cannot be run here, so a comparison living in YAML is a comparison
nobody executed before it ran for real -- on the one commit where being wrong is least
recoverable, because a published version number cannot be taken back. This is runnable locally,
and `--self-test` proves each rule still detects the drift it exists to catch.

WHAT DRIFTS HERE, AND WHY IT DRIFTS SILENTLY
--------------------------------------------
Tessera states its version in far fewer places than its sibling projects: no OSGi manifests, no
feature.xml, no target platform, no npm packages. Three places, one syntax:

    pom.xml                             <version> -- the framework
    samples/project-tracker/pom.xml     <version> -- the sample, its OWN product version
    samples/project-tracker/pom.xml     the <version> of its dependency on `partitioning`

The third is the one that drifts, and it drifts *quietly*. The sample is deliberately a
standalone project -- the view an external developer gets -- so it is not a module of this
reactor and it pins the framework as an ordinary released artifact. Bump the framework and
forget the sample, and nothing breaks: the old release is still on GitHub Packages, so the
sample keeps building and keeps demonstrating the *previous* version. There is no error to
notice. Only an equality check notices.

The sample's own <version> is deliberately NOT checked against the framework's. It is a separate
product with its own groupId; coupling the two would be inventing a rule nobody asked for.
"""

import argparse
import os
import shutil
import sys
import tempfile
import xml.etree.ElementTree as ET

MAVEN_NS = "http://maven.apache.org/POM/4.0.0"
NS = {"m": MAVEN_NS}

FRAMEWORK_GROUP = "com.humanfactor.emf"
FRAMEWORK_ARTIFACT = "partitioning"

ROOT_POM = "pom.xml"
SAMPLE_POM = os.path.join("samples", "project-tracker", "pom.xml")


def framework_version(repo):
    """The version this project publishes: the root pom's own <version>."""
    project = ET.parse(os.path.join(repo, ROOT_POM)).getroot()
    version = project.find("m:version", NS)
    if version is None or not (version.text or "").strip():
        raise GateError("%s states no <version>" % ROOT_POM)
    return version.text.strip()


def sample_pin(repo):
    """The version the sample pins its dependency on the framework at."""
    project = ET.parse(os.path.join(repo, SAMPLE_POM)).getroot()
    for dependency in project.iterfind(".//m:dependencies/m:dependency", NS):
        group = dependency.findtext("m:groupId", default="", namespaces=NS).strip()
        artifact = dependency.findtext("m:artifactId", default="", namespaces=NS).strip()
        if group == FRAMEWORK_GROUP and artifact == FRAMEWORK_ARTIFACT:
            version = dependency.findtext("m:version", default="", namespaces=NS).strip()
            if not version:
                raise GateError(
                    "%s depends on %s:%s without a <version>; the sample is standalone and has no "
                    "parent to inherit one from" % (SAMPLE_POM, FRAMEWORK_GROUP, FRAMEWORK_ARTIFACT))
            return version
    raise GateError(
        "%s does not depend on %s:%s at all; the sample exists to demonstrate consuming it"
        % (SAMPLE_POM, FRAMEWORK_GROUP, FRAMEWORK_ARTIFACT))


class GateError(Exception):
    """A drift, or a pom that cannot be read as one."""


def check(repo, tag=None):
    """Returns the list of failures; empty means every stated version agrees."""
    failures = []
    stated = framework_version(repo)

    pinned = sample_pin(repo)
    if pinned != stated:
        failures.append(
            "the sample pins %s:%s at %s, but this project publishes %s.\n"
            "    %s says %s\n"
            "    %s says %s\n"
            "  The sample is standalone on purpose, so nothing bumps it for you and nothing fails "
            "without this check: the older release still resolves, and the sample would quietly "
            "demonstrate it."
            % (FRAMEWORK_GROUP, FRAMEWORK_ARTIFACT, pinned, stated,
               ROOT_POM, stated, SAMPLE_POM, pinned))

    if tag is not None:
        wanted = tag[1:] if tag.startswith("v") else tag
        if wanted != stated:
            failures.append(
                "the release is tagged %s but %s states %s; a published version number cannot be "
                "taken back, so the two must agree before anything is deployed."
                % (tag, ROOT_POM, stated))

    return failures


def self_test(repo):
    """Injects each drift this gate exists to catch, and insists the gate catches it."""
    stated = framework_version(repo)
    print("self-test against the stated version %s" % stated)

    cases = [
        ("the sample's pin on the framework",
         SAMPLE_POM,
         '<artifactId>%s</artifactId>\n      <version>%s</version>' % (FRAMEWORK_ARTIFACT, stated),
         '<artifactId>%s</artifactId>\n      <version>0.0.0-drifted</version>' % FRAMEWORK_ARTIFACT,
         None),
        ("a tag that does not match the pom",
         None, None, None, "v0.0.0-drifted"),
    ]

    ok = True
    for name, path, before, after, tag in cases:
        with tempfile.TemporaryDirectory() as scratch:
            copy = os.path.join(scratch, "repo")
            shutil.copytree(repo, copy, ignore=shutil.ignore_patterns("target", ".git"))
            if path is not None:
                full = os.path.join(copy, path)
                text = open(full, encoding="utf-8").read()
                if before not in text:
                    print("  %-40s CANNOT INJECT (the pom's shape changed)" % name)
                    ok = False
                    continue
                open(full, "w", encoding="utf-8").write(text.replace(before, after, 1))
            detected = bool(check(copy, tag=tag))
            print("  %-40s %s" % (name, "ok" if detected else "NOT DETECTED"))
            ok = ok and detected

    if not ok:
        print("\na rule failed to detect its own injection; this gate is not guarding what it claims")
        return 1
    print("\nevery rule detected its injection against the stated version %s" % stated)
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--tag", help="the release tag to check the pom against, e.g. v1.0.1")
    parser.add_argument("--repo", default=".", help="the repository root (default: .)")
    parser.add_argument("--self-test", action="store_true",
                        help="inject each drift and insist the gate catches it")
    args = parser.parse_args()

    try:
        if args.self_test:
            return self_test(args.repo)
        failures = check(args.repo, tag=args.tag)
    except (GateError, ET.ParseError, OSError) as unreadable:
        print("::error::%s" % unreadable)
        return 1

    if failures:
        for failure in failures:
            print("::error::%s" % failure)
        return 1

    stated = framework_version(args.repo)
    if args.tag:
        print("every stated version agrees on %s and the tag %s" % (stated, args.tag))
    else:
        print("every stated version agrees on %s" % stated)
    return 0


if __name__ == "__main__":
    sys.exit(main())
