package com.kakaoauto.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val scheduleId = intent.getStringExtra(ScheduleManager.EXTRA_SCHEDULE_ID) ?: return
        val cfg = ConfigStore.load(context)
        val item = cfg.schedules.find { it.id == scheduleId } ?: return
        if (!item.enabled) return

        // Chỉ chạy 1 lần duy nhất -> tắt lịch ngay khi đã kích hoạt
        if (item.oneShot) {
            val updated = cfg.schedules.map {
                if (it.id == scheduleId) it.copy(enabled = false) else it
            }
            ConfigStore.save(context, cfg.copy(schedules = updated))
            ScheduleManager.syncAlarms(context, updated)
        }

        val svc = KakaoAccessibilityService.instance
        if (svc == null) {
            KakaoAccessibilityService.log(
                "Tới giờ ${item.time} nhưng chưa bật quyền Trợ năng cho KakaoAuto."
            )
            return
        }
        svc.enqueueOneShotSchedule(item)
    }
}
