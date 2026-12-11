# Releasing Tessera

Four steps, and only one of them is irreversible.

```
mvn -Pbump -Dnewversion=X.Y.Z validate     # 1. state the new version everywhere
git commit -am "chore: state version X.Y.Z everywhere, ahead of the vX.Y.Z tag"
java tools/VersionGate.java --tag vX.Y.Z   # 2. prove every place agrees
git push origin vX.Y.Z                     # 3. the irreversible one
                                           # 4. publish the draft release
```

The same two commands release Sonoteca, Vellum and Cambium, which is the point of
their being spelled this way: a maintainer who has released one of the four can
release any of them without reading its repository first.

## Why the bump comes first

**A tag is a claim about a commit, not an instruction to mutate one.**
`tools/VersionGate.java` refuses unless every place this project states a version
already says what the tag says, so a release is a thing you can inspect before it
exists: the bump commit is reviewable, revertable, and identical in content to
what the tag will point at. The `Release` workflow runs the same gate before it
publishes anything, so step 2 is a rehearsal rather than a courtesy.

Both ways of triggering the workflow end in the same place — push a `v*` tag, or
Actions → Release → Run workflow with the version — and on manual dispatch the
workflow creates the tag itself.

## The two places a version is stated

1. `pom.xml` — this project's own `<version>`.
2. `samples/project-tracker/pom.xml` — the standalone sample's `<version>` on its
   dependency on `partitioning`.

They cannot be one Maven property. The sample is deliberately **not** a module of
this reactor: it is the view an external developer gets, resolving the framework
from a repository the way they would. So no reactor-wide plugin reaches it, and —
this is the part worth internalising — **nothing fails when it is left behind.**
The previous release still resolves, so the sample keeps building and keeps
demonstrating the old version, in a repository whose whole purpose is to show
people how to consume the current one.

The sample's own `<version>` is **not** bumped. It is a separate product with its
own cadence, and coupling the two would invent a rule nobody asked for.

## What each half guarantees

**The bump saves the edits. The gate is what makes a wrong version
unreleasable.** Worth stating because the profile looks stronger than it is: one
anchored expression moves both surfaces, so there is no second mechanism to drift
from the first — but reorder either dependency element so `<version>` precedes
`<artifactId>` and the expression silently matches one file, with a successful
build and no warning. That case is measured, and the gate catches it. Never skip
step 2 on the grounds that step 1 reported success.

`java tools/VersionGate.java` takes no arguments to check the working tree,
`--tag vX.Y.Z` to also check a tag, and `--self-test` to inject every drift it
claims to catch and fail if one goes undetected. It is single-file Java rather
than a script because a JDK is a build prerequisite here by definition, and a
release gate that cannot run on a maintainer's machine is a gate that gets
skipped on the one commit where being wrong cannot be undone.

## Release notes

Write them before the tag if you want to keep them: create the release on GitHub (Releases → Draft a new
release, choosing the tag `vX.Y.Z` to be created on publish, or as a draft), and paste the notes. When the
tag's `Release` workflow finds a release for its tag, a draft or one already published, it attaches the jar
and leaves the notes as written. With no release for the tag, it makes one, with GitHub's generated list of
the pull requests merged since the last release, which you can then edit.

## After the tag

A published release version is immutable on GitHub Packages. If a release is
wrong, the fix is `X.Y.Z+1`, never a re-push of `X.Y.Z`.

A second run for a version that is already on GitHub Packages (the tag pushed
again, or the run started again after a later step failed) skips the deploy,
builds and tests, and still attaches the jar to the release. The run's log says
so in a notice. The package already there is the one people resolve, so a second
run is only for the jar and the release, never for changed code.

## Publish to Maven Central

Once the Release workflow has published a tag, the same version can go to **Maven
Central**, where anyone resolves it with no repository entry and no token. Run
**Publish to Maven Central** (Actions → Publish to Maven Central → Run workflow)
and pick the release's tag `vX.Y.Z` under *Use workflow from → Tags*. It refuses
any ref that is not a `vX.Y.Z` tag, runs the same VersionGate as the Release
workflow, skips a version Central already has, and builds the pom's `central`
profile: the jar plus a sources jar, a javadoc jar and GPG signatures, uploaded
through the Central Portal (<https://central.sonatype.com>) with
`central-publishing-maven-plugin`.

The validated deployment then waits in the Portal: open *Publishing →
Deployments* and click **Publish** on "Tessera X.Y.Z". Tick the workflow's
`auto_publish` to skip that click. It reaches `repo1.maven.org` within about 30
minutes.

**Central versions are permanent**, more so than GitHub Packages: a published
version can never be changed, deleted or re-published. **The sources jar makes
the source public**, whatever the repository's visibility.

### One-time setup

The groupId `com.humanfactor.emf` publishes under the **`com.humanfactor`**
namespace, which is already verified for ModelForge, so the Portal account,
namespace, user token and signing key are ModelForge's (its RELEASING.md,
"Publish to Maven Central"). Tessera only needs the four repository secrets
(Settings → Secrets and variables → Actions), with the same values as
ModelForge's:

| Secret | Value |
| --- | --- |
| `CENTRAL_TOKEN_USERNAME` | the Portal user token's username (not your Portal login) |
| `CENTRAL_TOKEN_PASSWORD` | the Portal user token's password |
| `GPG_PRIVATE_KEY` | `gpg --armor --export-secret-keys KEY_ID` |
| `GPG_PASSPHRASE` | that key's passphrase |

The workflow checks all four first and names any that are missing.

### Rehearse without uploading

To see exactly what would be uploaded, build and sign the bundle locally with
your own key and no upload:

```sh
mvn -Pcentral -DskipTests -DskipUpload=true deploy
unzip -l target/central-publishing/central-bundle.zip
```

The plugin wants a `<server>` with id `central` in `~/.m2/settings.xml` even
then; dummy credentials do.
