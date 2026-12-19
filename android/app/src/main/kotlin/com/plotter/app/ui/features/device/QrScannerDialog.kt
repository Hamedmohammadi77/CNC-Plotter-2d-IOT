package com.plotter.app.ui.features.device

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.plotter.protocol.PairingQrParser
import zxingcpp.BarcodeReader
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@Composable
fun QrScannerDialog(
    onQrScanned: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var permanentlyDenied by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasPermission = granted
        if (granted) permanentlyDenied = false
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        if (!granted && activity != null) {
            permanentlyDenied = !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Scan Pairing QR (PLT1)", style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Close scanner") }
                }
                if (hasPermission) {
                    CameraQrPreview(onQrFound = onQrScanned, modifier = Modifier.fillMaxWidth().weight(1f))
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            if (permanentlyDenied) "Camera permission is denied. Enable it in App Settings."
                            else "Camera access is needed offline to scan the PLT1 QR code.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(modifier = Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
                            if (permanentlyDenied) {
                                Button(onClick = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                    )
                                }) { Text("Open Settings") }
                            } else {
                                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Allow Camera") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraQrPreview(onQrFound: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnQrFound by rememberUpdatedState(onQrFound)
    val executor = remember { Executors.newSingleThreadExecutor() }
    val reader = remember { BarcodeReader() }
    val delivered = remember { AtomicBoolean(false) }
    val disposed = remember { AtomicBoolean(false) }
    val boundProvider = remember { AtomicReference<ProcessCameraProvider?>(null) }
    val boundPreview = remember { AtomicReference<Preview?>(null) }
    val boundAnalysis = remember { AtomicReference<ImageAnalysis?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            val provider = boundProvider.getAndSet(null)
            val prev = boundPreview.getAndSet(null)
            val anal = boundAnalysis.getAndSet(null)
            if (provider != null) {
                val useCases = listOfNotNull(prev, anal).toTypedArray()
                if (useCases.isNotEmpty()) {
                    try {
                        provider.unbind(*useCases)
                    } catch (e: Exception) {
                        Log.w("QrScannerDialog", "Failed to unbind camera use cases: ${e.message}", e)
                    }
                }
            }
            executor.shutdown()
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val view = PreviewView(ctx)
                val future = ProcessCameraProvider.getInstance(ctx)
                future.addListener({
                    if (disposed.get()) return@addListener
                    val provider = try {
                        future.get()
                    } catch (e: Exception) {
                        Log.w("QrScannerDialog", "Camera provider unavailable: ${e.message}", e)
                        return@addListener
                    }
                    val preview = Preview.Builder().build().apply { surfaceProvider = view.surfaceProvider }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(executor) { proxy ->
                        val match = proxy.use {
                            if (disposed.get()) {
                                null
                            } else {
                                reader.read(it)
                                    .firstOrNull { r -> r.text?.let { txt -> PairingQrParser.parse(txt) != null } == true }
                                    ?.text
                            }
                        }
                        if (match != null && !disposed.get() && delivered.compareAndSet(false, true)) {
                            ContextCompat.getMainExecutor(context).execute {
                                if (!disposed.get()) latestOnQrFound(match)
                            }
                        }
                    }
                    boundProvider.set(provider)
                    boundPreview.set(preview)
                    boundAnalysis.set(analysis)
                    try {
                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    } catch (e: Exception) {
                        Log.w("QrScannerDialog", "Failed to bind camera preview: ${e.message}", e)
                    }
                }, ContextCompat.getMainExecutor(ctx))
                view
            }
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}