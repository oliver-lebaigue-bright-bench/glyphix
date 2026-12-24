"""Explicitly opt in to a local visual-preview host. No audio/hardware access."""
from getpass import getpass
import time

from glyphix_sdk import LocalSession, Scope, MeshTransportError, ValidationError

def main():
    if input("Connect to your trusted local Glyphix host? [y/N] ").strip().lower() != "y":
        return
    code = getpass("Private one-use invitation: ")
    with LocalSession(allow=(Scope.MESH_CONNECT, Scope.FRAME_READ)) as sdk:
        try:
            viewer = sdk.connect_mesh(code)
            # Do not keep the caller's copy after use.
            code = ""
            with viewer:
                last_preview = 0.0
                while viewer.connected:
                    viewer.receive_next()
                    now = time.monotonic()
                    if now - last_preview >= .25:
                        print("Visual bands:", tuple(round(v, 2) for v in viewer.preview()))
                        last_preview = now
        except (ValidationError, MeshTransportError) as exc:
            print("Connection ended:", str(exc))
        finally:
            code = ""
    print("Disconnected. Visual preview reset.")

if __name__ == "__main__":
    try:
        main()
    except (KeyboardInterrupt, EOFError):
        print("\nCancelled.")
