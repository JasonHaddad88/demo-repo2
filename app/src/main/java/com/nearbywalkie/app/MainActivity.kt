package com.nearbywalkie.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.provider.Settings.ACTION_WIFI_SETTINGS
import android.text.InputFilter
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var settings: Settings
    private val main = Handler(Looper.getMainLooper())
    private val service get() = RadioService.instance

    private val power by lazy { findViewById<TextView>(R.id.power) }
    private val status by lazy { findViewById<TextView>(R.id.status) }
    private val people by lazy { findViewById<TextView>(R.id.people) }
    private val talk by lazy { findViewById<TextView>(R.id.talk) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        volumeControlStream = AudioManager.STREAM_MUSIC
        setContentView(R.layout.main)

        power.setOnClickListener { if (service == null) turnOn() else RadioService.stop(this) }
        findViewById<View>(R.id.channelDown).setOnClickListener { changeChannel(-1) }
        findViewById<View>(R.id.channelUp).setOnClickListener { changeChannel(1) }
        findViewById<View>(R.id.name).setOnClickListener { editName() }
        findViewById<View>(R.id.wifi).setOnClickListener { startActivity(Intent(ACTION_WIFI_SETTINGS)) }
        findViewById<View>(R.id.modePhones).setOnClickListener { setBridge(false) }
        findViewById<View>(R.id.modeBridge).setOnClickListener { setBridge(true) }
        setUpTalkButton()

        findViewById<SeekBar>(R.id.voxLevel).apply {
            progress = settings.voxLevel
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) { settings.voxLevel = value; service?.applySettings() }
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        findViewById<android.widget.Switch>(R.id.keyTone).apply {
            isChecked = settings.keyTone
            setOnCheckedChangeListener { _, on -> settings.keyTone = on }
        }
    }

    override fun onStart() {
        super.onStart()
        RadioService.listener = ::render
        render()
        main.post(meter)
    }

    override fun onStop() {
        service?.stopTalking()
        RadioService.listener = null
        main.removeCallbacks(meter)
        super.onStop()
    }

    @SuppressLint("ClickableViewAccessibility") // performClick covers screen readers below.
    private fun setUpTalkButton() {
        talk.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.isPressed = true; press(v) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    service?.stopTalking()
                }
            }
            true
        }
        // Screen readers and keyboards cannot hold a button, so a click toggles instead.
        talk.setOnClickListener { if (service?.onAir == true) service?.stopTalking() else press(it) }
    }

    private fun press(v: View) {
        val s = service ?: return turnOn()
        if (s.startTalking()) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        else v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun turnOn() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            RadioService.startFailed = false
            RadioService.start(this)
            return
        }
        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
        requestPermissions(wanted.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (permissions.isEmpty()) return // the request was interrupted, not refused
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) turnOn()
        else AlertDialog.Builder(this)
            .setTitle(R.string.mic_needed_title)
            .setMessage(R.string.mic_needed)
            .setPositiveButton(R.string.open_settings) { _, _ ->
                startActivity(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun changeChannel(by: Int) {
        val n = Channels.RANGE.last
        settings.channel = (settings.channel - 1 + by + n) % n + 1
        service?.applySettings()
        render()
    }

    private fun setBridge(on: Boolean) {
        settings.bridge = on
        service?.applySettings()
        render()
    }

    private fun editName() {
        val input = EditText(this).apply {
            setText(settings.name)
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(24))
            setSelection(text.length)
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = android.widget.FrameLayout(this).apply { setPadding(pad, 0, pad, 0); addView(input) }
        AlertDialog.Builder(this)
            .setTitle(R.string.your_name)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                settings.name = input.text.toString()
                service?.applySettings()
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun render() {
        val s = service
        val on = s != null
        val bridge = settings.bridge
        val here = s?.net?.peers.orEmpty().filter { it.channel == settings.channel }
        val elsewhere = (s?.net?.peers?.size ?: 0) - here.size
        val talkers = s?.talkers.orEmpty()
        val noNetwork = s != null && s.net.linkCount == 0

        power.setText(if (on) R.string.turn_off else R.string.turn_on)
        power.isActivated = on
        findViewById<TextView>(R.id.channel).text = settings.channel.toString()
        findViewById<TextView>(R.id.name).text = getString(R.string.name_label, settings.name)
        findViewById<View>(R.id.modePhones).isSelected = !bridge
        findViewById<View>(R.id.modeBridge).isSelected = bridge
        findViewById<View>(R.id.talkPanel).visibility = if (bridge) View.GONE else View.VISIBLE
        findViewById<View>(R.id.bridgePanel).visibility = if (bridge) View.VISIBLE else View.GONE
        findViewById<View>(R.id.wifi).visibility = if (noNetwork) View.VISIBLE else View.GONE

        status.text = when {
            s == null -> getString(if (RadioService.startFailed) R.string.status_failed else R.string.status_off)
            s.micError -> getString(R.string.status_mic_error)
            s.speakerError -> getString(R.string.status_speaker_error)
            s.onAir -> getString(R.string.status_on_air)
            s.relaying -> getString(R.string.status_from_radio)
            talkers.isNotEmpty() -> getString(
                if (bridge) R.string.status_to_radio else R.string.status_talking, talkers.joinToString())
            noNetwork -> getString(R.string.status_no_network)
            bridge && here.any { it.isBridge } -> getString(R.string.status_two_bridges)
            else -> getString(R.string.status_listening)
        }
        val busy = talkers.isNotEmpty() || s?.relaying == true
        status.setTextColor(getColor(when {
            s?.onAir == true -> R.color.on_air
            busy -> R.color.accent
            else -> R.color.text
        }))

        people.text = when {
            !on || noNetwork -> ""
            here.isEmpty() && elsewhere > 0 ->
                resources.getQuantityString(R.plurals.people_elsewhere, elsewhere, elsewhere)
            here.isEmpty() -> getString(R.string.people_none)
            else -> getString(R.string.people_here, here.joinToString {
                if (it.isBridge) getString(R.string.bridge_peer, it.name) else it.name
            })
        }

        talk.isActivated = s?.onAir == true
        talk.alpha = if (!on || talkers.isNotEmpty()) 0.45f else 1f
        talk.setText(when {
            s?.onAir == true -> R.string.talk_active
            talkers.isNotEmpty() -> R.string.talk_busy
            !on -> R.string.talk_off
            else -> R.string.talk_idle
        })
    }

    /** Live input level for setting up the bridge. */
    private val meter = object : Runnable {
        override fun run() {
            if (settings.bridge) {
                findViewById<android.widget.ProgressBar>(R.id.level).progress =
                    Vox.positionOf(service?.micLevel ?: 0.0)
            }
            main.postDelayed(this, 80)
        }
    }
}
