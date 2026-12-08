# Pinned dependencies

A build must not change by itself. Gradle dependencies have exact versions in
`app/build.gradle.kts`; the Python packages inside the app (Chaquopy, Python 3.11)
are pinned there too, and `PinnedDependenciesTest` fails if one is left open.

| Python package | Version |
|---|---|
| yt-dlp | 2026.12.6 |
| certifi | 2026.11.20 |
| charset-normalizer | 3.5.3 |
| idna | 3.21 |
| requests | 2.34.2 |
| urllib3 | 2.8.0 |
| websockets | 17.4 |

## Updating yt-dlp

Sites change often, so yt-dlp needs updating now and then.

1. Pick the version from <https://pypi.org/project/yt-dlp/#history> and read its changelog.
2. Change the version in `app/build.gradle.kts` and in the table above. Check the
   package's requirements and move the others only if it asks for it.
3. Run **Build and check** in GitHub Actions.
4. Install the debug APK on a phone and try a few video pages and quality choices.
5. Publish a new release. To go back, restore the old version and release again.

## Native libraries

Release builds carry `arm64-v8a` code only (`ndk.abiFilters`): libtorrent4j, FFmpeg
and Python. CI checks the built APK for this.
