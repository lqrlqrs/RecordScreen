package com.example.recordscreen

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

object Utils {
    /**
     * 将 PCM 文件转成 WAV 文件
     * @param sampleRate 采样率，比如 44100
     * @param bufferSize 缓冲区大小（一般传录音时用的 minBufferSize）
     * @param pcmPath 输入 PCM 文件路径
     * @param wavPath 输出 WAV 文件路径
     */
    fun pcmToWave(sampleRate: Long, bufferSize: Int, pcmPath: String, wavPath: String) {
        val pcmFile = File(pcmPath)
        val wavFile = File(wavPath)

        if (!pcmFile.exists()) {
            println("❌ pcm file not found: $pcmPath")
            return
        }

        val totalAudioLen = pcmFile.length()
        val totalDataLen = totalAudioLen + 36
        val channels = 1  // 单声道
        val byteRate = (16 * sampleRate * channels / 8)

        val data = ByteArray(bufferSize)
        var input: FileInputStream? = null
        var output: FileOutputStream? = null

        try {
            input = FileInputStream(pcmFile)
            output = FileOutputStream(wavFile)
            writeWaveFileHeader(output, totalAudioLen, totalDataLen, sampleRate, channels, byteRate)

            var bytesRead: Int
            while (input.read(data).also { bytesRead = it } != -1) {
                output.write(data, 0, bytesRead)
            }

            output.flush()
            println("✅ WAV 文件生成成功: ${wavFile.absolutePath}")
        } catch (e: IOException) {
            e.printStackTrace()
        } finally {
            input?.close()
            output?.close()
        }
    }

    /**
     * 写入 WAV 文件头（44字节）
     */
    private fun writeWaveFileHeader(
        out: FileOutputStream,
        totalAudioLen: Long,
        totalDataLen: Long,
        sampleRate: Long,
        channels: Int,
        byteRate: Long
    ) {
        val header = ByteArray(44)

        // RIFF/WAVE header
        header[0] = 'R'.code.toByte()
        header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte()
        header[3] = 'F'.code.toByte()
        header[4] = (totalDataLen and 0xff).toByte()
        header[5] = ((totalDataLen shr 8) and 0xff).toByte()
        header[6] = ((totalDataLen shr 16) and 0xff).toByte()
        header[7] = ((totalDataLen shr 24) and 0xff).toByte()
        header[8] = 'W'.code.toByte()
        header[9] = 'A'.code.toByte()
        header[10] = 'V'.code.toByte()
        header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte()
        header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte()
        header[15] = ' '.code.toByte()
        header[16] = 16 // Subchunk1Size for PCM
        header[17] = 0
        header[18] = 0
        header[19] = 0
        header[20] = 1 // AudioFormat = PCM
        header[21] = 0
        header[22] = channels.toByte()
        header[23] = 0
        header[24] = (sampleRate and 0xff).toByte()
        header[25] = ((sampleRate shr 8) and 0xff).toByte()
        header[26] = ((sampleRate shr 16) and 0xff).toByte()
        header[27] = ((sampleRate shr 24) and 0xff).toByte()
        header[28] = (byteRate and 0xff).toByte()
        header[29] = ((byteRate shr 8) and 0xff).toByte()
        header[30] = ((byteRate shr 16) and 0xff).toByte()
        header[31] = ((byteRate shr 24) and 0xff).toByte()
        header[32] = ((2 * 16 * channels) / 8).toByte() // Block align
        header[33] = 0
        header[34] = 16 // Bits per sample
        header[35] = 0
        header[36] = 'd'.code.toByte()
        header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte()
        header[39] = 'a'.code.toByte()
        header[40] = (totalAudioLen and 0xff).toByte()
        header[41] = ((totalAudioLen shr 8) and 0xff).toByte()
        header[42] = ((totalAudioLen shr 16) and 0xff).toByte()
        header[43] = ((totalAudioLen shr 24) and 0xff).toByte()

        out.write(header, 0, 44)
    }
}