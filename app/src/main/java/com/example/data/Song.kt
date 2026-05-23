package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "songs")
data class Song(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val artist: String,
    val lyrics: String,
    val bpm: Int,
    val tags: String, // e.g. "60s, Israeli", "90s, English", "70s"
    val cajonTips: String? = null, // HEBREW tips for playing cajon for this song
    val isMainSetlist: Boolean = true, // True for the 26 songs, False for Web Catalog
    val stageNotes: String? = null, // "הערות במה"
    val recordingPath: String? = null // Local recording file path
)

@Entity(tableName = "show_songs")
data class ShowSong(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val songId: Int,
    val position: Int // Dynamic sequence for dragging / ordering
)
