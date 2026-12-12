package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CodecCapabilityChecker
import com.example.data.CodecSupportStatus
import com.example.data.FpsOption
import com.example.data.GradingControlId
import com.example.data.GradingControlMeta
import com.example.data.GradingControlSpecs
import com.example.data.GradingParams
import com.example.data.MediaStoreRepository
import com.example.data.SourceVideoInfo
import com.example.data.ToneCurve
import com.example.data.UiState
import com.example.export.ExportProgressState
import com.example.export.HdrExportManager
import com.example.export.HdrExportService
import com.example.export.PendingExportRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MediaStoreRepository(application.applicationContext)

    private val _sourceState = MutableStateFlow<UiState<SourceVideoInfo>>(UiState.Loading)
    val sourceState: StateFlow<UiState<SourceVideoInfo>> = _sourceState.asStateFlow()

    private val _gradingParams = MutableStateFlow(GradingParams())
    val gradingParams: StateFlow<GradingParams> = _gradingParams.asStateFlow()

    private val _codecSupport = MutableStateFlow(
        CodecSupportStatus(isSupported = false, reason = "Checking hardware encoder...")
    )
    val codecSupport: StateFlow<CodecSupportStatus> = _codecSupport.asStateFlow()

    private val _isHdrDisplay = MutableStateFlow(
        CodecCapabilityChecker.isHdr10DisplaySupported(application.applicationContext)
    )
    val isHdrDisplay: StateFlow<Boolean> = _isHdrDisplay.asStateFlow()

    private val _activeInfoMeta = MutableStateFlow<GradingControlMeta?>(null)
    val activeInfoMeta: StateFlow<GradingControlMeta?> = _activeInfoMeta.asStateFlow()

    val exportState: StateFlow<ExportProgressState> = HdrExportManager.state

    private var loadedUri: Uri? = null

    fun loadVideo(uri: Uri) {
        if (loadedUri == uri && _sourceState.value is UiState.Success) return
        loadedUri = uri
        _sourceState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.inspectSourceVideo(uri)
            result.onSuccess { info ->
                _sourceState.value = UiState.Success(info)
                checkCodecFor(info, _gradingParams.value.fpsOption)
            }.onFailure { err ->
                _sourceState.value = UiState.Error(
                    err.localizedMessage ?: "Failed to read the selected video file."
                )
            }
        }
    }

    fun retryLoad() {
        loadedUri?.let { uri ->
            loadedUri = null
            loadVideo(uri)
        }
    }

    private fun checkCodecFor(info: SourceVideoInfo, fpsOption: FpsOption) {
        val targetFps = fpsOption.fpsValue ?: info.frameRate.coerceAtLeast(24)
        viewModelScope.launch(Dispatchers.Default) {
            val status = CodecCapabilityChecker.checkHevcMain10HardwareSupport(
                width = info.width,
                height = info.height,
                fps = targetFps
            )
            _codecSupport.value = status
        }
    }

    fun updatePeakBrightness(value: Float) {
        _gradingParams.value = _gradingParams.value.copy(peakBrightnessNits = value)
    }

    fun updateDiffuseWhite(value: Float) {
        _gradingParams.value = _gradingParams.value.copy(diffuseWhiteNits = value)
    }

    fun updateGamma(value: Float) {
        _gradingParams.value = _gradingParams.value.copy(gamma = value)
    }

    fun updateExposure(value: Float) {
        _gradingParams.value = _gradingParams.value.copy(exposure = value)
    }

    fun updateContrast(value: Float) {
        _gradingParams.value = _gradingParams.value.copy(contrast = value)
    }

    fun updateSaturation(value: Float) {
        _gradingParams.value = _gradingParams.value.copy(saturation = value)
    }

    fun updateHighlights(value: Float) {
        _gradingParams.value = _gradingParams.value.copy(highlights = value)
    }

    fun updateShadows(value: Float) {
        _gradingParams.value = _gradingParams.value.copy(shadows = value)
    }

    fun selectCurve(curve: ToneCurve) {
        _gradingParams.value = _gradingParams.value.copy(curve = curve)
    }

    fun selectFps(fpsOption: FpsOption) {
        _gradingParams.value = _gradingParams.value.copy(fpsOption = fpsOption)
        val info = (_sourceState.value as? UiState.Success)?.data ?: return
        checkCodecFor(info, fpsOption)
    }

    fun resetGrading() {
        _gradingParams.value = GradingParams()
        val info = (_sourceState.value as? UiState.Success)?.data ?: return
        checkCodecFor(info, _gradingParams.value.fpsOption)
    }

    fun openControlInfo(id: GradingControlId) {
        _activeInfoMeta.value = GradingControlSpecs.get(id)
    }

    fun dismissControlInfo() {
        _activeInfoMeta.value = null
    }

    fun startExport() {
        val info = (_sourceState.value as? UiState.Success)?.data ?: return
        if (!_codecSupport.value.isSupported) return
        HdrExportService.startExport(
            context = getApplication(),
            request = PendingExportRequest(
                sourceInfo = info,
                gradingParams = _gradingParams.value
            )
        )
    }

    fun cancelExport() {
        HdrExportService.cancelExport(getApplication())
    }

    fun dismissExportSheet() {
        HdrExportManager.resetToIdle()
    }
}
