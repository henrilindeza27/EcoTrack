package pt.ubi.di.pdm.ecotrack.ui.sensores

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import androidx.navigation.navOptions
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.databinding.FragmentSensoresBinding
import pt.ubi.di.pdm.ecotrack.ui.ARG_ACTION_ID
import pt.ubi.di.pdm.ecotrack.ui.formatNumber
import java.text.NumberFormat
import java.util.Locale

class SensoresFragment : Fragment() {
    private var _binding: FragmentSensoresBinding? = null
    private val binding get() = _binding!!

    private val viewModel: SensoresViewModel by viewModels {
        viewModelFactory {
            initializer { SensoresViewModel(appContainer.actionRepository, SensoresPhotos::delete) }
        }
    }

    private var stepsOn = false
    private var gpsOn = false
    private var dialog: AlertDialog? = null
    private var navigated = false
    private var shownPhoto: String? = null

    private val sensorManager get() = requireContext().getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val locationManager get() = requireContext().getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val stepListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) = viewModel.onStepCounter(event.values[0].toLong())
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    // Em API 29 estes métodos ainda são abstratos no LocationListener, por isso são todos implementados.
    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) = viewModel.onLocation(
            location.latitude, location.longitude,
            if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE,
            location.time,
        )

        override fun onProviderEnabled(provider: String) = refreshStatus()
        override fun onProviderDisabled(provider: String) = refreshStatus()

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private val locationPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { afterPermission() }
    private val stepsPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { afterPermission() }

    // shortcut: TakePicturePreview devolve só uma miniatura de baixa resolução; a foto em tamanho real
    // precisa de um FileProvider no manifest (TakePicture com uma Uri de ficheiro), a fazer quando o manifest puder mudar.
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        val app = context?.applicationContext
        if (bitmap != null && app != null) storePhoto { SensoresPhotos.saveBitmap(app, bitmap) }
    }

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val app = context?.applicationContext
        if (uri != null && app != null) storePhoto { SensoresPhotos.copyFromGallery(app, uri) }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSensoresBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.buttonModoManual.setOnClickListener { findNavController().navigateUp() }
        binding.buttonTirarFoto.setOnClickListener { takePhoto.launch(null) }
        binding.buttonGaleria.setOnClickListener {
            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.buttonGuardar.setOnClickListener { viewModel.save() }
        binding.buttonDefinicoes.setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", requireContext().packageName, null)),
            )
        }
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect { render(it) } }
        }
    }

    /** Só ouve sensores e GPS com o ecrã visível. */
    override fun onStart() {
        super.onStart()
        afterPermission()
    }

    override fun onStop() {
        super.onStop()
        dialog?.setOnDismissListener(null)
        dialog?.dismiss()
        dialog = null
        if (stepsOn) sensorManager.unregisterListener(stepListener)
        if (gpsOn) locationManager.removeUpdates(locationListener)
        stepsOn = false
        gpsOn = false
        viewModel.onListeningStopped()
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(requireContext(), permission) == PackageManager.PERMISSION_GRANTED

    private fun stepSensor(): Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

    private fun refreshStatus() {
        if (_binding == null) return
        viewModel.onStatus(
            hasStepSensor = stepSensor() != null,
            stepsGranted = granted(Manifest.permission.ACTIVITY_RECOGNITION),
            locationGranted = granted(Manifest.permission.ACCESS_FINE_LOCATION),
            gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER),
        )
        startListening()
    }

    private fun startListening() {
        val s = viewModel.state.value
        if (!stepsOn && s.hasStepSensor && s.stepsGranted) {
            stepsOn = sensorManager.registerListener(stepListener, stepSensor(), SensorManager.SENSOR_DELAY_UI)
        }
        if (!gpsOn && s.locationGranted) {
            try {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5_000L, 10f, locationListener, Looper.getMainLooper())
                gpsOn = true
            } catch (_: SecurityException) {
                // permissão retirada entre a verificação e o pedido: o chip passa a "sem permissão" no próximo refresh
            } catch (_: IllegalArgumentException) {
                // sem fornecedor GPS neste dispositivo
            }
        }
    }

    private fun afterPermission() {
        refreshStatus()
        askNext()
        updateSettingsButton()
    }

    /** Explicação própria antes do diálogo do sistema; cada permissão só é pedida uma vez por abertura do ecrã. */
    private fun askNext() {
        if (dialog != null) return
        val s = viewModel.state.value
        if (!s.locationGranted && !viewModel.askedLocation) {
            explain(R.string.sensores_perm_loc_titulo, R.string.sensores_perm_loc_texto, { viewModel.askedLocation = true }) {
                locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
        } else if (s.hasStepSensor && !s.stepsGranted && !viewModel.askedSteps) {
            explain(R.string.sensores_perm_passos_titulo, R.string.sensores_perm_passos_texto, { viewModel.askedSteps = true }) {
                stepsPermission.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            }
        }
    }

    // shortcut: o diálogo não sobrevive à rotação; volta a aparecer no onStart porque a flag só é marcada ao responder.
    private fun explain(title: Int, message: Int, markAsked: () -> Unit, request: () -> Unit) {
        dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.sensores_perm_continuar) { _, _ ->
                markAsked()
                request()
            }
            .setNegativeButton(R.string.sensores_perm_agora_nao) { _, _ ->
                markAsked()
                view?.post { askNext() } // o diálogo ainda está a fechar
            }
            .setOnCancelListener { markAsked() }
            .setOnDismissListener { dialog = null }
            .show()
    }

    /** Recusa permanente: o sistema já não mostra o pedido, só as definições da app resolvem. */
    private fun updateSettingsButton() {
        if (_binding == null) return
        val s = viewModel.state.value
        val locBlocked = !s.locationGranted && viewModel.askedLocation &&
            !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
        val stepsBlocked = s.hasStepSensor && !s.stepsGranted && viewModel.askedSteps &&
            !shouldShowRequestPermissionRationale(Manifest.permission.ACTIVITY_RECOGNITION)
        binding.buttonDefinicoes.isVisible = locBlocked || stepsBlocked
    }

    private fun storePhoto(copy: () -> String?) {
        lifecycleScope.launch {
            val uri = withContext(Dispatchers.IO) { copy() }
            if (uri == null) Toast.makeText(context ?: return@launch, R.string.sensores_foto_erro, Toast.LENGTH_SHORT).show()
            else viewModel.onPhotoChosen(uri)
        }
    }

    private fun render(state: SensoresUiState) {
        state.createdId?.let { id ->
            if (!navigated) {
                navigated = true
                findNavController().navigate(
                    R.id.acaoRegistadaFragment,
                    bundleOf(ARG_ACTION_ID to id),
                    // Voltar a partir da recompensa não deve reabrir o formulário já guardado.
                    navOptions { popUpTo(R.id.registarFragment) { inclusive = true } },
                )
            }
            return
        }
        binding.textSemSensor.isVisible = !state.hasStepSensor
        binding.textPassos.isVisible = state.hasStepSensor
        binding.textPassosKm.isVisible = state.hasStepSensor
        binding.textPassos.text = getString(R.string.sensores_passos_valor, NumberFormat.getIntegerInstance(PT).format(state.steps.steps))
        binding.textPassosKm.text = getString(R.string.sensores_passos_km, formatNumber(state.stepsKm))
        binding.textGps.text = getString(R.string.sensores_gps_valor, km2(state.gpsKm), state.track.durationMin)
        binding.textDica.isVisible = state.distanceKm <= 0.0

        binding.chipLocalizacao.setText(
            when (state.locationChip) {
                LocationChip.ACTIVE -> R.string.sensores_chip_loc_ativa
                LocationChip.NO_PERMISSION -> R.string.sensores_chip_loc_sem_permissao
                LocationChip.OFF -> R.string.sensores_chip_loc_desligada
            },
        )
        binding.chipPassos.setText(
            when (state.stepsChip) {
                StepsChip.ACTIVE -> R.string.sensores_chip_passos_ativos
                StepsChip.NO_PERMISSION -> R.string.sensores_chip_passos_sem_permissao
                StepsChip.NO_SENSOR -> R.string.sensores_chip_passos_sem_sensor
            },
        )
        if (state.photoUri != shownPhoto) {
            shownPhoto = state.photoUri
            binding.imageFoto.isVisible = state.photoUri != null
            binding.textFotoMarcador.isVisible = state.photoUri == null
            state.photoUri?.let { binding.imageFoto.setImageURI(Uri.parse(it)) }
        }
        binding.buttonGuardar.isEnabled = state.canSave
        updateSettingsButton()
    }

    private fun km2(km: Double) = NumberFormat.getNumberInstance(PT).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }.format(km)

    override fun onDestroyView() {
        super.onDestroyView()
        shownPhoto = null
        _binding = null
    }

    private companion object {
        val PT: Locale = Locale.forLanguageTag("pt-PT")
    }
}
