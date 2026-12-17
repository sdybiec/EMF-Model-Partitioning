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

The sample depends on a released Tessera, which Maven resolves from Maven Central, so it builds as
is:

```bash
mvn -q package        # compiles + runs TrackerAppTest
mvn -q exec:java      # runs com.example.tracker.app.TrackerApp
```

The pinned version moves with every release bump, so between the bump and the release it names a
version Central does not have yet. To build against the framework in this checkout, install it
into your local repository first: `(cd ../.. && mvn -q install -DskipTests)`.

`TrackerApp` partitions the model to disk, reads it back **cold** (only the partitions it touches
load — resolving a cross-project dependency pulls in just the two projects involved, not the whole
model), and finally grows the model and saves just the new partition.

## The editor harness

`src/main/java/com/example/tracker/provider` holds the EMF.Edit item providers generated from the genmodel: what an
editor built on EMF.Edit uses. `mvn -q -Pcodegen generate-sources` regenerates them with the model code.
`EditorHarnessTest` drives them as the generated editor would, on a model in one resource and on the same model under
Tessera, with and without an eviction budget, and writes what differs to `target/editor-harness/report.md`. What it
has found is in the [eviction-events proposal](../../docs/research/proposal-eviction-events.md), §9.

## What to copy for your own project

1. **Depend on the artifact** — the single dependency in [`pom.xml`](pom.xml).
2. **Bring your metamodel** — `model/tracker.ecore`. The generated code under
   `src/main/java/com/example/tracker` is checked in (standard EMF practice), produced from
   `model/tracker.genmodel`. After editing the `.ecore`, regenerate with
   `mvn -q -Pcodegen generate-sources`, which runs the
   [ModelForge](https://github.com/sdybiec/ModelForge) Maven plugin, resolved from Maven Central
   (see [CONTRIBUTING.md](../../CONTRIBUTING.md#regenerating-the-tutorial-model)).
   - The genmodel sets **`containmentProxies="true"`**. This is required for any *generated* model
     you intend to fragment: it makes containment references cross-document-capable so a child can
     live in its own partition file while its parent keeps a resolvable link. Without it Tessera
     fails fast at partition time. (See the [tutorial](../../docs/tutorial.md) §0.)
3. **Wire the manager** — register the package, set a `PartitioningStrategy` naming your
   fragmenting containment, and call `partition(...)`, `resolve`/typed navigation, and `save()`.
   See [`TrackerApp`](src/main/java/com/example/tracker/app/TrackerApp.java).
