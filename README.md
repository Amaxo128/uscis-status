# USCIS Status — Android app

Keeps a list of USCIS receipt numbers and, on refresh, checks their status
on the official page https://egov.uscis.gov/.

## Download
Latest APK: https://github.com/Amaxo128/uscis-status/releases/download/latest/uscis-status.apk

Open the link on your phone, download the file and install it
(Android will ask you to allow installs from your browser; Play Protect may warn
because the app is not from the Play Store — choose "Install anyway").

## How to use
- **＋** — add a receipt number (3 letters + 10 digits, e.g. IOE0123456789) and an optional name.
- **⟳** or pull the list down — check all numbers one by one.
- Collapsed card: name, receipt number, **date and time of the last check**, status title.
- **Tap a card** — expand it to see the full last answer from the site (with dates).
- When a status changes, the card gets an orange border and a **CHANGED** label;
  the expanded card also shows the previous status. The label goes away when you open the card.
- **Long-press** a card — rename or delete it.
- **🌐** — show/hide the USCIS website. While checking, the site is shown at the bottom of the screen:
  if a "Verify you are human" check appears, complete it with your finger and the app will continue.

## How it works
The app opens the official USCIS page in a built-in browser (WebView), types the receipt number,
presses "Check Status" and reads the answer text. A real browser engine is used because the site
has bot protection that blocks plain HTTP requests. Receipt numbers are stored only on the phone.

## Build
Every push to this repository builds the APK with GitHub Actions
(`.github/workflows/build.yml`) and publishes it to **Releases → latest**.
The signing key is fixed (`app/debug.keystore`), so a new version installs over the old one
and the saved list stays.

## If something stops working
The USCIS site sometimes changes its page. If the status is not read, tap 🌐, look at what the site shows,
and update the field/answer detection in `app/src/main/java/com/sergei/uscisstatus/StatusChecker.kt`.
