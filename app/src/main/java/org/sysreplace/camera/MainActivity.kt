package org.sysreplace.camera

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaActionSound
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ZoomState
import androidx.camera.video.FileDescriptorOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.view.video.AudioConfig
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Timer10
import androidx.compose.material.icons.filled.Timer3
import androidx.compose.material.icons.filled.TimerOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sysreplace.common.ActionSetting
import org.sysreplace.common.PrefSwitch
import org.sysreplace.common.Release
import org.sysreplace.common.SRActivity
import org.sysreplace.common.SRAppTheme
import org.sysreplace.common.SRSettings
import org.sysreplace.common.SettingsScreen
import org.sysreplace.common.SettingsSection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : SRActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val action = intent?.action
        // Opened from the lock screen: works over it, without unlocking.
        val secure = action == MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE || action == MediaStore.ACTION_IMAGE_CAPTURE_SECURE
        if (secure) {
            if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
            else @Suppress("DEPRECATION") window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        // Another app asked for one photo or video: save it where it said and return.
        val forVideo = action == MediaStore.ACTION_VIDEO_CAPTURE
        val request = intent?.takeIf { action == MediaStore.ACTION_IMAGE_CAPTURE || action == MediaStore.ACTION_IMAGE_CAPTURE_SECURE || forVideo }
        @Suppress("DEPRECATION")
        val output = allowedOutput(request?.getParcelableExtra<Uri>(MediaStore.EXTRA_OUTPUT), request)
        setContent {
            SRAppTheme {
                CameraApp(forResult = request != null, output = output, secure = secure,
                    startVideo = forVideo || action == MediaStore.INTENT_ACTION_VIDEO_CAMERA) { uri, small ->
                    setResult(Activity.RESULT_OK, Intent().apply {
                        if (output == null && uri != null) data = uri
                        // Apps that gave no place to save expect a small preview in "data".
                        if (small != null) putExtra("data", small)
                    }.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    finish()
                }
            }
        }
    }

    /**
     * The place another app asked to save to, only if that app may write there itself: otherwise Camera's own
     * storage access would let any app overwrite files it can't touch. Rejected places fall back to DCIM.
     */
    private fun allowedOutput(uri: Uri?, request: Intent?): Uri? {
        if (uri == null || request == null || uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        val caller = callingPackage ?: return null
        val uid = runCatching { packageManager.getPackageUid(caller, 0) }.getOrNull() ?: return null
        if (checkUriPermission(uri, -1, uid, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED) return null
        // The media store may declare no permissions (so that check passes for anyone): there the caller must also have handed over write access.
        if (uri.authority == MediaStore.AUTHORITY && (request.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == 0) return null
        return uri
    }
}

/** Empty until the first public release; entries start from then on. */
private val CHANGELOG = emptyList<Release>()

private fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

private fun granted(ctx: Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

private fun newName(prefix: String) = prefix + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

private fun values(name: String, mime: String) = ContentValues().apply {
    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
    put(MediaStore.MediaColumns.MIME_TYPE, mime)
    if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Camera")
}

/** Some countries require the shutter sound; Android tells apps so from Android 13 on. */
private val shutterForced = Build.VERSION.SDK_INT >= 33 && MediaActionSound.mustPlayShutterSound()

/**
 * A small preview (long side [side]) for apps that asked for a photo without giving a place to save it:
 * they expect it in the "data" extra. RGB_565 keeps it well under the size limit of an activity result.
 */
private fun thumbnail(ctx: Context, uri: Uri, side: Int = 512): Bitmap? = runCatching {
    val cr = ctx.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val long = maxOf(bounds.outWidth, bounds.outHeight)
    if (long <= 0) return@runCatching null
    var sample = 1
    while (long / (sample * 2) >= side) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.RGB_565 }
    val raw = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return@runCatching null
    val orientation = cr.openInputStream(uri)?.use {
        ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } ?: ExifInterface.ORIENTATION_NORMAL
    // The photo is stored sideways with a turn in its EXIF; the preview gets the turn applied.
    val m = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> m.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { m.setRotate(90f); m.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> m.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { m.setRotate(-90f); m.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> m.setRotate(-90f)
    }
    val scale = minOf(1f, side.toFloat() / maxOf(raw.width, raw.height))
    m.postScale(scale, scale)
    val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    if (out !== raw) raw.recycle()
    out
}.getOrNull()

private enum class Timer(val seconds: Int) { Off(0), Three(3), Ten(10) }

@SuppressLint("MissingPermission")
@Composable
private fun CameraApp(forResult: Boolean, output: Uri?, secure: Boolean, startVideo: Boolean, done: (Uri?, Bitmap?) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var settings by rememberSaveable { mutableStateOf(false) }
    var hasCamera by remember { mutableStateOf(granted(ctx, Manifest.permission.CAMERA)) }
    val askPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasCamera = granted(ctx, Manifest.permission.CAMERA)
    }
    LaunchedEffect(Unit) {
        val need = listOfNotNull(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO,
            Manifest.permission.WRITE_EXTERNAL_STORAGE.takeIf { Build.VERSION.SDK_INT < 29 }).filter { !granted(ctx, it) }
        if (need.isNotEmpty()) askPerms.launch(need.toTypedArray())
    }

    var video by rememberSaveable { mutableStateOf(startVideo) }
    // Which lenses exist: switching to one the phone doesn't have crashes the camera library.
    val lenses = remember {
        runCatching {
            val cm = ctx.getSystemService(android.hardware.camera2.CameraManager::class.java)
            cm.cameraIdList.mapNotNull { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.LENS_FACING) }.toSet()
        }.getOrDefault(emptySet())
    }
    val hasBack = android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK in lenses || lenses.isEmpty()
    val hasFront = android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT in lenses
    var front by rememberSaveable { mutableStateOf(!hasBack && hasFront) }
    var flash by rememberSaveable { mutableIntStateOf(ImageCapture.FLASH_MODE_OFF) }
    var torch by remember { mutableStateOf(false) }
    var timer by rememberSaveable { mutableStateOf(Timer.Off) }
    var countdown by remember { mutableIntStateOf(0) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var recordedMs by remember { mutableLongStateOf(0L) }
    var last by remember { mutableStateOf<Uri?>(null) }
    var thumb by remember { mutableStateOf<Bitmap?>(null) }
    var zoom by remember { mutableStateOf(1f) }
    var busy by remember { mutableStateOf(false) }
    // Loaded up front so the first shutter isn't silent or late.
    val sound = remember {
        MediaActionSound().apply {
            load(MediaActionSound.SHUTTER_CLICK)
            load(MediaActionSound.START_VIDEO_RECORDING)
            load(MediaActionSound.STOP_VIDEO_RECORDING)
        }
    }
    val soundOn = shutterForced || SRSettings.bool("cam_sound", true)
    // The screen blinks dark when a photo is taken, so it's clear the photo was taken.
    val blink = remember { Animatable(0f) }
    // Where the user tapped to focus, and how that focusing went (CameraX's tap-to-focus state).
    var touchedAt by remember { mutableStateOf<Offset?>(null) }
    var focusAt by remember { mutableStateOf<Offset?>(null) }
    var focusState by remember { mutableIntStateOf(CameraController.TAP_TO_FOCUS_NOT_STARTED) }
    var focusEvents by remember { mutableIntStateOf(0) }
    val ring = remember { Animatable(0f) }
    DisposableEffect(Unit) { onDispose { sound.release() } }

    // One controller for the whole screen, bound only while the viewfinder shows: Settings turns the camera off,
    // and coming back binds the same controller again (a second one would leave a black viewfinder).
    val controller = remember { LifecycleCameraController(ctx) }
    DisposableEffect(owner, settings, hasCamera) {
        if (!settings && hasCamera) controller.bindToLifecycle(owner)
        onDispose { controller.unbind() }
    }
    LaunchedEffect(video) { controller.setEnabledUseCases(if (video) CameraController.VIDEO_CAPTURE else CameraController.IMAGE_CAPTURE) }
    LaunchedEffect(front) { controller.cameraSelector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA }
    LaunchedEffect(flash) { controller.imageCaptureFlashMode = flash }
    LaunchedEffect(torch, video) { controller.enableTorch(torch && video) }
    val quality = SRSettings.bool("cam_quality", true)
    LaunchedEffect(quality) {
        controller.imageCaptureMode = if (quality) ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY else ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
    }
    // Tap a spot to focus there (and set the brightness for it); pinch to zoom.
    // Observed once per screen and removed on leaving, so the observers never pile up.
    DisposableEffect(owner) {
        controller.isTapToFocusEnabled = true
        controller.isPinchToZoomEnabled = true
        val onZoom = Observer<ZoomState> { zoom = it.zoomRatio }
        val onFocus = Observer<Int> { focusState = it; focusEvents++ }
        controller.zoomState.observe(owner, onZoom)
        controller.tapToFocusState.observe(owner, onFocus)
        onDispose {
            controller.zoomState.removeObserver(onZoom)
            controller.tapToFocusState.removeObserver(onFocus)
        }
    }
    LaunchedEffect(focusEvents) {
        when (focusState) {
            CameraController.TAP_TO_FOCUS_STARTED -> { focusAt = touchedAt; ring.snapTo(1.25f); ring.animateTo(1f, tween(200)) }
            CameraController.TAP_TO_FOCUS_FOCUSED, CameraController.TAP_TO_FOCUS_NOT_FOCUSED, CameraController.TAP_TO_FOCUS_FAILED -> {
                delay(900); focusAt = null
            }
        }
    }
    LaunchedEffect(last) {
        val uri = last ?: return@LaunchedEffect
        thumb = withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= 29) runCatching { ctx.contentResolver.loadThumbnail(uri, Size(160, 160), null) }.getOrNull() else null
        }
    }

    if (settings) {
        SettingsScreen("Camera", CHANGELOG, onBack = { settings = false }) {
            SettingsSection("Default camera", "Camera shortcuts, Quick Settings tile") {
                // Android has no camera setting: the default is the app picked with "Always" when asked.
                var resumes by remember { mutableIntStateOf(0) }
                DisposableEffect(owner) {
                    val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumes++ }
                    owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
                }
                val pm = ctx.packageManager
                val current = remember(resumes) {
                    pm.resolveActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
                }
                val other = current?.takeIf { it != ctx.packageName && it != "android" }
                val otherLabel = other?.let { p -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p) }
                // A built-in camera that wins without ever asking has no "Always" choice to clear.
                val locked = remember(resumes, other) {
                    other != null && pm.queryIntentActivities(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), PackageManager.MATCH_DEFAULT_ONLY)
                        .firstOrNull { it.activityInfo.packageName == other }?.let { it.priority > 0 } == true
                }
                ActionSetting("Open Camera from camera shortcuts", when {
                    current == ctx.packageName -> "Camera opens when an app or launcher asks for the camera"
                    locked -> "$otherLabel always opens: the phone maker doesn't let other cameras replace it"
                    otherLabel != null -> "$otherLabel opens now. Tap, then Open by default → Clear defaults, and come back"
                    else -> "Tap, then choose Camera and Always"
                }, enabled = current != ctx.packageName && !locked) {
                    if (otherLabel != null) runCatching {
                        ctx.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$current")))
                    } else runCatching {
                        ctx.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                if (Build.VERSION.SDK_INT >= 33) ActionSetting("Add the Camera tile", "Opens Camera from Quick Settings, also on the lock screen") {
                    val sbm = ctx.getSystemService(android.app.StatusBarManager::class.java)
                    sbm.requestAddTileService(android.content.ComponentName(ctx, CameraTile::class.java), "Camera",
                        android.graphics.drawable.Icon.createWithResource(ctx, R.drawable.ic_launcher_monochrome), ctx.mainExecutor) { }
                } else ActionSetting("Camera tile", "Edit Quick Settings and drag the Camera tile in. It works on the lock screen too", enabled = false) {}
                ActionSetting("Photos for other apps", "Since Android 11 only the phone's built-in camera can take a photo for another app, " +
                    "and the lock screen and power button shortcuts are set by the phone maker", enabled = false) {}
            }
            SettingsSection("Camera", "Grid, shutter sound, quality") {
                PrefSwitch("cam_grid", false, "Grid lines", "Thirds, to help line up photos")
                // Where the law requires the sound, it plays whatever the switch says, so show it as fixed.
                if (shutterForced) ActionSetting("Shutter sound", "Always on: required where you are", enabled = false) {}
                else PrefSwitch("cam_sound", true, "Shutter sound")
                PrefSwitch("cam_quality", true, "Best quality", "Off takes photos faster")
                PrefSwitch("cam_mirror", true, "Mirror front camera photos", "Saves selfies the way the preview shows them")
            }
        }
        return
    }

    if (!hasCamera) {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(32.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Camera needs permission to use the camera.", color = Color.White)
            Spacer(Modifier.height(16.dp))
            Button(onClick = { askPerms.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }) { Text("Allow") }
        }
        return
    }

    fun takePhoto() {
        if (busy) return
        busy = true
        val stream = output?.let { runCatching { ctx.contentResolver.openOutputStream(it) }.getOrNull() }
        val meta = ImageCapture.Metadata().apply { isReversedHorizontal = front && SRSettings.bool("cam_mirror", true) }
        val opts = (if (stream != null) ImageCapture.OutputFileOptions.Builder(stream)
        else ImageCapture.OutputFileOptions.Builder(ctx.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values(newName("IMG_"), "image/jpeg")))
            .setMetadata(meta).build()
        if (soundOn) sound.play(MediaActionSound.SHUTTER_CLICK)
        scope.launch { blink.snapTo(0.9f); delay(60); blink.animateTo(0f, tween(320)) }
        controller.takePicture(opts, ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(o: ImageCapture.OutputFileResults) {
                stream?.close()
                val saved = o.savedUri
                if (forResult && output == null && saved != null) {
                    // Stays busy while the small preview for the asking app is made off the main thread.
                    scope.launch { done(saved, withContext(Dispatchers.IO) { thumbnail(ctx, saved) }) }
                    return
                }
                busy = false
                if (forResult) done(saved, null) else last = saved
            }
            override fun onError(e: ImageCaptureException) {
                busy = false; stream?.close()
                toast(ctx, "Couldn't take the photo: ${e.message}")
            }
        })
    }
    fun toggleVideo() {
        recording?.let { it.stop(); recording = null; return }
        // For another app with a place to save to: write there; otherwise into DCIM/Camera.
        val pfd = if (forResult) output?.let { runCatching { ctx.contentResolver.openFileDescriptor(it, "w") }.getOrNull() } else null
        val audio = AudioConfig.create(granted(ctx, Manifest.permission.RECORD_AUDIO))
        if (soundOn) sound.play(MediaActionSound.START_VIDEO_RECORDING)
        recordedMs = 0
        val onEvent = androidx.core.util.Consumer<VideoRecordEvent> { e ->
            when (e) {
                is VideoRecordEvent.Status -> recordedMs = e.recordingStats.recordedDurationNanos / 1_000_000
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    if (soundOn) sound.play(MediaActionSound.STOP_VIDEO_RECORDING)
                    if (e.hasError() && e.error != VideoRecordEvent.Finalize.ERROR_NONE) toast(ctx, "Video problem (error ${e.error})")
                    last = e.outputResults.outputUri.takeIf { it != Uri.EMPTY } ?: last
                    if (pfd != null) runCatching { pfd.close() }
                    if (forResult && !e.hasError()) done(if (pfd != null) null else last, null)
                }
            }
        }
        recording = if (pfd != null) controller.startRecording(FileDescriptorOutputOptions.Builder(pfd).build(), audio, ContextCompat.getMainExecutor(ctx), onEvent)
        else controller.startRecording(MediaStoreOutputOptions.Builder(ctx.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values(newName("VID_"), "video/mp4")).build(), audio, ContextCompat.getMainExecutor(ctx), onEvent)
    }
    fun shutter() {
        if (video) return toggleVideo()
        if (timer == Timer.Off) return takePhoto()
        if (countdown > 0) return
        scope.launch {
            for (s in timer.seconds downTo 1) { countdown = s; delay(1000) }
            countdown = 0
            takePhoto()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = {
                PreviewView(it).apply {
                    this.controller = controller; scaleType = PreviewView.ScaleType.FIT_CENTER
                    // Remember where a tap lands for the focus ring; the PreviewView still handles the touch (focus, pinch).
                    setOnTouchListener { _, e ->
                        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) touchedAt = Offset(e.x, e.y)
                        false
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        val at = focusAt
        if (at != null) Canvas(Modifier.fillMaxSize()) {
            val color = when (focusState) {
                CameraController.TAP_TO_FOCUS_FOCUSED -> Color(0xFFFFD54F)
                CameraController.TAP_TO_FOCUS_STARTED -> Color.White
                else -> Color.White.copy(alpha = 0.5f)
            }
            // A soft dark edge keeps the ring visible on a bright sky or a white wall.
            val shade = Color.Black.copy(alpha = 0.35f)
            drawCircle(shade, 36.dp.toPx() * ring.value, at, style = Stroke(4.dp.toPx()))
            drawCircle(shade, 4.5.dp.toPx(), at)
            drawCircle(color, 36.dp.toPx() * ring.value, at, style = Stroke(2.dp.toPx()))
            drawCircle(color, 3.dp.toPx(), at)
        }
        if (SRSettings.bool("cam_grid", false)) Canvas(Modifier.fillMaxSize()) {
            val c = Color.White.copy(alpha = 0.35f)
            for (i in 1..2) {
                drawLine(c, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 2f)
                drawLine(c, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 2f)
            }
        }
        // Read in the layer, not in composition: the blink animates without recomposing the whole screen.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = blink.value }.background(Color.Black))
        if (countdown > 0) Text("$countdown", Modifier.align(Alignment.Center), color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Bold)

        // Top: flash, timer, settings
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            if (video) IconButton(onClick = { torch = !torch }) {
                Icon(if (torch) Icons.Default.FlashOn else Icons.Default.FlashOff, if (torch) "Light on" else "Light off", tint = Color.White)
            } else IconButton(onClick = {
                flash = when (flash) { ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO; ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON; else -> ImageCapture.FLASH_MODE_OFF }
            }) {
                Icon(when (flash) { ImageCapture.FLASH_MODE_ON -> Icons.Default.FlashOn; ImageCapture.FLASH_MODE_AUTO -> Icons.Default.FlashAuto; else -> Icons.Default.FlashOff },
                    "Flash", tint = Color.White)
            }
            if (recording != null) RecordingClock { recordedMs }
            Row {
                if (!video) IconButton(onClick = { timer = Timer.entries[(timer.ordinal + 1) % Timer.entries.size] }) {
                    Icon(when (timer) { Timer.Off -> Icons.Default.TimerOff; Timer.Three -> Icons.Default.Timer3; Timer.Ten -> Icons.Default.Timer10 }, "Timer", tint = Color.White)
                }
                // Not over the lock screen: Settings could open other apps' pages without unlocking.
                if (!forResult && !secure && recording == null && countdown == 0) IconButton(onClick = { settings = true }) { Icon(Icons.Outlined.Settings, "Settings", tint = Color.White) }
            }
        }

        // Bottom: zoom, mode, shutter row
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.35f)).navigationBarsPadding()
            .padding(bottom = 16.dp, top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ZoomButton({ zoom }) { controller.setZoomRatio(if (zoom < 1.9f) 2f else 1f) }
            if (!forResult) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                ModeLabel("Photo", !video, recording == null) { video = false }
                ModeLabel("Video", video, recording == null) { video = true }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                // Last photo or video: tap to look at it (not over the lock screen, where it would open the gallery unlocked)
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color.DarkGray).clickable(enabled = last != null && !secure) {
                    last?.let { uri ->
                        val type = ctx.contentResolver.getType(uri) ?: "image/*"
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                            .onFailure { toast(ctx, "No app can show it") }
                    }
                }) { thumb?.let { Image(it.asImageBitmap(), "Last capture", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                // Shutter
                Box(Modifier.size(76.dp).border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape)
                    .background(if (video) Color(0xFFD32F2F) else Color.White).clickable(enabled = !busy, onClick = ::shutter),
                    contentAlignment = Alignment.Center) {
                    if (recording != null) Box(Modifier.size(22.dp).clip(RoundedCornerShape(4.dp)).background(Color.White))
                }
                if (hasBack && hasFront) IconButton(onClick = { front = !front }, enabled = recording == null, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Default.Cameraswitch, "Switch camera", tint = Color.White)
                } else Spacer(Modifier.size(52.dp))
            }
        }
    }
}

@Composable
private fun ModeLabel(text: String, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(text, Modifier.clip(RoundedCornerShape(16.dp)).clickable(enabled = enabled, onClick = onClick)
        .background(if (on) Color.White.copy(alpha = 0.2f) else Color.Transparent).padding(horizontal = 14.dp, vertical = 6.dp),
        color = if (on) Color(0xFFFFD54F) else Color.White, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
}

/** The recording time, read only here so the ticking clock recomposes just this text. */
@Composable
private fun RecordingClock(ms: () -> Long) {
    Text(clock(ms()), Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFD32F2F)).padding(horizontal = 10.dp, vertical = 4.dp),
        color = Color.White, fontWeight = FontWeight.Bold)
}

/** The zoom button, read only here so pinching recomposes just this button. */
@Composable
private fun ZoomButton(zoom: () -> Float, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text("%.1f×".format(zoom()), color = Color.White, fontWeight = FontWeight.Bold) }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

