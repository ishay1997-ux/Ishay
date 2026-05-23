package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class SongRepository(private val songDao: SongDao) {
    val mainSetlist: Flow<List<Song>> = songDao.getMainSetlistFlow()
    val webCatalog: Flow<List<Song>> = songDao.getWebCatalogFlow()
    val gigSongs: Flow<List<ShowSongWithDetails>> = songDao.getGigSongsFlow()

    fun getSongByIdFlow(id: Int): Flow<Song?> = songDao.getSongByIdFlow(id)

    suspend fun getSongById(id: Int): Song? = withContext(Dispatchers.IO) {
        songDao.getSongById(id)
    }

    suspend fun insertSong(song: Song): Long = withContext(Dispatchers.IO) {
        songDao.insertSong(song)
    }

    suspend fun updateSong(song: Song) = withContext(Dispatchers.IO) {
        songDao.updateSong(song)
    }

    suspend fun deleteSong(song: Song) = withContext(Dispatchers.IO) {
        songDao.deleteSong(song)
    }

    // Gig / Show management
    suspend fun addToShow(songId: Int) = withContext(Dispatchers.IO) {
        val currentShow = gigSongs.first()
        val nextPosition = if (currentShow.isEmpty()) 0 else (currentShow.maxOf { it.position } + 1)
        songDao.insertShowSong(ShowSong(songId = songId, position = nextPosition))
    }

    suspend fun deleteShowSong(showSongId: Int) = withContext(Dispatchers.IO) {
        songDao.deleteShowSong(showSongId)
    }

    suspend fun clearShow() = withContext(Dispatchers.IO) {
        songDao.clearShow()
    }

    suspend fun reorderShow(newOrderList: List<ShowSongWithDetails>) = withContext(Dispatchers.IO) {
        val mappedList = newOrderList.mapIndexed { index, item ->
            ShowSong(id = item.showSongId, songId = item.songId, position = index)
        }
        songDao.updateShowSongs(mappedList)
    }

    // Pre-populate if empty
    suspend fun prepopulateIfNeeded() = withContext(Dispatchers.IO) {
        val currentMainList = songDao.getMainSetlistFlow().first()
        if (currentMainList.size < 26) {
            // Populate exactly the 26 main songs
            for (song in SongPopulator.PRE_POPULATED_SONGS) {
                songDao.insertSong(song)
            }
        }
    }
}
