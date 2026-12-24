# Privacy Policy

Torsher Touch and Touch TV · Updated December 24, 2026

Both apps connect to the Torsher server you choose. Neither app includes advertising or analytics software. The apps do not send your viewing history or crash reports to the developer.

## What your server receives

Your server receives sign-in and device pairing information, session cookies and a profile identifier. For the catalog and player, Touch sends searches, movie and episode selections, ratings, list changes and playback position. Recommendations use the active profile’s viewing history and ratings.

Your server supplies its own interface and control panel. Its interface can read the app version and supported video and audio formats. The control panel can access files you select in it. Pages and the player can load data from other servers. Each service that receives a network request sees your connection’s IP address.

Choose a server you trust and use an `https://` address. HTTP sends passwords, files and other data without encryption.

## Optional features

**HyperHDR lighting in Touch TV** is off by default. When enabled, Touch TV sends downscaled video frames without audio during playback to the private IPv4 address you enter over unencrypted TCP. Use a trusted network and receiver. Touch TV does not store the frames. The connection test reads the HyperHDR version and status without sending video. The TV stores the address and switch for all accounts. To remove the address, turn off sharing, clear the field and select Save.

- **Ratings import.** The original CSV file and Kinopoisk identifiers stay on your device. When you submit entries for matching, the server receives each title, year, type and rating. It may query TMDB to find matches. Closing the window leaves the job on your server. You can cancel matching before confirming the import into your profile.
- **Trailers.** Without a key, Touch opens the title’s videos page on TMDB. Touch sends your saved key or token only to TMDB, along with the search language, media type and title ID. The external app receives a YouTube or TMDB link without your key or Torsher session data.
- **GitHub.** When you check for updates, the mobile app requests a list of releases from GitHub and opens the release page if an update is available. Project links open GitHub. You can read this policy offline in the app.

## Storage and deletion

The apps save server addresses and settings and cache artwork. The built-in WebView stores site data and cookies. The Android device log may contain the playback mode, timing measurements and counts of rendered and dropped frames. Touch does not upload this log.

All profiles in the app share the TMDB key or token. Touch encrypts it using Android Keystore. To remove it, open Trailers · TMDB and delete the key.

The device stores account names, the selected account and the default sign-in preference for each server. Additional accounts use separate WebView storage for cookies and site data. Touch keeps local account names on your device. Theme, player settings, the TMDB key and the public artwork cache are shared.

Switching servers or accounts keeps your previous session. Anyone with access to the device can select a saved account. On a shared device, sign out of the control panel when you finish. Addresses and settings remain until you clear app data or uninstall the app. To remove all local data, clear the app’s storage in Android settings. Do this separately for Touch and Touch TV.

Your original files and server data remain intact. Contact your server administrator about retention and deletion of viewing history, ratings, import jobs and logs. External services have their own retention and deletion policies.

## Contact

For privacy questions, [open an issue on GitHub](https://github.com/onedering/torsher-touch/issues/new). Issues are public. To request a private contact channel, leave out sensitive details. Never post server addresses, passwords, keys, pairing codes, logs or personal information.
