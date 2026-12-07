package de.kernrot.carstats.ui.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.LayoutInflater
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import de.kernrot.carstats.R
import de.kernrot.carstats.databinding.FragmentCameraBinding
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max

data class AvailableCamera(
    val id: String,
    val label: String,
    val previewSize: Size,
)

class CameraFragment : Fragment() {

    private var _binding: FragmentCameraBinding? = null
    private val binding get() = _binding!!

    private var cameraManager: CameraManager? = null
    private var availableCameras: List<AvailableCamera> = emptyList()
    private var selectedCameraId: String? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var currentPreviewSize: Size? = null

    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    private val sessionExecutor = Executors.newSingleThreadExecutor()

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            loadCamerasAndStart()
        } else {
            showOverlay(
                message = "Kamera-Berechtigung wurde nicht erteilt.",
                showPermissionButton = true,
            )
        }
    }

    private val surfaceTextureListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            openSelectedCamera()
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
            configureTransform(width, height)
        }

        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
            closeCamera()
            return true
        }

        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCameraBinding.inflate(inflater, container, false)
        cameraManager = requireContext().getSystemService(Context.CAMERA_SERVICE) as CameraManager

        binding.buttonRequestCameraPermission.setOnClickListener {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        }

        return binding.root
    }

    override fun onResume() {
        super.onResume()
        startBackgroundThread()
        if (hasCameraPermission()) {
            loadCamerasAndStart()
        } else {
            showOverlay(
                message = "Für das Live-Kamerabild wird die Kamera-Berechtigung benötigt.",
                showPermissionButton = true,
            )
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onPause() {
        closeCamera()
        stopBackgroundThread()
        super.onPause()
    }

    override fun onDestroyView() {
        closeCamera()
        _binding = null
        super.onDestroyView()
    }

    override fun onDestroy() {
        super.onDestroy()
        sessionExecutor.shutdownNow()
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun loadCamerasAndStart() {
        val manager = cameraManager ?: return
        val cameras = mutableListOf<AvailableCamera>()

        try {
            for (cameraId in manager.cameraIdList) {
                val characteristics = manager.getCameraCharacteristics(cameraId)
                val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
                val facingLabel = when (facing) {
                    CameraCharacteristics.LENS_FACING_BACK -> "Hinten"
                    CameraCharacteristics.LENS_FACING_FRONT -> "Vorne"
                    CameraCharacteristics.LENS_FACING_EXTERNAL -> "Extern"
                    else -> "Kamera"
                }
                val streamMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val outputSizes = streamMap?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
                val previewSize = choosePreviewSize(outputSizes)
                cameras.add(
                    AvailableCamera(
                        id = cameraId,
                        label = "$facingLabel ($cameraId)",
                        previewSize = previewSize,
                    )
                )
            }
        } catch (e: Exception) {
            showOverlay("Kameras konnten nicht abgefragt werden: ${e.message}", false)
            return
        }

        availableCameras = cameras
        renderCameraButtons()

        if (availableCameras.isEmpty()) {
            binding.textCameraMeta.text = "0 Kameras"
            showOverlay("Auf diesem Gerät ist keine Kamera verfügbar.", false)
            return
        }

        if (selectedCameraId == null || availableCameras.none { it.id == selectedCameraId }) {
            selectedCameraId = availableCameras.first().id
        }
        updateButtonSelection()

        val textureView = binding.textureCameraPreview
        if (textureView.isAvailable) {
            openSelectedCamera()
        } else {
            textureView.surfaceTextureListener = surfaceTextureListener
        }
    }

    private fun choosePreviewSize(sizes: List<Size>): Size {
        if (sizes.isEmpty()) return Size(1280, 720)
        val reasonable = sizes.filter { it.width <= 1920 && it.height <= 1080 }
        val pool = reasonable.ifEmpty { sizes }
        return pool.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: Size(1280, 720)
    }

    private fun renderCameraButtons() {
        val container = binding.cameraSelectorContainer
        container.removeAllViews()

        if (availableCameras.isEmpty()) {
            binding.scrollCameraSelector.visibility = View.GONE
            return
        }

        binding.scrollCameraSelector.visibility = View.VISIBLE
        val marginEndPx = (8 * resources.displayMetrics.density).toInt()

        for (camera in availableCameras) {
            val button = MaterialButton(
                requireContext(),
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                tag = camera.id
                text = camera.label
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = marginEndPx
                }
                setOnClickListener {
                    if (selectedCameraId != camera.id) {
                        selectedCameraId = camera.id
                        updateButtonSelection()
                        closeCamera()
                        openSelectedCamera()
                    }
                }
            }
            container.addView(button)
        }
    }

    private fun updateButtonSelection() {
        val container = binding.cameraSelectorContainer
        val accentColor = ContextCompat.getColor(requireContext(), R.color.accent_primary)
        val onAccentColor = ContextCompat.getColor(requireContext(), R.color.on_accent)
        val textPrimary = ContextCompat.getColor(requireContext(), R.color.text_primary)
        val borderColor = ContextCompat.getColor(requireContext(), R.color.border_subtle)
        val surfaceColor = ContextCompat.getColor(requireContext(), R.color.bg_surface)

        for (i in 0 until container.childCount) {
            val button = container.getChildAt(i) as? MaterialButton ?: continue
            val isSelected = button.tag == selectedCameraId
            if (isSelected) {
                button.backgroundTintList = ColorStateList.valueOf(accentColor)
                button.setTextColor(onAccentColor)
                button.strokeColor = ColorStateList.valueOf(accentColor)
            } else {
                button.backgroundTintList = ColorStateList.valueOf(surfaceColor)
                button.setTextColor(textPrimary)
                button.strokeColor = ColorStateList.valueOf(borderColor)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openSelectedCamera() {
        val binding = _binding ?: return
        val manager = cameraManager ?: return
        val camera = availableCameras.firstOrNull { it.id == selectedCameraId } ?: return
        if (!hasCameraPermission() || !binding.textureCameraPreview.isAvailable) return

        closeCamera()
        currentPreviewSize = camera.previewSize
        binding.textCameraMeta.text = "${camera.label} · ${camera.previewSize.width}x${camera.previewSize.height}"
        hideOverlay()

        try {
            manager.openCamera(
                camera.id,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(device: CameraDevice) {
                        cameraDevice = device
                        startPreviewSession(device, camera.previewSize)
                    }

                    override fun onDisconnected(device: CameraDevice) {
                        device.close()
                        if (cameraDevice == device) {
                            cameraDevice = null
                        }
                        activity?.runOnUiThread {
                            showOverlay("Kamera wurde getrennt.", false)
                        }
                    }

                    override fun onError(device: CameraDevice, error: Int) {
                        device.close()
                        if (cameraDevice == device) {
                            cameraDevice = null
                        }
                        activity?.runOnUiThread {
                            showOverlay("Kamerafehler (Code $error).", false)
                        }
                    }
                },
                backgroundHandler
            )
        } catch (e: Exception) {
            showOverlay("Kamera konnte nicht geöffnet werden: ${e.message}", false)
        }
    }

    private fun startPreviewSession(device: CameraDevice, previewSize: Size) {
        val binding = _binding ?: return
        val surfaceTexture = binding.textureCameraPreview.surfaceTexture ?: return
        surfaceTexture.setDefaultBufferSize(previewSize.width, previewSize.height)

        activity?.runOnUiThread {
            val view = _binding?.textureCameraPreview ?: return@runOnUiThread
            configureTransform(view.width, view.height)
        }

        val surface = Surface(surfaceTexture)
        previewSurface = surface

        try {
            val requestBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            }

            val outputConfig = OutputConfiguration(surface)
            val sessionConfig = SessionConfiguration(
                SessionConfiguration.SESSION_REGULAR,
                listOf(outputConfig),
                sessionExecutor,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (cameraDevice == null) return
                        captureSession = session
                        try {
                            session.setRepeatingRequest(requestBuilder.build(), null, backgroundHandler)
                        } catch (e: Exception) {
                            activity?.runOnUiThread {
                                showOverlay("Live-Vorschau fehlgeschlagen: ${e.message}", false)
                            }
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        activity?.runOnUiThread {
                            showOverlay("Kamera-Session konnte nicht konfiguriert werden.", false)
                        }
                    }
                }
            )
            device.createCaptureSession(sessionConfig)
        } catch (e: Exception) {
            activity?.runOnUiThread {
                showOverlay("Kamera-Session Fehler: ${e.message}", false)
            }
        }
    }

    private fun configureTransform(viewWidth: Int, viewHeight: Int) {
        val binding = _binding ?: return
        val previewSize = currentPreviewSize ?: return
        if (viewWidth == 0 || viewHeight == 0) return

        val matrix = Matrix()
        val viewRect = RectF(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat())
        val bufferRect = RectF(0f, 0f, previewSize.height.toFloat(), previewSize.width.toFloat())
        val centerX = viewRect.centerX()
        val centerY = viewRect.centerY()

        val rotation = binding.textureCameraPreview.display?.rotation ?: Surface.ROTATION_0
        if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) {
            bufferRect.offset(centerX - bufferRect.centerX(), centerY - bufferRect.centerY())
            matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)
            val scale = max(
                viewHeight.toFloat() / previewSize.height,
                viewWidth.toFloat() / previewSize.width
            )
            matrix.postScale(scale, scale, centerX, centerY)
            matrix.postRotate((90 * (rotation - 2)).toFloat(), centerX, centerY)
        } else if (rotation == Surface.ROTATION_180) {
            matrix.postRotate(180f, centerX, centerY)
        } else {
            val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
            val previewAspect = previewSize.width.toFloat() / previewSize.height.toFloat()
            if (abs(viewAspect - previewAspect) > 0.01f) {
                val scaleX: Float
                val scaleY: Float
                if (previewAspect > viewAspect) {
                    scaleX = previewAspect / viewAspect
                    scaleY = 1f
                } else {
                    scaleX = 1f
                    scaleY = viewAspect / previewAspect
                }
                matrix.setScale(scaleX, scaleY, centerX, centerY)
            }
        }

        binding.textureCameraPreview.setTransform(matrix)
    }

    private fun closeCamera() {
        try {
            captureSession?.close()
        } catch (_: Exception) {
        } finally {
            captureSession = null
        }

        try {
            cameraDevice?.close()
        } catch (_: Exception) {
        } finally {
            cameraDevice = null
        }

        try {
            previewSurface?.release()
        } catch (_: Exception) {
        } finally {
            previewSurface = null
        }
    }

    private fun startBackgroundThread() {
        if (backgroundThread != null) return
        backgroundThread = HandlerThread("CameraBackground").also {
            it.start()
            backgroundHandler = Handler(it.looper)
        }
    }

    private fun stopBackgroundThread() {
        backgroundThread?.quitSafely()
        try {
            backgroundThread?.join(500)
        } catch (_: InterruptedException) {
        } finally {
            backgroundThread = null
            backgroundHandler = null
        }
    }

    private fun showOverlay(message: String, showPermissionButton: Boolean) {
        val binding = _binding ?: return
        binding.cameraOverlayContainer.visibility = View.VISIBLE
        binding.textCameraStatus.text = message
        binding.buttonRequestCameraPermission.visibility =
            if (showPermissionButton) View.VISIBLE else View.GONE
    }

    private fun hideOverlay() {
        val binding = _binding ?: return
        binding.cameraOverlayContainer.visibility = View.GONE
    }
}
