package com.shubab.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var loaded: AudioData? = null
    private var processed: AudioData? = null
    private var player: AudioTrack? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                var fileName by remember { mutableStateOf("보컬 파일을 선택하세요") }
                var status by remember { mutableStateOf("PCM WAV 파일을 불러와 변형해 보세요.") }
                var synth by remember { mutableFloatStateOf(0.55f) }
                var grain by remember { mutableFloatStateOf(0.35f) }
                var ring by remember { mutableFloatStateOf(0.25f) }
                var busy by remember { mutableStateOf(false) }
                var hasProcessed by remember { mutableStateOf(false) }

                val openFile = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri: Uri? ->
                    if (uri != null) {
                        busy = true
                        lifecycleScope.launch {
                            try {
                                val audio = withContext(Dispatchers.IO) {
                                    contentResolver.openInputStream(uri)!!.use { WavAudio.read(it) }
                                }
                                loaded = audio
                                processed = null
                                hasProcessed = false
                                fileName = "불러오기 완료 · ${audio.sampleRate} Hz · ${audio.channels}ch"
                                status = "원본 보컬을 불러왔어요. 효과값을 조절하고 변형을 누르세요."
                            } catch (e: Exception) {
                                status = "불러오기 실패: ${e.message ?: "파일 형식을 확인하세요"}"
                            } finally { busy = false }
                        }
                    }
                }
                val saveFile = rememberLauncherForActivityResult(
                    ActivityResultContracts.CreateDocument("audio/wav")
                ) { uri: Uri? ->
                    val audio = processed
                    if (uri != null && audio != null) {
                        lifecycleScope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    contentResolver.openOutputStream(uri)!!.use {
                                        it.write(WavAudio.writePcm16(audio))
                                    }
                                }
                                status = "변형된 보컬을 WAV로 저장했어요."
                            } catch (e: Exception) {
                                status = "저장 실패: ${e.message}"
                            }
                        }
                    }
                }

                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("슈밥", style = MaterialTheme.typography.headlineLarge)
                    Text("Mobile Vocal DSP Lab", style = MaterialTheme.typography.bodyMedium)
                    Text("보컬 전용 실험실", style = MaterialTheme.typography.titleMedium)
                    Text(fileName, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { openFile.launch(arrayOf("audio/wav", "audio/x-wav", "audio/*")) },
                        enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text("보컬 WAV 불러오기")
                    }
                    HorizontalDivider()
                    Text("신스 질감", style = MaterialTheme.typography.titleMedium)
                    EffectSlider("전체 신스 질감", synth) { synth = it }
                    EffectSlider("그레인 / 조각 질감", grain) { grain = it }
                    EffectSlider("금속성 변조", ring) { ring = it }
                    Button(
                        onClick = {
                            val source = loaded
                            if (source != null) {
                                busy = true
                                lifecycleScope.launch {
                                    try {
                                        val result = withContext(Dispatchers.Default) {
                                            VocalDsp.process(source, synth, grain, ring)
                                        }
                                        processed = result
                                        hasProcessed = true
                                        status = "변형 완료. 원본의 타이밍은 유지됩니다. 미리 듣거나 WAV로 저장하세요."
                                    } catch (e: Exception) {
                                        status = "처리 실패: ${e.message}"
                                    } finally { busy = false }
                                }
                            } else status = "먼저 보컬 WAV 파일을 불러오세요."
                        },
                        enabled = !busy && loaded != null,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (busy) "처리 중…" else "보컬 변형하기") }

                    Button(
                        onClick = { processed?.let { play(it) } },
                        enabled = hasProcessed && !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("변형 결과 미리 듣기") }

                    OutlinedButton(
                        onClick = { if (processed != null) saveFile.launch("Shubab_Vocal.wav") },
                        enabled = hasProcessed && !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("변형 보컬 WAV 저장") }

                    OutlinedButton(
                        onClick = { loaded?.let { play(it) } },
                        enabled = loaded != null && !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("원본 보컬 듣기") }

                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(status, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "현재 0.1 시제품: PCM WAV(모노/스테레오, 16/24/32-bit) 지원. " +
                        "효과는 실험용 DSP 체인이며, 전문적인 포먼트 보정이나 AI 음성변환은 아직 포함하지 않습니다.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }

    @Composable
    private fun EffectSlider(label: String, value: Float, onChange: (Float) -> Unit) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label)
                Text("${(value * 100).toInt()}%")
            }
            Slider(value = value, onValueChange = onChange)
        }
    }

    private fun play(audio: AudioData) {
        stopPlayer()
        val channelMask = if (audio.channels == 1)
            AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val min = AudioTrack.getMinBufferSize(
            audio.sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(audio.sampleRate)
                    .setChannelMask(channelMask)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
            )
            .setBufferSizeInBytes(maxOf(min, audio.frames * audio.channels * 2))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        val pcm = ByteArray(audio.frames * audio.channels * 2)
        var p = 0
        for (i in 0 until audio.frames) for (ch in 0 until audio.channels) {
            val v = (audio.samples[ch][i].coerceIn(-1f, 1f) * 32767f).toInt()
            pcm[p++] = (v and 0xff).toByte()
            pcm[p++] = ((v shr 8) and 0xff).toByte()
        }
        track.write(pcm, 0, pcm.size)
        track.play()
        player = track
    }

    private fun stopPlayer() {
        try { player?.stop() } catch (_: Exception) {}
        player?.release()
        player = null
    }

    override fun onDestroy() {
        stopPlayer()
        super.onDestroy()
    }
}
