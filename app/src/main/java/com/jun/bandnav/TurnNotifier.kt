package com.jun.bandnav

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * Thông báo ngắn mỗi khi gửi ngã rẽ. Nếu bật "Chỉ Dẫn" trong mục thông báo của Mi Fitness,
 * Mi Fitness chuyển thông báo này lên band nên band rung để nhắc nhìn tay.
 */
object TurnNotifier {
    private const val CHANNEL = "turns"
    private const val ID = 300
    private const val REMIND_CHANNEL = "remind"
    private const val REMIND_ID = 301
    private const val SIM_CHANNEL = "sim"
    private const val SIM_ID = 302

    /** Thông báo thường trực khi đang phát vị trí giả, để không quên tắt. */
    fun showSim(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(SIM_CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(SIM_CHANNEL, "Đang mô phỏng".tr(), NotificationManager.IMPORTANCE_LOW))
        }
        val b = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(ctx, SIM_CHANNEL)
        else @Suppress("DEPRECATION") android.app.Notification.Builder(ctx)
        nm.notify(SIM_ID, b.setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("BandGo đang mô phỏng vị trí".tr())
            .setContentText("Các app khác cũng nhận vị trí giả. Mở BandGo để dừng.".tr())
            .setContentIntent(PendingIntent.getActivity(ctx, 4, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true).setOnlyAlertOnce(true).build())
    }

    fun cancelSim(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java)?.cancel(SIM_ID)
    }

    /** Nhắc chia sẻ chỉ đường khi Google Maps dẫn đường mà app chưa có lộ trình. Bấm vào mở Google Maps. */
    fun remindShare(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(REMIND_CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(REMIND_CHANNEL, "Nhắc chia sẻ chỉ đường".tr(), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Nhắc chia sẻ chỉ đường từ Google Maps để bản đồ trên band chính xác hơn".tr()
                },
            )
        }
        val maps = ctx.packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")
            ?: Intent(ctx, MainActivity::class.java)
        val open = PendingIntent.getActivity(ctx, 1, maps, PendingIntent.FLAG_IMMUTABLE)
        val b = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(ctx, REMIND_CHANNEL)
        else @Suppress("DEPRECATION") android.app.Notification.Builder(ctx)
        val n = b.setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle("Chưa có lộ trình cho band".tr())
            .setContentText("Google Maps → Chia sẻ chỉ đường → BandGo để bản đồ chính xác hơn".tr())
            .setStyle(android.app.Notification.BigTextStyle().bigText(
                "Trong Google Maps bấm Chia sẻ chỉ đường rồi chọn BandGo. Không chia sẻ thì app vẫn chạy, tự đoán ngã rẽ theo tên đường.".tr()))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(10 * 60_000L)
            .build()
        nm.notify(REMIND_ID, n)
    }

    fun cancelRemind(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java)?.cancel(REMIND_ID)
    }

    fun show(ctx: Context, g: Guidance) = post(
        ctx,
        "${NavFace.label(g.maneuver).lowercase().replaceFirstChar { it.uppercase() }.tr()} ${(g.distanceText ?: "").tr()}".trim(),
        (g.street ?: g.instruction).tr(),
    )

    /** Vào đường có camera phạt nguội: band rung một lần. */
    fun showCamera(ctx: Context, z: SignTrip.Zone) =
        post(ctx, (if (z.junction) "Sắp tới camera phạt nguội" else "Đường có thể có camera phạt nguội").tr(), z.name)

    private fun post(ctx: Context, title: String, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Báo ngã rẽ".tr(), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Nhắc ngã rẽ sắp tới, Mi Fitness chuyển lên band để rung".tr()
                },
            )
        }
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val b = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(ctx, CHANNEL)
        else @Suppress("DEPRECATION") android.app.Notification.Builder(ctx)
        val n = b.setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000)
            .build()
        nm.notify(ID, n)
    }
}
