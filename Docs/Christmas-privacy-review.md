# Glyphix 1.0 — privacy notice review

**Maintainer completion required.** This is an engineering inventory and proposed notice structure, not a certified legal policy. Confirm that each item matches the final binary and deployed backend before distribution.

## What the app handles

- Local settings, presets, device selection, visualizer options, safety acknowledgement and usage counters.
- Microphone or Android playback-capture data only when the selected visualizer source runs with the required permissions. Visualization transforms the incoming signal; stop controls end capture. Do not claim that all audio remains local: the explicit legacy PC companion streaming mode sends unencrypted PCM over a trusted network to a private IPv4 address. It should not be used on shared or untrusted networks.
- The online parts of Glyphix use Firebase authentication and Realtime Database. After first-launch acknowledgement, the existing anonymous authentication flow can create a guest identifier where available. When a user chooses to sign in, Firebase handles the selected credentials/provider. Profile name, optional image and usage stats, leaderboard entries and user-submitted community presets can be synchronized. Some aggregated service statistics may be updated from usage. Do not conflate an integrated music account with a verified Glyphix account.
- The optional music services require their own authorization, terms and privacy disclosures. Music-service account credentials/session data are separate from Glyphix's account. No music/content rights are granted. A raw integrated music database/settings backup or restore is disabled pending a scoped safe format; Android cloud/device-transfer backup is excluded.
- Update checks and online content/preset retrieval contact their relevant services. An online feature may be unavailable offline or without its required permission/provider.
- Firebase Analytics SDK usage-event and advertising-ID collection is disabled in this release pending a separate informed, opt-in design. This does not disable Firebase account, community, or service-level data described above.

## Required publisher verification

Before publishing the notice, the release owner must identify the actual data controller and a working privacy contact; confirm the purposes and legal bases for each kind of processing, relevant service providers and transfers/safeguards, retention periods, access/correction/deletion and other rights, complaints to the appropriate regulator, and how consent (where applicable) can be withdrawn. Confirm whether any additional third-party or backend telemetry is enabled. Record the approved notice and the corresponding deployed backend rules. Do not invent details or treat acceptance of the safety terms as consent to all processing.

See the Irish Data Protection Commission's [transparency guidance](https://dataprotection.ie/en/organisations/know-your-obligations/transparency) and [Firebase Analytics collection controls](https://firebase.google.com/docs/analytics/android/configure-data-collection).
