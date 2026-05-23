package com.example.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

data class ShowSongWithDetails(
    val showSongId: Int, // id from show_songs
    val songId: Int,
    val position: Int,
    val title: String,
    val artist: String,
    val lyrics: String,
    val bpm: Int,
    val tags: String,
    val cajonTips: String?,
    val isMainSetlist: Boolean,
    val stageNotes: String?,
    val recordingPath: String?
)

@Dao
interface SongDao {
    @Query("SELECT * FROM songs ORDER BY title ASC")
    fun getAllSongsFlow(): Flow<List<Song>>

    @Query("SELECT * FROM songs WHERE isMainSetlist = 1 ORDER BY title ASC")
    fun getMainSetlistFlow(): Flow<List<Song>>

    @Query("SELECT * FROM songs WHERE isMainSetlist = 0 ORDER BY title ASC")
    fun getWebCatalogFlow(): Flow<List<Song>>

    @Query("SELECT * FROM songs WHERE id = :id LIMIT 1")
    suspend fun getSongById(id: Int): Song?

    @Query("SELECT * FROM songs WHERE id = :id LIMIT 1")
    fun getSongByIdFlow(id: Int): Flow<Song?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSong(song: Song): Long

    @Update
    suspend fun updateSong(song: Song)

    @Delete
    suspend fun deleteSong(song: Song)

    // Show Songs / Gig Playlist section
    @Query("""
        SELECT ss.id as showSongId, ss.songId, ss.position, s.title, s.artist, s.lyrics, s.bpm, s.tags, s.cajonTips, s.isMainSetlist, s.stageNotes, s.recordingPath 
        FROM show_songs ss 
        JOIN songs s ON ss.songId = s.id 
        ORDER BY ss.position ASC
    """)
    fun getGigSongsFlow(): Flow<List<ShowSongWithDetails>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertShowSong(showSong: ShowSong): Long

    @Query("DELETE FROM show_songs WHERE id = :showSongId")
    suspend fun deleteShowSong(showSongId: Int)

    @Query("DELETE FROM show_songs")
    suspend fun clearShow()

    @Update
    suspend fun updateShowSongs(showSongs: List<ShowSong>)

    @RawQuery
    suspend fun checkpoint(supportSQLiteQuery: androidx.sqlite.db.SupportSQLiteQuery): Int
}
