# Space Screensaver for Android TV / Google TV

A quiet screensaver for your TV: random pictures from the [NASA Image and Video Library](https://images.nasa.gov),
a slow zoom, and just two pieces of text. The **title, credit and date** of the picture sit bottom-left, the **time**
sits in the opposite corner (top-right). No date next to the clock, no menus, no ads.

![Milky Way map](docs/screenshot-milky-way.jpg)
![Cosmic jets](docs/screenshot-cosmic-jets.jpg)

- Hubble, Webb, Spitzer, Chandra, planets, galaxies, nebulae, aurorae and more, picked at random from a curated list of topics.
- Every picture is kept for a minute, with a slow zoom and a 3 second cross-fade.
- Pictures are downloaded once and cached on the TV (about 40 of them, refreshed every few days), so it also works offline.
- Typography: [Manrope](https://github.com/sharanda/manrope) in three light weights, bundled. The text drifts a few pixels over time
  so nothing burns into the panel, and a soft shade keeps it readable on bright pictures.
- Uses the TV's 12/24 hour setting and its language for the date.
- Free, open source (MIT), no analytics, no account, no developer account needed to install it.

## Install

You need the APK from the [Releases](../../releases) page (`space-screensaver-<version>.apk`; a `.sha256` file sits next to it).

**On the TV** (easiest): install the free *Downloader* app, open it, type the APK's direct URL, install, and allow
"Install unknown apps" for Downloader when the TV asks.

**With a computer** (adb): turn on *Developer options → USB/Network debugging* on the TV, then

```sh
adb connect <tv-ip>:5555
adb install space-screensaver-<version>.apk
```

## Turn it on

Open the app once (*Space Screensaver* in your app row). It shows whether it is selected, and its button opens the TV's
screensaver settings. On most TVs: **Settings → Device Preferences → Screen saver → Space Screensaver**.

![The app screen](docs/screenshot-app.jpg)

If the TV does not list it, or only offers its own choices (some Google TV builds), select it from a computer:

```sh
adb shell settings put secure screensaver_components app.spacesaver.tv/.SaverService
```

**TCL and some other brands** block screensavers from apps that were not installed by the maker. If the screensaver never starts
(the log shows `forbid bind service` / `OP_AUTO_START`), allow it once:

```sh
adb shell cmd appops set app.spacesaver.tv AUTO_START allow
```

To start it sooner while testing, lower the TV's wait time under *Screen saver → Start after*.
To go back, pick the old screensaver in the same menu, or `adb uninstall app.spacesaver.tv`.

## Compatibility

Written for **Android 5.0 and newer (API 21+)**, so it targets Android TV, Google TV, and plain Android boxes of most brands.
It has no native code (works on 32 and 64 bit ARM and x86), needs no Google services, and adapts to small memory
(low-RAM TVs decode the pictures at half size). It only asks for the INTERNET permission.

| Device | Status |
|---|---|
| TCL Smart TV Pro, Android 14 | **Tested** (needs the `AUTO_START` command above) |
| Other Android TV / Google TV (Sony, Philips, Xiaomi, Hisense, Nvidia Shield, Chromecast with Google TV, ...) | Expected to work, **not tested**. Newer Google TV builds may need the `adb` selection above. |
| Fire TV | **Not tested.** Fire OS has no screensaver picker for third-party apps; setting it over adb may work, or may not. |
| Android versions below 8 | Built for them (no newer APIs, fonts and layout have fallbacks) but **not tested**. |

If it works, or fails, on your TV, please open an issue with the brand, model and Android version.

## How it works

- `Deck` fetches picture metadata from `images-api.nasa.gov` and the originals from `images-assets.nasa.gov`, keeps only landscape
  pictures that are at least 1600 px wide from science centers (JPL, Goddard, Ames, Marshall, Stennis, STScI, Chandra), skips
  pictures whose title is just a file number, downsizes them to 1920 px and stores them in the app's cache. It only runs while the
  screensaver is showing.
- `SaverView` draws everything with plain Canvas (no libraries): picture with slow zoom and pan, shades, caption, clock.
  It decodes the next picture on a background thread, so there is no stutter at the switch.
- The app talks to those two NASA hosts only. It sends no personal data and has no analytics.

Tune it in the source: topics and cache size are at the top of `Deck.java`, the slide time, fade and frame rate at the top of `SaverView.java`.

## Build from source

You need a JDK (11+) and the Android SDK command-line tools with `platforms;android-34` and a `build-tools` package
(e.g. `sdkmanager "platforms;android-34" "build-tools;34.0.0"`). No Gradle, no Android Studio.

```sh
./build.sh                  # debug build -> build/space-screensaver-debug.apk
./build.sh install          # same, and install it over adb (ADB_TARGET=<tv-ip>:5555)
```

### Making a release

```sh
tools/make-release-key.sh   # once: creates the signing key in ~/.config/space-screensaver (outside the repo). BACK IT UP.
echo 1.0.1 > VERSION        # bump the version
./build.sh release          # -> dist/space-screensaver-<version>.apk and .sha256
```

Attach the APK and the `.sha256` to a GitHub release. Updates only install over the same key, so keep the key file and its password safe.
Never commit `*.keystore` or `*.pass` (they are in `.gitignore`).

### GitHub Actions

`.github/workflows/build.yml` builds a debug APK on every push and pull request (download it from the run's *Artifacts*).

To let it also publish signed releases, add two repository secrets (*Settings → Secrets and variables → Actions*):

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | `base64 -i ~/.config/space-screensaver/release.keystore` (copy the output) |
| `RELEASE_KEYSTORE_PASSWORD` | the contents of `~/.config/space-screensaver/release.pass` |

Then bump `VERSION`, commit, and push a matching tag: `git tag v1.0.1 && git push --tags`. The workflow checks that the tag matches
`VERSION`, builds and signs the APK, and creates a GitHub release with the APK and its `.sha256`. Without the secrets it only warns,
so you can also keep the key on your own machine and upload releases by hand.

## Support

If you like it, you can [buy me a coffee](https://buymeacoffee.com/mrsidd). Thank you!

[![Buy me a coffee](https://img.shields.io/badge/buy%20me%20a%20coffee-mrsidd-ffdd00?logo=buymeacoffee&logoColor=black)](https://buymeacoffee.com/mrsidd)

## Credits and licence

Code: MIT, see [LICENSE](LICENSE). Pictures are downloaded from NASA at runtime and are not part of this repository; this app is
not affiliated with or endorsed by NASA. Fonts and the details are in [NOTICE.md](NOTICE.md).
