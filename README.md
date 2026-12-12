# Campus Print (Android)

Print from your phone to the campus SafeQ printers, on campus wifi, with **no password**.
Share a PDF to **Campus Print** (or open the app and pick one), choose options, hit PRINT.
The job lands in your pull queue; release it at any printer with your card or PIN.

![Campus Print: main screen with PDF preview, and My Jobs](docs/preview.png)

## Install (no Play Store)
1. Download **campusprint.apk** from the [latest release](../../releases/latest).
2. Open it on your phone, allow "install from this source" once.
3. First run: type your entry number (e.g. `24a1eenb0077`). It is saved on your phone only.

## How it works
The app opens a plain socket to the print server (`10.20.204.14:515`) and sends the PDF as an
LPR job keyed to your entry number (RFC 1179). No password is sent or stored. Options (copies,
sides, colour, paper, DPI) go as a PJL header. Everything is in `app/src/main/kotlin`.

## Build it yourself
No local tools needed: GitHub Actions builds the APK on every push (`.github/workflows/android.yml`)
and attaches it to the `latest` release. To build locally you need JDK 17 + Android SDK, then:

    gradle assembleDebug

Output: `app/build/outputs/apk/debug/app-debug.apk`.

## Notes
- Must be on campus wifi; the server is campus-internal.
- PDFs only for now (the server renders them directly).
- Whether the printer honours every option (copies/duplex/colour) depends on the printer;
  you can always set them at the panel on release.
