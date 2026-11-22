package com.example.sidsmobilescout.audio

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

object TaxonPhoneticGuide {
    private val CERTIFIED_PHONETICS = mapOf(
        "Bemisia tabaci" to "buh-MIZ-ee-uh tuh-BAK-eye",
        "Aphis gossypii" to "AY-fis goss-IP-ee-eye",
        "Helicoverpa armigera" to "heh-lih-koh-VER-puh ar-MIJ-er-uh",
        "Pectinophora gossypiella" to "pek-tin-OFF-er-uh goss-ip-ee-EL-uh",
        "Amrasca biguttula" to "am-RASS-kuh by-GUT-yoo-luh",
        "Thrips tabaci" to "thrips tuh-BAK-eye",
        "Spodoptera litura" to "spoh-DOP-ter-uh lih-TOOR-uh",
        "Earias insulana" to "ee-AIR-ee-us in-soo-LAH-nuh",
        "Nilaparvata lugens" to "nye-luh-par-VAH-tuh LOO-jenz",
        "Scirpophaga incertulas" to "sker-POFF-uh-guh in-ser-TOO-lus",
        "Spodoptera frugiperda" to "spoh-DOP-ter-uh froo-jih-PER-duh",
        "Chilo partellus" to "KYE-loh par-TEL-lus",
        "Diaphorina citri" to "dye-uh-for-EYE-nuh SIT-ree",
        "Bactrocera dorsalis" to "bak-troh-SEER-uh dor-SAL-is",
        "Tuta absoluta" to "TOO-tuh ab-soh-LOO-tuh",
        "Schistocerca gregaria" to "shis-toh-SER-kuh greh-GAIR-ee-uh",
        "Tetranychus urticae" to "tet-ruh-NYE-kus er-TEE-see",
        "Coccinella septempunctata" to "kok-sih-NEL-luh sep-tem-punk-TAH-tuh",
        "Chrysoperla carnea" to "kris-oh-PER-luh KAR-nee-uh"
    )

    fun applyPhonetics(text: String): String {
        var processed = text
        for ((latin, phonetic) in CERTIFIED_PHONETICS) {
            processed = processed.replace(latin, phonetic)
        }
        return processed
    }
}

class EnglishVoiceAdviser(context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var isReady = false

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentUtterance = MutableStateFlow("")
    val currentUtterance: StateFlow<String> = _currentUtterance.asStateFlow()

    private val _speechRate = MutableStateFlow(1.0f)
    val speechRate: StateFlow<Float> = _speechRate.asStateFlow()

    init {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _isPlaying.value = true
            }

            override fun onDone(utteranceId: String?) {
                _isPlaying.value = false
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                _isPlaying.value = false
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                _isPlaying.value = false
            }
        })
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale.US)
            if (result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) {
                isReady = true
                tts?.setSpeechRate(_speechRate.value)
                tts?.setPitch(1.0f)
            }
        }
    }

    fun setSpeed(rate: Float) {
        _speechRate.value = rate
        tts?.setSpeechRate(rate)
    }

    fun speak(text: String, usePhoneticEnhancement: Boolean = true) {
        if (!isReady) return
        val speechText = if (usePhoneticEnhancement) {
            TaxonPhoneticGuide.applyPhonetics(text)
        } else text

        _currentUtterance.value = text
        tts?.stop()
        tts?.speak(speechText, TextToSpeech.QUEUE_FLUSH, null, "SIDS_ADVISORY_${System.currentTimeMillis()}")
    }

    fun stop() {
        tts?.stop()
        _isPlaying.value = false
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        isReady = false
    }
}
