# Glyphix Studio — local visual timeline projects

Studio is an opt-in editor for silent, visual-only timelines. It does not record, fetch,
generate, include or play audio; it does not operate a torch, Glyph LEDs or connected lights.
The preview uses small, low-contrast meters and 500 ms playback sampling. There is no
full-screen strobe or brightness modulation. These precautions are not a guarantee of
photosensitive safety.

## Editing

1. Open Settings → Studio → Open Studio, or navigate to the standalone Studio screen.
2. Start a new example, edit the title and optional creator credit, and apply the details.
3. Set a duration in milliseconds, up to 7,200,000 (two hours). Shortening is rejected
   if existing keyframes would fall outside the timeline; no data is silently removed.
4. Add, rename or remove channels. Names use ASCII letters, numbers, underscores and
   hyphens; names must be distinct. Choose a channel, scrub to a position on its lane
   or type a precise time, set level between 0% and 100%, and add/update a keyframe.
   The editable key list supports moving, changing and deleting existing keys.
   Moving onto an occupied timestamp is rejected; adding at the same timestamp
   explicitly updates that key. The line interpolates levels between keys.
5. The preview is separate from all real audio and lighting. Playback stops at the end,
   when the editor leaves the screen, or when the app is backgrounded; it never loops
   automatically. Timeline meters show zero at the end. Use Pause, Reset, or scrub.
6. Undo and redo retain at most 24 immutable edit snapshots. Starting a new show or
   opening an imported one can also be undone.

## Private draft autosave

The most recent valid project (not history) is saved locally in Android's private,
no-backup storage after a 600 ms debounce. The writer serializes immutable snapshots
on a background thread, syncs its bounded file, and atomically replaces the previous
draft; closing/backgrounding the editor requests an immediate final write. Opening
Studio restores the latest valid draft. An incomplete write keeps the previous valid
snapshot, and malformed or oversized stored data is not silently overwritten on
open. The user sees the autosave status and can retry a failed write; the pending
latest valid snapshot remains in memory. A sudden process kill before pending writes
finish can still lose an uncommitted edit. An explicit Save remains the way to make
a portable extra copy.

Undo/redo history is held in memory for the active session. New show needs explicit
confirmation, and replacing the existing draft by opening an imported file requires
the separate import confirmation. Preview Reset playhead only changes the cursor;
it does not clear a draft. No network, Android automatic backup, shared storage, or
account association is used by autosave.

## Save, open and share

Choose Save to create a `.glyphixshow` file using Android's system document picker. To
share it, the user explicitly shares the saved file using their file manager or another
chosen app; there is no automatic cloud upload, public listing, contact access, or
account association. Open chooses a file through the system picker, reads it on an IO
dispatcher with a hard size bound, validates it, and then asks the user to confirm
before replacing their current draft. Invalid or oversized files cannot replace it.

Title and creator credit are supplied by the file author. They are bounded, normalized
UTF-8 plain text, not markup or verified account identities. Imports display their
declared credit for confirmation. Legacy projects without credit are marked as such.
Public sharing with identity verification, community moderation, or a backend is not
provided by this local exchange implementation. The user must have rights to all
material they share; this format contains only visual values and metadata.

## Binary exchange format

Big-endian, fixed version; no executable code, external URLs, paths, or media payloads.

| Field | Bytes |
| --- | ---: |
| ASCII `GXS2` version magic | 4 |
| Title byte length (unsigned) | 2 |
| Title UTF-8 | 0–192 (nonempty after trim) |
| Creator-credit byte length (unsigned) | 2 |
| Creator-credit UTF-8 | 0–192 |
| Nested timeline length | 4 |
| Existing `GXT1` timeline | 14–160,000 |

Maximum file size 160,396 bytes, max 64 unique channels, and max 10,000 total keyframes.
Time is in milliseconds, intensity is a finite float in [0,1]. Reject malformed UTF-8,
control/format characters, unknown versions, excessive counts, trailing data, invalid
levels, keyframes outside duration and duplicate keys. Unwrapped legacy `GXT1` files
remain importable with a synthetic title (“Imported show”) and no creator claim.

Existing JVM suites `LightTimelineTest` and `TimelineCodecTest`, plus
`StudioEditorTest`, `StudioProjectCodecTest`, and `StudioDraftStoreTest` exercise interpolation, immutable edits,
undo/redo, validation, stream bounds, serialization, legacy import, late data rejection,
atomic replacement, debounce, restart, corrupted drafts and retry after a failed write.
Physical Android testing is a separate acceptance gate.

## Studio Live Show — screen-only synchronized preview

Open Studio Live Show, explicitly confirm consent, and create a private one-use Live Mesh invitation. After viewers pair, Play copies the immutable timeline and sends eight bounded visual envelopes through the existing authenticated TLS host. Channels are grouped by order; intensity has a 35% cap and bounded 8-point change per 500 ms. No audio, account metadata, file data or physical light commands are included. Editing the draft does not change the running show. The host stops on close, foreground loss, viewer disconnect, end of show, explicit stop or 15-minute timeout. Two or more paired devices use the existing shared presentation clock, but physical timing remains to be tested. The sample pipeline is tested with numerical keyframes, not music or a live network.
