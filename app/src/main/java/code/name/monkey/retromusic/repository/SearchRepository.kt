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

import android.content.Context
import code.name.monkey.retromusic.R
import code.name.monkey.retromusic.db.PlaylistWithSongs
import code.name.monkey.retromusic.fragments.search.Filter
import code.name.monkey.retromusic.model.Album
import code.name.monkey.retromusic.model.Artist
import code.name.monkey.retromusic.model.Genre
import code.name.monkey.retromusic.model.Song

import code.name.monkey.retromusic.personal.SearchIndex
import code.name.monkey.retromusic.personal.SearchIndex.Entry
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

class RealSearchRepository {
    private class Snapshot(
        val songs: List<Song>,
        val tracks: List<SearchIndex.Track>,
        val artists: List<Entry<Artist>>,
        val albums: List<Entry<Album>>,
        val albumArtists: List<Entry<Artist>>
    )
    private val current = MutableStateFlow<Snapshot?>(null)

    suspend fun prepare(songs: List<Song>, albums: List<Album>, artists: List<Artist>,
                        albumArtists: List<Artist>) {
        val ctx = currentCoroutineContext()
        val tracks = songs.mapIndexed { i, song ->
            if (i % 64 == 0) ctx.ensureActive()
            SearchIndex.Track(song.artistName, song.title, song.albumName, song.albumArtist.orEmpty(),
                code.name.monkey.retromusic.personal.EditorCredits.remixer(song.id))
        }
        fun entries(items: List<Artist>) = items.map {
            Entry(it, it.name, it.historical.joinToString(" "))
        }
        val snapshot = Snapshot(songs, tracks, entries(artists),
            albums.map { Entry(it, it.title, it.artistName) }, entries(albumArtists))
        ctx.ensureActive()
        current.value = snapshot
    }

    suspend fun searchAll(context: Context, query: String?, filter: Filter,
                          genres: List<Genre>, playlists: List<PlaylistWithSongs>): MutableList<Any> {
        val results = mutableListOf<Any>()
        val q = SearchIndex.Query(query.orEmpty())
        if (q.text.isEmpty()) return results
        val index = current.filterNotNull().first()
        val ctx = currentCoroutineContext()
        fun section(label: Int, size: Int, rank: (Int) -> Int, item: (Int) -> Any) {
            val buckets = Array(6) { mutableListOf<Any>() }
            for (i in 0 until size) {
                if (i % 64 == 0) ctx.ensureActive()
                val score = rank(i)
                if (score >= 0) buckets[score].add(item(i))
            }
            if (buckets.any { it.isNotEmpty() }) {
                results.add(context.getString(label))
                buckets.forEach { results.addAll(it) }
            }
        }
        fun <T: Any> entries(label: Int, entries: List<Entry<T>>) =
            section(label, entries.size, { entries[it].rank(q) }, { entries[it].item })
        val all = filter == Filter.NO_FILTER
        if (filter == Filter.BY_NAME) {
            section(R.string.by_title, index.tracks.size, { index.tracks[it].titleRank(q) }, { index.songs[it] })
        }
        if (filter == Filter.BY_CREDIT || filter == Filter.EXACT) {
            val groups = SearchIndex.Part.values().associateWith { mutableListOf<Song>() }
            index.tracks.forEachIndexed { i, track ->
                if (i % 64 == 0) ctx.ensureActive()
                track.part(q, filter == Filter.EXACT)?.let { groups.getValue(it).add(index.songs[i]) }
            }
            for ((part, songs) in groups) {
                if (songs.isEmpty()) continue
                val label = when (part) {
                    SearchIndex.Part.SOLO -> R.string.credit_solo
                    SearchIndex.Part.JOINT -> R.string.credit_joint
                    SearchIndex.Part.REMIX -> R.string.credit_remix
                    SearchIndex.Part.GUEST -> R.string.credit_guest
                    SearchIndex.Part.OTHER_MIX -> R.string.credit_others
                    SearchIndex.Part.PARTIAL -> R.string.credit_partial
                }
                results.add(context.getString(label) + " · " + songs.size)
                results.addAll(songs)
            }
        }
        if (all || filter == Filter.SONGS) {
            section(R.string.songs, index.tracks.size,
                { index.tracks[it].rank(q, false) }, { index.songs[it] })
        }
        if (all || filter == Filter.ARTISTS) entries(R.string.artists, index.artists)
        if (all || filter == Filter.ALBUMS) entries(R.string.albums, index.albums)
        if (all || filter == Filter.ALBUM_ARTISTS) entries(R.string.album_artist, index.albumArtists)
        if (all || filter == Filter.GENRES) entries(R.string.genres, genres.map { Entry(it,it.name) })
        if (all || filter == Filter.PLAYLISTS) entries(R.string.playlists,
            playlists.map { Entry(it,it.playlistEntity.playlistName) })
        return results
    }
}
