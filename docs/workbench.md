# Tessera Workbench

For **developers** choosing how to partition a model, and **operators** checking a stored one. The workbench is a
set of read-only tools in the core library. This page covers phase 1, available from 2.3.0: a profile of how a model
would split under candidate fragmenting references, and an inspection of what a store holds. The full plan is in the
[workbench proposal](research/proposal-workbench.md).

Neither command writes to a store or changes a model. Both print text, and `--html` also writes one self-contained
page, with no scripts or external files, that you can keep or share.

## Running it

From a checkout of Tessera:

```bash
mvn -q compile exec:java -Dexec.mainClass=com.humanfactor.emf.partitioning.workbench.Workbench \
    "-Dexec.args=inspect /path/to/store"
```

From your own project, put Tessera and EMF on the classpath and run the same class:

```bash
java -cp "partitioning-2.3.0.jar:<EMF jars>" com.humanfactor.emf.partitioning.workbench.Workbench --help
```

The exit status is 0 on success, 1 when `inspect` has findings, and 2 on a usage or input error, so either command
can gate a script.

## Profile a model before partitioning it

`profile` loads a monolithic model and its metamodel, and reports how the model would split under each candidate
set of fragmenting containment references. It doesn't partition anything.

```text
workbench profile <model.xmi> <metamodel.ecore> [--fragment Class.reference]...
                  [--candidate name=Class.ref,Class.ref]... [--fine n] [--coarse n] [--html <file>]
```

- `--fragment` options together form one candidate, named `given`.
- Each `--candidate` names another, so one run compares several.
- References are written `Class.reference`, as in the metamodel, and must be containment references.

For each candidate it reports:

- **Partitions:** a partition starts at each root and at every object held by a candidate reference.
- **Sizes:** objects in each partition, as minimum, median, p90, maximum and mean, and as a histogram in the page.
- **Crossing references:** the share of cross-references whose target would sit in another partition. Following
  one of those loads the other partition. References that leave the model count as crossing.
- **Flags:** a median under `--fine` (default 30 objects) or over `--coarse` (default 1,000), partitions beyond
  them, more than half the cross-references crossing, or a single partition.

For example, on a library of 300 branches:

```text
candidate        partitions   median      max   crossing
given                   301       24      264      99.1%
shelves                2245        5       12      99.9%
books                  8212        1       57     100.0%
```

The thresholds are a starting point, not a rule. In Tessera's own study, read latency was best near 89 objects a
partition and several times worse at 10, while saves were cheapest at 1,000; see the
[whitepaper](research/whitepaper.md). The best choice depends on your workload, so treat the profile as a way to
narrow the candidates, then measure the ones left.

## Inspect a store

`inspect` reports what a Tessera store on the local file system holds, reading only its files.

```text
workbench inspect <store-directory> [--html <file>]
```

It reports:

- **The store:** the sidecar format its marker names, the number of partitions and their bytes, the objects (from
  the location index) and the sidecars' bytes.
- **Models:** for each, its partitions, bytes and objects, largest first.
- **Sidecars:** for each of the three, its shard files, bytes and entries. See [Sidecar shards](sidecars.md).
- **Partition sizes** and the largest partitions.
- **Findings,** where the files and the sidecars disagree:
    - a partition file with no catalog entry;
    - a catalog entry, or a location-index entry, with no partition file;
    - shard files still in the `.properties` format of a store from before 2.0.

A finding means the store and its indexes disagree, for example after a copy that missed files or a crash
outside Tessera's control. The inspection doesn't repair anything.

## From code

Both are plain APIs:

```java
StoreInspection.Report store = StoreInspection.inspect(Path.of("/path/to/store"));
StructureProfiler.Profile profile = new StructureProfiler()
        .profile("branches", resource.getContents(), Set.of(libraryPackage.getLibrary_Branches()));
String page = WorkbenchReport.html(List.of(profile));
```

`StoreInspection` is in `com.humanfactor.emf.partitioning.core`; the profiler, reports and command line are in
`com.humanfactor.emf.partitioning.workbench`.

## What's not here yet

Phase 1 profiles structure only. It doesn't measure latency or memory, and it reads only local stores, not S3.
Measuring candidates against a recorded workload is phase 2 of the [proposal](research/proposal-workbench.md).
