# Antigravity /goal — HushFeed One-to-One Rebuild

/goal Rebuild this project to match the pinned upstream HushFeed v0.86.0 release one-to-one for global TikTok 48.0.4.

Start by reading `HUSHFEED_ONE_TO_ONE_REBUILD.md`. Treat it as the project contract.

## Non-negotiable requirements

- Target package: `com.zhiliaoapp.musically`.
- Target TikTok: 48.0.4, version code 2024800040.
- Pinned parity baseline: HushFeed v0.86.0, 158 published patches.
- Use the upstream HushFeed repository and its exact v0.86.0 source/bundle as the source of truth. Do not guess feature behavior from names.
- Use NexAlloy as a reference for appropriate LSPosed/runtime integration, but do not force patch-time DEX/resource/manifest changes into runtime hooks when that cannot reproduce the original behavior.
- Preserve the HushFeed-style settings experience inside TikTok.
- Implement all categories and all 158 release patches. Do not stop after Downloads or Feed.
- Work in batches of up to 20 independent patches, ordered by dependencies.
- No placeholder methods, fake switches, TODO-only implementations, or success logs standing in for working behavior.
- Do not mark a patch complete without implementation evidence and relevant tests.
- Do not ask the user to provide credentials, signing keys, or files that are already publicly available upstream. Never print or commit secrets.

## Execution plan

1. Fetch and pin upstream HushFeed v0.86.0. Record the exact tag/commit and archive checksums.
2. Parse `patches-list.json` and `patches-bundle.json`. Reconcile the published bundle count (158) against the source catalogue. Record any extra source-only entries separately; do not silently include them in the pinned release target.
3. Build a complete patch parity ledger with stable patch ID, category, display name, upstream source paths, implementation layer (patch-time/runtime/resources/settings), dependencies, status, tests and evidence.
4. Audit every existing file in this repository. Reuse code only after comparing it with upstream source and validating it. Remove or replace misleading stubs and duplicate/incorrect implementations.
5. Design the build so patch-time transformations and runtime hooks are separately represented and tested. The output must reproduce HushFeed behavior, not merely imitate its settings screen.
6. Implement every patch, with a maximum batch size of 20 independent patches per milestone. Update the ledger after each batch.
7. Add automated checks for catalogue coverage, missing implementation mappings, missing preferences/settings, invalid hook targets, duplicate IDs and unsupported TikTok builds.
8. Configure GitHub Actions to build with pinned JDK/Gradle/Android SDK versions. Run the workflow after each stable milestone. Fix failures rather than skipping checks.
9. Produce installable artifacts and retain mapping, audit, build and test reports.
10. Verify patch application against the exact TikTok 48.0.4 APK. Where a physical device is unavailable, report patch-application and static verification separately from device verification. Do not claim device testing without logs/evidence.
11. Continue through all categories until the parity ledger has no incomplete release patches. Review the full ledger and run the full build/test suite again.

## Required deliverables

- Complete source implementation.
- Exact 158-patch parity ledger with evidence.
- Buildable GitHub Actions workflow.
- Installable output artifact(s).
- Per-feature test report and known limitations.
- Final comparison report showing every upstream release patch and its matching implementation.

Do not finish by merely writing a plan. Execute the work, commit in coherent milestones, run CI, fix failures, and continue until the completion definition in `HUSHFEED_ONE_TO_ONE_REBUILD.md` is met. If a genuine external blocker remains, exhaust repository/upstream/CI alternatives first, then state the precise blocker and the work completed.
