package com.example.trackmaintenance

import android.os.Bundle
import android.util.Log
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.trackmaintenance.databinding.ActivityDebugBinding
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.QuerySnapshot

class DebugActivity : AppCompatActivity() {
    private lateinit var binding: ActivityDebugBinding
    private lateinit var db: FirebaseFirestore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDebugBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // CRITICAL: Initialize Firebase App if it's not already initialized.
        if (FirebaseApp.getApps(this).isEmpty()) {
            FirebaseApp.initializeApp(this)
        }
        db = FirebaseFirestore.getInstance()

        binding.btnRefresh.setOnClickListener {
            fetchDebugData()
        }

        fetchDebugData()
    }

    private fun fetchDebugData() {
        binding.textViewDebugOutput.text = "Fetching data..."
        db.collection("scans")
            .get()
            .addOnSuccessListener { querySnapshot ->
                val allOutput = StringBuilder()
                val totalSessions = querySnapshot.size()
                allOutput.append("Total Sessions Found: $totalSessions\n\n")

                if (totalSessions > 0) {
                    val allItemsTasks = querySnapshot.documents.map { sessionDoc ->
                        sessionDoc.reference.collection("items").get()
                    }

                    Tasks.whenAllSuccess<QuerySnapshot>(allItemsTasks)
                        .addOnSuccessListener { results ->
                            results.forEachIndexed { sessionIndex, itemsSnapshot ->
                                allOutput.append("--- Session: ${sessionIndex + 1} ---\n")
                                if (itemsSnapshot.isEmpty) {
                                    allOutput.append("  No items found for this session.\n")
                                } else {
                                    itemsSnapshot.documents.forEachIndexed { itemIndex, itemDoc ->
                                        val itemData = itemDoc.data
                                        allOutput.append("  Batch ${itemIndex + 1}:\n")
                                        allOutput.append("    Inspection Date: ${itemData?.get("InspectionDate")}\n")

                                        val qrItems = itemData?.get("items") as? List<Map<String, String>>
                                        qrItems?.forEachIndexed { qrIndex, qrItem ->
                                            allOutput.append("      QR ${qrIndex + 1}:\n")
                                            allOutput.append("        Vendor Lot No: ${qrItem["Vendor Lot No"]}\n")
                                            allOutput.append("        Type: ${qrItem["Type"]}\n")
                                            allOutput.append("        Date Of Supply: ${qrItem["Date Of Supply"]}\n")
                                            allOutput.append("        Warrenty: ${qrItem["Warrenty"]}\n")
                                        }
                                        allOutput.append("\n")
                                    }
                                }
                                allOutput.append("----------------------------\n\n")
                            }
                            binding.textViewDebugOutput.text = allOutput.toString()
                        }
                        .addOnFailureListener { e ->
                            Log.e("DebugActivity", "Error fetching items: ${e.message}")
                            binding.textViewDebugOutput.text = "Error fetching details: ${e.message}"
                        }
                } else {
                    binding.textViewDebugOutput.text = "No scan sessions found in Firestore."
                }
            }
            .addOnFailureListener { e ->
                Log.e("DebugActivity", "Error fetching sessions: ${e.message}")
                binding.textViewDebugOutput.text = "Error fetching sessions: ${e.message}"
            }
    }
}
