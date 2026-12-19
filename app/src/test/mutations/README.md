# Upgrade mutations

Run `python3 path/to/mutations/mutate.py` for this repository. In sibling `macos`,
`android` and `ios` repositories, append `all` to run every platform sequentially.
Set `SOURCE_COPY_ROOT` to their parent when they are elsewhere. Worktrees are read
only; each mutation changes a scratch copy and restores it after execution.

`--only NAME` (or comma-separated names) and `--seed N` replay selected mutations.
Without a seed, each platform first passes all 3,000 seeds; every mutation must
then fail an assertion that reports `UPGRADE_SEED`. A compiler failure, missing
anchor or no-op reversion fails the run instead of counting as a catch. The
historical iOS answer reversion is pinned to `f68d6f5`, never `HEAD`.

Set `MUTATION_WORK` and `MUTATION_EVIDENCE` to retain scratch copies and logs in
specific directories. The runner prints the evidence directory and records
baseline results, source/model/mutant SHA-256 hashes, failing seeds and test logs.
All 56 distinct review mutations are retained: 35 desktop, 10 Android and 11 iOS.
The desktop set includes all 11 round-11 reversions, including the five that
escaped the old model: orphan sequence identity, fence transitions, candidate
peer ownership, peer begin activation and snapshot numeric validation.

Baselines live only in `baselines.json`, with `passed` and `failure_seed` fields;
they never have a `caught` field. A failed baseline skips that platform's
mutations and fails the run. Only actual mutation runs enter `results.json`.
The iOS model disables automatic heartbeats and drives ticks on its injected
clock. `UPGRADE_SEED=2964` also prints its complete action trace for comparison.

Desktop requires Node and the repository's installed dependencies. Hosted phone
models require Xcode command-line tools for Swift, or Java 17+ and the cached
Kotlin/JUnit/JSON/OkHttp jars for Android (`JAVA_HOME`, `GRADLE_USER_HOME`). The
hosted harness replaces platform storage, dispatch, URLSession and native RTC;
it does not replace the required Gradle and iOS simulator suites. It never
contacts the relay, opens a browser, or creates a device. Desktop network tests
use the reserved-port guard in `tests/support/reserved-ports.mjs`.
