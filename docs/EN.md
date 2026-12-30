# Muzzikon's Retro (Retro Music mod)

An independent Android 7.0+ local music player based on [Retro Music Player 7.0.3](https://github.com/RetroMusicPlayer/RetroMusicPlayer/tree/41af88df479c9571592327d0ccc53901f6a67b6e). Released under the [GNU GPL](../LICENSE.md).

[Download the signed APK](https://github.com/Muzzikon/Muzzikons-Retro/releases/latest) · [Source and build guide](DEVELOPMENT.md) · [Report a bug](https://github.com/Muzzikon/Muzzikons-Retro/issues/new)

Install the APK and allow audio access. The app has a separate package ID and can coexist with the original. Keep your old installation until you have checked your backup and playlists. The original .rmbak archive may not contain your listening history or queue.

- Choose music folders, include subfolders or exclude specific directories. Refresh the library after importing songs.
- Search by title, by performer, or by exact artist. Try RIOT to distinguish that artist from Virtual Riot. Collaborations, remixes and featured appearances have separate groups.
- Install [TagCleaner](https://github.com/Muzzikon/TagCleaner/releases/tag/android-v1.15.0) to edit tags and artwork or check public SoundCloud release notices.
- Use Search → VK to compare a pasted list or UTF-8 TXT, TSV or extended M3U with local files. The companion tools collect displayed metadata on demand. No VK password or token is required. The player does not download audio from VK. Refreshing requires a new or updated list.

The public build has Last.fm metadata requests disabled by default. For development, use JDK 21, Android SDK 36 and `./gradlew -Pksp.incremental=false :app:assembleFdroidDebug`. The package ID is `io.github.muzzikon.retropersonal` with a .debug suffix in debug builds. Release signing is local. Never commit signing keys or personal collections.
