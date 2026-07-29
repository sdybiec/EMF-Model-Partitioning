# Rendered architecture diagrams

These PNGs are the rendered form of the mermaid diagrams in
[`../architecture.md`](../architecture.md). The guide shows each PNG as its primary image (so it
renders on any viewer, not only ones that support mermaid) with the mermaid **source of truth** kept
in a collapsible `<details>` block right below it.

To regenerate after editing a diagram's mermaid source in `architecture.md`, render the fenced blocks
with [mermaid-cli](https://github.com/mermaid-js/mermaid-cli) — for example:

```bash
# extract the fenced ```mermaid blocks from architecture.md into N-name.mmd files, then:
npx -y @mermaid-js/mermaid-cli -i <block>.mmd -o docs/diagrams/<block>.png -b white -s 2
```

Keep the file names in step with the image references in `architecture.md`
(`1-component-overview.png`, `2-flow1-partitioning.png`, …). The `-b white` (white background) and
`-s 2` (2× scale) flags match how the committed PNGs were produced.
