package com.example.trackmaintenance

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.util.Size
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.example.trackmaintenance.databinding.ActivityScanBinding
import com.google.firebase.firestore.FirebaseFirestore
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.io.Serializable
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import com.google.firebase.FirebaseApp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.os.CountDownTimer
import java.util.ArrayList

class scan : AppCompatActivity() {
    private lateinit var binding: ActivityScanBinding
    private lateinit var cameraExecutor: ExecutorService
    private var isScanning = false
    private var lastScannedValue: String? = null
    private lateinit var db: FirebaseFirestore
    private var cameraProvider: ProcessCameraProvider? = null

    // Set to store unique QR codes in the current batch
    private val currentBatch = HashSet<String>()
    // Temporary list to hold the parsed data for the current batch
    private val currentBatchData = mutableListOf<Map<String, String>>()
    // List to store all batches for the entire session
    private val allScannedData = mutableListOf<Map<String, Any>>()

    private var currentSessionId: String? = null
    private var scanningTimer: CountDownTimer? = null

    companion object {
        const val BATCH_SIZE = 4
        const val BATCH_SCAN_DURATION_MS = 5000L // 5 seconds
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityScanBinding.inflate(layoutInflater)
        setContentView(binding.root)

        cameraExecutor = Executors.newSingleThreadExecutor()

        if (FirebaseApp.getApps(this).isEmpty()) {
            FirebaseApp.initializeApp(this)
        }
        db = FirebaseFirestore.getInstance()

        binding.btnStartScan.setOnClickListener {
            startScanSession()
        }

        binding.btnStopScan.setOnClickListener {
            stopScanSession()
        }

        val requestPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { isGranted: Boolean ->
            if (!isGranted) {
                binding.currentScanStatusText.text = "Camera permission denied."
            }
        }
        requestPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun startScanSession() {
        if (!isScanning) {
            isScanning = true
            currentSessionId = UUID.randomUUID().toString()
            lastScannedValue = null
            currentBatch.clear()
            currentBatchData.clear()
            allScannedData.clear() // Clear all previous session data
            binding.currentScanStatusText.text = "Scanning..."
            binding.scannedItemsLayout.removeAllViews()
            startCamera()
            startBatchTimer()
        }
    }

    private fun startBatchTimer() {
        scanningTimer?.cancel() // Cancel any existing timer
        scanningTimer = object : CountDownTimer(BATCH_SCAN_DURATION_MS, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                binding.currentScanStatusText.text = "Scanning batch... Time left: ${millisUntilFinished / 1000}s"
            }
            override fun onFinish() {
                // Time for the current batch is up, process it and start a new one
                processBatch()
                startBatchTimer() // Restart the timer for the next batch
            }
        }.start()
    }

    private fun stopScanSession() {
        if (isScanning) {
            isScanning = false
            scanningTimer?.cancel()
            cameraProvider?.unbindAll()
            // Process the final, potentially incomplete, batch
            processBatch()
            // Pass the entire session's data to the Dashboard Activity
            navigateToDashboardActivity(allScannedData)
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.previewView.surfaceProvider)
            }
            val barcodeScanner = createBarcodeScanner()
            val imageAnalyzer = ImageAnalysis.Builder()
                .setTargetResolution(Size(1280, 720))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also {
                    it.setAnalyzer(cameraExecutor) { imageProxy ->
                        if (isScanning) {
                            processImageProxy(barcodeScanner, imageProxy)
                        } else {
                            imageProxy.close()
                        }
                    }
                }
            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            try {
                cameraProvider?.unbindAll()
                cameraProvider?.bindToLifecycle(this, cameraSelector, preview, imageAnalyzer)
            } catch (exc: Exception) {
                Log.e("ScanActivity", "Use case binding failed", exc)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun createBarcodeScanner(): BarcodeScanner {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        return BarcodeScanning.getClient(options)
    }

    private fun processImageProxy(barcodeScanner: BarcodeScanner, imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image ?: return
        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        barcodeScanner.process(image)
            .addOnSuccessListener { barcodes ->
                if (barcodes.isNotEmpty()) {
                    for (barcode in barcodes) {
                        val rawValue = barcode.rawValue
                        if (rawValue != lastScannedValue) {
                            lastScannedValue = rawValue
                            if (currentBatch.add(rawValue.toString())) {
                                val parsedData = parseQRCodeData(rawValue.toString())
                                currentBatchData.add(parsedData)
                            }
                        }
                    }
                }
            }
            .addOnFailureListener {
                binding.currentScanStatusText.text = "Failed to scan QR code."
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }

    private fun processBatch() {
        // Fill missing QR codes if the batch is incomplete
        while (currentBatchData.size < BATCH_SIZE) {
            val missingData = hashMapOf<String, String>()
            missingData["Vendor Lot No"] = "Missing"
            missingData["Type"] = "Missing"
            missingData["Date Of Supply"] = "Missing"
            missingData["Warrenty"] = "Missing"
            currentBatchData.add(missingData)
        }

        // Add inspection details and reset the batch
        val inspectionDate = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        val batchRecord = hashMapOf<String, Any>()
        batchRecord["items"] = ArrayList(currentBatchData)
        batchRecord["InspectionDate"] = inspectionDate

        allScannedData.add(batchRecord)
        displayBatchResult(batchRecord)

        currentBatch.clear()
        currentBatchData.clear()
        binding.currentScanStatusText.text = "New batch started. Scanning..."
    }

    private fun parseQRCodeData(data: String): HashMap<String, String> {
        val dataMap = hashMapOf<String, String>()
        val lines = data.split("\n")
        // Set default values for all possible keys
        dataMap["Vendor Lot No"] = "N/A"
        dataMap["Type"] = "N/A"
        dataMap["Date Of Supply"] = "N/A"
        dataMap["Warrenty"] = "N/A"

        for (line in lines) {
            val parts = line.split(":", limit = 2)
            if (parts.size == 2) {
                val key = parts[0].trim().replace("_", " ")
                val value = parts[1].trim()
                dataMap[key] = value
            }
        }
        return dataMap
    }

    private fun displayBatchResult(data: HashMap<String, Any>) {
        val batchTitleTextView = TextView(this)
        val batchNumber = allScannedData.size
        batchTitleTextView.text = "Batch $batchNumber"
        batchTitleTextView.textSize = 18f
        batchTitleTextView.setPadding(0, 16, 0, 8)
        binding.scannedItemsLayout.addView(batchTitleTextView)

        val items = data["items"] as? List<Map<String, String>>
        items?.forEachIndexed { index, item ->
            val resultTextView = TextView(this)
            val formattedText = item.entries.joinToString("\n") { (key, value) ->
                "$key: $value"
            }
            resultTextView.text = "Item ${index + 1}:\n$formattedText\n"
            resultTextView.setPadding(0, 8, 0, 8)
            binding.scannedItemsLayout.addView(resultTextView)
        }
    }

    private fun navigateToDashboardActivity(data: MutableList<Map<String, Any>>) {
        val intent = Intent(this, DashboardActivity::class.java)
        intent.putExtra("SCANNED_DATA_LIST", data as Serializable)
        startActivity(intent)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        scanningTimer?.cancel()
    }
}
