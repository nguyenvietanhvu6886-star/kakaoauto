package com.kakaoauto.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.net.Uri
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

class KakaoAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: KakaoAccessibilityService? = null
            private set

        @Volatile
        var onLogListener: ((String) -> Unit)? = null

        @Volatile
        var onStateChangedListener: (() -> Unit)? = null

        private val logs = ArrayDeque<String>()
        private const val KAKAO_PKG = "com.kakao.talk"

        fun getRecentLogs(): String = synchronized(logs) { logs.joinToString("\n") }

        fun log(message: String) {
            val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            val line = "[$ts] $message"
            synchronized(logs) {
                logs.addLast(line)
                while (logs.size > 120) logs.removeFirst()
            }
            onLogListener?.invoke(line)
        }
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val running = AtomicBoolean(false)
    private val pauseForSchedule = AtomicBoolean(false)
    private var workerThread: Thread? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        log("Dịch vụ Trợ năng KakaoAuto đã sẵn sàng.")
        onStateChangedListener?.invoke()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopAuto()
        instance = null
        log("Dịch vụ Trợ năng đã ngắt kết nối.")
        onStateChangedListener?.invoke()
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Điều khiển chủ động qua luồng tác vụ.
    }

    override fun onInterrupt() {
        stopAuto()
    }

    fun isRunning(): Boolean = running.get()

    fun startAuto() {
        if (running.getAndSet(true)) {
            log("Auto đang chạy.")
            return
        }
        pauseForSchedule.set(false)
        workerThread = Thread { regularLoop() }.apply {
            isDaemon = true
            start()
        }
        log("Đã BẮT ĐẦU Auto (chạy đều các nhóm + chờ lịch hẹn 1 lần).")
        onStateChangedListener?.invoke()
    }

    fun stopAuto() {
        running.set(false)
        pauseForSchedule.set(false)
        workerThread?.interrupt()
        workerThread = null
        log("Đã DỪNG Auto.")
        onStateChangedListener?.invoke()
    }

    fun enqueueOneShotSchedule(item: ScheduleItem) {
        log("Kích hoạt lịch hẹn 1 lần lúc ${item.time} cho nhóm: ${item.groups.joinToString(",")}")
        pauseForSchedule.set(true)
        executor.execute {
            try {
                val cfg = ConfigStore.load(this)
                val targetGroups = if (item.groups.any { it.equals("ALL", ignoreCase = true) }) {
                    cfg.groups
                } else {
                    item.groups
                }
                postToGroups(cfg, targetGroups, "hẹn giờ ${item.time}", ignoreStopFlag = true)
            } finally {
                pauseForSchedule.set(false)
                log("Đã xong lịch hẹn ${item.time}, tiếp tục vòng lặp các nhóm khác.")
                onStateChangedListener?.invoke()
            }
        }
    }

    private fun regularLoop() {
        while (running.get()) {
            val cfg = ConfigStore.load(this)
            if (!pauseForSchedule.get()) {
                postToGroups(cfg, cfg.groups, "thường", ignoreStopFlag = false)
            }
            val sleepMs = cfg.loopMinutes.coerceAtLeast(1) * 60_000L
            log("Nghỉ ${cfg.loopMinutes} phút trước lượt tiếp theo...")
            sleepQuietly(sleepMs)
        }
    }

    private fun isInDnd(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return h >= 23 || h < 6
    }

    private fun postToGroups(
        cfg: AppConfig,
        groups: List<String>,
        reason: String,
        ignoreStopFlag: Boolean
    ) {
        if (cfg.dndEnabled && isInDnd()) {
            log("Đang bật Không làm phiền (23h-6h) -> bỏ qua lượt [$reason].")
            return
        }
        if (cfg.posts.isEmpty() && cfg.imageUris.isEmpty()) {
            log("Chưa có nội dung chữ hoặc ảnh để đăng.")
            return
        }
        log("=== Bắt đầu lượt [$reason]: ${groups.joinToString(", ")} ===")
        for (code in groups) {
            if (!ignoreStopFlag && (!running.get() || pauseForSchedule.get())) {
                log("Tạm dừng lượt [$reason].")
                return
            }
            if (!openGroup(cfg, code)) {
                continue
            }
            val used = mutableSetOf<String>()
            repeat(cfg.postsPerGroup.coerceAtLeast(1)) {
                val chosenText = if (cfg.posts.isNotEmpty()) {
                    val pool = cfg.posts.filter { it !in used }.ifEmpty { cfg.posts }
                    pool.random(Random).also { used.add(it) }
                } else ""
                val chosenImg = if (cfg.imageUris.isNotEmpty()) cfg.imageUris.random(Random) else ""

                when (cfg.imageMode) {
                    "only_image" -> if (chosenImg.isNotEmpty()) sendImageViaShare(chosenImg, code)
                    "before_text" -> {
                        if (chosenImg.isNotEmpty()) {
                            sendImageViaShare(chosenImg, code)
                            sleepQuietly(1500)
                        }
                        if (chosenText.isNotEmpty()) sendText(cfg, chosenText)
                    }
                    "random" -> {
                        if (chosenImg.isNotEmpty() && (chosenText.isEmpty() || Random.nextBoolean())) {
                            sendImageViaShare(chosenImg, code)
                        } else if (chosenText.isNotEmpty()) {
                            sendText(cfg, chosenText)
                        }
                    }
                    else -> { // after_text
                        if (chosenText.isNotEmpty()) {
                            sendText(cfg, chosenText)
                            if (chosenImg.isNotEmpty()) sleepQuietly(1200)
                        }
                        if (chosenImg.isNotEmpty()) sendImageViaShare(chosenImg, code)
                    }
                }
                sleepQuietly(1200)
            }
            leaveChat(cfg)
            log("Hoàn tất nhóm $code.")
            sleepQuietly(2000)
        }
        log("=== Xong lượt [$reason] ===")
    }

    private fun openGroup(cfg: AppConfig, code: String): Boolean {
        val launch = packageManager.getLaunchIntentForPackage(KAKAO_PKG)
        if (launch == null) {
            log("Không tìm thấy ứng dụng KakaoTalk trên máy.")
            return false
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(launch)
        sleepQuietly(2500)

        // Luôn bấm biểu tượng Friends góc dưới trái trước khi tìm nhóm
        tapPercent(cfg.friendsX, cfg.friendsY)
        sleepQuietly(1000)

        if (!clickGroupStartingWith(code)) {
            var found = false
            for (i in 0 until 12) {
                swipeUp()
                sleepQuietly(750)
                if (clickGroupStartingWith(code)) {
                    found = true
                    break
                }
            }
            if (!found) {
                log("Không tìm thấy nhóm $code, bỏ qua.")
                return false
            }
        }
        sleepQuietly(1000)

        clickByContainsText(listOf("Trò chuyện nhóm mở", "Chat Nhóm", "Group Chat"))
        sleepQuietly(1500)
        return true
    }

    private fun sendText(cfg: AppConfig, text: String) {
        val root = rootInActiveWindow
        val inputNode = root?.let { findEditableNode(it) }
        if (inputNode != null) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            inputNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val ok = inputNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (!ok) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("kakao_post", text))
                inputNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }
        }
        sleepQuietly(600)
        tapPercent(cfg.sendX, cfg.sendY)
        log("Đã gửi chữ: ${text.take(35)}")
    }

    private fun sendImageViaShare(uriString: String, groupCode: String) {
        try {
            val uri = Uri.parse(uriString)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                setPackage(KAKAO_PKG)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(shareIntent)
            sleepQuietly(1800)

            // Chọn lại nhóm đích trong danh sách chia sẻ KakaoTalk rồi bấm Xác nhận/Gửi
            clickGroupStartingWith(groupCode)
            sleepQuietly(800)
            clickByContainsText(listOf("XÁC NHẬN", "Gửi", "OK", "Send", "전송", "Confirm"))
            sleepQuietly(1500)
            log("Đã gửi ảnh tới nhóm $groupCode.")
        } catch (e: Exception) {
            log("Lỗi gửi ảnh: ${e.message}")
        }
    }

    private fun leaveChat(cfg: AppConfig) {
        performGlobalAction(GLOBAL_ACTION_BACK)
        sleepQuietly(700)
        tapPercent(cfg.backX, cfg.backY)
        sleepQuietly(700)
    }

    private fun clickGroupStartingWith(code: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val regex = Regex("^${Regex.escape(code)}(\\s.*|$)")
        val node = findNode(root) { n ->
            val t = n.text?.toString()?.trim().orEmpty()
            regex.matches(t)
        } ?: return false
        return clickNodeOrParent(node)
    }

    private fun clickByContainsText(candidates: List<String>): Boolean {
        val root = rootInActiveWindow ?: return false
        for (c in candidates) {
            val node = findNode(root) { n ->
                val t = n.text?.toString().orEmpty()
                t.contains(c, ignoreCase = true)
            }
            if (node != null && clickNodeOrParent(node)) return true
        }
        return false
    }

    private fun findEditableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return findNode(root) { it.isEditable }
    }

    private fun findNode(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        if (predicate(root)) return root
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            val hit = findNode(child, predicate)
            if (hit != null) return hit
        }
        return null
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        while (cur != null) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            cur = cur.parent
        }
        return false
    }

    private fun tapPercent(xPct: Float, yPct: Float) {
        val dm = resources.displayMetrics
        val x = (dm.widthPixels * (xPct / 100f)).coerceIn(1f, dm.widthPixels - 1f)
        val y = (dm.heightPixels * (yPct / 100f)).coerceIn(1f, dm.heightPixels - 1f)
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 80)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    private fun swipeUp() {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels * 0.5f
        val path = Path().apply {
            moveTo(cx, dm.heightPixels * 0.80f)
            lineTo(cx, dm.heightPixels * 0.45f)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 350)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            // Ignored
        }
    }
}
