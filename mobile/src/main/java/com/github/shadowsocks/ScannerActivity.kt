package com.github.shadowsocks

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import me.dm7.barcodescanner.zxing.ZXingScannerView
import com.google.zxing.Result

class ScannerActivity : AppCompatActivity(), ZXingScannerView.ResultHandler {
    private lateinit var scannerView: ZXingScannerView
    private var scannerActive = false
    private val invalidResultRetry = Runnable {
        if (!scannerActive) return@Runnable
        showTransientMessage(findViewById(android.R.id.content), "QR code does not contain a valid SSR link.")
        startScanning()
    }
    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!scannerActive || isFinishing || isDestroyed) {
            return@registerForActivityResult
        }
        if (granted) {
            startScanning()
        } else {
            showTransientMessage(findViewById(android.R.id.content), "Camera permission is required to scan QR codes.")
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.layout_scanner)
        configureToolbar(findViewById<Toolbar>(R.id.toolbar), R.string.add_profile_methods_scan_qr_code, showHomeAsUp = true)
        scannerView = findViewById(R.id.scanner)
    }

    override fun onResume() {
        super.onResume()
        scannerActive = true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startScanning()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onPause() {
        scannerActive = false
        scannerView.removeCallbacks(invalidResultRetry)
        scannerView.stopCameraPreview()
        scannerView.stopCamera()
        super.onPause()
    }

    override fun onDestroy() {
        if (::scannerView.isInitialized) {
            scannerView.removeCallbacks(invalidResultRetry)
        }
        super.onDestroy()
    }

    override fun handleResult(rawResult: Result?) {
        val text = rawResult?.text.orEmpty()
        val imported = AppServices.profileRepository.importProfiles(text)
        if (imported.isNotEmpty()) {
            showTransientMessage(findViewById(android.R.id.content), "Imported ${imported.size} profile(s)")
            finish()
        } else {
            scannerView.removeCallbacks(invalidResultRetry)
            scannerView.postDelayed(invalidResultRetry, 500L)
        }
    }

    private fun startScanning() {
        if (!scannerActive || isFinishing || isDestroyed) return
        scannerView.setResultHandler(this)
        scannerView.startCamera()
    }
}
