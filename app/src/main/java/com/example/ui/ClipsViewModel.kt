package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ExportedClip
import com.example.data.MediaStoreRepository
import com.example.data.UiState
import com.example.export.HdrTechnicalMetadata
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ClipsViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MediaStoreRepository(application.applicationContext)

    private val _clipsState = MutableStateFlow<UiState<List<ExportedClip>>>(UiState.Loading)
    val clipsState: StateFlow<UiState<List<ExportedClip>>> = _clipsState.asStateFlow()

    private val _thumbnails = MutableStateFlow<Map<Uri, Bitmap?>>(emptyMap())
    val thumbnails: StateFlow<Map<Uri, Bitmap?>> = _thumbnails.asStateFlow()

    private val _selectedMetadata = MutableStateFlow<Pair<ExportedClip, HdrTechnicalMetadata>?>(null)
    val selectedMetadata: StateFlow<Pair<ExportedClip, HdrTechnicalMetadata>?> = _selectedMetadata.asStateFlow()

    fun refreshClips() {
        _clipsState.value = UiState.Loading
        viewModelScope.launch {
            repository.loadExportedClips()
                .onSuccess { list ->
                    if (list.isEmpty()) {
                        _clipsState.value = UiState.Empty
                    } else {
                        _clipsState.value = UiState.Success(list)
                        list.forEach { clip -> loadThumbnailIfNeeded(clip.uri) }
                    }
                }
                .onFailure { err ->
                    _clipsState.value = UiState.Error(
                        err.localizedMessage ?: "Unable to read Movies/RyzenDVStudio from MediaStore."
                    )
                }
        }
    }

    private fun loadThumbnailIfNeeded(uri: Uri) {
        if (_thumbnails.value.containsKey(uri)) return
        viewModelScope.launch {
            val bmp = repository.loadThumbnail(uri)
            _thumbnails.value = _thumbnails.value + (uri to bmp)
        }
    }

    fun inspectMetadata(clip: ExportedClip) {
        viewModelScope.launch {
            val meta = repository.extractHdrTechnicalInfo(clip.uri)
            _selectedMetadata.value = clip to meta
        }
    }

    fun dismissMetadata() {
        _selectedMetadata.value = null
    }
}
