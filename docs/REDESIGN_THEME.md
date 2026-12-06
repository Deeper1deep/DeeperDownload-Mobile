# Deeper Premium UI — theme, tokens and shared components

The design contract for the complete UI redesign (`redesign/complete-ui-v1`).
Phase 1 (audit and screen inventory) is `docs/REDESIGN_AUDIT.md`. This
document is what Phase 2a built and what later phases build on. Nothing here
re-describes the audit; it records the decisions, the tokens, and the
component APIs as they now exist in code.

## 1. The design plan

**Subject.** Deeper Download: an Android download manager with an in-app
browser, torrent support, and a media sheet. One app, one job: get the file,
honestly.

**Audience.** One person first — Deeper, who tests every build on his own
phone — and then anyone who downloads in Arabic or English on a modern
Android phone. The interface defaults to Arabic; all 8 locales (ar, en, fr,
es, de, pt, tr, ru) are kept, with the default `values/` file in Arabic.

**Job.** Download reliably and say plainly what is happening: what is
downloading, how fast, how much is left, what failed and why, and what the
saved file is called. Every screen serves that job; decoration that does not
serve it is cut.

### Colours (dark-first; already in `ui/Theme.kt`, unchanged by Phase 2a)

| Name | Dark | Light | Role |
|---|---|---|---|
| Deep Navy | `#0B1220` background | `#F5F7FB` background | Page background |
| Surface Navy | `#111C2E` surface | `#FFFFFF` surface | Cards, sheets |
| Surface Variant | `#1B2940` | `#EAF0F7` | Tonal cards, text-field containers, progress tracks |
| Elevated | `#202F47` | `#FFFFFF` | Raised surfaces |
| Electric Blue | `#4C9AFF` primary | `#1769D2` primary | The one accent: actions, progress, selection |
| Turquoise | `#39C6B5` secondary | `#008F83` secondary | The supporting accent: audio, protection |
| Ink | `#F2F5FA` textPrimary | `#142238` | Headings and values |
| Slate | `#A4B2C5` textSecondary | `#58677D` | Body and captions |
| Success | `#38C98B` | `#168653` | Done |
| Warning | `#F4B84A` | `#A66B00` | Waiting, caution |
| Error | `#F16B70` | `#C63E48` | Failed, destructive |

Accent presets (`core/AccentColors.kt`, seven presets plus the default)
replace primary/secondary/info only, through `DeeperColors.withAccent`;
success, warning and error never change with the accent. The palette,
fonts and accent system were verified unchanged in Phase 2a — see §5.

### Type roles

One family per locale, chosen by language in `typographyFor`: IBM Plex
Sans Arabic for Arabic (and fa/ur), Inter for everything else. Weights
carry hierarchy, not size jumps or colour: SemiBold titles, Medium
labels, Regular body. Sizes run headlineLarge 28sp down to labelSmall
11sp. All numbers — sizes, speeds, counts, ETAs — use `NumberStyle`
(Inter, tabular numerals) so changing digits never shift the layout.
No all-caps eyebrow labels anywhere.

### Layout concept

Start-aligned, thumb-reach, one bold moment per screen. Page padding is
16dp, card gaps 12dp, sheet content 20–24dp. Primary actions sit at
sheet bottoms where the thumb is. Minimum touch target is 48dp
(`MinTouch` in `ui/Kit.kt`). Cards are flat: separated by surface colour
and a 1dp hairline border, never by shadows (see `DeeperElevation`).

### Principles (applied in review, enforced in code review)

1. **Boldness in one place per screen** — the progress moment on
   Downloads, the address bar in the Browser, the recommended row in the
   media sheet. Everything else stays quiet.
2. **No generic SaaS-card kit.** Cards look like this app's panels, not a
   template: navy surfaces, hairlines, one accent.
3. **No gradient washes** except the single brand moment (the onboarding
   hero / logo). No gradient backgrounds on screens, cards or sheets.
4. **No middle-dot meta strings.** Metadata is laid out, not joined with
   " · " into one string (existing `Format` helpers that already do this
   for speed/ETA text are the exception, not the pattern for new UI).
5. **No fake data.** Counters show real events; unknown values show as
   unknown, never as plausible-looking estimates.
6. **State is text first, colour second.** Every status has a word;
   colour and icon only support it. Never colour alone.
7. **RTL-first.** Directional icons are always AutoMirrored; never a
   literal "›" breadcrumb or "✓ " text prefix (both fixed in Phase 2a).
   Padding is start/end, never left/right, in new code.

## 2. Token map

`ui/Tokens.kt` — `object DeeperTokens`. Dimensions and opacities only;
**no colour literals**: colours always come from `Deeper.colors`, so the
light/dark palettes and accent presets keep working.

| Token | Value | Intent |
|---|---|---|
| `Space2` … `Space40` | 2 / 4 / 6 / 8 / 12 / 16 / 20 / 24 / 32 / 40 dp | The only gaps new UI uses; `Space16` is the page padding |
| `RadiusSmall` | 8dp | Badges, smallest chips (between shapes extraSmall 6dp and small 10dp) |
| `RadiusMedium` | 12dp | Text fields, banners (between shapes small 10dp and medium 14dp) |
| `RadiusLarge` | 18dp | Cards/panels — equal to `MaterialTheme.shapes.large` |
| `RadiusXLarge` | 24dp | Sheets/hero — equal to `MaterialTheme.shapes.extraLarge` |
| `RadiusFull` | `CircleShape` (as `Shape`) | Pills and circular badges |
| `IconSmall` / `IconMedium` / `IconLarge` / `IconXLarge` | 16 / 20 / 24 / 32 dp | Chip, row, toolbar, hero icons |
| `Hairline` | 1dp | Card borders and dividers — never thicker for decoration |
| `TintSoft` / `TintMedium` / `TintStrong` | 0.08 / 0.14 / 0.20 | Banner fills, chip fills, banner borders |
| `Scrim` | 0.56 | Dimming behind sheets/dialogs |
| `Fast` / `Medium` / `Slow` | 150 / 250 / 350 ms tween | State changes / default transitions / hero motion |
| `StandardSpring` / `GentleSpring` | `spring()` specs | Interactive movement / large elements easing in |
| `ProgressTween` | 250 ms tween | Download-bar easing |

`object DeeperElevation`: `Card = 0.dp`, `Sheet = 0.dp` — intentional.
Flat by design; if depth is ever added, it has exactly one place to change.

`DeeperShapes` in `ui/Theme.kt` (6/10/14/18/24dp) was **not** changed;
the token radii above document their mapping to it. `MinTouch` (48dp)
already lived in `ui/Kit.kt` and is reused, not redefined.

## 3. Component API (Phase 2a, in `ui/Components.kt`)

Existing components were not rewritten in Phase 2a. Two signature-level
changes happened in later phases (see §9): the public
`TorrentPhaseChip` composable was removed in Phase 4 (it was used only
inside `ui/TorrentSection.kt`; `torrentPhaseLabel()` was kept), and the
private `openPrivateTab` in `ui/BrowserScreen.kt` now returns a Boolean
(Phase 2a, both call sites updated). No other existing signature changed.
New code builds from these; Phases 2b–4 adopted them at the call sites
listed in §9. All components take text as `String` parameters from the
caller — no user-visible literal lives in this file.

```kotlin
enum class DeeperStatusTone { Info, Success, Warning, Error, Neutral }

@Composable
fun DeeperCard(
    onClick: (() -> Unit)? = null,
    tonal: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
)
// Panel with optional tonal surfaceVariant + click. Clickable cards are at
// least MinTouch tall; non-clickable cards keep their natural height.

@Composable
fun DeeperStatusChip(
    text: String,
    tone: DeeperStatusTone,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
)
// Generic status pill. Named with the Deeper prefix because StatusChip
// (DownloadDisplay.kt) already exists, bound to DownloadStatus — that one
// stays untouched. Text is always present; tone colour supports it.

@Composable
fun DeeperHeader(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
)
// Back (AutoMirrored) + title + trailing actions, 16dp start padding.
// Consolidates the row duplicated in Details, Files, Library and Tabs.
// onBack = null means no back affordance.

@Composable
fun SheetHeader(title: String, onClose: () -> Unit, modifier: Modifier = Modifier)
// Title + one close button for the top of every DeeperSheet.

@Composable
fun DeeperInfoBanner(
    text: String,
    tone: DeeperStatusTone = DeeperStatusTone.Info,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
)
// Consolidated info banner (soft tone fill + hairline tone border). The
// hand-rolled copies in the settings/browser screens migrate to this.

@Composable
fun DeeperProgressBar(progress: Float?, modifier: Modifier = Modifier, height: Dp = 4.dp)
// Animated LinearProgressIndicator (ProgressTween). Null progress means
// "genuinely no total" and renders indeterminate — never fake a percentage.

@Composable
fun DeeperTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingIcon: @Composable (() -> Unit)? = null,
)
// OutlinedTextField pre-styled: surfaceVariant container, medium shape,
// Deeper colours. No equivalent wrapper existed; raw OutlinedTextField
// call sites migrate to this in later phases.

@Composable
fun DeeperSegmentedRow(
    options: List<Pair<String, String?>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
)
// Horizontally scrolling FilterChip row. Each option is a label plus an
// optional pre-formatted count string (tabular numerals). selected is an
// index, or -1 for none. Built for the Downloads filters (later phase).
```

Pre-existing shared pieces, reused as-is (do not duplicate):

- `Panel`, `DeeperSheet`, `PrimaryButton`, `StatusPill`, `SectionTitle`,
  `EmptyState` / `EmptyStateCompact`, `FileTypeBadge`, `Sparkline`
  (`ui/Components.kt`); `AppHeader`, `SettingGroup`, `SettingRow`,
  `ChoiceLine`, `MediaOptionRow`, `OfflineBanner`, `MinTouch`
  (`ui/Kit.kt`).
- `DeeperSwitch(checked, onCheckedChange)` — already existed, public, in
  `ui/SettingsScreen.kt` (Deeper colours via `deeperSwitchColors()`).
  The Phase 1 audit's claim was correct; no second switch was added.
  Later phases may move it to `Kit.kt` without changing its signature.
- `StatusChip(status: DownloadStatus)` and `StatusChipKind`
  (`ui/DownloadDisplay.kt`) — the downloads-list chip; untouched.

## 4. Strings added in Phase 2a

Exactly one new key, in all 8 files, placed directly after `tabs_close`
(the files group `tabs_*` keys together; they are not globally sorted):

| Key | ar (default) | en |
|---|---|---|
| `tabs_close_all` | إغلاق كل التبويبات | Close all tabs |

fr/es/de/pt/tr/ru translations are careful best-effort and **unreviewed**:
fr "Fermer tous les onglets", es "Cerrar todas las pestañas",
de "Alle Tabs schließen", pt "Fechar todas as abas",
tr "Tüm sekmeleri kapat", ru "Закрыть все вкладки".
The key's first (and only) caller is the TabsScreen close-all action
(Phase 3, `ui/TabsScreen.kt`), which reuses the existing `closeTab`
primitive per tab. Every file's key count rose by exactly 1 (default 616,
others 615 — the default alone also holds `app_name`, which is
`translatable="false"`); no duplicate names exist. No other string key
was added anywhere in the redesign (verified in the Phase 5 review).

Candidates deliberately **not** added — an existing key already covers
the meaning, verified in all 8 files:

- `media_more_formats`, `media_recommended`, `media_advanced_sources` —
  already exist.
- `rename_file_title` — covered by `rename_title` ("Rename file").
- `sheet_close` — covered by `action_close` ("Close").
- `files_search_hint` — covered by `search_hint`; no FilesScreen search
  field exists yet to need a distinct hint.
- `downloads_failed_empty` — covered by `empty_filtered_title` /
  `empty_filtered_body` for a filtered-empty state.
- `filter_failed` — covered by `group_failed` ("Failed") for a future
  Failed filter label.
- `dialog_remove_delete_file` — the Torrent remove dialog restructure
  reuses `torrent_remove_with_files` as its checkbox label; no new label
  was needed.

## 5. Theme verification (Phase 2a — read, not changed)

`ui/Theme.kt` needed **no** change, and none was made. Verified by reading:

- **Theme mode works through AppCompatDelegate.** The setting
  (`ThemeMode` SYSTEM/LIGHT/DARK, `platform/SettingsRepository.kt`) is
  applied by `DeeperApp.applyTheme` at startup and by `SettingsScreen`
  on change, via `AppCompatDelegate.setDefaultNightMode`. `DeeperTheme`
  reads `isSystemInDarkTheme()`, which reflects the delegate's night
  mode — so the stored mode reaches the UI without `DeeperTheme`
  reading `settings.theme` directly. Do not "fix" this by wiring the
  setting into `DeeperTheme`; the delegate is the mechanism.
- **Accent works through the settings flow.** `DeeperTheme` collects
  `settings.accentId` and applies `withAccent`; unknown ids fall back
  to the palette default (`accentPreset` returns null). Palettes, fonts
  (Plex Arabic / Inter) and `withAccent` are byte-identical to before.
- **Shapes unchanged.** `DeeperShapes` (6/10/14/18/24dp) untouched;
  token radii map onto it as documented in §2.

## 6. Fixes landed in Phase 2a (with the files)

- **Bookmarks breadcrumb** (`ui/BookmarksManagerSheet.kt`): literal "›"
  replaced with an AutoMirrored chevron icon (`ChevronRight`,
  `DeeperTokens.IconSmall`). In RTL the chevron now points the right way.
- **History selection** (`ui/HistoryManagerSheet.kt`): the "✓ " text
  prefix replaced with a check icon (`Icons.Rounded.Check`) beside the
  title; selection is still also shown by the primary title colour and
  the selection bar. Behaviour (tap/long-press multi-select) unchanged.
- **Torrent remove dialog** (`ui/TorrentSection.kt`): the three buttons
  stacked in `confirmButton` are now one confirm button, one dismiss
  button ("Keep"), and a checkbox in the dialog body ("Remove task and
  delete files", reusing `torrent_remove_with_files`) shown only for
  completed torrents. All outcomes preserved exactly, including the
  unfinished-torrent argument (`onConfirm(false)`: partial files are
  deleted by the engine's rule, not by the exported-file flag). The
  confirm label switches between "Remove task only" and "Remove task
  and delete files" with the checkbox.
- **Onboarding inset** (`ui/OnboardingScreen.kt`): `statusBarsPadding()`
  added to the root so Skip is never under the status bar. Content and
  flow unchanged; the onboarding hero art is a later phase.
- **About links** (`ui/AboutSheet.kt`): `PRIVACY_URL` and `NOTICES_URL`
  repointed from the `phase-3-browser` branch to `main` (branch segment
  only). Nothing else in the sheet changed.
- **App-name strings** (`ui/BrowserHome.kt`, `ui/AboutSheet.kt`,
  `ui/SettingsScreen.kt`): hardcoded "Deeper" / "Deeper Download" titles
  now use the existing `app_name` resource ("Deeper Download"). Note:
  the BrowserHome title visibly changes from "Deeper" to
  "Deeper Download" — intended, per the brief. The short "Deeper"
  wordmarks in `AppHeader` (`ui/Kit.kt`) and `DownloadsScreen.kt` were
  left alone: they are not equal to `app_name`, and changing one
  wordmark without the others would be inconsistent — a later phase
  decides the wordmark uniformly.
- **Private-tab feedback** (`ui/BrowserScreen.kt`): the one Toast with a
  SnackbarHost in scope now uses it. `openPrivateTab` returns a Boolean
  and both call sites show `R.string.private_unsupported` through the
  existing local `say()` helper (the BrowserScreen snackbar). The Tabs
  sheet still closes on the unsupported path, exactly as before.

Left intentionally, for later phases (do not treat as oversights):

- **Toasts without a host in scope** — `BookmarksManagerSheet.kt:86`
  (import result) and `CustomRulesSheet.kt:60` (import error) still use
  `Toast`: neither sheet receives a `SnackbarHostState`, and plumbing
  new hosts was out of scope for this phase. Convert when the sheets
  gain a host, or when their callers pass one down.
- **WhatsNew bullets are ar/en only** — the data comes from
  `changelog.json` via `entry.bullets(isArabic())` (`ui/WhatsNew.kt`).
  Untouched; do not invent translations. Localising the changelog is a
  content task, not a UI one.
- **Hardcoded literals left**: language names in `SettingsScreen.kt`
  (proper names), "Deepe" (developer handle), "YouTube" (brand),
  "Magnet" (icon name), and the two "Deeper" wordmarks above. All
  reviewed; none is a translatable UI string.
- **Call-site adoption is complete (Phases 2b–4).** `DeeperHeader`
  (Details, Files, Library, Tabs), `SheetHeader` (12 sheet sites),
  `DeeperInfoBanner`, `DeeperTextField`, `DeeperProgressBar` and
  `DeeperSegmentedRow` are all wired in; see §9 for the commit list.
  `DeeperSheet` was deliberately *not* adopted by text-field sheets
  (Add Link, Batch, Custom Rules, Allowed Sites, Filter Lists,
  Bookmarks, History) because it provides no `imePadding()` or scroll —
  those sheets keep their own `ModalBottomSheet` plus `SheetHeader`.
  Inset handling across `DeeperSheet` call sites is inconsistent (see
  §9, review finding M1) and must be verified on a gesture-navigation
  device before release.

## 9. Phases 2b–5 — adoption, review, and known gaps (addendum, 2026-12-06)

Commits on `redesign/complete-ui-v1` after Phase 2a (`5b35640`):

- `8ece349` Downloads list restyle + `DownloadFilter.FAILED` (the only
  ViewModel logic change in the branch, plus its `visible` branch).
- `cd71f52` Add Link + batch import restyle (no quality selector, no
  invalid-link list — both need new logic and were not faked).
- `a78a66a` Details + Files restyle (all 8 file categories kept).
- `6e9772d` Browser home / chrome / sheet chrome (logic untouched).
- `dd3eec0` Tabs + Library (close-all via existing `closeTab`).
- `4ecc1c7` Protection sheets + media rows (single rename control,
  format lines from real metadata, SDK gating preserved).
- `ed96025` Torrent restyle (`TorrentPhaseChip` consolidated into
  `DeeperStatusChip`; remove-dialog outcomes preserved exactly).
- `62007a1` Onboarding hero (code-drawn arc, §1 brand moment), About,
  Diagnostics, WhatsNew (data path untouched).
- `6c96ca5` Settings sections + clipboard-offer banner (every control
  calls the same stored setting as before; no fake settings).

Phase 5 was an independent static review (diff base `2155af6b` vs head
`6c96ca5`, 36 files): **zero Blockers found** — no compile-breaking
defect, dangling reference, missing string, signature break, engine
change, or fake feature by static inspection; `build.gradle.kts`,
`AndroidManifest.xml`, workflows and the update system are byte-identical
to base, and no `core/`/`engine/`/`platform/`/`browser/`/`torrent/` file
changed. That is a static-review result only: **no build, test, lint,
emulator, or device result exists for this branch.** CI (build + tests
+ lint) and real-device checks are still required — open a PR to get CI,
then test on a phone. Open review items (verify on device; fix if
confirmed): M1 inconsistent sheet bottom insets; M2 Details omits
speed/ETA/percentage instead of showing "—" when unknown (layout
shifts); M3 Torrent details file list is unbounded inside a
non-scrolling sheet; M4 View-options label width in long locales;
plus minor items (unused import in LibraryScreen, dead
`bx_blocked_total` key in all 8 files, unused motion/elevation tokens,
onboarding arc cap overlap at full sweep, FilterLists status wrapping,
empty-tabs edge case). Known gaps left deliberately (no fake UI):
quality selector in Add Link, invalid-link list in batch preview,
duplicate-media detection, certificate details, torrent upload/seeding
controls, home-page/search-engine settings, storage-usage settings, a
Settings Advanced section, `saveFolderUri`/`browserMode` stored but not
read by the engine, WhatsNew bullets ar/en only, two Toasts without a
SnackbarHost in scope (Bookmarks import result, Custom Rules import
error). Full review record: `~/workspace/tools/redesign/` (local only,
not in the repo).

## 7. Skills application (how the installed skills were used)

Skills were guidance text only. **No skill script was run** — no
`scripts/` folder, `.sh`, Python or Node helper from any skill was
executed, per the brief.

- **frontend-design (primary).** Used as the plan/review discipline:
  the §1 principles are its review conclusions applied (one bold moment
  per screen, no SaaS-card kit, no all-caps eyebrows, no gradient
  washes except the brand moment, no middle-dot meta strings, no fake
  data, tabular numerals, start-aligned 16dp layout, thumb-reach).
  The component set in §3 is the shared kit its plan calls for.
- **theme-factory.** Token-system discipline only: one token object,
  one elevation object, every token documented, colours excluded from
  tokens. Its 10 presets do **not** apply — the brief pins the palette
  (§1); no preset was imported.
- **brand-guidelines.** Anthropic colours and fonts are **rejected**
  (they conflict with the pinned palette and the Plex/Inter pairing).
  Applied only as discipline: one wordmark (the existing `DeeperLogo`),
  one accent discipline (Electric Blue primary, Turquoise secondary).
- **canvas-design.** Applies **only** to the onboarding hero, which is
  a later phase. No art was created in Phase 2a.
- **webapp-testing.** QA discipline only (no scripts): the manual-review
  checklist in §8 is its contribution. Nothing was executed against a
  device or emulator in this phase.

## 8. Manual-review checklist (no build was run)

Gradle is blocked on this VM, so **no compile, test or lint result is
claimed**. Before this branch is built, a reviewer (or CI) must check:

- [ ] The branch builds and existing unit tests pass (CI). Phase 2a
      added one file and extended one file; no signatures changed.
- [ ] `ui/Tokens.kt` and the appended `ui/Components.kt` section compile:
      brace/paren balance was sanity-checked with a script (see below),
      but that is not a compile verdict.
- [ ] New icons render: `ChevronRight` (AutoMirrored), `Check`,
      `Info`, `WarningAmber`, `CheckCircle`, `ErrorOutline`, `Close`,
      `ArrowBack` (AutoMirrored) — all from material-icons-extended,
      which `build.gradle.kts` already depends on.
- [ ] Dark and light themes: `DeeperCard` tonal/non-tonal, `DeeperStatusChip`
      all five tones, `DeeperInfoBanner` all five tones, on a real device.
- [ ] RTL (Arabic): breadcrumb chevron direction, history check icon,
      `DeeperHeader` back arrow mirroring, `DeeperSegmentedRow` scroll
      direction.
- [ ] Torrent remove dialog on a real device: completed torrent with the
      checkbox unchecked removes the task only; checked removes task +
      files; Keep dismisses; unfinished torrent still removes with its
      partial files deleted and no checkbox shown.
- [ ] Onboarding on a device with a status bar / cutout: Skip is fully
      visible and tappable on the first page.
- [ ] About sheet: Privacy and Notices open the `main`-branch pages.
- [ ] Browser private-tab unsupported path: shows the snackbar text
      (not a Toast) via the BrowserScreen host; Tabs sheet still closes.
- [ ] BrowserHome title now reads "Deeper Download" (intended change).
- [ ] All 8 locales launch with no missing-resource crash; the new
      `tabs_close_all` key parses in every `strings.xml` (verified:
      well-formed XML, +1 key per file, no duplicates).
- [ ] No new hardcoded `Color(0x…)` literals in touched screens and no
      new user-visible string literals in the new components (verified
      by grep; see the Phase 2a report).

Verification actually performed in Phase 2a (no build): re-fetch of
every edited file from the branch at `2155af6b` before editing (staging
snapshot confirmed fresh, no differences); a Python brace/paren balance
sanity check over every edited `.kt` file; greps for name collisions
across `ui/`, for `Color(0x` literals, for hardcoded literals, and for
`Toast` sites; string-count/duplicate/XML checks over all 8
`strings.xml` files; branch-head re-verification immediately before
pushing (head was still `2155af6b`).
