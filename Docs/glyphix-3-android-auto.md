# Glyphix 3 Android Auto audio preview (development)

Android Auto is the phone-projection equivalent of CarPlay. Android Automotive OS is a separate, in-vehicle Android product and is **not** implemented here.

The integrated music build already inherited SimpMusic's classic Media3 library service and a newer templated car app. This branch narrows the car capability to Google's host-rendered **audio** browsing/control surface. It leaves the experimental templated service explicitly disabled, including after upgrade. The classic media descriptor and the existing MediaLibraryService / MediaBrowserService interfaces remain. The standalone build does not advertise car support.

Use the phone's music tab and select SimpMusic before connecting, while parked. The primary JusPlayer engine is not advertised as a classic browser service; the preview will not switch an engine automatically. External clients must be trusted by Android and SimpMusic selected; the callback rechecks this before browsing, control and asynchronous queue mutation, and does not export the platform token outside the app. A previously connected external controller cannot request new playback while the other engine is selected. No special car permissions, new streaming provider, media fetching, OS interception or custom in-car screen are introduced. The app does not expose visualizers, Glyph controls, assistant, home launcher or phone utilities to Android Auto.

## Validation and release boundary

The manifest and pinned-core patch are verified statically. This is **an experimental interface, not verified compatibility**. Before distribution, use the actual supported Android Auto Desktop Head Unit (DHU) or a parked compatible vehicle with the integrated app:

1. Cold boot, before Terms acceptance: no media service discovery/connection or playback.
2. Accept on phone; select SimpMusic while parked; verify the host discovers a single classic media browser with the correct Glyphix name/icon and usable browsable root.
3. With user-provided or authorized local audio only, try library, play/pause, skip, seek, resume, disconnect/reconnect, and audio focus loss. Verify denial for untrusted clients and when JusPlayer is selected, including an already connected car controller.
4. Exercise unavailable account, no network and empty library; verify no auto playback, new capture permission or phone UI launched while driving. Validate metadata, browse depth, search/resumption, notifications and Android for Cars media quality requirements.
5. Keep the template service disabled and run integrated build/lint/consent checks. Do not claim Play Store Android Auto approval, real vehicle testing, or Automotive OS support until separately verified.

Official references: [Add Android Auto support](https://developer.android.com/training/cars/media/auto), [Manifest configuration](https://developer.android.com/training/cars/media/configure-manifest), [MediaLibraryService](https://developer.android.com/media/media3/session/serve-content), [Media session controller trust](https://developer.android.com/media/media3/session/background-playback), [Testing Android Auto apps](https://developer.android.com/training/cars/testing), and [Car app quality](https://developer.android.com/docs/quality-guidelines/car-app-quality).
