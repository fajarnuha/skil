# Signing and notarization

Without a Developer ID certificate, releases are signed ad hoc and not notarized. macOS blocks such an app the first time
it is opened, until it is allowed under System Settings > Privacy & Security > "Open Anyway".

To sign and notarize releases, join the [Apple Developer Program](https://developer.apple.com/programs/) and add these
repository secrets. The [Release workflow](../.github/workflows/release.yml) uses them from the next tag on.

| Secret | Value |
|---|---|
| `MACOS_CERTIFICATE` | Developer ID Application certificate with its key, as a base64 encoded .p12 |
| `MACOS_CERTIFICATE_PASSWORD` | Password of the .p12 |
| `APPLE_ID` | Apple Account email |
| `APPLE_TEAM_ID` | Team ID |
| `APPLE_APP_PASSWORD` | App-specific password for that account |

With only the first two, the app is signed but not notarized, so macOS still blocks it.

To do the same locally, set `SIGN_IDENTITY` and `NOTARY_PROFILE` for `scripts/package-macos.sh`. The top of the script
explains both.
