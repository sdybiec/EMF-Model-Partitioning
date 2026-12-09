---
# The browser tab reads "<title> - Tessera"; "Tessera" here would repeat the site name.
title: Large EMF models, one tile at a time
description: Large EMF models, one tile at a time.
hide:
  - navigation
  - toc
---

<!-- The docs site's home page (mkdocs.yml). The rest of docs/ reads on GitHub as well; this page is
     written for the site, which fills in {{ tessera_version }} from pom.xml. -->

# Tessera { .tx-sr-only }

<div class="tx-hero" markdown>

![Tessera: Large EMF models, one tile at a time.](brand/tessera-logo-light.svg#only-light)
![Tessera: Large EMF models, one tile at a time.](brand/tessera-logo-dark.svg#only-dark)

Tessera makes EMF's XMI persistence scale by **partitioning** one large model into many small,
independently loaded resources, along its containment hierarchy and transparently to the code that
uses it. Like tiles in a mosaic, each partition is a disjoint piece of one complete whole, loaded
only when it is touched.
{ .tx-hero__pitch }

[Start the tutorial](tutorial.md){ .md-button .md-button--primary }
[Read the overview](overview.md){ .md-button }

</div>

## Why partition

<div class="grid cards tx-grid-2" markdown>

-   :material-memory: **Big models become usable**

    You no longer need the whole model in memory to use any part of it: partitions load on first
    touch.

-   :material-content-save-edit-outline: **Edits stay cheap**

    A small change re-saves only the partition it touched.

-   :material-gauge: **Memory is bounded**

    Unused partitions are evicted under a configurable budget.

-   :material-puzzle-check-outline: **Applications don't change**

    The partition layout is transparent to ordinary EMF code.

</div>

## Add it to your build

Tessera builds with Maven on Java 17+, on Eclipse EMF. Releases are published to Maven Central,
so the dependency is all you add: no repository entry, no token.

```xml
<dependency>
  <groupId>com.humanfactor.emf</groupId>
  <artifactId>partitioning</artifactId>
  <version>{{ tessera_version }}</version>
</dependency>
```

## Find your way

<div class="grid cards" markdown>

-   :material-school-outline: **[Tutorial](tutorial.md)**

    The core loop on a generated model: designate boundaries, partition, load cold, bound memory,
    edit and re-partition.

-   :material-tune-variant: **[Configuration & operations](configuration-guide.md)**

    Bounding memory, choosing granularity, eviction policies, multi-model servers, and what to
    monitor.

-   :material-sitemap-outline: **[Architecture](architecture.md)**

    The components and the five flows (partition, cold resolve, save, evict, promote), drawn.

-   :material-state-machine: **[How Tessera manages partitions](partitions.md)**

    The records Tessera keeps, a partition's lifecycle, the files and sidecars, and the rules it keeps.

-   :material-file-document-outline: **[Specification](emf-model-partitioning-spec.md)**

    The full design, from the conceptual overview (§0) to the implementation (§1 onward).

-   :material-scale-balance: **[Decision records](adr/README.md)**

    Why the design is the way it is, one decision at a time.

-   :material-api: **[API reference](api/index.html)**

    The Javadoc for `com.humanfactor.emf.partitioning`.

</div>
