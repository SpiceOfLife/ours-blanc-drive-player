# ours blanc Drive Player

A music player for **Android 2.3** (built for the Xperia ray SO-03C) that plays your music straight from **Google Drive**.

* Browse **My Drive** and **Shared with me** folder by folder, or search
* Tap a song to play its whole folder; shuffle, repeat all / one
* Plays in the background with a notification; headset buttons work; pauses when headphones are unplugged
* Every song you play is **kept on the SD card** and plays offline next time; long-press a folder to save it all
* Cache size limit, Wi-Fi-only streaming
* Read-only access: the app can never change or delete anything in Drive

Formats: MP3, AAC/M4A, OGG, WAV, MIDI, AMR (what Android 2.3 can decode). FLAC and AIFF aren't supported by Android 2.3.

## How sign-in works

Android 2.3 can't open Google's current sign-in page and has no Google Play services, so the phone never signs in itself:

1. `tools/link_drive.py` runs on your Mac and opens Google sign-in in your normal browser.
2. You allow **read-only** access to Drive.
3. The script hands the OAuth client and refresh token to the phone over `adb` (USB).
4. The phone refreshes short-lived access tokens on its own after that.

Your password never touches the phone, and nothing secret is stored in this repository: the OAuth client file stays on your Mac and on the phone.

## Setup

1. **Google Cloud** (once): a project with the Google Drive API enabled, an OAuth consent screen (External, in production), and an OAuth client of type **Desktop app**. Download its JSON (`client_secret_….json`) into `~/Downloads`.
2. **Install** the APK from the latest GitHub Actions run or Releases:
   ```sh
   adb install ours-blanc-drive-player-<version>.apk
   ```
   (On the phone: *Settings → Applications → Unknown sources* and *Development → USB debugging* on.)
3. **Link** with the phone connected by USB:
   ```sh
   python3 tools/link_drive.py
   ```

Because the OAuth app isn't verified by Google, the sign-in page shows "Google hasn't verified this app". Choose *Advanced → Go to … (unsafe)*: it's your own app.

## Build

GitHub Actions builds the APK on every push. Release signing uses the `RAY_KEYSTORE_B64` and `RAY_KEYSTORE_PASSWORD` repository secrets; without them the APK is signed with a throw-away debug key (fine for trying out, but you can't install updates over it).

## Layout

```
app/src/main/java/app/oursblanc/driveplayer/
  Auth, Net, Drive      OAuth refresh, HTTPS for Android 2.3 (bundled roots), Drive API v3
  StreamProxy           local HTTP proxy for MediaPlayer: adds the token, handles Range, writes the cache
  AudioCache, Offline   SD-card cache with LRU trimming, "save for offline"
  PlayerService         queue, MediaPlayer, audio focus, headset buttons, notification
  MainActivity …        HIG-style dark UI built in code
tools/link_drive.py     Mac-side sign-in → adb hand-off (Python standard library)
```
