# Worlds (Glyphix 2)

Worlds is an opt-in, screen-only procedural visual preview. The Orbital, Terrain and Prism
scenes use bounded projected 3D wireframes, not generated pictures or audio. A static
left/right reference envelope provides an offline test source; it does not play or create
music. The Live Mesh source reads the existing authenticated session's eight normalized
visual bands. Live Mesh v1 is mono; the UI accurately labels it as centred input, and the
stereo analyser never invents independent left/right channels. Separate eight-band spatial lanes are now supported by the existing SimpMusic PCM tap for genuine two-channel playback while the user explicitly selects the Worlds Capture preview.

Reduced motion is on by default and freezes the 3D composition in a neutral pose. World
previews honour the system animation-off setting; the visual canvas has a fixed dim background
and fixed muted colours. Optional gentle movement is strictly limited to one bounded geometry
update per 500 ms. Brightness, full-screen surfaces, flashing and physical lights are never
controlled by this feature. This is a conservative preview, not medical safety certification.

Pair in Worlds only with a trusted host using a fresh private invitation. The code is kept
only in memory, and stopping sharing, closing Worlds or sending the app to the background
disconnects the viewer and resets the canvas. Multiple devices may opt into the same host's
scheduled visual stream. The Worlds display samples that stream conservatively and is not
a promise of frame-tight physical synchronization. No microphone, media access, external
backend or hardware is started by Worlds.

Pure Java checks: compile the three files under
`app/src/main/java/com/glyphix/app/logic/worlds/` together with
`tests/worlds/WorldsTest.java`, then run `WorldsTest` on the generated classpath.
Physical Android validation remains necessary before release.

The phone Worlds screen also accepts the existing local visualizer magnitudes, without starting capture; mono input is shown as centred and is cleared when capture stops.

The preview retains stereo only while Capture is selected and foreground-active, computes at most one bounded 2,048-frame analysis per 500 ms, and retains only two eight-band visual envelopes. No new capture permission, raw audio storage, network transmission, or physical output is introduced. Other music/capture engines and >2-channel inputs remain honestly labelled centred mono; stale or stopped audio clears stereo data. On-device verification is still required.
