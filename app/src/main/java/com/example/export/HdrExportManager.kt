package com.example.export

import android.net.Uri
import com.example.data.ExportedClip
import com.example.data.GradingParams
import com.example.data.SourceVideoInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface ExportProgressState {
    data object Idle : ExportProgressState
    data class Exporting(
        val progressPercent: Int,
        val stageLabel: String
    ) : ExportProgressState
    data class Done(
        val clip: ExportedClip,
        val technicalMetadata: HdrTechnicalMetadata
    ) : ExportProgressState
    data class Failed(
        val message: String
    ) : ExportProgressState
}

data class PendingExportRequest(
    val sourceInfo: SourceVideoInfo,
    val gradingParams: GradingParams
)

object HdrExportManager {
    private val _state = MutableStateFlow<ExportProgressState>(ExportProgressState.Idle)
    val state: StateFlow<ExportProgressState> = _state.asStateFlow()

    @Volatile
    var pendingRequest: PendingExportRequest? = null

    fun updateState(newState: ExportProgressState) {
        _state.value = newState
    }

    fun resetToIdle() {
        _state.value = ExportProgressState.Idle
    }

    fun buildExportFileName(idBase: String, fps: Int, timestampStr: String): String {
        val cleanId = idBase.ifBlank { "clip" }
        return "${cleanId}_${fps}fps_HDR10_${timestampStr}.mp4"
    }
}
