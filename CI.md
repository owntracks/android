# CI pipelines / flow

OwnTracks Android uses Github Actions to build, test and release.

## jobs

### Build, test & lint

Assembles the debug and release variants of both GMS and OSS flavours. Also compiles the test sources, then runs the unit tests (with coverage) and the Android lint.

### F-Droid scan

Runs the [F-Droid server scanner](https://gitlab.com/fdroid/fdroidserver) against the OSS Release APK to make sure that no non-free components snuk into the release.

### UI tests

Runs the espresso tests. Can be parameterized over which flavour to run (OSS/GMS), parallelism, the Android API version of the emulator to use. Uploads coverage to [CodeCov](https://app.codecov.io/gh/owntracks/android)

### Publish to Play Store

Uploads the release bundle of the GMS flavour to the Google Play Store internal testing track.

## Workflows

Three main workflows:

1. `Build and Test` runs the `build-test-lint`, `fdroid-scanner`, `espresso-test` (matrixed across oss/gms flavours) and `publish-to-play-store` jobs. Triggered on every commit to `master` that changes the source.
2. `Android Release` pulls the appropriate secrets and then assembles a `release` variant of the `gms` flavour, before uploading to the right Google Play Store track.
3. `Close stale issues and PRs` closes open issues that are waiting a response and haven't received one in a while.

## Pull requests

`PR Checkpoint Status` is the check `master` requires before merging.

- **Build, unit tests and lint** run automatically on every push to a PR that touches the source (`pull-requests.yaml`), and that run sets `PR Checkpoint Status`. PRs that don't touch the source get a no-op pass from `non-test-prs.yaml`. Fork PRs are covered too, though a first-time contributor's run needs approving.
- **Espresso tests** only run when an org member comments on the PR (`pull-request-comment.yaml`): `/run-espresso-tests` (or `/run-tests`) for the full suite, `/run-small-espresso-tests` for just the `@SmallTest` ones. The result shows on the PR as the `Espresso Tests` check, which isn't required for merging.
- The merge queue re-runs build, unit tests and lint on the merged result (`merge-group.yaml`).

## Github Actions jobs

There's 3 GHA workflows that help manage PRs and releases.

### Android Release

Stable releases are tagged with `just release vX.Y.Z`, which commits the matching `latest-version.yaml` first. This workflow fails a stable tag if that file doesn't match the release, before anything is built or promoted.

Triggered by a version tag, this workflow creates a Github Release, fetches the APKs from the corresponding CircleCI workflow and attaches them to the release, and finally promotes the Play Store build between either internal and beta, beta and production or internal and production (depending on whether it's a beta tag or not).
