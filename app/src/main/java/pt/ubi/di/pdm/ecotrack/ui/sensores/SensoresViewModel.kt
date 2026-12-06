package pt.ubi.di.pdm.ecotrack.ui.sensores

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.data.ActionDraft
import pt.ubi.di.pdm.ecotrack.data.ActionRepository
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.ActionType
import pt.ubi.di.pdm.ecotrack.domain.Impact

data class SensoresUiState(
    val steps: StepCount = StepCount(),
    val track: GpsTrack = GpsTrack(),
    val photoUri: String? = null,
    val hasStepSensor: Boolean = true,
    val stepsGranted: Boolean = false,
    val locationGranted: Boolean = false,
    val gpsEnabled: Boolean = true,
    val saving: Boolean = false,
    /** Id da ação criada: o Fragment navega para "Ação registada". */
    val createdId: String? = null,
) {
    val stepsKm: Double get() = stepsToKm(steps.steps)
    val gpsKm: Double get() = track.km
    val distanceKm: Double get() = chooseKm(gpsKm, stepsKm)
    val canSave: Boolean get() = !saving && createdId == null && distanceKm >= MIN_SAVE_KM
    val locationChip: LocationChip get() = locationChip(locationGranted, gpsEnabled)
    val stepsChip: StepsChip get() = stepsChip(hasStepSensor, stepsGranted)
}

/** [deletePhoto] apaga o ficheiro copiado para `filesDir/photos`; separado para o ViewModel correr na JVM. */
class SensoresViewModel(
    private val repository: ActionRepository,
    private val deletePhoto: (String) -> Unit = {},
) : ViewModel() {
    private val _state = MutableStateFlow(SensoresUiState())
    val state: StateFlow<SensoresUiState> = _state.asStateFlow()

    /** Já mostrámos a explicação e pedimos: não insistir depois de uma recusa. */
    var askedLocation = false
    var askedSteps = false

    fun onStatus(hasStepSensor: Boolean, stepsGranted: Boolean, locationGranted: Boolean, gpsEnabled: Boolean) =
        _state.update {
            it.copy(
                hasStepSensor = hasStepSensor, stepsGranted = stepsGranted,
                locationGranted = locationGranted, gpsEnabled = gpsEnabled,
            )
        }

    fun onStepCounter(total: Long) = _state.update { it.copy(steps = it.steps.update(total)) }

    fun onLocation(lat: Double, lon: Double, accuracyM: Float, timeMs: Long) =
        _state.update { it.copy(track = it.track.accept(GpsFix(lat, lon, accuracyM, timeMs))) }

    /** O ecrã deixou de ouvir os sensores: o próximo valor é uma nova base. */
    fun onListeningStopped() = _state.update { it.copy(steps = it.steps.pause(), track = it.track.pause()) }

    fun onPhotoChosen(uri: String) {
        _state.value.photoUri?.let(deletePhoto)
        _state.update { it.copy(photoUri = uri) }
    }

    fun save() {
        val s = _state.value
        if (!s.canSave) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val km = roundKm(s.distanceKm).coerceAtMost(Impact.MAX_QUANTITY)
                val id = repository.create(ActionDraft(ActionType.CAMINHAR, km, ActionSource.SENSOR, s.photoUri))
                _state.update { it.copy(createdId = id) }
            } finally {
                _state.update { it.copy(saving = false) }
            }
        }
    }

    override fun onCleared() {
        val s = _state.value
        if (s.createdId == null) s.photoUri?.let(deletePhoto)
    }
}
