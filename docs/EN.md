# Muzzikon's Retro (Retro Music mod)

An independent Android 7.0+ local music player based on [Retro Music Player 7.0.3](https://github.com/RetroMusicPlayer/RetroMusicPlayer/tree/41af88df479c9571592327d0ccc53901f6a67b6e). Released under the [GNU GPL](../LICENSE.md).

[Download the signed APK](https://github.com/Muzzikon/Muzzikons-Retro/releases/latest) · [Source and build guide](DEVELOPMENT.md) · [Report a bug](https://github.com/Muzzikon/Muzzikons-Retro/issues/new)

Install the APK and allow audio access. The app has a separate package ID and can coexist with the original. Keep your old installation until you have checked your backup and playlists. The original .rmbak archive may not contain your listening history or queue.

- Choose music folders, include subfolders or exclude specific directories. Refresh the library after importing songs.
- Search by title, by performer, or by exact artist. Try RIOT to distinguish that artist from Virtual Riot. Collaborations, remixes and featured appearances have separate groups.
- Install [TagCleaner](https://github.com/Muzzikon/TagCleaner/releases/tag/android-v1.15.0) to edit tags and artwork or check public SoundCloud release notices.
- Use Search → VK to open a playlist inside Retro. Sign in on the VK page, collect visible entries, scroll and select tracks to compare. You can also paste text or load UTF-8 TXT, TSV or extended M3U without signing in.
- Import a separate artist page list via Search → VK → Open list. The [TSV format](DEVELOPMENT.md#формат-страниц-авторов) keeps links separate from your saved VK playlist. Review the destination before opening a browser tab.
- Select a missing song to search Audius and Openverse for downloadable files, or search YouTube Music inside Retro. These actions send artist and title to the selected services. Check the recording and duration before choosing a folder. Keep the dialog open until verification finishes. Retro does not export audio from VK or YouTube Music.

The public build has Last.fm metadata requests disabled by default. For development, use JDK 21, Android SDK 36 and `./gradlew -Pksp.incremental=false :app:assembleFdroidDebug`. The package ID is `io.github.muzzikon.retropersonal` with a .debug suffix in debug builds. Release signing is local. Never commit signing keys or personal collections.
