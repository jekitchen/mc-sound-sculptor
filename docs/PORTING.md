# Porting checklist

PRD section 7.6 requires this list. It names every place Sound Sculptor touches version-specific Minecraft code. When porting to a new Minecraft version (PRD 10.5), work through it top to bottom, then re-run the listed tests on every supported version.

Supported versions: **26.3 and 26.4** (`supported_minecraft_versions` in `gradle.properties`), each with its point
releases (26.4.1 included). One jar, `soundsculptor-<version>+mc26.3-26.4.jar`, runs on both, and it is built and
tested against each (PRD 7.6). 26.2 was supported, with one jar for 26.2 and 26.3, until 2026-11-17.

```
./gradlew build runClientGameTest                                                         # 26.3 (default)
./gradlew build runClientGameTest -Pminecraft_version=26.4 -Pfabric_api_version=0.169.3+26.4 -PgraphicsBackend=opengl
```

`-PgraphicsBackend=opengl` (passed to the game as `--graphicsBackend`) is for local runs on 26.4, whose default
renderer is Vulkan: on some NVIDIA drivers, resizing the window under Vulkan loses the device
(`VK_ERROR_DEVICE_LOST`), even on the vanilla title screen, and the M2 layout check resizes it. The game-test
harness resets `options.txt`, so setting the renderer in the game's options does not last.

### One jar for every version

**Rule: main code must compile to the same bytes against every supported version.** Then the jar does not depend on
the version it was built against, and each version's game tests ran exactly the bytes that ship. CI builds every
version and fails if the jars differ (`same jar for every Minecraft version`); check by hand with:

```
java tools/CompareJars.java <jar built for one version> <jar built for another>
```

It prints `IDENTICAL` or lists every entry that differs (the `-sources` jars are out of scope). The build already
keeps the build version out of the jar: its name, its `fabric.mod.json` version and `minecraft` range
(`["~26.3", "~26.4"]`, one range per version: releases only, no snapshots or pre-releases) and the manifest's `Fabric-Minecraft-Version` all come from `supported_minecraft_versions`. Things
in code that make a build differ, and what to do instead:

- **Inlined constants.** javac copies `static final` primitives and strings into the class that uses them. Key codes
  are the trap: `InputConstants.KEY_*` were GLFW codes in 26.2 and are SDL3 codes in 26.3, so a jar would have had the
  right keys on one version only. Main code uses `soundsculptor.mc.compat.Keys` (values read from `InputConstants` at startup) and
  never `InputConstants.KEY_*`, `KEYCODE_*`, `MOD_*` or numbers; compare keys with if/else, since `switch` needs
  constants. Add a field to `Keys` (and to `OneJarClientGameTest`) when you need a new key.
- **A type that moved or changed.** A method whose parameter type moved package (`RenderPipeline` in 26.3) compiles to
  a different reference, and a nested class that became `final` changes the using class's `InnerClasses` entry
  (`Util.OS` in 26.3). Look such members up by name once, when the class loads, with
  `soundsculptor.mc.compat.RuntimeLookup`, and call the cached `MethodHandle` (`Draw.sprite`, `FolderCompat`). Never look
  up per frame or per sound.
- **An API that differs.** Pick at runtime, once, which method exists (`FolderCompat`: `Blaze3D.openPath` in 26.3,
  `Util.getPlatform().openPath` in 26.2), and keep one public API.

- **A method whose signature changed in a class Sound Sculptor extends.** Declare both forms, without `@Override`
  (each version sees only one of them as an override), and have both call one shared method. The GUI's drawing
  methods are the big case: up to 26.3 they take the pointer position and partial tick as arguments
  (`extractContents(GuiGraphicsExtractor, int, int, float)`), from 26.4 only the `GuiGraphicsExtractor`, which carries
  them (`mouseX()`, `mouseY()`, `partialTicks()`, read through `GuiCompat`). A `super` call to such a method, or a call
  to another widget's, goes through a `MethodHandle` from `GuiCompat.superDraw` or `GuiCompat.extractWidget`, which pick
  the form by the running game. A Fabric interface whose method changed the same way (`HudElement`) is implemented by
  a named class with both methods (`HudLayer`), never by a lambda: a lambda compiles to the one form of its version.
- **A member that went away or became private.** Use a Mixin accessor for a field that is still there
  (`MouseHandlerAccessor` for the pointer position, `ScreenAccessor` for what a screen draws, which
  `addRenderableOnly` added to until 26.3), or write the few lines it did (the list row's "row 3 out of 40" narration).
  A field that turned `protected` (`AbstractWidget.visible` in 26.4) is set from inside the subclass
  (`SculptToggle.setShown`), since a `putfield` from another class fails on the version that protects it.

`OneJarClientGameTest` checks on every version that these lookups find what that version's compiler would have used.

Game-test code is not shipped, so test helpers whose source has to differ live in
`src/gametest/versions/<minecraft_version>/java/`, one copy per version with the same class names and public API:
today `soundsculptor.gametest.compat.NarrationCompat`, `KeyEventCompat`, `WidgetCompat` and `SoundCompat`. Gradle
adds the folder for the version being built and fails if it is missing. Main code has no such folder.

**Adding a version:** add it to `supported_minecraft_versions` (keep them consecutive: the jar's range runs from the
oldest to the newest), to `modMenuVersions` and `compatModVersions` (Sodium, Iris and Sound Physics Remastered from
Modrinth) in `build.gradle`, to the matrices in both workflows (build, client game tests, compatibility smoke test,
release) and to `ModJsonTest`; copy the nearest `src/gametest/versions/` folder; build every version and run
`CompareJars` until it prints `IDENTICAL`. Game tests that compare with vanilla's subtitle text read it from the
running game's language file, never a literal, since versions reword subtitles.

## Version-sensitive touch points

Add a row whenever you add a Mixin, an access widener entry or a call into version-sensitive Minecraft API.

| Since | Touch point | Minecraft API used | Re-test |
| --- | --- | --- | --- |
| M0 | Open-screen key (`SoundSculptorClient`) | `KeyMapping(String, int, KeyMapping.Category)`, `KeyMapping.Category.register(Identifier)`, Fabric `KeyMappingHelper`, default keys from `Keys` | M0 game test |
| M0 | Opening a screen (`SoundSculptorClient.onEndTick`) | `Minecraft.gui.screen()`, `Minecraft.gui.setScreen(Screen)` | M0 game test |
| M0 | Main screen (`soundsculptor.mc.SoundSculptorScreen`) | `Screen.extractRenderState(GuiGraphicsExtractor, …)`, `GuiGraphicsExtractor.centeredText` | M0 game test (screenshot) |
| M1 | **Mixin** `SoundEngineMixin`: sound start | `@Inject(cancellable = true)` into `SoundEngine.play(SoundInstance)` before its call to `Sound.getAttenuationDistance(float)` (since M9; before `calculateVolume(float, SoundSource)` until then), which comes before `notifyListeners`; since M4 a muted sound returns `SoundEngine.PlayResult.NOT_STARTED` there | M1 and M4 game tests; log has no Mixin errors |
| M9 | **Mixin** `SoundEngineMixin`: subtitles | MixinExtras `@WrapWithCondition` on `play`'s call to `notifyListeners(SoundInstance, WeighedSoundEvents, float)`: skipped for a sound Sound Sculptor silences, so vanilla's subtitle box does not show it (decided 2026-11-21). Needs `notifyListeners` to stay after the start hook | M9 game test (`checkNoVanillaSubtitleWhenMuted`) |
| M5 | **Mixin** `SoundEngineMixin`: volume | MixinExtras `@ModifyExpressionValue` on the same `calculateVolume(float, SoundSource)` call in `play` (start volume), and `@ModifyReturnValue` on `SoundEngine.calculateVolume(SoundInstance)`, which `tickInGameSound` and `refreshCategoryVolume` call. `play` must keep calling the two-argument method directly, or the factor would be applied twice. Since M10 a boosted gain is capped at 2.0 (`Gain.apply`) | M5 game test (factors at start and on recalculation); log has no Mixin errors |
| M10 | **Mixin** `ChannelMixin`: boost gain cap | `@Inject` at the tail of the private `com.mojang.blaze3d.audio.Channel.<init>(int)` (its OpenAL source), which only `Channel.create()` calls, from `Library$CountingChannelPool.acquire`, which `ChannelAccess.createHandle` runs on the sound executor. `BoostDevice` then calls LWJGL `AL10.alSourcef/alGetSourcef(source, AL_MAX_GAIN)`, `alGetError`, `alIsExtensionPresent("AL_SOFT_gain_clamp_ex")` and `alGetFloat(SOFTGainClampEx.AL_GAIN_LIMIT_SOFT)` on that thread, and reads back every error it raises. Needs channels to stay single-use (one source per `Channel`, deleted on release). Since every source may play up to 2.0, `Gain.apply` caps a gain that is not boosted at 1.0 (as OpenAL's default cap would) | M10 game test (`checkDevice`: the source's cap is 2.0, or 1.0 with boost off); log has no "AL error" lines |
| M10 | **Mixin** `SoundEngineMixin`: new audio device | `@Inject` into `SoundEngine.loadLibrary()` before its call to `Library.init(String, DeviceList, boolean)` (a reload, including the one `tick` starts when the device changes): the boost device answer is reset, and the next channel asks the new device | M10 game test; log has no Mixin errors |
| M10 | Range-safe boost (FR-5.5) | The factor multiplies only what `calculateVolume` returns: in `play` that value goes to `Channel.setVolume` (`AL_GAIN`) and nowhere else, and `calculateVolume(SoundInstance)` feeds only `setVolume` in `tickInGameSound` and `refreshCategoryVolume`. Range comes from `Sound.getAttenuationDistance(instance volume)`, which `play` passes to `notifyListeners` (subtitles) and `Channel.linearAttenuation` (`AL_MAX_DISTANCE`), once at the start. If a version feeds the volume into the range, or changes the distance model, boost would grow range: re-check `play`'s bytecode | M10 game test (`checkRange`: fade-off distance, subtitle, Sounds list and cue cut-off the same at 100%, 200% and bypassed) |
| M10 | Game-test **Mixin** `ChannelSource` (src/gametest) | `@Accessor("source")` on `com.mojang.blaze3d.audio.Channel`, so the test reads `AL_GAIN`, `AL_MAX_GAIN` and `AL_MAX_DISTANCE` through `ChannelAccess.ChannelHandle.execute` on the sound thread | M10 game test |
| M1 | Sound data (`soundsculptor.mc.SoundHook`) | `SoundInstance.getSound/getVolume/getAttenuation/isRelative/getIdentifier/getSource/getX/Y/Z`, `Sound.getAttenuationDistance()`, `SoundManager.getListenerTransform().position()` | M1 game test |
| M2 | **Drawing adapter** `soundsculptor.mc.ui.Draw`: all UI drawing | `GuiGraphicsExtractor.fill/outline/text/centeredText/enableScissor/disableScissor/setTooltipForNextFrame/textRendererForWidget`, `blitSprite(<textured GUI pipeline>, …)` through a `MethodHandle` found by name: `RenderPipelines.GUI_TEXTURED` up to 26.3 (its type moved package in 26.3), `GuiPipeline.TEXTURED` from 26.4 | M2 game test (screenshots), OneJar game test |
| M2 | UI kit widgets (`soundsculptor.mc.ui.Sculpt*`) | Extend `AbstractButton` (`extractContents`, `extractDefaultSprite`, `extractDefaultLabel`), `AbstractSliderButton`, `EditBox`, `AbstractWidget` (`extractWidgetRenderState`), each drawing method in both forms (`GuiCompat`), `super` calls through `GuiCompat.superDraw`; hover look from `isHovered() \|\| isFocused()` (`isHoveredOrFocused` is gone in 26.4); `SculptToggle`/`SculptDropdown.setShown` for `visible`; narration via `updateWidgetNarration`/`createNarrationMessage`, `NarratedElementType`; `KeyEvent.key()/hasShiftDown()/hasControlDown()` with `Keys` | M2 game test, OneJar game test |
| M2 | Screen base and dialog (`SculptScreen`, `SculptDialog`) | `Screen.init()` then vanilla calls `setInitialFocus()` (overridden), `extractBackground`, `addRenderableWidget`, `rebuildWidgets`, `getNarrationMessage`, `Minecraft.gui.setScreen` | M2 game test |
| M2 | Tooltip timing (`Tooltips`) | `AbstractWidget.setTooltipDelay`, `Minecraft.getLastInputType()`; relies on vanilla showing tooltips on hover or keyboard focus (`WidgetTooltipHolder`) | Manual: hover vs Tab |
| M2 | Icons | GUI atlas sprites at `assets/soundsculptor/textures/gui/sprites/icon/*.png` (made by `tools/make_icons.py`) | M2 screenshots |
| M2b | Scrolling list `SculptList` | Extends `ContainerObjectSelectionList` (`replaceEntries`, `scrollAmount/setScrollAmount`, `scrollRate`, `scrollToEntry`, `getRowWidth`, `extractListBackground/Separators`, `nextFocusPath`; `extractWidgetRenderState` in both forms); the "row 3 out of 40" narration is its own, with vanilla's `narrator.position.list` (26.4 removed `narrateListElementPosition`); rows extend `ContainerObjectSelectionList.Entry` (`extractContent` in both forms, buttons drawn with `GuiCompat.extractWidget`, `children`, `narratables`, `getContentX/Y/Width/Height`); narration via `NarrationElementOutput.nest()` | M2b game test |
| M2b | Overlays and toasts in `SculptScreen`, and pop-ups over pop-ups (a dropdown's list in the Cues pop-up) | `Screen.children()` (overridden to trap focus), **Mixin accessor** `ScreenAccessor` (`Screen.renderables`) for what `addRenderableOnly` did until 26.3 (the toast and pop-up layer, a `Renderable` with both forms of `extractRenderState`, and the nested pop-up's panel, an `AbstractWidget` later taken out with `removeWidget`); `extractRenderState` and `extractBackground` in both forms, `super` calls through `GuiCompat.superDraw` (`SoundPickerScreen` adds to the background through `SculptScreen.drawBackground`); text wrapped with `Font.getSplitter().splitLines` and read with `GuiCompat.plain` (`FormattedText.getString()` became `getString(int)` in 26.4), `removeWidget`, `changeFocus(ComponentPath)`, `mouseClicked(MouseButtonEvent, boolean)`, `tick`, `Util.getMillis` | M2b game test, `ZoneCuesClientGameTest` |
| M2b | Dropdown, color picker, toast widgets | `AbstractButton` subclasses drawing through `Draw`; `GameNarrator.saySystemQueued` for the toast | M2b game test, screenshots |
| M3 | Recently played feed (`soundsculptor.mc.RecentLog`) | `SoundObservation` from the M1 hook, `SoundSource.getName()`, `Util.getMillis()`, Fabric `ClientPlayConnectionEvents.JOIN/DISCONNECT` | M3 game test |
| M3 | Recently Played tab (`soundsculptor.mc.SoundSculptorScreen`) | `SoundManager.getSoundEvent(Identifier)` and `WeighedSoundEvents.getSubtitle()` for subtitles; vanilla translation keys `soundCategory.<name>` for category names; `Level.getGameTime()` in the test | M3 game test (screenshots) |
| M4 | Profile, Bypass, fail-open (`ProfileManager`, `SoundHook`, `BypassLabel`, `Notices`) | `FabricLoader.getConfigDir()`, Fabric `ClientLifecycleEvents.CLIENT_STARTED/STOPPING`, `HudElementRegistry.addLast` with a `HudLayer` (both forms of `HudElement`), `SystemToast.addOrUpdate(Minecraft.gui.toastManager(), …)` (the toast manager moved to `Gui` in 26.x), `KeyMapping.matches(KeyEvent)`, `KeyMapping.getTranslatedKeyMessage()` | M4 game test (screenshots) |
| M5 | Copy trace, Copy report (`TraceScreen`, `SoundSculptorScreen`) | `Minecraft.keyboardHandler.setClipboard(String)` (Windows stores line breaks as CRLF on the clipboard) | M5b game test |
| M7 | Profile per world (`WorldSession`) | Fabric `ClientPlayConnectionEvents.JOIN/DISCONNECT`, `Minecraft.getSingleplayerServer().getWorldPath(LevelResource.ROOT)`, `getWorldData().getLevelName()`, `Minecraft.getCurrentServer().ip`, `ClientLevel.dimension().identifier()` | M7 game test (world key, `soundsculptor_id.txt`) |
| M7 | **Mixin accessors** `SoundManagerAccessor` (`SoundManager.soundEngine`), `SoundEngineAccessor` (`SoundEngine.instanceToChannel`): per-tick re-check (`PlayingChannels`) | `ChannelAccess.ChannelHandle.execute(Channel::setVolume)`; vanilla removes a stopped channel from `instanceToChannel` some ticks after `stop`, and tracking follows that map | M7 game test (zone added and removed while a loop plays; stop) |
| M7 | Zone outlines (`ZoneOutlines`) | Fabric `LevelRenderEvents.END_EXTRACTION`; vanilla `Gizmos.line(Vec3, Vec3, int, float)`, `Gizmos.billboardText(String, Vec3, TextGizmo.Style)`, `GizmoProperties.setAlwaysOnTop()`; `GameRenderer.mainCamera().position()`. Vanilla drains the frame's gizmos in `LevelRenderer.submitFeatures`, so gizmos added in `BEFORE_GIZMOS` are not drawn | M7c game test (screenshot `m7c-outline-always` must show the sphere and its label) |
| M8 | **Mixin** `MinecraftMixin`: left-click marks a zone corner while marking (`ZoneMarking`) | `@Inject(cancellable = true)` at the head of `Minecraft.startAttack()Z` and `continueAttack(Z)V`, active only while marking | ZoneTools game test (left-click on the ground in Creative marks it and does not break it) |
| M9 | Cue box (`CueOverlay`) and its hotkey | Fabric `HudElementRegistry.attachElementAfter(VanillaHudElements.SUBTITLES, …)` with a `HudLayer`; `SoundManager.getListenerTransform().position/forward/right()`; `Options.showSubtitles()`, `Options.notificationDisplayTime()`, `Options.getBackgroundColor(float)`; `GuiGraphicsExtractor.pose()` (`Matrix3x2fStack` push, translate, scale, pop) for the cue text size (50 to 200%), floored at one screen pixel per font pixel with `Window.getGuiScale()`; the look and the master switch come from the places' cue settings where the player stands (`SoundHook.cuesNow()`); `Hud.setOverlayMessage(Component, boolean)`; the layout copies `SubtitleOverlay.extractRenderState` (rows 10 px apart, the bottom row's center 35 px above the bottom, arrows by `forward > 0.5` and the sign of `right`) and `SubtitleOverlay$Subtitle` (best play in range, range check, brightness 255 to 75 over 3 s × Notification Time, loops bright for 500 ms) in `CueBox`; `Draw.sprite` with a tint (`blitSprite(…, int color)`) | M9 game test (screenshots `m9-cue-explosion`, `m9-cue-with-subtitles`), `ZoneCuesClientGameTest` (`zone-cues-50-percent`) |
| 1.0 | **Mixins** `WindowMixin` and `MouseHandlerMixin`: whether the pointer is in the window (`PointerPresence`), so the Sounds list is not held after the pointer left it (FR-1.3) | `@Inject` at the head of `Window.handleEvent(SDL_Event)`, reading `SDLEvents.SDL_EVENT_WINDOW_MOUSE_LEAVE` and `_ENTER` (vanilla sends both to `WindowEventHandler.cursorEntered`), at mixin priority 500 so it runs before Fabric's client game test `WindowMixin`, which cancels exactly these two events in tests; `@Inject` at the head of `MouseHandler.onMove(long, double, double, double, double)`, which Fabric's test input calls too, comparing with the `@Shadow` fields `xpos`/`ypos`; the Sounds list reads them through the accessor `MouseHandlerAccessor` (`MouseHandler.xpos()`/`ypos()` are gone in 26.4). Also `MouseHandler.getScaledXPos/getScaledYPos(Window)` for where the pointer is when a screen rebuilds | SoundsTab game test (`holdEndsOutsideTheWindow` hands the SDL events to `Window.handleEvent`; `holdKeptThroughRebuild`) |
| M9 | **Mixin accessors** `HudAccessor` (`Hud.subtitleOverlay`), `SubtitleOverlayAccessor` (`SubtitleOverlay.audibleSubtitles`): how many subtitle rows vanilla drew, so the cue box sits above them | Vanilla refills `audibleSubtitles` each frame only while Subtitles is on, and keeps the old list when it is turned off | M9 game test (`m9-cue-with-subtitles`: the cue box above the subtitle box) |
| M9 | Game-test **Mixin** `SubtitleOverlayRecorder` (src/gametest) | `@ModifyArg` on `SubtitleOverlay.extractRenderState`'s `GuiGraphicsExtractor.text(Font, String, int, int, int)` (the arrow) and `text(Font, Component, int, int, int)` (the row) | M9 game test (`checkArrowLikeVanilla`) |
| M11 | Game-test **Mixin** `LimiterClock` (src/gametest) | `@Redirect` of the `Util.getMillis()` call in `SoundHook.handle` (Sound Sculptor's own class), so a test can fix the time sounds are decided at and repeat-limit windows do not depend on CI speed. The same test relies on the client starting a minecart's rolling loop (`MinecartSoundInstance`, which may start silent) when the minecart appears | M11 game test |
| M2 | Game-test helpers per version (`src/gametest/versions/`): `NarrationCompat`, `KeyEventCompat`, `WidgetCompat`, `SoundCompat` | `ScreenNarrationCollector.update` (26.3 adds a `NarrationTrigger`); `KeyEvent(int, int, int)` (second field is a scancode in 26.2, a layout keycode in 26.3), `KeyEvent(int, int, int, boolean)` in 26.4 (adds `repeat`); `AbstractWidget.visible` (a field up to 26.3, `isVisible()`/`setVisible()` in 26.4); `SimpleSoundInstance.forUI(Holder, float)` up to 26.3, `forUI(Holder)` in 26.4 | M2 game test, and every test that presses keys, hides widgets or plays UI sounds |
| M15 | `FolderCompat` (Open folder for exports and imports), chosen at runtime | `Util.getPlatform().openPath(Path)` in 26.2; `Blaze3D.openPath(Path)` in 26.3 | OneJar game test (method found); manual: Export → Open folder on each version |
| M15 | File drop on the Profiles tab (`SoundSculptorScreen.onFilesDrop`) | `Screen.onFilesDrop(List<Path>)` | ImportExport game test |
| M1 | Range formula (`soundsculptor.core.SoundRange`) | Must match vanilla: `max(volume, 1) × attenuation distance`, infinite if relative or `NONE`; audible when strictly closer (`Vec3.closerThan`, used by `SubtitleOverlay$Subtitle.isAudibleFrom`) | `SoundRangeTest`, M1 game test |

## Known differences between 26.3 and 26.4

Found in December 2026 while adding 26.4 to the jar. The sound engine hooks needed no change: `SoundEngine.play`
still calls `Sound.getAttenuationDistance(float)`, `calculateVolume(float, SoundSource)` and `notifyListeners` in that
order.

| Area | 26.3 | 26.4 | Affects |
| --- | --- | --- | --- |
| GUI drawing methods | `extractContents(GuiGraphicsExtractor, int mouseX, int mouseY, float partialTick)` and the same arguments on `extractRenderState`, `extractBackground`, `extractWidgetRenderState`, list `extractContent` | Only `(GuiGraphicsExtractor)`, which carries `mouseX()`, `mouseY()`, `partialTicks()` | Every UI-kit widget and screen declares both forms; `GuiCompat` for `super` calls and drawing child widgets |
| Fabric `HudElement` | `extractRenderState(GuiGraphicsExtractor, DeltaTracker)` | `extractRenderState(GuiGraphicsExtractor)` | `HudLayer` implements both; no lambdas |
| Textured GUI pipeline | `RenderPipelines.GUI_TEXTURED` | `GuiPipeline.TEXTURED` | `Draw.sprite` finds it by name |
| Screen widgets | `Screen.addRenderableOnly` | removed | `ScreenAccessor` (`Screen.renderables`) |
| Widget visibility | `AbstractWidget.visible` public | `protected`; `isVisible()`/`setVisible()` | `SculptToggle`/`SculptDropdown.setShown`; tests use `WidgetCompat` |
| Hover | `isHoveredOrFocused()` | removed | `isHovered() \|\| isFocused()` |
| List narration | vanilla list's `narrateListElementPosition` | removed | `SculptList` narrates "row 3 out of 40" itself |
| Text | `FormattedText.getString()` | `getString(int)` | `GuiCompat.plain` |
| Pointer position | `MouseHandler.xpos()`/`ypos()` | removed | `MouseHandlerAccessor`, `@Shadow` fields in `MouseHandlerMixin` |
| Key events | `KeyEvent(key, keycode, modifiers)` | `KeyEvent(key, keycode, modifiers, repeat)` | Tests only, through `KeyEventCompat` |
| UI sounds | `SimpleSoundInstance.forUI(SoundEvent or Holder, float pitch)` | `forUI(Holder)` (pitch 1, volume 0.25) and `forUI(Holder, pitch, volume)` | Tests only, through `SoundCompat` |
| Resolving a sound | `SoundInstance.getOrResolve(SoundManager)` returns the sound set | `resolveAndSelectSound(SoundManager)` returns `boolean`; `getSound()` throws "Not resolved" if it failed | Main code reads `getSound()` only after vanilla resolved it; `M8StressClientGameTest` looks the method up by name |
| Unknown sounds | `SoundManager.EMPTY_SOUND`, `INTENTIONALLY_EMPTY_SOUND` | removed; `WeighedSoundEvents.getSound` returns `null`, and `play` returns ("Unable to play unknown or empty soundEvent") before Sound Sculptor's hook | M9 game test checks for `null` or the empty ids |
| Channel debug | `getChannelDebugString()` | `fillChannelDebug(DebugFact)` | M10 game test no longer prints it |
| Subtitles | e.g. "Explosion", "Villager hurts", "Anvil landed" | about 194 reworded: "Something explodes", "Villager is hurt", "Anvil lands" | Game tests read the text from the game |
| Renderer | OpenGL by default (`--graphicsBackend <default\|opengl\|vulkan>`) | Vulkan by default, same argument | Local 26.4 game tests use `-PgraphicsBackend=opengl` (see above); the compatibility smoke test runs on the default |

## Known differences between 26.2 and 26.3

Found at M0 by comparing the two game jars, while both were supported. Kept because the helpers that bridge them are still in the code, and as a guide to the kind of change a new version brings.

| Area | 26.2 | 26.3 | Affects |
| --- | --- | --- | --- |
| Hearing range | Computed inline in `SoundEngine.play`: `max(volume, 1) × Sound.getAttenuationDistance()`, infinite if relative or attenuation `NONE` | Same formula, split into `Sound.getAttenuationDistance(float)` and `private static float SoundEngine.getRange(boolean, Attenuation, float)` | Sound Sculptor recomputes the range itself (`SoundRange`), so it does not depend on either |
| Subtitle listeners | Notified inline in `play` | Moved into `SoundEngine.notifyListeners(SoundInstance, WeighedSoundEvents, float)` | M1 log/range consistency, M9 cues |
| Resolving a sound | `SoundInstance.resolve(SoundManager)` | Renamed `getOrResolve(SoundManager)`; new `getSoundEvent()` | Anything reading the resolved sound |
| Key types | `InputConstants.Type.KEYSYM`, `SCANCODE`, `MOUSE` | `KEYBOARD`, `MOUSE` (`SCANCODE` removed) | Use `KeyMapping(String, int, Category)` and `InputConstants.getKey(String)`, which exist in both |
| Screen narration | `updateNarratorStatus(boolean)` | Takes a `NarrationTrigger` argument; new `scheduleNarration()` | M2 UI kit (narration) |
| World rendering | — | `LevelRenderer` changed substantially (75 signature lines differ) | M7 zone outlines |
| **Keyboard input** | GLFW codes: `KEY_TAB` = 258, `MOD_SHIFT` = 1, `MOD_CONTROL` = 2; `KeyEvent(key, scancode, modifiers)` | **SDL3** codes: `KEY_TAB` = 43, `MOD_SHIFT` = 3, `MOD_CONTROL` = 192; `KeyEvent(key, keycode, modifiers)`, and vanilla matches shortcuts on the new layout `keycode` (`shortcutKey()`), with `KEYCODE_*` constants | Main code uses `Keys` (read at runtime), never `InputConstants.KEY_*` or numbers, which javac inlines. Tests build `KeyEvent`s through `KeyEventCompat` |
| Render pipelines | `com.mojang.blaze3d.pipeline.RenderPipeline` | moved to `com.mojang.renderpearl.api.pipeline.RenderPipeline`; 26.3 also tries OpenGL then Vulkan | Any call taking a pipeline compiles to a different reference, so `Draw` finds `blitSprite` by name; main code never passes a `RenderPipeline` |
| Narration collector | `ScreenNarrationCollector.update(Consumer)` | `update(Consumer, NarrationTrigger)`; `NarrationElementOutput` gains `narrationTrigger()` | `NarrationCompat` (game tests only); never implement `NarrationElementOutput` directly |
| Vanilla tab bar | `TabButton` is abstract; only vanilla's menu tab bar has a concrete one | same | Sound Sculptor uses its own `SculptTabButton` |
| List narration | `ContainerObjectSelectionList` narrates the row under the mouse before the focused row | prefers the focused row when narration comes from the keyboard (`narrationTrigger()`) | `SculptList` builds its own narration from the focused row, so both versions read the keyboard focus |
| Fabric test input | `pressKey` sends `KeyEvent(key, 0, 0)` | sends the SDL keycode too; neither sends modifier bits | Tests send Shift/Ctrl combinations through `KeyEventCompat` |

Unchanged between the two versions: `SoundEngine.play(SoundInstance)` and both `calculateVolume` overloads, `SoundSource` (categories), `ChannelAccess`, `SoundEngineExecutor`, `com.mojang.blaze3d.audio.Channel`/`Library`/`Listener`, `KeyMapping` signatures, `AbstractWidget`, `AbstractButton`, `AbstractSliderButton`, `EditBox`, `Tooltip`, and every `GuiGraphicsExtractor` method the drawing adapter uses (text, fill, outline, scissor, tooltip).

### How to compare two versions

Loom caches each game jar at `~/.gradle/caches/fabric-loom/<version>/minecraft-merged.jar` after a build for that version. Compare class signatures with `javap` from JDK 25:

```
javap -p -cp ~/.gradle/caches/fabric-loom/26.2/minecraft-merged.jar net.minecraft.client.sounds.SoundEngine > a.txt
javap -p -cp ~/.gradle/caches/fabric-loom/26.3/minecraft-merged.jar net.minecraft.client.sounds.SoundEngine > b.txt
diff a.txt b.txt
```

Add `-c` to compare bytecode, for example to see whether a method body you inject into changed.
