package com.callname.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telephony.TelephonyManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var lang = "en"
    private var waitName: String? = null
    private var waitFinish: (() -> Unit)? = null
    private var waiting = false

    fun say(c: Context, name: String?, finish: () -> Unit) {
        if (ready) {
            speak(name, finish)
            return
        }
        waitName = name
        waitFinish = finish
        waiting = true
        if (tts == null) {
            tts = TextToSpeech(c.applicationContext) { status ->
                Handler(Looper.getMainLooper()).post { onInit(status) }
            }
        }
    }

    private fun onInit(status: Int) {
        val t = tts
        if (status != TextToSpeech.SUCCESS || t == null) {
            tts = null
            waiting = false
            waitFinish?.invoke()
            return
        }
        val options = listOf(
            "uz" to Locale("uz", "UZ"),
            "ru" to Locale("ru", "RU"),
            "en" to Locale.ENGLISH
        )
        for ((code, loc) in options) {
            if (t.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE) {
                t.setLanguage(loc)
                lang = code
                break
            }
        }
        ready = true
        if (waiting) {
            waiting = false
            speak(waitName, waitFinish ?: {})
        }
    }

    private fun speak(name: String?, finish: () -> Unit) {
        val t = tts
        if (t == null) {
            finish()
            return
        }
        val phrase = when (lang) {
            "uz" -> if (name == null) "Noma'lum raqamdan qo'ng'iroq" else "$name qo'ng'iroq qilyapti"
            "ru" -> if (name == null) "Звонок с неизвестного номера" else "Звонит $name"
            else -> if (name == null) "Unknown caller" else "$name is calling"
        }
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                finish()
            }

            override fun onError(utteranceId: String?) {
                finish()
            }
        })
        t.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "call")
    }
}

class CallReceiver : BroadcastReceiver() {
    companion object {
        var lastNumber = ""
        var lastTime = 0L
    }

    override fun onReceive(c: Context, i: Intent) {
        if (i.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = i.getStringExtra(TelephonyManager.EXTRA_STATE)
        if (state != TelephonyManager.EXTRA_STATE_RINGING) return
        val number = i.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
        if (number.isNullOrEmpty()) return
        val now = System.currentTimeMillis()
        if (number == lastNumber && now - lastTime < 15000) return
        lastNumber = number
        lastTime = now
        val name = lookup(c, number)
        val pr = goAsync()
        var fin = false
        val end = {
            if (!fin) {
                fin = true
                pr.finish()
            }
        }
        Speaker.say(c, name) { end() }
        Handler(Looper.getMainLooper()).postDelayed({ end() }, 8000)
    }

    private fun lookup(c: Context, number: String): String? {
        try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(number)
            )
            c.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cur ->
                if (cur.moveToFirst()) return cur.getString(0)
            }
        } catch (e: Exception) {
        }
        return null
    }
}

class MainActivity : AppCompatActivity() {
    private lateinit var status: TextView

    private val perms = arrayOf(
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_CONTACTS
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }
        val intro = TextView(this)
        intro.text = "Qo'ng'iroq kelganda kontakt ismini ovoz chiqarib o'qiydi."
        root.addView(intro)
        val b1 = Button(this)
        b1.text = "1. Ruxsat berish"
        b1.setOnClickListener { ActivityCompat.requestPermissions(this, perms, 1) }
        root.addView(b1)
        val b2 = Button(this)
        b2.text = "2. Ovozni sinash"
        b2.setOnClickListener { Speaker.say(this, "Muhammad Aziz") {} }
        root.addView(b2)
        status = TextView(this)
        root.addView(status)
        setContentView(root)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    private fun refresh() {
        val ok = perms.count {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
        status.text = "Ruxsatlar: $ok / ${perms.size}"
    }
}
