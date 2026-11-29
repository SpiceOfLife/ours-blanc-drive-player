# Privacy — ours blanc Drive Player

ours blanc Drive Player is a personal music player for Android 2.3.

* It asks Google for **read-only** access to your Google Drive (`drive.readonly`) plus your email address (`openid email`) so it can list and play your audio files and show which account is linked.
* Your Google sign-in happens on your own computer (`tools/link_drive.py`). The resulting token is stored only on your computer's memory during linking and then only on your phone, inside the app's private storage.
* Songs you play are cached on your phone's SD card. Nothing is sent to any server other than Google's own APIs (`oauth2.googleapis.com`, `www.googleapis.com`).
* The app never modifies, deletes or shares your Drive files and has no analytics or advertising.
* To revoke access: Settings › Unlink Google Drive in the app, and remove the app at https://myaccount.google.com/permissions.

Contact: support@ours-blanc.app
