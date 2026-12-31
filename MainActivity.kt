package com.example.livetune

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.*
import android.os.*
import android.view.View
import android.view.WindowManager
import android.widget.*

object Native {
    init { System.loadLibrary("livetune") }
    external fun start(inId: Int, outId: Int): Boolean
    external fun stop()
    external fun running(): Boolean
    external fun note(): Float
    external fun set(id: Int, v: Float)
}

class MainActivity : Activity() {
    private val notes = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var audio: AudioManager
    private lateinit var button: Button
    private lateinit var status: TextView
    private var outputId = 0

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (removed.any { it.id == outputId }) stopEngine("Headphones removed. Stopped.")
        }
    }
    private val poll = object : Runnable {
        override fun run() {
            if (!Native.running()) return stopEngine("Audio disconnected. Stopped.")
            val n = Native.note().toInt()
            status.text = if (n < 0) "Sing…" else "Note: ${notes[n % 12]}${n / 12 - 1}"
            handler.postDelayed(this, 150)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        audio = getSystemService(AudioManager::class.java)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 96, 48, 48) }
        fun label(t: String) = TextView(this).apply { text = t; textSize = 16f; setPadding(0, 32, 0, 8) }.also { root.addView(it) }
        fun picker(title: String, id: Int, items: List<String>) {
            label(title)
            root.addView(Spinner(this).apply {
                adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, items)
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, i: Long) = Native.set(id, pos.toFloat())
                    override fun onNothingSelected(p: AdapterView<*>?) {}
                }
            })
        }
        fun slider(title: String, id: Int, start: Int, scale: Float) {
            label(title)
            root.addView(SeekBar(this).apply {
                max = 100
                progress = start
                Native.set(id, start * scale)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, v: Int, user: Boolean) = Native.set(id, v * scale)
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            })
        }
        status = label("Plug in headphones")
        picker("Key", 0, notes)
        picker("Scale", 1, listOf("Chromatic", "Major", "Minor"))
        slider("Retune speed (left = robotic)", 2, 15, 2f)
        slider("Reverb", 3, 20, 0.01f)
        slider("Echo", 4, 15, 0.01f)
        slider("Volume (limited)", 5, 25, 0.01f)
        button = Button(this).apply {
            text = "START"
            setOnClickListener { if (Native.running()) stopEngine("Stopped") else startEngine() }
        }
        root.addView(button)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun startEngine() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        // Wired and USB first; Bluetooth last because of its latency
        val types = mutableListOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        if (Build.VERSION.SDK_INT >= 31) types.add(AudioDeviceInfo.TYPE_BLE_HEADSET)
        val out = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type in types }.minByOrNull { types.indexOf(it.type) }
        val mic = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        if (out == null || mic == null) { status.text = "Connect headphones first (speaker is blocked)"; return }
        outputId = out.id
        if (!Native.start(mic.id, out.id)) { status.text = "Could not open audio"; return }
        audio.registerAudioDeviceCallback(devices, handler)
        button.text = "STOP"
        handler.post(poll)
    }

    private fun stopEngine(message: String) {
        handler.removeCallbacks(poll)
        audio.unregisterAudioDeviceCallback(devices)
        Native.stop()
        button.text = "START"
        status.text = message
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) startEngine()
        else status.text = "Microphone permission needed"
    }

    override fun onPause() {
        super.onPause()
        if (Native.running()) stopEngine("Stopped")
    }
}
