package com.example.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.network.GeminiApiClient
import com.example.network.SongJson
import com.example.media.RehearsalMediaManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.io.File

class SetlistViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getDatabase(application)
    private val repository = SongRepository(db.songDao())
    private val preferenceManager = PreferenceManager(application)
    
    // Media recorder / player (on-demand initialization)
    private var _mediaManager: RehearsalMediaManager? = null
    val mediaManager: RehearsalMediaManager
        get() {
            synchronized(this) {
                if (_mediaManager == null) {
                    _mediaManager = RehearsalMediaManager(getApplication())
                }
                return _mediaManager!!
            }
        }

    // UI state flows
    val mainSetlist = repository.mainSetlist.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val webCatalog = repository.webCatalog.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val gigSongs = repository.gigSongs.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isLoading = MutableStateFlow(true)
    val isLoading = _isLoading.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    private val _selectedFilter = MutableStateFlow("All") // "All", "60s", "90s", "Israeli"
    val selectedFilter = _selectedFilter.asStateFlow()

    private val _isDarkMode = MutableStateFlow(preferenceManager.isDarkMode())
    val isDarkMode = _isDarkMode.asStateFlow()

    // AI Search States
    private val _isAiSearching = MutableStateFlow(false)
    val isAiSearching = _isAiSearching.asStateFlow()

    private val _aiSearchResult = MutableStateFlow<SongJson?>(null)
    val aiSearchResult = _aiSearchResult.asStateFlow()

    private val _aiSearchError = MutableStateFlow<String?>(null)
    val aiSearchError = _aiSearchError.asStateFlow()

    // Metronome States
    private val _metronomeBpm = MutableStateFlow(100)
    val metronomeBpm = _metronomeBpm.asStateFlow()

    private val _isMetronomeRunning = MutableStateFlow(false)
    val isMetronomeRunning = _isMetronomeRunning.asStateFlow()

    private val _currentBeat = MutableStateFlow(1)
    val currentBeat = _currentBeat.asStateFlow()

    private val _currentMeasure = MutableStateFlow(1)
    val currentMeasure = _currentMeasure.asStateFlow()

    private val _isBeatPulse = MutableStateFlow(false)
    val isBeatPulse = _isBeatPulse.asStateFlow()

    // Rehearsal Recording bindings
    private val _recordingState = MutableStateFlow<RecordingStatus>(RecordingStatus.Idle)
    val recordingState = _recordingState.asStateFlow()

    sealed interface RecordingStatus {
        object Idle : RecordingStatus
        object Recording : RecordingStatus
        data class Playing(val filePath: String) : RecordingStatus
    }

    private val metronomeEngine = MetronomeEngine()

    init {
        viewModelScope.launch {
            try {
                _isLoading.value = true
                repository.prepopulateIfNeeded()
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                _isLoading.value = false
            }
        }
    }

    // Toggle theme globally
    fun toggleTheme() {
        val newMode = !_isDarkMode.value
        _isDarkMode.value = newMode
        preferenceManager.setDarkMode(newMode)
    }

    fun getSongByIdFlow(songId: Int): Flow<Song?> = repository.getSongByIdFlow(songId)

    // Update query and filter
    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        // Every time search changes, clear AI result/error to keep things clean
        _aiSearchResult.value = null
        _aiSearchError.value = null
    }

    fun selectFilter(filter: String) {
        _selectedFilter.value = filter
    }

    // Search AI via Gemini API
    fun performAiSearch(title: String, artist: String?) {
        if (title.isBlank()) return
        viewModelScope.launch {
            _isAiSearching.value = true
            _aiSearchResult.value = null
            _aiSearchError.value = null
            try {
                val result = withContext(Dispatchers.IO) {
                    GeminiApiClient.fetchSongFromAI(title, artist)
                }
                _aiSearchResult.value = result
            } catch (e: Exception) {
                _aiSearchError.value = e.localizedMessage ?: "שגיאה בחיפוש ב-AI"
            } finally {
                _isAiSearching.value = false
            }
        }
    }

    // Insert AI fetched song into web-catalog
    fun addAiSongToWebCatalog(song: SongJson) {
        viewModelScope.launch(Dispatchers.IO) {
            val dbSong = Song(
                title = song.title,
                artist = song.artist,
                lyrics = song.lyrics,
                bpm = song.bpm,
                tags = song.tags,
                cajonTips = song.cajonTips,
                isMainSetlist = false
            )
            repository.insertSong(dbSong)
            _aiSearchResult.value = null // clear result preview
        }
    }

    // Update song stage notes
    fun updateStageNotes(songId: Int, notes: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val song = repository.getSongById(songId)
            if (song != null) {
                repository.updateSong(song.copy(stageNotes = notes))
            }
        }
    }

    // Gig / Show Playlist Actions
    fun addSongToGig(songId: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.addToShow(songId)
        }
    }

    fun removeSongFromGig(showSongId: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteShowSong(showSongId)
        }
    }

    fun clearGigShow() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearShow()
        }
    }

    fun reorderGigShow(newList: List<ShowSongWithDetails>) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.reorderShow(newList)
        }
    }

    // Metronome Actions
    fun setBpm(bpm: Int) {
        _metronomeBpm.value = bpm.coerceIn(40, 240)
        if (_isMetronomeRunning.value) {
            // restart with new bpm
            startMetronome()
        }
    }

    fun modifyBpm(amount: Int) {
        setBpm(_metronomeBpm.value + amount)
    }

    fun startMetronome() {
        _isMetronomeRunning.value = true
        metronomeEngine.start(_metronomeBpm.value) { measure, beat ->
            _currentMeasure.value = measure
            _currentBeat.value = beat
            _isBeatPulse.value = true
            viewModelScope.launch {
                // blink tick pulse
                kotlinx.coroutines.delay(100)
                _isBeatPulse.value = false
            }
        }
    }

    fun stopMetronome() {
        _isMetronomeRunning.value = false
        metronomeEngine.stop()
        _currentBeat.value = 1
        _currentMeasure.value = 1
    }

    fun toggleMetronome() {
        if (_isMetronomeRunning.value) {
            stopMetronome()
        } else {
            startMetronome()
        }
    }

    // Audio Rehearsal recording Actions
    fun startRecording(songId: Int) {
        try {
            val path = mediaManager.startRecording(songId)
            if (path != null) {
                _recordingState.value = RecordingStatus.Recording
                // Update db record with this path
                viewModelScope.launch(Dispatchers.IO) {
                    val song = repository.getSongById(songId)
                    if (song != null) {
                        repository.updateSong(song.copy(recordingPath = path))
                    }
                }
            }
        } catch (e: Throwable) {
            e.printStackTrace()
        }
    }

    fun stopRecording(songId: Int) {
        try {
            mediaManager.stopRecording()
        } catch (e: Throwable) {
            e.printStackTrace()
        } finally {
            _recordingState.value = RecordingStatus.Idle
        }
    }

    fun playRecording(filePath: String) {
        _recordingState.value = RecordingStatus.Playing(filePath)
        mediaManager.startPlaying(filePath) {
            _recordingState.value = RecordingStatus.Idle
        }
    }

    fun stopPlaying() {
        mediaManager.stopPlaying()
        _recordingState.value = RecordingStatus.Idle
    }

    fun deleteRecording(songId: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            val song = repository.getSongById(songId)
            if (song != null && song.recordingPath != null) {
                try {
                    val file = File(song.recordingPath)
                    if (file.exists()) {
                        file.delete()
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                repository.updateSong(song.copy(recordingPath = null))
                if (_recordingState.value is RecordingStatus.Playing) {
                    stopPlaying()
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        metronomeEngine.release()
        _mediaManager?.releaseAll()
    }
}

// Simple Metronome Tones Engine using background thread ToneGenerator
class MetronomeEngine {
    private val lock = Any()
    private var toneGenerator: android.media.ToneGenerator? = null
    private var job: kotlinx.coroutines.Job? = null
    var isRunning = false
        private set

    fun start(bpm: Int, onBeat: (measure: Int, beat: Int) -> Unit) {
        if (isRunning) stop()
        isRunning = true
        
        job = kotlinx.coroutines.CoroutineScope(Dispatchers.Default).launch {
            synchronized(lock) {
                try {
                    if (toneGenerator == null) {
                        toneGenerator = android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 100)
                    }
                } catch (e: Throwable) {
                    e.printStackTrace()
                }
            }
            var beatIndex = 0 // 0 to 3
            var measureIndex = 1
            while (isActive && isRunning) {
                // Return to UI thread for callbacks
                withContext(Dispatchers.Main) {
                    onBeat(measureIndex, beatIndex + 1)
                }

                // Play physical beep sound
                try {
                    synchronized(lock) {
                        if (beatIndex == 0) {
                            // High-pitched downbeat accent beep
                            toneGenerator?.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 120)
                        } else {
                            // Regular low-pitched beep
                            toneGenerator?.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 70)
                        }
                    }
                } catch (e: Throwable) {
                    e.printStackTrace()
                }

                val beatDurationMs = (60000L / bpm).coerceAtLeast(1)
                delay(beatDurationMs)

                beatIndex = (beatIndex + 1) % 4
                if (beatIndex == 0) {
                    measureIndex++
                }
            }
        }
    }

    fun stop() {
        isRunning = false
        job?.cancel()
        job = null
        synchronized(lock) {
            try {
                toneGenerator?.release()
            } catch (e: Throwable) {
                e.printStackTrace()
            }
            toneGenerator = null
        }
    }

    fun release() {
        stop()
    }
}
