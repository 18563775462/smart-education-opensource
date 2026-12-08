package cn.iocoder.yudao.education

import android.Manifest
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.webkit.MimeTypeMap
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.io.File
import kotlin.concurrent.thread

class MainActivity : FlutterActivity() {
    private val channel = "cn.iocoder.yudao.education/appRetain"
    private val messageChannelId = "education_messages"
    private var notificationChannel: MethodChannel? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        val methodChannel = MethodChannel(flutterEngine.dartExecutor.binaryMessenger, channel)
        notificationChannel = methodChannel
        methodChannel.setMethodCallHandler { call, result ->
            when (call.method) {
                "sendToBackground" -> {
                    moveTaskToBack(true)
                    result.success(null)
                }
                "openFilePath" -> result.success(openFilePath(call.argument("path"),
                        call.argument("fileName")))
                "openWebsite" -> result.success(runCatching {
                    val uri = Uri.parse(call.arguments as String)
                    if (uri.scheme !in listOf("https", "http") || uri.host.isNullOrBlank()) return@runCatching false
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                }.getOrDefault(false))
                "requestNotificationPermission" -> {
                    requestNotificationPermission()
                    result.success(true)
                }
                "showNotification" -> result.success(showNotification(
                        call.argument<Int>("id") ?: 0,
                        call.argument<String>("title") ?: "智慧教育",
                        call.argument<String>("body") ?: "",
                        call.argument<String>("payload")))
                "consumePendingNotificationTap" -> {
                    val payload = intent?.getStringExtra("notificationPayload")
                    intent?.removeExtra("notificationPayload")
                    result.success(payload)
                }
                "consumeLastExitReason" -> readLastExitReason(result)
                else -> result.notImplemented()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val payload = intent.getStringExtra("notificationPayload")
        if (!payload.isNullOrBlank()) {
            notificationChannel?.invokeMethod("onNotificationTap", payload, object : MethodChannel.Result {
                override fun success(result: Any?) {
                    if (result == true) intent.removeExtra("notificationPayload")
                }
                override fun error(code: String, message: String?, details: Any?) = Unit
                override fun notImplemented() = Unit
            })
        }
    }

    private fun readLastExitReason(result: MethodChannel.Result) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            result.success(null)
            return
        }
        thread(name = "education-exit-reason") {
            val reason = runCatching {
                val manager = getSystemService(ActivityManager::class.java)
                val previous = manager.getHistoricalProcessExitReasons(packageName, 0, 1).firstOrNull()
                val preferences = getSharedPreferences("education_runtime", Context.MODE_PRIVATE)
                if (previous == null || previous.timestamp <= preferences.getLong("exit_read", 0L)) {
                    null
                } else {
                    preferences.edit().putLong("exit_read", previous.timestamp).apply()
                    when (previous.reason) {
                        ApplicationExitInfo.REASON_ANR -> "anr"
                        ApplicationExitInfo.REASON_LOW_MEMORY -> "low-memory"
                        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "crash"
                        else -> null
                    }
                }
            }.getOrNull()
            runOnUiThread { result.success(reason) }
        }
    }

    private fun openFilePath(path: String?, fileName: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return try {
            val file = File(path)
            if (!file.exists()) return false
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val extension = file.extension.lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(Intent.createChooser(intent, fileName ?: "打开附件"))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    private fun showNotification(id: Int, title: String, body: String, payload: String?): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            return false
        }
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                messageChannelId, "消息提醒", NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "作业、成绩与班级通知" }
            manager.createNotificationChannel(channel)
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("notificationPayload", payload)
        }
        val pending = PendingIntent.getActivity(
            this, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, messageChannelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        manager.notify(id, notification)
        return true
    }
}
