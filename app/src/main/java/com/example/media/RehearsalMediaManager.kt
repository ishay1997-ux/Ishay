package com.example.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File

class RehearsalMediaManager(private val context: Context) {
    private var mediaRecorder: MediaRecorder? = null
    private var mediaPlayer: MediaPlayer? = null
    var isRecording = false
        private set
    var isPlaying = false
        private set

    fun getRecordingFileForSong(songId: Int): File {
        return File(context.filesDir, "rehearsal_$songId.m4a")
    }

    fun startRecording(songId: Int): String? {
        if (isRecording) stopRecording()

        val outputFile = getRecordingFileForSong(songId)
        if (outputFile.exists()) {
            outputFile.delete()
        }

        return try {
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(outputFile.absolutePath)
                prepare()
                start()
            }
            mediaRecorder = recorder
            isRecording = true
            outputFile.absolutePath
        } catch (e: Throwable) {
            e.printStackTrace()
            null
        }
    }

    fun stopRecording() {
        if (!isRecording) return
        try {
            mediaRecorder?.stop()
            mediaRecorder?.reset()
            mediaRecorder?.release()
        } catch (e: Throwable) {
            e.printStackTrace()
        } finally {
            mediaRecorder = null
            isRecording = false
        }
    }

    fun startPlaying(filePath: String, onFinished: () -> Unit) {
        if (isPlaying) stopPlaying()

        try {
            val player = MediaPlayer()
            player.setDataSource(filePath)
            player.prepare()
            player.start()
            mediaPlayer = player
            isPlaying = true

            player.setOnCompletionListener {
                stopPlaying()
                onFinished()
            }
        } catch (e: Throwable) {
            e.printStackTrace()
            onFinished()
        }
    }

    fun stopPlaying() {
        if (!isPlaying) return
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (e: Throwable) {
            e.printStackTrace()
        } finally {
            mediaPlayer = null
            isPlaying = false
        }
    }

    fun releaseAll() {
        stopRecording()
        stopPlaying()
    }
}
