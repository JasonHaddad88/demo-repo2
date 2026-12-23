package com.nearbywalkie.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Keeps the radio running with the screen off. Exists exactly while the radio is switched on. */
class RadioService : Service() {
    private lateinit var settings: Settings
    private lateinit var links: LocalLinks
    lateinit var net: NetNode
        private set
    private lateinit var receiver: Receiver
    private lateinit var sender: VoiceSender
    private lateinit var uplink: BridgeUplink
    private var wifiLock: WifiManager.WifiLock? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var running = false
    @Volatile private var talkHeld = false
    @Volatile private var bridgeOn = false
    @Volatile private var captureThread: Thread? = null
    @Volatile private var keyedUntil = 0L

    @Volatile var onAir = false
        private set
    @Volatile var micError = false
        private set
    @Volatile var speakerError = false
        private set
    @Volatile var micLevel = 0.0
        private set

    val talkers: List<String> get() = receiver.talkers
    val busy: Boolean get() = receiver.active
    val relaying: Boolean get() = uplink.relaying

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        links = LocalLinks(this) { net.announce() }
        receiver = Receiver { net.nameOf(it) }
        net = NetNode(
            id = Random.nextLong(),
            links = { links.current() },
            onAudio = { if (receiver.offer(it)) changed() },
            onPeersChanged = ::changed
        )
        sender = VoiceSender(net::sendAudio)
        uplink = BridgeUplink(Vox(), sender)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (running) return START_NOT_STICKY
        try {
            val n = notification()
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else startForeground(1, n)
            net.name = settings.name
            net.channel = settings.channel
            net.isBridge = settings.bridge
            net.start()
        } catch (e: Exception) {
            android.util.Log.e("RadioService", "Could not start", e)
            startFailed = true
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        startFailed = false
        acquireLocks()
        links.start()
        Thread({ playbackLoop() }, "playback").start()
        instance = this
        applySettings()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        instance = null
        talkHeld = false
        bridgeOn = false
        if (running) {
            running = false
            links.stop()
            // Let the last voice packets leave before the sockets close.
            val capture = captureThread
            Thread { capture?.join(500); net.stop() }.start()
        }
        wifiLock?.release()
        multicastLock?.release()
        wakeLock?.release()
        changed()
        super.onDestroy()
    }

    /** Re-reads name, channel and mode. Main thread only. */
    fun applySettings() {
        if (net.channel != settings.channel) {
            stopTalking()
            net.channel = settings.channel
            receiver.clear()
        }
        net.name = settings.name
        net.isBridge = settings.bridge
        uplink.vox.threshold = Vox.loudnessAt(settings.voxLevel)
        if (bridgeOn != settings.bridge) {
            stopTalking()
            bridgeOn = settings.bridge
        }
        if (bridgeOn) startCapture()
        net.announce()
        changed()
    }

    /** Returns false if someone else is already talking on the channel. */
    fun startTalking(): Boolean {
        if (bridgeOn || talkHeld) return true
        if (receiver.active) return false
        talkHeld = true
        startCapture()
        return true
    }

    fun stopTalking() { talkHeld = false }

    private fun startCapture() {
        if (captureThread != null) return
        micError = false
        captureThread = Thread({
            try { captureLoop() } finally {
                main.post {
                    captureThread = null
                    changed()
                    // The mode or button may have changed while this thread was winding down.
                    if (running && !micError && (bridgeOn || talkHeld)) startCapture()
                    if (micError) main.postDelayed(recoverMic, 3000)
                }
            }
        }, "capture").also { it.start() }
    }

    /** Clears the error message and, for an unattended bridge, tries the microphone again. */
    private val recoverMic = Runnable {
        if (running && micError && captureThread == null) {
            micError = false
            if (bridgeOn) startCapture()
            changed()
        }
    }

    @SuppressLint("MissingPermission") // MainActivity obtains it before starting the service.
    private fun captureLoop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
        val bridge = bridgeOn
        val min = AudioRecord.getMinBufferSize(Audio.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // The bridge needs the raw level for VOX; voice calls want noise suppression.
        val source = if (bridge) MediaRecorder.AudioSource.VOICE_RECOGNITION
        else MediaRecorder.AudioSource.VOICE_COMMUNICATION
        var rec: AudioRecord? = null
        try {
            rec = AudioRecord(source, Audio.RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, Audio.FRAME * 2 * 8))
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IllegalStateException("mic busy")
            if (!bridge) { onAir = true; changed() }
            var count = 0
            while (running && bridge == bridgeOn && (bridge || (talkHeld && count < Audio.MAX_TALK_FRAMES))) {
                val frame = ShortArray(Audio.FRAME)
                var n = 0
                while (n < frame.size) {
                    val r = rec.read(frame, n, frame.size - n)
                    if (r <= 0) throw IllegalStateException("mic read $r")
                    n += r
                }
                if (bridge) {
                    val was = uplink.relaying
                    uplink.onMic(frame, SystemClock.elapsedRealtime() < keyedUntil)
                    micLevel = Vox.rms(frame)
                    if (was != uplink.relaying) changed()
                } else {
                    sender.frame(frame)
                    count++
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("RadioService", "Microphone stopped", e)
            micError = true
        } finally {
            if (bridge) uplink.stop() else { sender.end(); talkHeld = false }
            onAir = false
            micLevel = 0.0
            rec?.release()
        }
    }

    private fun playbackLoop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
        var track: AudioTrack? = null
        while (running) {
            if (!receiver.awaitActive(500)) continue
            try {
                val t = track ?: openSpeaker().also { track = it }
                if (speakerError) { speakerError = false; changed() }
                playUntilIdle(t)
            } catch (e: RuntimeException) {
                // The audio system can refuse or drop a stream, e.g. while it restarts or during
                // a call. Start over with a new one instead of going silent for good.
                android.util.Log.w("RadioService", "Speaker unavailable, retrying", e)
                track?.release()
                track = null
                speakerError = true
                receiver.clear()
                changed()
                SystemClock.sleep(1500)
                // Nobody is talking any more, so there is nothing left to retry for now.
                if (!receiver.active) speakerError = false
            }
            changed()
        }
        track?.release()
    }

    private fun openSpeaker(): AudioTrack {
        val min = AudioTrack.getMinBufferSize(Audio.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(Audio.RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(min, Audio.FRAME * 2 * 3))
            .build()
    }

    private fun playUntilIdle(track: AudioTrack) {
        val silence = ShortArray(Audio.FRAME)
        val bufferMs = track.bufferSizeInFrames * 1000L / Audio.RATE
        // Start with a full buffer so that every later write blocks for one frame period.
        track.play()
        while (track.write(silence, 0, silence.size, AudioTrack.WRITE_NON_BLOCKING) == silence.size) { /* fill */ }
        var idle = 0
        while (running && idle < 10) {
            val frame = receiver.mix()
            idle = if (receiver.active) 0 else idle + 1
            // One direction at a time, like a real radio.
            val audible = frame != null && !onAir && !uplink.relaying
            if (audible && bridgeOn) {
                val now = SystemClock.elapsedRealtime()
                val radioIdle = now > keyedUntil + 500
                keyedUntil = now + bufferMs + TONE_FRAMES * Audio.FRAME_MS
                if (radioIdle && settings.keyTone) {
                    for (f in 0 until TONE_FRAMES) writeFrame(track, tone(f))
                }
                keyedUntil = SystemClock.elapsedRealtime() + bufferMs + 100
            }
            writeFrame(track, if (audible) frame!! else silence)
        }
        track.stop()
    }

    private fun writeFrame(track: AudioTrack, frame: ShortArray) {
        val n = track.write(frame, 0, frame.size)
        check(n >= 0) { "speaker write $n" }
    }

    /** Short tone that opens the radio's VOX before speech starts, so no words are cut off. */
    private fun tone(frame: Int) = ShortArray(Audio.FRAME) {
        val t = (frame * Audio.FRAME + it).toDouble() / Audio.RATE
        (12000 * sin(2 * PI * 1000 * t)).toInt().toShort()
    }

    @Suppress("DEPRECATION") // Its replacement only works while the app is on screen.
    private fun acquireLocks() {
        val wifi = applicationContext.getSystemService(WifiManager::class.java)
        wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "walkie:wifi").apply { acquire() }
        multicastLock = wifi.createMulticastLock("walkie:discovery").apply { acquire() }
        @SuppressLint("WakelockTimeout") // Held until the user switches the radio off.
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "walkie:cpu").apply { acquire() }
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("radio", getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, RadioService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "radio")
            .setSmallIcon(R.drawable.ic_radio)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.turn_off), stop).build())
            .build()
    }

    /** Coalesces updates. A pending one is never postponed, or steady traffic could starve the UI. */
    private fun changed() {
        if (updatePending.compareAndSet(false, true)) main.post {
            updatePending.set(false)
            listener?.invoke()
        }
    }

    private val updatePending = AtomicBoolean()

    companion object {
        private const val ACTION_STOP = "stop"
        private const val TONE_FRAMES = 15

        /** Main thread only. */
        var instance: RadioService? = null
            private set
        var startFailed = false
        var listener: (() -> Unit)? = null

        fun start(c: Context) { c.startForegroundService(Intent(c, RadioService::class.java)) }
        fun stop(c: Context) { c.stopService(Intent(c, RadioService::class.java)) }
    }
}
