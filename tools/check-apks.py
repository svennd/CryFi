"""Check compile-time isolation of the USB provisioning code."""
from pathlib import Path
from zipfile import ZipFile

root = Path(__file__).resolve().parents[1] / "app/build/outputs/apk"
markers = [b"usb-request", b"usb-response", b"usb-last", b"Lbe/localbabymonitor/Request;"]
for build in ["provisioning", "debug", "release"]:
    apk, = (root / build).glob("*.apk")
    with ZipFile(apk) as archive:
        dex = [archive.read(f) for f in archive.namelist() if f.endswith(".dex")]
    if not dex:
        raise RuntimeError(f"No DEX in {apk}")
    for marker in markers:
        if any(marker in data for data in dex) != (build == "provisioning"):
            raise RuntimeError(f"Unexpected USB marker result for {marker} in {apk}")
    print(f"{build} USB handler check passed")
