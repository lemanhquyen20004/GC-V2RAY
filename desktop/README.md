# GC V2Ray for PC (experimental)

    git submodule update --init core/xray-core
    desktop/build.sh windows     # or linux

Run `gcv2ray-pc` as Administrator / root. On Windows put `wintun.dll` next to `xray.exe`.
On Windows the WebUI runs in its own WebView2 window and opens no UI port.
On Linux the standalone binary uses a local token by default. For systemd and password login use [install.sh](../install.sh) as root with `install --local` or `install --tls`. Without either option the installer exposes plain HTTP on all interfaces. Run `mv2 help` to manage the service.
After changing `app.ico` or `app.manifest`: `x86_64-w64-mingw32-windres --preprocessor=cat -O coff -i app.rc -o rsrc_windows_amd64.syso`.

Works: nodes, subscriptions (with hourly auto update), start/stop, Xray log, TCPing, Check HTTP, Check IP,
latency and traffic tabs, geo databases, process rules and Exclude Apps (by executable name), choosing the upstream
network interface, and on Linux turning off proxying for forwarded traffic (Network Settings > Allow tethering).
On Windows closing the window keeps the app in the tray; the tray menu has Start/Stop, Start with Windows and Exit.

Not available: per-device traffic limits, hotspot setup, mobile network tools, importing a local geo file, Windows service.

## Windows installer

With NSIS installed and `wintun.dll` (also inside the official Xray-windows-64.zip) in `desktop/dist/windows-amd64/`, `build.sh windows` also writes
`desktop/dist/GCV2Ray-Setup.exe`. Uninstall from Settings > Apps; saved data is kept unless you say otherwise.
