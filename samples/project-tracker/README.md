# Tessera Sample — Project Tracker

A **standalone** application that uses [Tessera](../../README.md) to partition its own EMF model.
Unlike the in-repo [`examples` tutorial](../../docs/tutorial.md) — which lives inside the framework
build — this is a *separate project*: its own `groupId` (`com.example`), its own domain metamodel
(`model/tracker.ecore`), and Tessera pulled in as an ordinary Maven **dependency**. It is the view an
external developer gets, and it doubles as a copyable starting point.

## Domain

A tiny project tracker: a `Portfolio` contains `Project`s, each `Project` contains `Task`s, and a
`Task` can `dependsOn` other tasks — including tasks in **other** projects. Partitioning fragments on
`Portfolio.projects` (one file per project), so a cross-project `dependsOn` becomes a real
cross-partition reference.

## Build & run

Tessera isn't on Maven Central yet, so install it into your local repository first, then build here:

```bash
# 1. install the framework artifact (from the repo root)
cd ../..
mvn -q install -DskipTests

# 2. build, test, and run the sample (from this directory)
cd samples/project-tracker
mvn -q package        # compiles + runs TrackerAppTest
mvn -q exec:java      # runs com.example.tracker.app.TrackerApp
```

`TrackerApp` partitions the model to disk, reads it back **cold** (only the partitions it touches
load — resolving a cross-project dependency pulls in just the two projects involved, not the whole
model), and finally grows the model and saves just the new partition.

## What to copy for your own project

1. **Depend on the artifact** — the single dependency in [`pom.xml`](pom.xml).
2. **Bring your metamodel** — `model/tracker.ecore`. The generated code under
   `src/main/java/com/example/tracker` is checked in (standard EMF practice), produced from
   `model/tracker.genmodel`. After editing the `.ecore`, regenerate with
   `mvn -q -Pcodegen generate-sources`, which runs the
   [ModelForge](https://github.com/sdybiec/ModelForge) Maven plugin. It is on GitHub Packages, so it
   needs a `read:packages` token in `~/.m2/settings.xml` under the server id `github-modelforge`
   (see [CONTRIBUTING.md](../../CONTRIBUTING.md#regenerating-the-tutorial-model)).
   - The genmodel sets **`containmentProxies="true"`**. This is required for any *generated* model
     you intend to fragment: it makes containment references cross-document-capable so a child can
     live in its own partition file while its parent keeps a resolvable link. Without it Tessera
     fails fast at partition time. (See the [tutorial](../../docs/tutorial.md) §0.)
3. **Wire the manager** — register the package, set a `PartitioningStrategy` naming your
   fragmenting containment, and call `partition(...)`, `resolve`/typed navigation, and `save()`.
   See [`TrackerApp`](src/main/java/com/example/tracker/app/TrackerApp.java).
