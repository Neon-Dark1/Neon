package com.example.data

import android.net.Uri

data class SourceVideoInfo(
    val uri: Uri,
    val displayName: String,
    val idBase: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val frameRate: Int,
    val bitrateBps: Long,
    val sizeBytes: Long
) {
    val resolutionLabel: String get() = "${width}×${height}"
}

data class CodecSupportStatus(
    val isSupported: Boolean,
    val codecName: String? = null,
    val reason: String? = null
)

data class ExportedClip(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val fps: Int,
    val durationMs: Long,
    val videoBitrateBps: Long,
    val peakNits: Int,
    val maxCll: Int,
    val maxFall: Int,
    val dateAddedSec: Long
) {
    val resolutionLabel: String get() = "${width}×${height}"
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data object Empty : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
