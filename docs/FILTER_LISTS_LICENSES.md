# Filter lists — licences

The built-in browser's ad and tracker blocking uses the lists below. This
page records each list's licence and whether it is compatible with Deeper
Download's own licence, GNU GPL-3.0. Checked on 2026-12-03 against the code
(`ProtectionManager.LISTS` and `app/src/main/assets/filters/`) and the
lists' official pages.

## Downloaded lists

Both lists are downloaded by the app from easylist.to at runtime and
refreshed from there; neither is bundled in the APK.

| List | URL | Licence | GPL-3.0 compatible? |
| --- | --- | --- | --- |
| EasyList | https://easylist.to/easylist/easylist.txt | Dual: GPL v3 or later, **or** CC BY-SA 3.0 or later | Yes |
| EasyPrivacy | https://easylist.to/easylist/easyprivacy.txt | Dual: GPL v3 or later, **or** CC BY-SA 3.0 or later | Yes |

Source: the EasyList project's own licence page,
<https://easylist.to/pages/licence.html>, which states that the contents of
the EasyList repository — which contains both EasyList and EasyPrivacy —
are dual licensed under the GNU General Public License version 3 or (at
your option) any later version, and Creative Commons Attribution-ShareAlike
3.0 Unported or (at your option) any later version, and may be used under
either licence, with attribution to "The EasyList authors (easylist.to)".

Compatibility: Deeper Download uses both lists under the **GPL v3 or later**
option, which is the app's own licence family (GPL-3.0), so there is no
conflict. The lists are also data the user's own device downloads and
applies locally; the app does not redistribute modified versions of them.

The licence page warns that files hosted *externally* and merely referenced
by the repository can carry other terms. That warning does not apply here:
EasyList and EasyPrivacy are files of the repository itself, and they are
the only two downloaded lists the app uses (verified in
`ProtectionManager.LISTS`).

## Bundled starter lists

| List | Where | Licence |
| --- | --- | --- |
| seed_ads.txt (46 lines) | `app/src/main/assets/filters/` | The app's own — GPL-3.0, as part of the app |
| seed_trackers.txt (41 lines) | `app/src/main/assets/filters/` | The app's own — GPL-3.0, as part of the app |

These are small starter lists of well-known advertising and tracking hosts
that the blocker uses until the full lists have downloaded. Each file's own
header describes it as a Deeper Download built-in list, and the rules are
plain host entries in the common filter syntax. **Not verified:** the
authorship of the seed lists cannot be proven from the repository alone —
the header is the only statement of origin. If they were ever derived from
a third-party list, that source is not recorded anywhere in the repo; the
host names themselves are facts, not copyrightable expression, and the
files are short, hand-sized lists.

## Summary

Nothing the blocker uses creates a licence problem for a GPL-3.0 app: the
downloaded lists are available under GPL v3+, and the bundled starter lists
are the app's own files under the app's own licence.
