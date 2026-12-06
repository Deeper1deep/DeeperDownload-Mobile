# Deeper Download — UI redesign audit (Phase 1)

Baseline: `main` @ `2bf5edbf5ae4d276b57a5029d80e77d454a1fe15` (PR #68, in-app update).
Branch: `redesign/complete-ui-v1`. Audit date: 2026-12-06. Read-only; no app code changed.
PROJECT_STATUS.md is stale: `phase-4-browser-design` (browser UI redesign) is already merged into main (0 commits ahead).

## Key findings
- A design system already exists: `Theme.kt` (`Deeper.colors`, light/dark palettes, accent presets, Plex Arabic / Inter, `NumberStyle`), `Kit.kt`, `Components.kt` (Panel, EmptyState, FileTypeBadge, SiteIcon, DeeperSwitch…). The dark palette already equals the brief's palette.
- No hardcoded `Color(0x…)` in screens (exceptions: SettingsScreen default-accent swatch and check tint; Color.Black in fullscreen/video preview).
- No spacing/elevation/icon-size tokens: dp literals everywhere. Shapes only via MaterialTheme.shapes plus ad-hoc RoundedCornerShape(10/6.dp) and alpha tints (0.10/0.12/0.14).
- RTL is clean (AutoMirrored icons, start/end only). Exceptions: literal "›" breadcrumb (BookmarksManagerSheet:146), "✓ " text prefix (HistoryManagerSheet:141), Torrent remove dialog stacks 3 buttons in confirmButton slot, Onboarding has no status-bar inset (Skip under status bar).
- Strings: default `values/` = Arabic (615), en/fr/es/de/pt/tr/ru = 614 each; every new string must go in all 8 files.

## Navigation
AppRoot: tabs Downloads / Browser / Torrent / Settings (Material NavigationBar). Full-screen overlays: DetailsScreen (detailsId), FilesScreen (showFiles, reached from Downloads header), Onboarding. Sheets: AddLinkSheet (FAB / clipboard / incoming link), What's New dialog, notification-permission dialog, update dialogs/banner.

## Screen inventory
| Area | File(s) | Notes |
|---|---|---|
| Downloads | DownloadsScreen (967) + DownloadDisplay, DownloadsOrganizer, DownloadsViewModel | stats card, chips All/Active/Completed/Videos/Torrents, selection toolbar, sort+group sheet, search, export |
| Add link | AddLinkSheet | candidates, duplicate warning, name edit, paste, .torrent/magnet |
| Batch import | BatchImportSheet, BatchPreview | valid + duplicate counts only |
| Details | DetailsScreen | URL, speed, ETA, connections, controls, history — mostly complete |
| Files | FilesScreen | 8 categories grid → list |
| Browser home | BrowserHome | shortcuts, recent, protection |
| Browser | BrowserScreen (1361), BrowserChrome | address bar, bottom bar, menu sheet, media sheet, protection sheet, find, zoom, fullscreen |
| Tabs | TabsScreen | thumbnails, favicon, close, new private |
| Library | LibraryScreen, BookmarksManagerSheet, HistoryManagerSheet | |
| Protection | FilterListsSheet, AllowedSitesSheet, CustomRulesSheet, ProtectionSheet (in BrowserScreen), BrowserEngineSheet | |
| Torrent | TorrentSection (list, card, details sheet, remove dialog) | |
| Settings | SettingsScreen (485) | Downloads, Updates, Appearance, Browser, Clear data, Privacy, About |
| Onboarding | OnboardingScreen | 3 pages, button-only |
| About/Diag | AboutSheet, DiagnosticsSheet, WhatsNew, AppUpdateUi | |

## Brief vs reality (must not be faked)
EXISTS: stats (speed/active/queued/completed), multi-select pause/resume/delete/export, sort+group, details (URL/speed/ETA/controls), duplicate warning, thumbnails, security indicator, favicons, media chips with refresh/clear, blocked counters, import/export bookmarks, torrent seeds/peers/speed/ETA.
UI-ONLY additions (derivable from existing state): total/failed counts, Failed filter (needs `DownloadFilter.FAILED` + branch in VM `visible`), Files search/sort/grid-list (local state), reading list on browser home (data in `home.reading`), tab-count/normal-private filter.
NEEDS NEW LOGIC (not UI): quality selector in AddLinkSheet (analyzer returns flat candidates; quality UI exists only in YouTubeMediaEntry), invalid-link list in batch preview (`parseBatchInput` drops them), close-all tabs (VM has only `closePrivateTabs`), duplicate-media detection, certificate details, upload speed/seeding in torrent, home-page and search-engine settings, storage-usage settings, Settings "Advanced" section (diagnostics only inside About sheet), `saveFolderUri` is stored but the engine does not read it.
Brief says 7 file categories; enum has 8 (TORRENT extra).

## Logic that a UI-only redesign must not touch
BrowserScreen lines 223-242, 271-282, 337-345, 349, 412-443, 498-504, 510, 589-591, 610-613, 623, 706, 749, 785-864 branching, 826/875/908/976/1221-1226 `vm.download`, 962-966, 1015-1116 (headers/cookies/referer), 1147-1196, 1210-1216; BookmarksManagerSheet 79-102; BrowserEngineSheet 104-114; PageActions.kt entirely.

## Duplication to consolidate
Chip colours (4 places), card surface clip+background+border, ModalBottomSheet scaffold (≈10 sheets), header row (back+title) in 4 screens, open/share/say helpers (3), delete AlertDialog in DetailsScreen vs DeleteDialog, status pills (StatusChip vs TorrentPhaseChip), info banners (hand-rolled ×3), ad-block/filter switches use Material Switch vs DeeperSwitch, protection UI duplicated between ProtectionSheet and AllowedSites/FilterLists, version+logo header in Settings and AboutSheet, accent default colours duplicated from Theme.kt.

## Other defects found
PRIVACY_URL / NOTICES_URL in AboutSheet point at the `phase-3-browser` branch; WhatsNew bullets exist only for ar/en; Toasts instead of Snackbar in 3 places; BrowserHome title "Deeper" hardcoded; hardcoded "Download/Deeper" strings; DownloadsScreen has two identical DownloadCard blocks (317 vs 342).
