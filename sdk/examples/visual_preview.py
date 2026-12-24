"""Offline example: geometric visual data only, no music or device access."""
from glyphix_sdk import Keyframe, LocalSession, Scope, SpectrumFrame, Timeline, Track

with LocalSession(allow=(Scope.FRAME_CREATE, Scope.FRAME_READ,
                         Scope.TIMELINE_CREATE, Scope.TIMELINE_READ,
                         Scope.PREVIEW)) as sdk:
    frame = SpectrumFrame(12, 34000, (0, .1, .2, .3, .4, .5, .75, 1))
    wire = sdk.encode_frame_record(frame)
    print("Visual record bytes:", len(wire))
    print("Decoded visual bands:", tuple(round(v, 3) for v in sdk.decode_frame_record(wire).bands))
    show = Timeline(3000, (Track("shape", (Keyframe(0, 0), Keyframe(1000, .5))),
                           Track("orbit", (Keyframe(500, .3),))))
    encoded = sdk.encode_timeline(show)
    restored = sdk.decode_timeline(encoded)
    print("Visual timeline bytes:", len(encoded))
    print("Static preview at 500 ms:", sdk.preview(restored, 500))
