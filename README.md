# Skil

A desktop app for the agent skills in `~/.agents/skills`. It shows each skill's source, version and files, checks it
against the [Agent Skills spec](https://agentskills.io/specification) and its entry in `~/.claude/skills`, and can add,
edit, link and remove skills.

- Skills added from a repository or folder are recorded in `~/.agents/.skill-lock.json`, in the format the `skills` CLI uses.
- Removed skills and replaced copies go to the Trash. Symlinks are deleted without touching their target.
- Skills in the lock file are updated from their repository or folder. Skills that match the `android` CLI's catalog in
  `~/.android/cli/skills` are updated with `android skills update`, which covers every agent that has them; Claude's
  symlink is restored afterwards, because the CLI replaces it with a copy.
- Updates are checked at launch and with "Check for updates". An edited skill goes to the Trash before it is replaced.
- `~/.claude/skills/synced` is managed by Claude and is left out.

Shortcuts: ⌘F search, ⌘N add, ⌘E edit, ⌘S save, ⌘R refresh, ↑/↓ move through the list.

## Install

Download the disk image for your Mac from the repository's Releases page, `arm64` for Apple silicon or `x64` for Intel, and drag Skil to
Applications. macOS 11 or newer.

Builds that aren't notarized are blocked the first time they are opened. To allow Skil, open System Settings > Privacy &
Security and choose "Open Anyway".

## Development

This is a Kotlin Multiplatform project targeting Desktop (JVM), built with
the [Kotlin Toolchain](https://kotlin-toolchain.org/dev/).

- [/desktopApp](./desktopApp) contains the desktop (JVM) application.
- [/shared](./shared) holds the code shared across your applications — Compose UI, business logic, and platform-specific
  implementations. [src](./shared/src) is for common code; the sibling `src@<platform>` folders (for example
  `src@android`) hold code compiled only for the platform named in the folder.

The `kotlin` (macOS/Linux) and `kotlin.bat` (Windows) scripts in the project root are self-bootstrapping wrappers for
the Kotlin Toolchain: they download the pinned toolchain version on first use, so no separate installation is required.
Build the whole project with `./kotlin build`.

### Running

Use the run configurations provided by the run widget in your IDE's toolbar. You can also run each module from the
command line:

- Desktop app: `./kotlin run -m desktopApp`

### Testing

Run the project's tests with `./kotlin test`, or `./kotlin test -m <module>` for a single module.

To save screenshots of the main screens, point `SKIL_HOME` at a *copy* of a home folder with skills in it and
`SKIL_SHOTS` at an output folder when running the tests.

### Releasing

`scripts/bump.sh` tags the next version and pushes the tag. The [Release workflow](./.github/workflows/release.yml) then
runs the tests, builds a disk image for each architecture and publishes them as a GitHub release.

```sh
scripts/bump.sh          # 1.2.3 -> 1.2.4
scripts/bump.sh minor    # 1.2.3 -> 1.3.0
scripts/bump.sh major    # 1.2.3 -> 2.0.0
scripts/bump.sh 1.5.0    # exactly this version
```

The tag is the only place the version is stored. The app reads it from its launcher and shows it at the bottom of the
sidebar. The first release is 1.0.0, because macOS packages can't have a major version of 0.

To sign and notarize releases, add these repository secrets. Without them the app is signed ad hoc.

| Secret | Value |
|---|---|
| `MACOS_CERTIFICATE` | Developer ID Application certificate with its key, as a base64 encoded .p12 |
| `MACOS_CERTIFICATE_PASSWORD` | Password of the .p12 |
| `APPLE_ID` | Apple Account email |
| `APPLE_TEAM_ID` | Team ID |
| `APPLE_APP_PASSWORD` | App-specific password for that account |

To build a disk image locally, run `scripts/package-macos.sh 1.0.0`. It ends up in `build/dist`. The script removes unused
code with R8, links a Java runtime with only the modules the app needs, and keeps only this Mac's Skiko library. After
changing dependencies, check the result with `scripts/smoke-test-macos.sh build/package/arm64/Skil.app`.

The icon is [icon.svg](./packaging/macos/icon.svg). Run `packaging/macos/make-icon.sh` after changing it.

---

Learn more
about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html), [Kotlin Toolchain](https://kotlin-toolchain.org/dev/), [Compose Multiplatform](https://kotlinlang.org/compose-multiplatform/).
