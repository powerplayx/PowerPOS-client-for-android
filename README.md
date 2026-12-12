# PowerPOS client for android

A dedicated Android WebView app for the hosted PowerPOS register at:

```text
https://powerplayx.com/PowerPOS/
```

It behaves like the Windows WebView client: no browser address bar or
Back/Forward/Reload toolbar, and it prints receipts/pre-bills directly to the
shop's network thermal printer over TCP.

## Requirements

- Android 6.0 or newer.
- Internet access to `powerplayx.com`.
- The PowerPOS printer configured in **PowerPOS → Printer settings** with its
  IP address and TCP port (normally `9100`).

## How it works

- The app uses an Android WebView in full-window mode.
- It identifies itself as `PowerPOSAndroidClient/1.0` and sets
  `window.__POWERPOS_CLIENT__`.
- It provides the `window.AndroidBridge` interface expected by the PowerPOS
  page and a `window.chrome.webview.postMessage` bridge.
- `localprint://` URLs and `localprint` WebView messages are decoded from the
  same base64 JSON format used by the PHP page:

```json
{
  "printers": [{"host": "192.168.1.50", "port": 9100, "label": "Receipt"}],
  "payload": "<base64 ESC/POS raster>"
}
```

- The payload is sent directly to each printer over a raw TCP socket.
- `AndroidBridge.invoke("print_raw", …)` is also supported for receipt pages
  that use the Android bridge path.
- External http/https links open in the browser; PowerPOS links stay inside the
  app.

## Homepage configuration

The app reads `setting.json` with this format:

```json
{
  "homepage": "https://powerplayx.com/PowerPOS/"
}
```

Lookup order:

1. `setting.json` in the app's internal files directory.
2. `setting.json` in the app's external files directory:
   `Android/data/com.powerpos.client/files/setting.json`
3. `setting.json` bundled in the APK assets.
4. Built-in default: **https://powerplayx.com/PowerPOS/**

If a file is missing, malformed, or has no valid http/https homepage, the next
source is tried. The configured host and its subdomains stay inside the WebView
so login, local printing and native bridge actions keep working.

## Install

1. Copy `PowerPOS-client-for-android-1.0.2.apk` to the phone or tablet.
2. Open the APK and allow installs from this source if prompted.
3. Tap **Install**, then open **PowerPOS client for android**.
4. Sign in with the normal PowerPOS account.

The app does not contain the offline PowerPOS database. It is only a client for
the hosted PHP site.

## Build

The project builds with the JDK and Android SDK already used by
`PowerPOS-Mobile`:

```powershell
cd PowerPOS-Client-Android
powershell -ExecutionPolicy Bypass -File build-apk.ps1
```

The build uses the shared debug keystore from `PowerPOS-Mobile` unless a local
`powerpos.keystore` exists. Output:

```text
PowerPOS-client-for-android-<version>.apk
```

## Verification

- Compiles against Android SDK 34, min SDK 23.
- Signed APK verified with v1, v2 and v3 signature schemes.
- No Android device or emulator was available for runtime testing; install and
  test the WebView, `localprint` bridge and printer connection on your device.
