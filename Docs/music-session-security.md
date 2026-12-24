# Separate Glyphix account and music-service sessions

Glyphix identity is established only by the actual Google/Firebase credential
flow. The optional music-service connection has its own user-initiated Settings
and Music entry points. A saved music session does not authenticate a Glyphix
profile, change its nickname or UID, grant community privileges, or sign out its
Firebase account. A provider failure must not silently switch to a cookie-based
Glyphix profile.

## Music-service connection

- The embedded browser is limited to exact HTTPS provider sign-in/consent and
  YouTube Music hostnames with no nonstandard port or user information in URLs.
  No substring checks, third-party cookies, JavaScript bridge, file/content
  access, mixed content, insecure certificate bypass, or browser impersonation.
- Only a user tap on the explicit **Connect music session on this device** button
  from the exact first-party music origin may initiate a connection. Google
  credential-entry cookies are not read, merged or copied into music sessions.
- The session header is read from the fixed music origin; a bounded allowlist
  rejects invalid octets, ambiguous duplicate authentication cookies, excessive
  values, and deceptive authentication-cookie names. Unrelated tracking and
  profile preferences are excluded. The code does not execute page-supplied
  JavaScript or extract visitor/sync identifiers.
- A provider music-account response must verify before saving each engine
  session. If the second account list is ambiguous, it is not automatically
  selected. The app does not fetch or play media as part of this verification.
- Existing music engines' own active local session stores remain necessary
  for their sign-in. The redundant unified preferences copy is removed; no new
  duplicate per-account credential records are inserted. Startup only checks
  local saved-session presence, without provider requests or automatic copying
  between engines. Saved-session UI status is not proof of an unexpired token.
- A requested **Disconnect** clears active engine sessions and associated legacy
  active/duplicated account rows but does not delete the provider account or sign
  out of Glyphix. First-party music cookies are expired best-effort, without
  indiscriminately clearing every application WebView cookie. Existing unrelated
  inactive native-engine account records are not deleted.

## Remaining limits

The provider may disallow embedded sign-in; the app must stop rather than spoof
a supported browser or bypass verification. Guest/local playback and actual
Glyphix account sign-in remain separate. Android's ordinary WebView cookie store
is shared within the application, not a fully isolated ephemeral browser;
provider login-domain cookies may remain there and are never exported by
Glyphix's connector. The upstream music engines' pre-existing active local
credential stores and native account tools are not redesigned or claimed to be
encrypted. Official provider support and physical-device sign-in need separate
testing by the maintainers; no live account, media, or backend was accessed to
test these changes.

The pinned SimpMusic core patch disables full request/response and runnable
CurlLogger logs, rejects HTTPS downgrade redirects, removes derived authorization
and account-list response logging, prevents account lookup from overwriting the
active runtime credential, and scopes request authentication to its actual
request cookie rather than a stale global cookie. The raw provider session or
authorization hash must not appear in logs.

## Regression checks

`tests/simpmusic/MusicSessionPolicyTest.java` uses only synthetic cookie strings
and deceptive URL fixtures. It covers exact origin checks, header bounds,
duplicate/invalid values, filtering and navigation rejection. It runs with
`bash tests/simpmusic/run.sh` after the pinned integrated source is prepared.

## Christmas RC follow-up: OAuth, shared links and backup boundaries

Spotify PKCE requires a fresh, cryptographically random state bound to the exact
registered custom callback, code verifier and client ID. A matching callback is
consumed with a persistent write before exchanging its code; duplicates,
unsolicited, malformed or expired callbacks cannot replace the current login.
A logout or newer attempt invalidates in-flight exchange/refresh results.
Token responses and exceptions are not logged with credential or response-body
data. The historical default identifier is retained only for an existing legacy
session's refresh. For new login the maintainer must supply an authorized
registered public client ID with the app's redirect URI supported by the
provider. The application does not spoof browser identity or bypass provider
validation; live Spotify sign-in is not certified.

External music links in the exported Activity accept only bounded exact HTTPS
YouTube domains and a valid 11-character video ID on supported paths. Invalid,
opaque, deceptive and ambiguous URLs are ignored. Valid links open an explicit
confirmation; no shared intent by itself starts media playback or lighting.

Android cloud backup and device transfer exclude every application-private,
shared preference and database domain for both standalone and integrated builds.
The integrated native engines previously offered automatic raw preference/database
archives and full manual backup/restore. Those paths are disabled until a scoped
credential-safe format is audited. Old scheduled jobs are cancelled and the
worker is inert if invoked again. Existing backup files are not deleted or opened;
normal playlist imports remain available. Existing credentials stay in their
local stores for already-signed-in users.

Offline checks: `tests/startup/SpotifyOAuthPolicyTest.java`,
`tests/startup/MusicDeepLinkPolicyTest.java` and
`tests/simpmusic/backup_policy_test.py` (after integrated source preparation).
