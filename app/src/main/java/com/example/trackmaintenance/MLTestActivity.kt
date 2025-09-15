package com.example.trackmaintenance

import android.Manifest
import android.os.Bundle
import android.util.Log
import android.util.Size
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.example.trackmaintenance.databinding.ActivityMltestBinding
import com.google.firebase.FirebaseApp
import java.io.ByteArrayOutputStream
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject
import android.graphics.BitmapFactory

class MLTestActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMltestBinding
    private lateinit var cameraExecutor: ExecutorService
    private var imageCapture: ImageCapture? = null

    companion object {
        const val ML_MODEL_URL = "https://serverless.roboflow.com/infer/workflows/arpit-ai56l/custom-workflow-5"
        const val API_KEY = "NriVssMTQ8OJ7wxGDJEs"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMltestBinding.inflate(layoutInflater)
        setContentView(binding.root)

        cameraExecutor = Executors.newSingleThreadExecutor()

        if (FirebaseApp.getApps(this).isEmpty()) {
            FirebaseApp.initializeApp(this)
        }

        val requestPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { isGranted: Boolean ->
            if (isGranted) {
                startCamera()
            } else {
                binding.assessmentText.text = "Camera permission denied."
            }
        }
        requestPermissionLauncher.launch(Manifest.permission.CAMERA)

        binding.btnCaptureAndAssess.setOnClickListener {
            capturePhotoAndAssess()
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.previewView.surfaceProvider)
            }
            imageCapture = ImageCapture.Builder().build()
            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageCapture)
            } catch (exc: Exception) {
                Log.e("MLTestActivity", "Use case binding failed", exc)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun capturePhotoAndAssess() {
        val imageCapture = imageCapture ?: return

        binding.assessmentText.text = "Sending photo to ML model..."

        imageCapture.takePicture(
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val buffer = image.planes[0].buffer
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)

                    val outputStream = ByteArrayOutputStream()
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, outputStream)
                    val byteArray = outputStream.toByteArray()
                    val base64Image = android.util.Base64.encodeToString(byteArray, android.util.Base64.DEFAULT)

                    sendToMLModel(base64Image)
                    image.close()
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e("MLTestActivity", "Photo capture failed: ${exception.message}", exception)
                    Toast.makeText(this@MLTestActivity, "Photo capture failed!", Toast.LENGTH_SHORT).show()
                    binding.assessmentText.text = "Capture failed."
                }
            }
        )
    }

    private fun sendToMLModel(base64Image: String) {
        cameraExecutor.execute {
            var connection: HttpsURLConnection? = null
            var assessment = "Error"
            try {
                val url = URL(ML_MODEL_URL)
                connection = url.openConnection() as HttpsURLConnection
                connection.requestMethod = "POST"
                connection.setRequestProperty("Content-Type", "application/json")
                connection.doOutput = true
                connection.connectTimeout = TimeUnit.SECONDS.toMillis(15).toInt()
                connection.readTimeout = TimeUnit.SECONDS.toMillis(15).toInt()

                val jsonObject = JSONObject().apply {
                    put("api_key", API_KEY)
                    put("inputs", JSONObject().apply {
                        put("image", JSONObject().apply {
                            put("type", "base64")
                            put("value", base64Image)
                        })
                    })
                }

                connection.outputStream.use { os ->
                    val input = jsonObject.toString().toByteArray(Charsets.UTF_8)
                    os.write(input, 0, input.size)
                }

                if (connection.responseCode == HttpsURLConnection.HTTP_OK) {
                    connection.inputStream.use { stream ->
                        val response = stream.bufferedReader().readText()
                        val responseJson = JSONObject(response)
                        // Note: Roboflow response structure is complex.
                        // This is a placeholder for parsing the workflow output.
                        // You will need to inspect your model's response to get the correct path.
                        val workflowOutput = responseJson.getJSONArray("workflow_outputs")
                        if (workflowOutput.length() > 0) {
                            val firstOutput = workflowOutput.getJSONObject(0)
                            assessment = firstOutput.getString("name") // Assuming 'name' is the assessment
                        } else {
                            assessment = "No valid output found"
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("MLTestActivity", "ML Model API call failed: ${e.message}", e)
                assessment = "API call failed: ${e.message}"
            } finally {
                connection?.disconnect()
                runOnUiThread {
                    binding.assessmentText.text = "Assessment: $assessment"
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }
}
