package com.kakaoauto.app

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvImageCount: TextView
    private lateinit var tvSchedules: TextView
    private lateinit var tvLog: TextView
    private lateinit var etGroups: EditText
    private lateinit var etPosts: EditText
    private lateinit var etPostsPerGroup: EditText
    private lateinit var etLoopMinutes: EditText
    private lateinit var etFriendsX: EditText
    private lateinit var etFriendsY: EditText
    private lateinit var etSchedTime: EditText
    private lateinit var etSchedGroups: EditText
    private lateinit var cbDnd: CheckBox
    private lateinit var spImageMode: Spinner

    private val modeValues = listOf("after_text", "before_text", "only_image", "random")
    private val modeLabels = listOf(
        "Gửi chữ trước, ảnh sau",
        "Gửi ảnh trước, chữ sau",
        "Chỉ gửi ảnh",
        "Ngẫu nhiên chữ hoặc ảnh"
    )

    private var selectedImageUris = mutableListOf<String>()

    private val pickImagesLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNullOrEmpty()) return@registerForActivityResult
            for (uri in uris) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: SecurityException) {
                }
                val s = uri.toString()
                if (s !in selectedImageUris) selectedImageUris.add(s)
            }
            tvImageCount.text = "Đã chọn: ${selectedImageUris.size} ảnh"
            saveConfig()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvImageCount = findViewById(R.id.tvImageCount)
        tvSchedules = findViewById(R.id.tvSchedules)
        tvLog = findViewById(R.id.tvLog)
        etGroups = findViewById(R.id.etGroups)
        etPosts = findViewById(R.id.etPosts)
        etPostsPerGroup = findViewById(R.id.etPostsPerGroup)
        etLoopMinutes = findViewById(R.id.etLoopMinutes)
        etFriendsX = findViewById(R.id.etFriendsX)
        etFriendsY = findViewById(R.id.etFriendsY)
        etSchedTime = findViewById(R.id.etSchedTime)
        etSchedGroups = findViewById(R.id.etSchedGroups)
        cbDnd = findViewById(R.id.cbDnd)
        spImageMode = findViewById(R.id.spImageMode)

        spImageMode.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            modeLabels
        )

        findViewById<Button>(R.id.btnAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.btnStart).setOnClickListener {
            saveConfig()
            val svc = KakaoAccessibilityService.instance
            if (svc == null) {
                Toast.makeText(this, "Hãy bật quyền Trợ năng trước!", Toast.LENGTH_SHORT).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } else {
                svc.startAuto()
            }
            refreshStatus()
        }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            KakaoAccessibilityService.instance?.stopAuto()
            refreshStatus()
        }
        findViewById<Button>(R.id.btnPickImages).setOnClickListener {
            pickImagesLauncher.launch(arrayOf("image/*"))
        }
        findViewById<Button>(R.id.btnClearImages).setOnClickListener {
            selectedImageUris.clear()
            tvImageCount.text = "Đã chọn: 0 ảnh"
            saveConfig()
        }
        findViewById<Button>(R.id.btnSave).setOnClickListener {
            saveConfig()
            Toast.makeText(this, "Đã lưu cấu hình!", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnAddSchedule).setOnClickListener {
            addSchedule()
        }
        findViewById<Button>(R.id.btnClearSchedules).setOnClickListener {
            val cfg = ConfigStore.load(this)
            ScheduleManager.cancelAll(this, cfg.schedules)
            val updated = cfg.copy(schedules = emptyList())
            ConfigStore.save(this, updated)
            renderSchedules(updated.schedules)
            Toast.makeText(this, "Đã xoá toàn bộ lịch hẹn.", Toast.LENGTH_SHORT).show()
        }

        loadIntoUi()

        KakaoAccessibilityService.onLogListener = {
            runOnUiThread { tvLog.text = KakaoAccessibilityService.getRecentLogs() }
        }
        KakaoAccessibilityService.onStateChangedListener = {
            runOnUiThread { refreshStatus() }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        tvLog.text = KakaoAccessibilityService.getRecentLogs()
        renderSchedules(ConfigStore.load(this).schedules)
    }

    private fun loadIntoUi() {
        val cfg = ConfigStore.load(this)
        etGroups.setText(cfg.groups.joinToString(","))
        etPosts.setText(cfg.posts.joinToString("\n"))
        selectedImageUris = cfg.imageUris.toMutableList()
        tvImageCount.text = "Đã chọn: ${selectedImageUris.size} ảnh"
        val modeIdx = modeValues.indexOf(cfg.imageMode).coerceAtLeast(0)
        spImageMode.setSelection(modeIdx)
        etPostsPerGroup.setText(cfg.postsPerGroup.toString())
        etLoopMinutes.setText(cfg.loopMinutes.toString())
        etFriendsX.setText(cfg.friendsX.toString())
        etFriendsY.setText(cfg.friendsY.toString())
        cbDnd.isChecked = cfg.dndEnabled
        renderSchedules(cfg.schedules)
    }

    private fun saveConfig() {
        val old = ConfigStore.load(this)
        val updated = old.copy(
            groups = etGroups.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() },
            posts = etPosts.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() },
            imageUris = selectedImageUris.toList(),
            imageMode = modeValues.getOrElse(spImageMode.selectedItemPosition) { "after_text" },
            postsPerGroup = etPostsPerGroup.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 1,
            loopMinutes = etLoopMinutes.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 10,
            friendsX = etFriendsX.text.toString().toFloatOrNull() ?: 13f,
            friendsY = etFriendsY.text.toString().toFloatOrNull() ?: 96f,
            dndEnabled = cbDnd.isChecked
        )
        ConfigStore.save(this, updated)
        ScheduleManager.syncAlarms(this, updated.schedules)
    }

    private fun addSchedule() {
        val time = etSchedTime.text.toString().trim()
        if (!Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(time)) {
            Toast.makeText(this, "Giờ chưa đúng. Hãy nhập dạng 08:30", Toast.LENGTH_SHORT).show()
            return
        }
        val groups = etSchedGroups.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (groups.isEmpty()) {
            Toast.makeText(this, "Hãy nhập mã nhóm (ví dụ AA hoặc AA,CC)", Toast.LENGTH_SHORT).show()
            return
        }
        saveConfig()
        val cfg = ConfigStore.load(this)
        val newItem = ScheduleItem(time = time, groups = groups, enabled = true, oneShot = true)
        val updated = cfg.copy(schedules = cfg.schedules + newItem)
        ConfigStore.save(this, updated)
        ScheduleManager.syncAlarms(this, updated.schedules)
        renderSchedules(updated.schedules)
        Toast.makeText(this, "Đã hẹn 1 lần lúc $time cho nhóm ${groups.joinToString(",")}", Toast.LENGTH_SHORT).show()
    }

    private fun renderSchedules(items: List<ScheduleItem>) {
        if (items.isEmpty()) {
            tvSchedules.text = "(Chưa có lịch hẹn nào)"
            return
        }
        tvSchedules.text = items.joinToString("\n") { s ->
            val st = if (s.enabled) "Đang chờ" else "Đã chạy/Tắt"
            "• ${s.time} → ${s.groups.joinToString(",")} [$st - 1 lần]"
        }
    }

    private fun refreshStatus() {
        val svc = KakaoAccessibilityService.instance
        tvStatus.text = when {
            svc == null -> "Trạng thái: Chưa bật quyền Trợ năng"
            svc.isRunning() -> "Trạng thái: ĐANG CHẠY Auto"
            else -> "Trạng thái: Đã sẵn sàng (đang dừng)"
        }
    }
}
