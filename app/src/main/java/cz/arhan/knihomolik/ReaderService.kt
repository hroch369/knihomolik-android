package cz.arhan.knihomolik

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import java.util.Locale

class ReaderService : Service(), TextToSpeech.OnInitListener {
    companion object {
        const val ACTION_START = "cz.arhan.knihomolik.START"
        const val ACTION_PAUSE = "cz.arhan.knihomolik.PAUSE"
        const val ACTION_RESUME = "cz.arhan.knihomolik.RESUME"
        const val ACTION_STOP = "cz.arhan.knihomolik.STOP"
        const val EXTRA_TEXT = "reader_text"
        const val EXTRA_RATE = "reader_rate"
        private const val CHANNEL_ID = "knihomolik_reader"
        private const val NOTIFICATION_ID = 701
        private const val CHUNK_SIZE = 650
    }

    private lateinit var tts: TextToSpeech
    private lateinit var prefs: android.content.SharedPreferences
    private var ready = false
    private var book = ""
    private var position = 0
    private var rate = 1.0f
    private var reading = false
    private var foregroundStarted = false
    private var pendingStart = false
    private var chunkStart = 0
    private var currentChunk = ""
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("reader", MODE_PRIVATE)
        book = prefs.getString("service_text", "") ?: ""
        position = prefs.getInt("service_position", 0).coerceIn(0, book.length)
        rate = prefs.getFloat("service_rate", 1.0f)
        pendingStart = prefs.getBoolean("was_reading", false)
        createChannel()
        tts = TextToSpeech(this, this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundStarted) {
            startForeground(NOTIFICATION_ID, notification("Připraveno"))
            foregroundStarted = true
        }
        when (intent?.action) {
            ACTION_START -> {
                book = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                position = 0
                rate = intent.getFloatExtra(EXTRA_RATE, 1.0f)
                pendingStart = true
                saveState()
                if (ready) begin()
            }
            ACTION_PAUSE -> pauseReading()
            ACTION_RESUME -> {
                rate = intent.getFloatExtra(EXTRA_RATE, rate)
                if (book.isBlank()) book = prefs.getString("service_text", "") ?: ""
                position = prefs.getInt("service_position", position).coerceIn(0, book.length)
                pendingStart = true
                if (ready) begin()
            }
            ACTION_STOP -> stopReading(reset = true)
        }
        return START_STICKY
    }

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (!ready) { updateNotification("Hlasové čtení není dostupné"); stopSelf(); return }
        val language = tts.setLanguage(Locale("cs", "CZ"))
        if (language == TextToSpeech.LANG_MISSING_DATA || language == TextToSpeech.LANG_NOT_SUPPORTED) {
            updateNotification("V telefonu chybí český hlas. Nainstaluj český hlas v nastavení převodu textu na řeč.")
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { }
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                if (reading) {
                    position = (chunkStart + end).coerceIn(0, book.length)
                    saveState()
                }
            }
            override fun onDone(utteranceId: String?) {
                if (!reading) return
                position = (chunkStart + currentChunk.length).coerceIn(0, book.length)
                saveState()
                if (position >= book.length) finishReading() else speakChunk()
            }
            @Deprecated("Deprecated in Android API")
            override fun onError(utteranceId: String?) { if (reading) pauseReading() }
            override fun onError(utteranceId: String?, errorCode: Int) { if (reading) pauseReading() }
        })
        if (pendingStart && book.isNotBlank()) begin()
    }

    private fun begin() {
        if (!ready || book.isBlank()) return
        if (position >= book.length) position = 0
        reading = true
        pendingStart = true
        prefs.edit().putBoolean("was_reading", true).apply()
        acquireWakeLock()
        saveState()
        updateNotification("Předčítám – ${percent()} %")
        speakChunk()
    }

    private fun speakChunk() {
        if (!reading) return
        if (position >= book.length) { finishReading(); return }
        var end = (position + CHUNK_SIZE).coerceAtMost(book.length)
        if (end < book.length) {
            val boundary = book.lastIndexOfAny(charArrayOf('.', '!', '?', '\n', ';', ':'), end)
            if (boundary > position + 250) end = boundary + 1
            else {
                val space = book.lastIndexOf(' ', end)
                if (space > position + 250) end = space + 1
            }
        }
        chunkStart = position
        currentChunk = book.substring(position, end)
        tts.setSpeechRate(rate.coerceIn(0.5f, 1.5f))
        val params = android.os.Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f) }
        tts.speak(currentChunk, TextToSpeech.QUEUE_FLUSH, params, "chunk_${chunkStart}")
    }

    private fun pauseReading() {
        if (!reading) { updateNotification("Pozastaveno") ; return }
        reading = false
        pendingStart = false
        prefs.edit().putBoolean("was_reading", false).apply()
        try { tts.stop() } catch (_: Exception) { }
        saveState()
        releaseWakeLock()
        updateNotification("Pozastaveno – ${percent()} %")
    }

    private fun stopReading(reset: Boolean) {
        reading = false
        pendingStart = false
        prefs.edit().putBoolean("was_reading", false).apply()
        try { tts.stop() } catch (_: Exception) { }
        if (reset) position = 0
        saveState()
        releaseWakeLock()
        updateNotification(if (reset) "Zastaveno – připraveno od začátku" else "Pozastaveno")
        if (reset) { stopForeground(STOP_FOREGROUND_REMOVE); foregroundStarted = false; stopSelf() }
    }

    private fun finishReading() {
        reading = false
        pendingStart = false
        prefs.edit().putBoolean("was_reading", false).apply()
        position = book.length
        saveState()
        releaseWakeLock()
        updateNotification("Kniha dočtena")
    }

    private fun saveState() {
        prefs.edit().putString("service_text", book).putInt("service_position", position).putFloat("service_rate", rate).apply()
    }

    private fun percent() = if (book.isEmpty()) 0 else (position * 100 / book.length)

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld != true) {
                val pm = getSystemService(POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Knihomolik::SpeechWakeLock").apply { setReferenceCounted(false); acquire() }
            }
        } catch (_: Exception) { }
    }

    private fun releaseWakeLock() { try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) { }; wakeLock = null }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Předčítání Knihomolíka", NotificationManager.IMPORTANCE_LOW).apply { description = "Ovládání čtení knih na pozadí" }
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    private fun notification(message: String): Notification {
        fun action(label: String, action: String, request: Int): NotificationCompat.Action {
            val intent = Intent(this, ReaderService::class.java).setAction(action)
            val pending = PendingIntent.getService(this, request, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return NotificationCompat.Action(0, label, pending)
        }
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Knihomolík")
            .setContentText(message)
            .setContentIntent(open)
            .setOngoing(reading)
            .setOnlyAlertOnce(true)
            .addAction(action("Pauza", ACTION_PAUSE, 2))
            .addAction(action("Pokračovat", ACTION_RESUME, 3))
            .addAction(action("Zastavit", ACTION_STOP, 4))
            .build()
    }

    private fun updateNotification(message: String) {
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification(message))
    }

    override fun onTaskRemoved(rootIntent: Intent?) { if (reading) saveState(); super.onTaskRemoved(rootIntent) }
    override fun onDestroy() { reading = false; try { tts.stop(); tts.shutdown() } catch (_: Exception) { }; releaseWakeLock(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
}
