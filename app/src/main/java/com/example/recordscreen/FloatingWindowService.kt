package com.example.recordscreen

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File
import androidx.core.graphics.toColorInt
import java.io.FileOutputStream
import java.io.IOException

class FloatingWindowService : Service() {

    private var windowManager: WindowManager? = null
    private var floatingView: View? = null
    private var recordButton: Button? = null
    private var closeButton: Button? = null
    private var isRecording = false
    private var mediaProjection: MediaProjection? = null
    private var mSampleRateInHZ = 44100
    private var minBufferSize = 0
    private var audioRecord: AudioRecord? = null

    companion object {
        private const val NOTIFICATION_ID = 1
        private const val CHANNEL_ID = "record_screen_channel"
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        createFloatingWindow()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 处理MediaProjection结果
        intent?.let {
            val resultCode = it.getIntExtra("resultCode", Activity.RESULT_CANCELED)
            val data = it.getParcelableExtra<Intent>("data")
            if (resultCode == Activity.RESULT_OK && data != null) {
                val mediaProjectionManager =
                    getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                mediaProjection = mediaProjectionManager.getMediaProjection(resultCode, data)
            }
        }

        return START_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "录屏服务",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "录屏悬浮窗服务"
            }
            val notificationManager =
                getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            channel.enableLights(true) //设置提示灯
            channel.lightColor = Color.RED //设置提示灯颜色
            channel.setShowBadge(true) //显示logo
            channel.description = "MRecordService Notification" //设置描述
            channel.lockscreenVisibility =
                Notification.VISIBILITY_PUBLIC //设置锁屏可见 VISIBILITY_PUBLIC=可见
            notificationManager.createNotificationChannel(channel)
            // 启动前台服务
            startForeground(NOTIFICATION_ID, createNotification())
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun createNotification(): Notification {
        val builder: Notification.Builder = Notification.Builder(this, CHANNEL_ID)
        val notification = builder.setAutoCancel(false)
            .setContentTitle("录音服务") //标题
            .setContentText("录音服务正在运行...") //内容
            .setWhen(System.currentTimeMillis())
            .setSmallIcon(R.mipmap.ic_launcher) //设置小图标
            .setLargeIcon(BitmapFactory.decodeResource(resources, R.mipmap.ic_launcher))//设置大图标
            .build()
        return notification
    }

    private fun createFloatingWindow() {
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        // 获取屏幕尺寸
        val metrics = DisplayMetrics()
        windowManager?.defaultDisplay?.getMetrics(metrics)

        val inflater = LayoutInflater.from(this)
        floatingView = inflater.inflate(R.layout.floating_window, null)

        recordButton = floatingView?.findViewById(R.id.record_button)
        recordButton?.setOnClickListener {
            if (isRecording) {
                stopRecording()
            } else {
                checkPermissionsAndStartRecording()
            }
        }

        closeButton = floatingView?.findViewById(R.id.close_button)
        closeButton?.setOnClickListener {
            stopSelf()
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )

        params.gravity = Gravity.TOP or Gravity.START
        params.x = 0
        params.y = 100

        windowManager?.addView(floatingView, params)
    }

    private fun checkPermissionsAndStartRecording() {
        // 检查录音权限
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            // 使用Handler在主线程显示Toast
            showFloatingTip("录音权限不足")
            return
        }

        // 检查MediaProjection权限
        if (mediaProjection == null) {
            // 使用Handler在主线程显示Toast
            showFloatingTip("录屏权限未授权，请重新启动应用")
            return
        }

        initAudioRecord()
        startRecording()
    }

    /**
     * 初始化录音器
     */
    private fun initAudioRecord() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            showFloatingTip("系统版本过低，需要Android 10以上")
            return
        }

        minBufferSize = AudioRecord.getMinBufferSize(
            mSampleRateInHZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        //设置应用程序录制系统音频的能力
        val builder = AudioRecord.Builder()
        builder.setAudioFormat(
            AudioFormat.Builder()
                .setSampleRate(mSampleRateInHZ) //设置采样率（一般为可选的三个-> 8000Hz 、16000Hz、44100Hz）
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO) //音频通道的配置，可选的有-> AudioFormat.CHANNEL_IN_MONO 单声道，CHANNEL_IN_STEREO为双声道，立体声道，选择单声道就行
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
        ) //音频数据的格式，可选的有-> AudioFormat.ENCODING_PCM_8BIT，AudioFormat.ENCODING_PCM_16BIT
            .setBufferSizeInBytes(minBufferSize) //设置最小缓存区域
        val config = mediaProjection?.let {
            AudioPlaybackCaptureConfiguration.Builder(it)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA) //设置捕获多媒体音频
                .addMatchingUsage(AudioAttributes.USAGE_GAME) //设置捕获游戏音频
                .build()
        }
        //将 AudioRecord 设置为录制其他应用播放的音频
        config?.let { builder.setAudioPlaybackCaptureConfig(it) }
        try {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                audioRecord = builder.build()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            showFloatingTip("录音器初始化失败")
        }
    }

    private fun startRecording() {
        if (isRecording) return

        try {
            // 创建输出文件 - 保存到应用内部存储目录
            val appDir = File(filesDir, "recordings")
            if (!appDir.exists()) {
                appDir.mkdirs()
            }
            //承接音频数据的字节数组
            val mAudioData = ByteArray(320)
            //新建文件，承接音频数据
            val tmpFile = File(appDir, "screen_record_${System.currentTimeMillis()}.pcm")
            //新建文件，后面会把音频数据转换为.wav格式，写入到该文件
            val tmpOutFile = File(appDir, "screen_record_${System.currentTimeMillis()}.wav")

            //开始录音
            if (audioRecord == null) {
                showFloatingTip("录音器初始化失败，无法开始录音")
                return
            }

            audioRecord?.startRecording()
            Thread {
                try {
                    val outputStream = FileOutputStream(tmpFile.absoluteFile)
                    while (isRecording) {
                        //循环从音频硬件读取音频数据录制到字节数组中
                        val bytesRead = audioRecord?.read(mAudioData, 0, mAudioData.size) ?: 0
                        if (bytesRead > 0) {
                            //将字节数组写入到tmpFile文件
                            outputStream.write(mAudioData, 0, bytesRead)
                        }
                    }
                    outputStream.close()
                    //将.pcm文件转换为.wav文件
                    Utils.pcmToWave(
                        mSampleRateInHZ.toLong(),
                        minBufferSize,
                        tmpFile.absolutePath,
                        tmpOutFile.absolutePath
                    )

                    // 检查文件是否保存成功
                    if (tmpOutFile.exists()) {
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            showFloatingTip("文件保存成功: ${tmpOutFile.name}")
                        }
                    } else {
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            showFloatingTip("文件保存失败")
                        }
                    }
                } catch (e: IOException) {
                    e.printStackTrace()
                }
            }.start()

            isRecording = true
            recordButton?.text = "停止录屏"
            showFloatingTip("开始录屏")
        } catch (e: Exception) {
            e.printStackTrace()
            showFloatingTip("录屏启动失败: ${e.message}")
        }
    }

    private fun stopRecording() {
        if (!isRecording) return

        try {
            // 停止音频录制
            audioRecord?.apply {
                stop()
                release()
            }
            audioRecord = null

            isRecording = false
            recordButton?.text = "开始录屏"
            // 延迟检查文件，确保转换完成
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                checkRecordedFiles()
            }, 1000)

        } catch (e: Exception) {
            e.printStackTrace()
            showFloatingTip("停止录屏失败: ${e.message}")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isRecording) {
            stopRecording()
        }
        floatingView?.let { view ->
            windowManager?.removeView(view)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun showFloatingTip(textStr: String) {
        val tipView = TextView(this).apply {
            setBackgroundColor("#AA000000".toColorInt())
            setTextColor(Color.WHITE)
            setPadding(20, 10, 20, 10)
            textSize = 14f
            text = textStr
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.BOTTOM

        windowManager?.addView(tipView, params)
        tipView.postDelayed({ windowManager?.removeView(tipView) }, 3000) // 延长显示时间
    }

    /**
     * 检查录制文件是否存在并显示详细信息
     */
    private fun checkRecordedFiles() {
        val recordingsDir = File(filesDir, "recordings")
        if (recordingsDir.exists()) {
            val files = recordingsDir.listFiles()
            if (files != null && files.isNotEmpty()) {
                val latestFile = files.maxByOrNull { it.lastModified() }
                latestFile?.let { file ->
                    val fileSize = file.length()
                    val fileSizeKB = fileSize / 1024
                    showFloatingTip("最新文件: ${file.name} (${fileSizeKB}KB)")
                }
            } else {
                showFloatingTip("录制目录为空")
            }
        } else {
            showFloatingTip("录制目录不存在")
        }
    }
}
