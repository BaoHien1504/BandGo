package com.jun.bandnav

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Đọc thông báo dẫn đường của Google Maps. Chỉ xử lý thông báo của gói
 * com.google.android.apps.maps; không đọc, lưu hay gửi thông báo của app khác.
 */
class MapsListener : NotificationListenerService() {
    private var engine: TurnEngine? = null
    private var navKey: String? = null

    override fun onListenerConnected() {
        engine = TurnEngine(applicationContext)
        // Máy nối lại dịch vụ này nhiều lần (cài bản mới, khởi động lại…): chỉ ghi khi quyền vừa được bật
        val prefs = Prefs(this)
        if (!prefs.listenerOn) { prefs.listenerOn = true; prefs.log("Đã bật quyền đọc thông báo Google Maps") }
    }

    override fun onListenerDisconnected() {
        engine = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != MAPS) return
        // Đang tự dẫn đường: không nhận chỉ dẫn của Google Maps (tránh hai nguồn cùng gửi lên band)
        if (SelfNav.active) return
        val n = sbn.notification ?: return
        if (!isNavigation(n)) return
        navKey = sbn.key
        val e = n.extras ?: return
        val g = GuidanceParser.parse(
            e.getCharSequence(Notification.EXTRA_TITLE),
            e.getCharSequence(Notification.EXTRA_TEXT),
            e.getCharSequence(Notification.EXTRA_BIG_TEXT),
            e.getCharSequence(Notification.EXTRA_SUB_TEXT),
        ) ?: return
        (engine ?: TurnEngine(applicationContext).also { engine = it }).onGuidance(g)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName != MAPS) return
        if (sbn.key != navKey) return
        navKey = null
        if (SelfNav.active) return
        engine?.onNavigationEnded()
    }

    private fun isNavigation(n: Notification): Boolean {
        if (n.category == Notification.CATEGORY_NAVIGATION) return true
        // Một số bản Google Maps không gắn category: thông báo dẫn đường luôn là ongoing.
        return (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
    }

    companion object {
        const val MAPS = "com.google.android.apps.maps"
    }
}
