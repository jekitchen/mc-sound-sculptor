# Development environment

This page lists everything needed to build, test and run Sound Sculptor from source. Update it whenever a tool or version is added or changed.

Last verified: 2026-12-19 on Windows 11. Both Minecraft targets (26.3 and 26.4) build to the same jar, and the unit tests, client game tests and compatibility smoke test pass on both.

## Tools to install

| Tool | Version | Required? | Why | Install |
| --- | --- | --- | --- | --- |
| JDK | **25** (Eclipse Temurin 25.0.5 used) | Required | Minecraft 26.3 and 26.4 require Java 25 (Mojang `javaVersion.majorVersion = 25`). Gradle, Loom and the dev client all run on it. | Windows: `winget install EclipseAdoptium.Temurin.25.JDK` · macOS: `brew install --cask temurin@25` · Linux: [adoptium.net](https://adoptium.net/) or your package manager |
| Git | any recent | Required | Source control | [git-scm.com](https://git-scm.com/) |
| Gradle | 9.8.2 | **Do not install** | Supplied by the Gradle wrapper (`gradlew` / `gradlew.bat`), which downloads the exact version on first run | — |
| IntelliJ IDEA (Community is fine) | 2025.3+ | Recommended | Best Fabric support; imports the Gradle project directly | [jetbrains.com/idea](https://www.jetbrains.com/idea/) |
| Minecraft Development plugin for IntelliJ | latest | Recommended | Mixin target checking, Fabric templates, `fabric.mod.json` support | IntelliJ → Settings → Plugins → "Minecraft Development" |
| GitHub CLI (`gh`) | latest | Optional | Opening PRs and reading CI results from the terminal | `winget install GitHub.cli` / `brew install gh`, then `gh auth login` |
| Python | 3.x | Optional | Only to regenerate the GUI icons with `tools/make_icons.py` (no packages needed) | [python.org](https://www.python.org/) |

You do not need a Minecraft install or account to build. `runClient` downloads the game and starts it in offline dev mode.

### Point Gradle at JDK 25

Gradle uses `JAVA_HOME`. If an older Java (8, 17 or 21) is first on your `PATH`, set `JAVA_HOME` to the JDK 25 folder:

- Windows (PowerShell, current user): `[Environment]::SetEnvironmentVariable('JAVA_HOME', 'C:\Program Files\Eclipse Adoptium\jdk-25.0.5.8-hotspot', 'User')`, then open a new terminal.
- macOS/Linux: `export JAVA_HOME=$(/usr/libexec/java_home -v 25)` (macOS) or the JDK path (Linux) in your shell profile.

In IntelliJ, also set File → Project Structure → SDK and Settings → Build Tools → Gradle → Gradle JVM to JDK 25.

## Libraries and versions (pinned in the repo)

All versions live in [`gradle.properties`](../gradle.properties), except the Gradle version, which lives in [`gradle/wrapper/gradle-wrapper.properties`](../gradle/wrapper/gradle-wrapper.properties). Check new versions at [fabricmc.net/develop](https://fabricmc.net/develop).

| Component | Version | Notes |
| --- | --- | --- |
| Minecraft | 26.3 (default) and 26.4, one jar for both (26.2 until 2026-11-17) | Unobfuscated, so code uses Mojang's official names (PRD A1) |
| Fabric Loader | 0.20.1 | |
| Fabric Loom (Gradle plugin) | 1.19.7 | Plugin id `net.fabricmc.fabric-loom`: the non-remapping Loom used for unobfuscated 26.x |
| Fabric API | 0.165.2+26.3, 0.169.3+26.4 | Built and tested against each supported Minecraft version; every build makes the same jar |
| Mixin | bundled with Fabric Loader | Config: `src/main/resources/soundsculptor.mixins.json`, package `soundsculptor.mc.mixin` |
| JUnit Jupiter | 6.1.3 | Pure-logic tests that run without Minecraft (PRD 7.6) |
| Gradle | 9.8.2 | Wrapper jar SHA-256 checked against Gradle's published checksum; CI re-validates it on every run |
| Mod Menu | 21.0.0 (26.3), 22.0.0-rc.1 (26.4) | Optional "suggests" dependency, compiled against, never bundled (repo `https://maven.terraformersmc.com/`) |
| Sodium, Iris, Sound Physics Remastered | 26.3: 0.9.3-beta.3, 1.11.7, 1.5.4 · 26.4: 0.9.4, 1.12.4, 1.5.4 | Only with `-Pcompat=true`, for the compatibility smoke test; from Modrinth's maven (`https://api.modrinth.com/maven`), pinned per version in `compatModVersions` in `build.gradle`. On 26.3 Sodium stays at beta.3 because beta.4 and later declare that they break Iris 1.11.7, the newest Iris for 26.3 |

## Common commands

Run from the repo root. On Windows use `gradlew` (cmd/PowerShell) or `./gradlew` (Git Bash).

| Task | Command |
| --- | --- |
| Build and test (Minecraft 26.3) | `./gradlew build` |
| Build and test on 26.4 | `./gradlew build -Pminecraft_version=26.4 -Pfabric_api_version=0.169.3+26.4` (add the same two flags to any command below) |
| Unit tests only | `./gradlew test` |
| Launch the game with the mod (dev client) | `./gradlew runClient` |
| Run the in-game milestone tests (opens a game window, needs a display) | `./gradlew runClientGameTest` |
| Same, on a machine without an audio device | Set the environment variable `ALSOFT_DRIVERS=null` first (OpenAL Soft's silent output), as CI does |
| Game tests on 26.4 on your own machine | Add `-PgraphicsBackend=opengl`: 26.4 renders with Vulkan by default, and on some NVIDIA drivers resizing the window under Vulkan loses the device (`VK_ERROR_DEVICE_LOST`), which the M2 layout check does. Setting the renderer in the game's options does not last, because the test harness resets `options.txt` |
| Run only some game tests | `./gradlew runClientGameTest -Pgametests=PrecedenceMatrixClientGameTest` (class names, comma-separated) |
| Compatibility smoke test with Sodium, Iris and Sound Physics Remastered | `./gradlew runClientGameTest -Pcompat=true` (runs only `CompatSmokeClientGameTest`) |
| Turn the dev client's per-sound log off/on | JVM property `-Dsoundsculptor.logSounds=false` / `true` (on by default in the dev client, off in release jars) |
| Generate Minecraft sources for browsing | `./gradlew genSources` |
| Clean | `./gradlew clean` |

The jar goes to `build/libs/` as `soundsculptor-<version>+mc26.3-26.4.jar`, the same file whichever supported version it was built against (`java tools/CompareJars.java <jar> <jar>` checks two builds; see PORTING.md). Each world or server has its own profile file in `config/soundsculptor/profiles/` in the game folder (`run/` for the dev client), named after its world key: the server address, or `world_<id>.json` for a singleplayer world, whose ID is in `soundsculptor_id.txt` in the world's save folder. The files are plain JSON and safe to inspect.

The first build downloads Minecraft and the dependencies (about 1–2 minutes). Later builds use the cache in `~/.gradle`.

### Checking layouts with the pseudo-language

PRD 9.3 asks for layouts that fit text 40% longer than English. `soundsculptor.core.i18n.PseudoLocale` turns `en_us.json` into a pseudo-language: accented letters, padded to at least 40% longer, inside brackets ("Mute" becomes "[Ṁúţé]"). Placeholders such as `%s` and `%1$s` are kept as they are. Clipped text loses its closing `]`, and text joined from fragments shows up as several bracketed pieces.

1. Run `./gradlew test` (or just `./gradlew test --tests '*PseudoLocaleTest*'`). It writes `build/pseudo/en_pseudo.json`.
2. Copy that file over `src/main/resources/assets/soundsculptor/lang/en_us.json` in your local checkout. Using English's slot means no new language needs registering.
3. Run `./gradlew runClient` and go through every screen at GUI scales 1 to 4.
4. Put English back with `git checkout src/main/resources/assets/soundsculptor/lang/en_us.json`. Never commit the pseudo text.

The accessibility game test does the same check automatically: it lays out every screen with the pseudo-language at every window size and GUI scale, and fails on any problem, as it does in English. Two unit tests keep `en_us.json` and the code in step: `LangFileTest` (a key the code names but the file lacks, or a key in the file nothing uses) and `LangKeysTest` (keys built from core enums, duplicates, empty text, stray `%`). New text goes in the language file as a whole sentence with `%s` or `%1$s` for the parts; to join parts, use `soundsculptor.mc.ui.Texts` (a percentage, two details, a list, sentences).

## Continuous integration

[`.github/workflows/build.yml`](../.github/workflows/build.yml) runs on every push and pull request. It validates the Gradle wrapper, sets up Temurin JDK 25, and builds and tests against every supported Minecraft version (26.3 and 26.4) in a matrix. The jars are uploaded as workflow artifacts. A second matrix job runs the client game tests (`runClientGameTest`) with Mesa software graphics. Loom starts the game under `xvfb-run` by itself when the `CI` variable is set, so the workflow only installs `xvfb` and the Mesa OpenGL and Vulkan drivers. The job has a 20-minute timeout, because a game that cannot create a window hangs instead of exiting. A third job (`same jar for every Minecraft version`) checks with `tools/CompareJars.java` that both builds made the same jar and uploads that jar as the `soundsculptor` artifact. Add `-Pmodmenu=true` to `runClient` or `runClientGameTest` to run with Mod Menu installed (it is compiled against but never bundled); CI runs the game tests once with it and once without it. The client game tests include an accessibility check (`AccessibilityClientGameTest`) that prints an `A11Y` report (Tab order, and layout in English and the pseudo-language), the seven keyboard-only core tasks of PRD 6.4 A-2 (`CoreTasksClientGameTest`), and the noisy-farm stress test (`M8StressClientGameTest`), which prints a `STRESS` line with the measured timings and memory; its soak phase lasts 20 seconds, and `./gradlew runClientGameTest -Psoak=1800` runs the full 30-minute soak of PRD 11.2. It also runs the full zone precedence matrix (`PrecedenceMatrixClientGameTest`, PRD 11.4), which prints one `MATRIX` line per case and a summary. A fourth matrix job (`compatibility smoke test`, once per supported version) runs `runClientGameTest -Pcompat=true`: Sodium, Iris without a shader pack and Sound Physics Remastered are installed, and only `CompatSmokeClientGameTest` runs. It prints `COMPAT` lines with the mod versions, the cue and the outline it found. Sodium and Iris need OpenGL. Under Xvfb the game finds no GLX visual for an OpenGL context, so vanilla falls back to Vulkan in the other jobs. So with `-Pcompat=true` Loom does not start its own Xvfb, and the job runs Gradle inside `xvfb-run --server-args='-screen 0 1920x1080x24 +extension GLX'` with `SDL_VIDEO_FORCE_EGL=1`, which gives Mesa's OpenGL 4.5 (llvmpipe). On Linux without a display, do the same. `./gradlew build` also runs `checkJarContents`, which fails if the jar reaches 1 MB or holds anything but Sound Sculptor's own files (PRD 9.4). Game tests run with the per-sound log off; on CI the time budgets are multiplied by 4, because runners are shared machines with software graphics. The wrapper retries the Gradle download 3 times with a 60-second timeout (`retries`, `retryBackOffMs` and `networkTimeout` in `gradle-wrapper.properties`), because `services.gradle.org` sometimes returns 504 errors; keep these when running `gradlew wrapper` to upgrade Gradle. When a supported Minecraft version is added or a Fabric API version is bumped, update `gradle.properties` (`supported_minecraft_versions` too), the matrices in both workflows, `modMenuVersions` and `compatModVersions` in `build.gradle`, and [`docs/PORTING.md`](PORTING.md) (its "Adding a version" list).

## Project layout

```
build.gradle, settings.gradle, gradle.properties   Gradle build (Loom)
gradlew, gradlew.bat, gradle/wrapper/              Gradle wrapper (do not edit by hand)
src/main/java/soundsculptor/                           Mod code; client entry point SoundSculptorClient
src/main/java/soundsculptor/mc/                        Version-sensitive code only (Mixins, adapters), PRD 7.6
src/main/java/soundsculptor/mc/ui/                     UI kit (PRD 6.2); all drawing goes through Draw.java
src/main/java/soundsculptor/core/                      Pure Java logic with unit tests (no Minecraft classes)
src/gametest/versions/<minecraft_version>/java/    Game-test helpers whose source differs per Minecraft version (see PORTING.md)
src/main/resources/assets/soundsculptor/textures/gui/sprites/icon/   GUI icons (generated by tools/make_icons.py)
tools/                                             Developer scripts; CompareJars.java checks two builds made the same jar
src/main/resources/fabric.mod.json                 Mod metadata (client-only, MIT)
src/main/resources/soundsculptor.mixins.json           Mixin config
src/main/resources/assets/soundsculptor/lang/          Translations (en_us.json)
src/test/java/soundsculptor/                           JUnit tests for pure logic
src/gametest/                                      Client game tests (Fabric client game-test API), one per milestone
docs/PRD.md                                        Requirements (source of truth)
docs/DEV_ENVIRONMENT.md                            This page
docs/PORTING.md                                    Version-sensitive touch points and known version differences
```

## Git identity

Commit with your GitHub **noreply** email so your personal address never shows up in history:

```
git config --local user.name  "<github-username>"
git config --local user.email "<id>+<github-username>@users.noreply.github.com"
git config --local user.useConfigOnly true
```

Your noreply address is listed in GitHub → Settings → Emails. Also turn on "Keep my email addresses private" and "Block command line pushes that expose my email" there. Those settings make merges and edits done on github.com use the noreply address too.

## Verifying a fresh setup

1. `java -version` (with `JAVA_HOME` set) reports 25.
2. `./gradlew build` ends with `BUILD SUCCESSFUL`, and `build/libs/` contains the jar.
3. `./gradlew runClient` opens Minecraft, and the log shows `Loading N mods: - soundsculptor …` and `Sound Sculptor initialized` with no errors from Sound Sculptor. Press `;` in a world: the Sound Sculptor screen opens.
4. `./gradlew runClientGameTest` ends with `BUILD SUCCESSFUL`. Screenshots are saved to `build/run/clientGameTest/screenshots/`.
