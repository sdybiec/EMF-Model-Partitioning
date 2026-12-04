#!/usr/bin/env python3
# SPDX-License-Identifier: EPL-2.0
"""Where a BookkeepingHotPaths session spends its time (docs/research/design-review.md, section 14).

Reads the output of `jfr print --events jdk.ExecutionSample --stack-depth 200 session.jfr` and prints, for the
reads (with the loads and evictions they cause) and for the saves, the share of main-thread samples whose stack
holds each kind of work. Shares are inclusive and overlap: a sample in the eviction pass's unload is in both.

    jfr print --events jdk.ExecutionSample --stack-depth 200 session.jfr > samples.txt
    python3 tools/research/bookkeeping_profile.py samples.txt
"""
import re
import sys

FRAME = re.compile(r'\s+[a-zA-Z_$][\w.$]*\.[\w$<>]+\(.*\)( line: \d+)?')

READS = {
    'EMF: parsing loaded partitions (XMI)': ['XMLLoadImpl.load'],
    'EMF: unloading evicted partitions': ['ResourceImpl.unload'],
    "Tessera's after-load bookkeeping, unloads it triggers included": ['DefaultPartitionManager.onPartitionLoaded'],
    '  the eviction pass, with its unloads': ['DefaultEvictionManager.onAdmission'],
    '  registry (root rekey and lookups)': ['PartitionRegistry.'],
    '  location index, in memory': ['LocationIndex.'],
    '  containing-partition hints': ['recordNestedPartitions'],
    '  catalog and sidecar shards': ['PartitionCatalog.', 'ShardedSidecar.'],
    '  lifecycle state': ['DefaultPartition.moveTo', 'DefaultPartition.state('],
    '  LRU touch': ['DefaultEvictionManager.touch('],
    'maintenance adapter: EMF notifications': ['NotificationDeltaSource.', 'EContentAdapter.'],
}
SAVES = {
    'inbound-reference scan of added objects (markInboundReferencesDirty)': ['markInboundReferencesDirty'],
    'EMF: serializing partitions (XMI)': ['XMLSaveImpl'],
    'reverse-index targets (interPartitionTargets)': ['interPartitionTargets'],
    'location index': ['LocationIndex.'],
    'sidecar shards: read, merge, write': ['ShardedSidecar.'],
    'eviction pass after the save': ['DefaultEvictionManager.'],
}


def main_thread_stacks(path):
    stacks, current, thread = [], None, None
    for line in open(path, encoding='utf-8'):
        if line.startswith('jdk.ExecutionSample'):
            if current is not None and thread == 'main':
                stacks.append(current)
            current, thread = [], None
        elif 'sampledThread' in line:
            thread = 'main' if '"main"' in line else 'other'
        elif current is not None and FRAME.match(line):
            current.append(line.strip())
    if current is not None and thread == 'main':
        stacks.append(current)
    return stacks


def has(stack, patterns):
    return any(any(p in frame for p in patterns) for frame in stack)


def report(title, stacks, buckets):
    print(f'{title}: {len(stacks)} samples')
    for name, patterns in buckets.items():
        share = sum(has(s, patterns) for s in stacks) / max(1, len(stacks))
        print(f'  {name:70s} {share:6.1%}')


def main():
    stacks = main_thread_stacks(sys.argv[1])
    reads = [s for s in stacks if has(s, ['ScenarioSupport.hotReads('])]
    saves = [s for s in stacks if has(s, ['ColdModel.save('])]
    report('Reads, with the loads and evictions they cause', reads, READS)
    own = [s for s in reads if has(s, ['DefaultPartitionManager.onPartitionLoaded']) and not has(s, ['ResourceImpl.unload'])]
    print(f"  {'Tessera after-load bookkeeping without the unloads':70s} {len(own) / max(1, len(reads)):6.1%}")
    rekey = [s for s in reads if has(s[:4], ['PartitionRegistry.rekeyRoot'])]
    print(f"  {'  of which PartitionRegistry.rekeyRoot scanning the registry':70s} {len(rekey) / max(1, len(reads)):6.1%}")
    report('Saves', saves, SAVES)


if __name__ == '__main__':
    main()
