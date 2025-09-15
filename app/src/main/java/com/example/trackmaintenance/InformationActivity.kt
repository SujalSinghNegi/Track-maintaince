package com.example.trackmaintenance

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.trackmaintenance.databinding.ActivityInformationBinding

class InformationActivity : AppCompatActivity() {
    private lateinit var binding: ActivityInformationBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityInformationBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Retrieve the data passed from the previous activity
        val qrCodeData = intent.getStringExtra("QR_CODE_DATA")

        // Display the data in the TextView
        binding.informationTextView.text = qrCodeData
    }
}

