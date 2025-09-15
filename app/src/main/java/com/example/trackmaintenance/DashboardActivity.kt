package com.example.trackmaintenance

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.trackmaintenance.databinding.ActivityDashboardBinding
import com.google.firebase.firestore.FirebaseFirestore
import java.io.Serializable
import java.util.ArrayList
import java.util.UUID

class DashboardActivity : AppCompatActivity() {
    private lateinit var binding: ActivityDashboardBinding
    private lateinit var db: FirebaseFirestore
    private lateinit var historyItemsLayout: LinearLayout
    private var scannedDataList: ArrayList<HashMap<String, Any>>? = null
    private var currentSessionId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDashboardBinding.inflate(layoutInflater)
        setContentView(binding.root)

        db = FirebaseFirestore.getInstance()
        historyItemsLayout = binding.historyItemsLayout

        // Retrieve the data list passed from the scanning activity
        scannedDataList = intent.getSerializableExtra("SCANNED_DATA_LIST") as? ArrayList<HashMap<String, Any>>
        currentSessionId = intent.getStringExtra("SESSION_ID")

        if (scannedDataList != null && scannedDataList!!.isNotEmpty()) {
            // Calculate total number of scanned items across all batches
            val totalScans = scannedDataList!!.sumOf { (it["items"] as? List<*>)?.size ?: 0 }
            binding.summaryTextView.text = "Total QR Codes Scanned: $totalScans"
            binding.summaryTextView.append("\nAssessment: Good")

            historyItemsLayout.removeAllViews()
            scannedDataList!!.forEachIndexed { batchIndex, batchRecord ->
                // Extract items and inspection date from each batch record
                val items = batchRecord["items"] as? List<Map<String, String>>
                val inspectionDate = batchRecord["InspectionDate"] as? String

                val batchTitleTextView = TextView(this)
                batchTitleTextView.text = "Batch ${batchIndex + 1} (Inspection Date: $inspectionDate)"
                batchTitleTextView.textSize = 18f
                batchTitleTextView.setPadding(0, 16, 0, 8)
                historyItemsLayout.addView(batchTitleTextView)

                items?.forEachIndexed { itemIndex, item ->
                    val resultTextView = TextView(this)
                    val formattedText = item.entries.joinToString("\n") { (key, value) ->
                        "$key: $value"
                    }
                    resultTextView.text = "Item ${itemIndex + 1}:\n$formattedText\n"
                    resultTextView.setPadding(0, 8, 0, 8)
                    historyItemsLayout.addView(resultTextView)
                }
            }
        } else {
            binding.summaryTextView.text = "No scan session found."
        }

        binding.btnUpdateDatabase.setOnClickListener {
            if (scannedDataList != null && scannedDataList!!.isNotEmpty()) {
                storeDataInFirestore(scannedDataList!!)
            } else {
                Toast.makeText(this, "No data to update.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun storeDataInFirestore(dataList: ArrayList<HashMap<String, Any>>) {
        val batch = db.batch()
        val sessionId = currentSessionId ?: UUID.randomUUID().toString()
        val collectionRef = db.collection("scans/$sessionId/items")

        dataList.forEach { data ->
            val newDocRef = collectionRef.document()
            batch.set(newDocRef, data)
        }

        batch.commit().addOnSuccessListener {
            Toast.makeText(this, "Data updated successfully!", Toast.LENGTH_SHORT).show()
        }.addOnFailureListener { e ->
            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
