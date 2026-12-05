# Browser engine

## What renders pages

Pages are rendered by the **Android System WebView** that the device provides (normally Chromium shipped by Google).
The app does not embed Chromium, cannot install or update the provider, and never needs root.

`androidx.webkit:webkit` (1.18.0) is a **compatibility library** inside the app. It gives access to newer WebView
APIs (profiles, renderer monitoring, Safe Browsing switches). It does **not** contain Chromium and does **not**
change the Chromium version a page runs on. The Chromium version is whatever the installed provider is.

## Detecting the provider

`platform/WebEngine.kt` reads, at run time: `WebViewCompat.getCurrentWebViewPackage` (package, version name, version
code), the provider's default user agent, and `WebViewFeature.isFeatureSupported` for each feature used. The Chromium
major version is shown only when the user agent contains a `Chrome/<n>` token (`core/WebEngineStatus.kt`).
Settings > Browser > Browser engine shows the result. It shows no history, addresses, page content or cookies.
Status text says whether the features the browser relies on are present; it does **not** claim the provider is up to
date, because the app cannot verify that. The "open store page" button appears only for providers updated through
Google Play, and it only opens the store page; nothing is installed by the app.

## User agent

No Chromium version is hard-coded. The browser keeps the provider's own default user agent. Desktop mode is derived
from it (`desktopUserAgent`), keeping the provider's version tokens. Downloads and media probing use the same
provider agent (`Http.userAgent`, read at start-up); a tab's own agent (mobile or desktop) is used for requests about
that tab's media.

## Private tabs (WebView profiles)

Private tabs need `WebViewFeature.MULTI_PROFILE`. `browser/PrivateSession.kt` creates one temporary profile per
private session (named `private-<uuid>`); every open private tab and its pop-ups use it. The profile is assigned
before any other call on the WebView. The profile has its own cookies, cache, web storage, IndexedDB and service
workers, separate from the default profile.

- Closing the last private tab destroys every private WebView, then deletes the profile. Deletion can fail while a
  WebView is still being torn down, so it is retried a few times. Android may remove the files later; the app makes no
  claim of secure overwriting.
- Profiles left by a crash are deleted at the next start.
- The normal profile and its cookies are never touched by private cleanup (the old global
  `removeSessionCookies(null)` call is gone).
- If `MULTI_PROFILE` is not supported, private tabs are **not offered** (a message explains why). There is no
  fallback to a shared cookie store.
- Requests the app makes for a private tab's media (probing, previews) use the private profile's cookies only,
  chosen again for every redirect hop. Downloads started from a private tab carry `isPrivate` and are sent with **no**
  cookies (they never receive normal-profile cookies). The download record itself (URL, name) is stored like any
  other download.

## Renderer crashes

`WebViewClient.onRenderProcessGone` returns true, so the app survives. The dead WebView is detached and destroyed,
its delayed work cancelled, and the tab keeps its last address and title. The tab shows a recovery card; the user
taps Retry to rebuild the WebView (with the same desktop mode, zoom, privacy settings and profile) and reload. There is
no automatic reload. Where the provider supports `WEB_VIEW_RENDERER_CLIENT_BASIC_USAGE`, an unresponsive renderer
shows a notice, with a "stop the page" button where `WEB_VIEW_RENDERER_TERMINATE` is supported. Pop-up holder WebViews
also survive renderer death. `BrowserController.debugCrashRenderer()` (debuggable builds only, not wired to any UI)
loads `chrome://crash` for testing.

## Security policy

JavaScript and DOM storage on; file and content access off; mixed content never allowed; geolocation off;
Safe Browsing on where supported; SSL errors always cancel the load; remote debugging only in debuggable builds; no
JavaScript interfaces are exposed to pages.

## Not done / known limitations

- `WebViewCompat.navigate` is not used; navigation still uses `loadUrl` (the API could not be verified here).
- Service-worker requests are not intercepted by the protection engine; only `shouldInterceptRequest` is.
- Memory handling for inactive tabs (trimming, `onTrimMemory`) is not changed.
- File chooser (`onShowFileChooser`) is not implemented here.
- Multi-profile data for incognito service workers is isolated by the profile, but this has not been verified on a device.
- DRM-protected media is not supported by the app's own claims; whatever the provider allows is not promised.
