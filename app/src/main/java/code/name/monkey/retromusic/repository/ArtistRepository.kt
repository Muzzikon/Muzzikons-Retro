/*
 * Copyright (c) 2019 Hemanth Savarala.
 *
 * Licensed under the GNU General Public License v3
 *
 * This is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by
 *  the Free Software Foundation either version 3 of the License, or (at your option) any later version.
 *
 * This software is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 */

package code.name.monkey.retromusic.repository

import android.provider.MediaStore.Audio.AudioColumns
import code.name.monkey.retromusic.ALBUM_ARTIST
import code.name.monkey.retromusic.helper.SortOrder
import code.name.monkey.retromusic.model.Album
import code.name.monkey.retromusic.model.Artist
import code.name.monkey.retromusic.util.PreferenceUtil
import java.text.Collator
import code.name.monkey.retromusic.personal.Credits

interface ArtistRepository {
    fun artists(): List<Artist>

    fun artists(albums: List<Album>, albumArtistsOnly: Boolean): List<Artist>

    fun albumArtists(): List<Artist>

    fun albumArtists(query: String): List<Artist>

    fun artists(query: String): List<Artist>

    fun artist(artistId: Long): Artist

    fun albumArtist(artistName: String): Artist
}

class RealArtistRepository(
    private val songRepository: RealSongRepository,
    private val albumRepository: RealAlbumRepository
) : ArtistRepository {

    private fun getSongLoaderSortOrder(): String {
        return PreferenceUtil.artistSortOrder + ", " +
                PreferenceUtil.artistAlbumSortOrder + ", " +
                PreferenceUtil.artistSongSortOrder
    }

    override fun artist(artistId: Long): Artist {
        if (artistId < -100) return currentArtists().firstOrNull { it.id == artistId } ?: Artist.empty
        if (artistId == Artist.VARIOUS_ARTISTS_ID) {
            // Get Various Artists
            val songs = songRepository.songs(
                songRepository.makeSongCursor(
                    null,
                    null,
                    getSongLoaderSortOrder()
                )
            )
            val albums = albumRepository.splitIntoAlbums(songs)
                .filter { it.albumArtist == Artist.VARIOUS_ARTISTS_DISPLAY_NAME }
            return Artist(Artist.VARIOUS_ARTISTS_ID, albums)
        }

        val songs = songRepository.songs(
            songRepository.makeSongCursor(
                AudioColumns.ARTIST_ID + "=?",
                arrayOf(artistId.toString()),
                getSongLoaderSortOrder()
            )
        )
        val name = songs.firstOrNull()?.artistName.orEmpty()
        val primary = Credits.names(name).firstOrNull()
        if (primary != null) {
            currentArtists().firstOrNull { it.id == Credits.id(primary) }?.let { return it }
        }
        return Artist(artistId, albumRepository.splitIntoAlbums(songs))
    }

    override fun albumArtist(artistName: String): Artist {
        albumArtists().firstOrNull { it.name.equals(artistName, true) }?.let { return it }
        if (artistName == Artist.VARIOUS_ARTISTS_DISPLAY_NAME) {
            // Get Various Artists
            val songs = songRepository.songs(
                songRepository.makeSongCursor(
                    null,
                    null,
                    getSongLoaderSortOrder()
                )
            )
            val albums = albumRepository.splitIntoAlbums(songs)
                .filter { it.albumArtist == Artist.VARIOUS_ARTISTS_DISPLAY_NAME }
            return Artist(Artist.VARIOUS_ARTISTS_ID, albums, true)
        }

        val songs = songRepository.songs(
            songRepository.makeSongCursor(
                "album_artist" + "=?",
                arrayOf(artistName),
                getSongLoaderSortOrder()
            )
        )
        return Artist(artistName, albumRepository.splitIntoAlbums(songs), true)
    }

    override fun artists(): List<Artist> {
        val songs = songRepository.songs(
            songRepository.makeSongCursor(
                null, null,
                getSongLoaderSortOrder()
            )
        )
        val artists = splitIntoArtists(albumRepository.splitIntoAlbums(songs))
        return sortArtists(artists).also { lastArtists = it; lastAlbums = null }
    }

    override fun artists(albums: List<Album>, albumArtistsOnly: Boolean): List<Artist> {
        val artists = if (albumArtistsOnly) {
            splitIntoAlbumArtists(albums)
        } else {
            splitIntoArtists(albums)
        }
        return sortArtists(artists).also {
            if (albumArtistsOnly) lastAlbums = it else lastArtists = it
        }
    }

    override fun albumArtists(): List<Artist> {
        val songs = songRepository.songs(
            songRepository.makeSongCursor(
                null,
                null,
                "lower($ALBUM_ARTIST)" +
                        if (PreferenceUtil.artistSortOrder == SortOrder.ArtistSortOrder.ARTIST_A_Z) "" else " DESC"
            )
        )
        val artists = splitIntoAlbumArtists(albumRepository.splitIntoAlbums(songs))
        return sortArtists(artists).also { lastAlbums = it }
    }

    override fun albumArtists(query: String): List<Artist> =
        (lastAlbums ?: albumArtists()).filter { it.name.contains(query, true) }

    override fun artists(query: String): List<Artist> =
        currentArtists().filter { it.name.contains(query, true) ||
            it.historical.any { alias -> alias.contains(query, true) } }

    @Volatile private var lastAlbums: List<Artist>? = null
    @Volatile private var lastArtists: List<Artist>? = null

    private fun currentArtists() = lastArtists ?: artists()

    private fun splitIntoAlbumArtists(albums: List<Album>) = groupCredits(albums, true)

    fun splitIntoArtists(albums: List<Album>) = groupCredits(albums, false)

    private fun groupCredits(albums: List<Album>, albumOnly: Boolean): List<Artist> {
        val groups = linkedMapOf<String, MutableList<Album>>()
        val spellings = mutableMapOf<String, MutableSet<String>>()
        for (album in albums) {
            val members = mutableMapOf<String, MutableList<code.name.monkey.retromusic.model.Song>>()
            for (song in album.songs) {
                val credits = if (albumOnly) Credits.names(song.albumArtist.orEmpty())
                    else Credits.roles(song.artistName, song.title, code.name.monkey.retromusic.personal.EditorCredits.remixer(song.id)).keys.ifEmpty { setOf(Artist.UNKNOWN_ARTIST_DISPLAY_NAME) }
                for (name in credits.distinctBy { it.lowercase() }) {
                    val key = Credits.key(name)
                    spellings.getOrPut(key) { linkedSetOf() }.add(name)
                    members.getOrPut(key) { mutableListOf() }.add(song)
                }
            }
            members.forEach { (key, songs) ->
                groups.getOrPut(key) { mutableListOf() }.add(album.copy(songs = songs))
            }
        }
        return groups.map { (key, records) ->
            val names = spellings.getValue(key).toList()
            val related = Credits.links.firstOrNull { set -> set.any { Credits.key(it) == key } }
                .orEmpty().filter { Credits.key(it) != key && Credits.key(it) in groups }
            Artist(Credits.id(key), records, albumOnly, names.first(), names, related)
        }
    }

    private fun sortArtists(artists: List<Artist>): List<Artist> {
        val collator = Collator.getInstance()
        return when (PreferenceUtil.artistSortOrder) {
            SortOrder.ArtistSortOrder.ARTIST_A_Z -> {
                artists.sortedWith { a1, a2 -> collator.compare(a1.name, a2.name) }
            }
            SortOrder.ArtistSortOrder.ARTIST_Z_A -> {
                artists.sortedWith { a1, a2 -> collator.compare(a2.name, a1.name) }
            }
            else -> artists
        }
    }
}
