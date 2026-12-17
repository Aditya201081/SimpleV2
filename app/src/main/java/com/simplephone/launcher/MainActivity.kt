package com.simplephone.launcher

import android.Manifest
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import android.text.Spannable
import android.text.SpannableString
import android.text.format.DateFormat
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.simplephone.launcher.telecom.CallManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        const val PREFS_NAME = "simple_phone_prefs_v25"
        const val KEY_FAVORITES_ONLY = "favorites_only"
        const val KEY_FORCE_MAX_VOLUME = "force_max_volume"
        const val KEY_WALLPAPER_URI = "wallpaper_uri"
        const val KEY_WALLPAPER_THEME = "wallpaper_theme"
        const val KEY_CALL_MODE = "call_mode"
        const val KEY_CLOCK_STYLE = "clock_style"
        const val KEY_RED_ONE = "red_one_accent"

        const val CLOCK_FLUX = 0
        const val CLOCK_STACKED = 1
        const val CLOCK_IOS = 2

        private const val AUTO_LOCK_DELAY_MS = 45_000L
        private const val CALL_DEBOUNCE_MS = 2_000L
        private const val ADMIN_TAP_WINDOW_MS = 2_600L
    }

    private lateinit var layoutLockScreen: FrameLayout
    private lateinit var layoutContactsScreen: LinearLayout
    private lateinit var layoutConfirmOverlay: FrameLayout
    private lateinit var confirmSheetCard: LinearLayout
    private lateinit var ivWallpaper: ImageView
    private lateinit var nativeBatteryView: NativeBatteryView
    private lateinit var clockAdminArea: LinearLayout
    private lateinit var tvFluxClock: TextView
    private lateinit var tvFluxDate: TextView
    private lateinit var layoutAdminDots: LinearLayout
    private lateinit var adminDots: List<View>
    private lateinit var btnSetupBanner: TextView
    private lateinit var slideToUnlock: SlideToUnlockView
    private lateinit var btnLockScreen: LinearLayout
    private lateinit var contactsHeaderTitleArea: LinearLayout
    private lateinit var tvContactsSubtitle: TextView
    private lateinit var rvContacts: RecyclerView
    private lateinit var tvEmptyContacts: TextView

    // Confirm sheet views
    private lateinit var tvConfirmInitials: TextView
    private lateinit var ivConfirmPhoto: ImageView
    private lateinit var tvConfirmName: TextView
    private lateinit var tvConfirmNumber: TextView
    private lateinit var btnConfirmCancel: LinearLayout
    private lateinit var btnConfirmCall: LinearLayout

    private lateinit var contactsAdapter: ContactsAdapter
    private val handler = Handler(Looper.getMainLooper())
    private var lastCallPlacedMs = 0L
    private var pendingConfirmContact: SimpleContact? = null

    // 5-Tap Admin state
    private var adminTapCount = 0
    private var adminFirstTapMs = 0L

    private val autoLockRunnable = Runnable { showLockScreen(animate = true) }

    private val resetAdminDotsRunnable = Runnable {
        adminTapCount = 0
        updateAdminDots(0)
    }

    private val clockTickRunnable = object : Runnable {
        override fun run() {
            updateLiveClock()
            handler.postDelayed(this, 1000L)
        }
    }

    // Dynamic receiver: GUARANTEES turning off or on the screen ALWAYS resets to First Page Lockscreen
    private val systemEventsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF, Intent.ACTION_SCREEN_ON -> {
                    if (CallManager.getCurrentCall() == null) {
                        dismissConfirmSheet(animate = false)
                        showLockScreen(animate = false)
                        updateLiveClock()
                        readCurrentBatteryNow()
                    }
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    handleBatteryIntent(intent)
                }
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updateSetupBannerVisibility()
        loadContacts()
    }

    private val roleLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        updateSetupBannerVisibility()
    }

    private val wallpaperPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_WALLPAPER_URI, uri.toString())
                .apply()
            applyWallpaper()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Allow launcher lockscreen to appear seamlessly even if screen wakes up
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }

        setContentView(R.layout.activity_main)
        enableImmersiveFullscreen()

        bindViews()
        setupListeners()
        registerSystemReceivers()

        applyWallpaper()
        applyCallModeUI()
        updateLiveClock()
        readCurrentBatteryNow()
        showLockScreen(animate = false)
        updateSetupBannerVisibility()
    }

    private fun bindViews() {
        layoutLockScreen = findViewById(R.id.layoutLockScreen)
        layoutContactsScreen = findViewById(R.id.layoutContactsScreen)
        layoutConfirmOverlay = findViewById(R.id.layoutConfirmOverlay)
        confirmSheetCard = findViewById(R.id.confirmSheetCard)
        ivWallpaper = findViewById(R.id.ivWallpaper)
        nativeBatteryView = findViewById(R.id.nativeBatteryView)
        clockAdminArea = findViewById(R.id.clockAdminArea)
        tvFluxClock = findViewById(R.id.tvFluxClock)
        tvFluxDate = findViewById(R.id.tvFluxDate)
        layoutAdminDots = findViewById(R.id.layoutAdminDots)
        adminDots = listOf(
            findViewById(R.id.dot1),
            findViewById(R.id.dot2),
            findViewById(R.id.dot3),
            findViewById(R.id.dot4),
            findViewById(R.id.dot5)
        )
        btnSetupBanner = findViewById(R.id.btnSetupBanner)
        slideToUnlock = findViewById(R.id.slideToUnlock)
        btnLockScreen = findViewById(R.id.btnLockScreen)
        contactsHeaderTitleArea = findViewById(R.id.contactsHeaderTitleArea)
        tvContactsSubtitle = findViewById(R.id.tvContactsSubtitle)
        rvContacts = findViewById(R.id.rvContacts)
        tvEmptyContacts = findViewById(R.id.tvEmptyContacts)

        tvConfirmInitials = findViewById(R.id.tvConfirmInitials)
        ivConfirmPhoto = findViewById(R.id.ivConfirmPhoto)
        tvConfirmName = findViewById(R.id.tvConfirmName)
        tvConfirmNumber = findViewById(R.id.tvConfirmNumber)
        btnConfirmCancel = findViewById(R.id.btnConfirmCancel)
        btnConfirmCall = findViewById(R.id.btnConfirmCall)
    }

    private fun setupListeners() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    layoutConfirmOverlay.visibility == View.VISIBLE -> dismissConfirmSheet(animate = true)
                    layoutContactsScreen.visibility == View.VISIBLE -> showLockScreen(animate = true)
                }
            }
        })

        contactsAdapter = ContactsAdapter { contact ->
            val mode = getCallMode()
            if (mode == ContactsAdapter.MODE_CONFIRM) {
                showConfirmSheet(contact)
            } else {
                placeDirectCall(contact.number)
            }
        }
        rvContacts.layoutManager = LinearLayoutManager(this)
        rvContacts.adapter = contactsAdapter
        rvContacts.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                resetAutoLockTimer()
            }
        })

        slideToUnlock.onUnlockedListener = { showContactsScreen() }
        btnLockScreen.setOnClickListener { showLockScreen(animate = true) }
        btnSetupBanner.setOnClickListener { showAdminDialog() }

        // Reliable 5-tap Admin unlock on the clock with haptic & visual dot feedback
        clockAdminArea.setOnClickListener { view ->
            val now = SystemClock.elapsedRealtime()
            if (adminTapCount == 0 || now - adminFirstTapMs > ADMIN_TAP_WINDOW_MS) {
                adminTapCount = 1
                adminFirstTapMs = now
            } else {
                adminTapCount++
            }

            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            updateAdminDots(adminTapCount)
            handler.removeCallbacks(resetAdminDotsRunnable)

            if (adminTapCount >= 5) {
                adminTapCount = 0
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                handler.postDelayed({ updateAdminDots(0) }, 250L)
                showAdminDialog()
            } else {
                handler.postDelayed(resetAdminDotsRunnable, ADMIN_TAP_WINDOW_MS)
            }
        }

        // Backup Admin access: long-press the Contacts title header
        contactsHeaderTitleArea.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            showAdminDialog()
            true
        }

        // Confirm Sheet buttons
        layoutConfirmOverlay.setOnClickListener { dismissConfirmSheet(animate = true) }
        btnConfirmCancel.setOnClickListener { dismissConfirmSheet(animate = true) }
        btnConfirmCall.setOnClickListener {
            val contact = pendingConfirmContact
            dismissConfirmSheet(animate = false)
            if (contact != null) {
                placeDirectCall(contact.number)
            }
        }
    }

    private fun registerSystemReceivers() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            systemEventsReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(systemEventsReceiver)
        } catch (_: Exception) {
        }
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing Home always snaps back to First Page Lock Screen (unless a call is active)
        if (CallManager.getCurrentCall() == null) {
            dismissConfirmSheet(animate = false)
            showLockScreen(animate = false)
        }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveFullscreen()
        updateSetupBannerVisibility()
        updateLiveClock()
        readCurrentBatteryNow()
        handler.removeCallbacks(clockTickRunnable)
        handler.post(clockTickRunnable)

        if (CallManager.getCurrentCall() != null) {
            startActivity(Intent(this, CallActivity::class.java))
            return
        }

        if (layoutContactsScreen.visibility == View.VISIBLE) {
            loadContacts()
            resetAutoLockTimer()
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(clockTickRunnable)
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(autoLockRunnable)
        // Always reset to First Page Lock Screen whenever screen turns off or activity leaves foreground
        if (CallManager.getCurrentCall() == null) {
            dismissConfirmSheet(animate = false)
            showLockScreen(animate = false)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveFullscreen()
    }

    private fun updateAdminDots(count: Int) {
        if (count <= 0) {
            layoutAdminDots.visibility = View.INVISIBLE
            adminDots.forEach { it.setBackgroundResource(R.drawable.dot_admin_off) }
        } else {
            layoutAdminDots.visibility = View.VISIBLE
            adminDots.forEachIndexed { idx, view ->
                view.setBackgroundResource(
                    if (idx < count) R.drawable.dot_admin_on else R.drawable.dot_admin_off
                )
            }
        }
    }

    private fun updateLiveClock() {
        val now = Date()
        val is24h = DateFormat.is24HourFormat(this)
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val style = prefs.getInt(KEY_CLOCK_STYLE, CLOCK_FLUX)
        val redOne = prefs.getBoolean(KEY_RED_ONE, true)

        val timeText = when (style) {
            CLOCK_STACKED -> {
                val pattern = if (is24h) "HH
mm" else "hh
mm"
                SimpleDateFormat(pattern, Locale.getDefault()).format(now)
            }
            else -> {
                val pattern = if (is24h) "HH:mm" else "h:mm"
                SimpleDateFormat(pattern, Locale.getDefault()).format(now)
            }
        }

        when (style) {
            CLOCK_FLUX -> {
                tvFluxClock.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                tvFluxClock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 94f)
            }
            CLOCK_STACKED -> {
                tvFluxClock.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                tvFluxClock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 84f)
            }
            CLOCK_IOS -> {
                tvFluxClock.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                tvFluxClock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 86f)
            }
        }

        if (redOne && timeText.contains('1')) {
            val spannable = SpannableString(timeText)
            val redColor = ContextCompat.getColor(this, R.color.flux_red_one)
            for (i in timeText.indices) {
                if (timeText[i] == '1') {
                    spannable.setSpan(
                        ForegroundColorSpan(redColor),
                        i,
                        i + 1,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }
            tvFluxClock.text = spannable
        } else {
            tvFluxClock.text = timeText
        }

        val dateStr = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)
        tvFluxDate.text = dateStr
    }

    private fun readCurrentBatteryNow() {
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (batteryIntent != null) {
            handleBatteryIntent(batteryIntent)
        }
    }

    private fun handleBatteryIntent(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 100
        nativeBatteryView.updateBattery(pct, charging)
    }

    private fun showLockScreen(animate: Boolean) {
        handler.removeCallbacks(autoLockRunnable)
        slideToUnlock.resetSlider()
        if (!animate) {
            layoutContactsScreen.visibility = View.GONE
            layoutLockScreen.visibility = View.VISIBLE
            layoutLockScreen.alpha = 1f
            layoutLockScreen.scaleX = 1f
            layoutLockScreen.scaleY = 1f
            return
        }
        layoutLockScreen.visibility = View.VISIBLE
        layoutLockScreen.alpha = 0f
        layoutLockScreen.scaleX = 1.04f
        layoutLockScreen.scaleY = 1.04f
        layoutLockScreen.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(240L)
            .setInterpolator(DecelerateInterpolator())
            .start()
        layoutContactsScreen.visibility = View.GONE
    }

    private fun showContactsScreen() {
        loadContacts()
        applyCallModeUI()
        layoutContactsScreen.visibility = View.VISIBLE
        layoutContactsScreen.alpha = 0f
        layoutContactsScreen.translationY = 24f
        layoutContactsScreen.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(240L)
            .setInterpolator(DecelerateInterpolator())
            .start()
        layoutLockScreen.visibility = View.GONE
        resetAutoLockTimer()
    }

    private fun showConfirmSheet(contact: SimpleContact) {
        pendingConfirmContact = contact
        tvConfirmName.text = contact.name
        tvConfirmNumber.text = contact.number
        tvConfirmInitials.text = contact.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"

        if (!contact.photoUri.isNullOrBlank()) {
            try {
                ivConfirmPhoto.setImageURI(Uri.parse(contact.photoUri))
                ivConfirmPhoto.visibility = View.VISIBLE
                tvConfirmInitials.visibility = View.GONE
            } catch (_: Exception) {
                ivConfirmPhoto.visibility = View.GONE
                tvConfirmInitials.visibility = View.VISIBLE
            }
        } else {
            ivConfirmPhoto.visibility = View.GONE
            tvConfirmInitials.visibility = View.VISIBLE
        }

        layoutConfirmOverlay.visibility = View.VISIBLE
        layoutConfirmOverlay.alpha = 0f
        confirmSheetCard.translationY = 240f
        layoutConfirmOverlay.animate().alpha(1f).setDuration(180L).start()
        confirmSheetCard.animate()
            .translationY(0f)
            .setDuration(240L)
            .setInterpolator(DecelerateInterpolator())
            .start()
        resetAutoLockTimer()
    }

    private fun dismissConfirmSheet(animate: Boolean) {
        pendingConfirmContact = null
        if (layoutConfirmOverlay.visibility != View.VISIBLE) return
        if (!animate) {
            layoutConfirmOverlay.visibility = View.GONE
            return
        }
        layoutConfirmOverlay.animate()
            .alpha(0f)
            .setDuration(160L)
            .withEndAction { layoutConfirmOverlay.visibility = View.GONE }
            .start()
    }

    private fun resetAutoLockTimer() {
        handler.removeCallbacks(autoLockRunnable)
        handler.postDelayed(autoLockRunnable, AUTO_LOCK_DELAY_MS)
    }

    private fun getCallMode(): Int {
        return getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CALL_MODE, ContactsAdapter.MODE_CONFIRM)
    }

    private fun applyCallModeUI() {
        val mode = getCallMode()
        contactsAdapter.setCallMode(mode)
        tvContactsSubtitle.text = when (mode) {
            ContactsAdapter.MODE_HOLD -> getString(R.string.contacts_subtitle_hold)
            ContactsAdapter.MODE_INSTANT -> getString(R.string.contacts_subtitle_instant)
            else -> getString(R.string.contacts_subtitle_confirm)
        }
    }

    private fun loadContacts() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            contactsAdapter.submitList(emptyList())
            tvEmptyContacts.visibility = View.VISIBLE
            return
        }

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val favoritesOnly = prefs.getBoolean(KEY_FAVORITES_ONLY, false)

        val contactsList = mutableListOf<SimpleContact>()
        val seenKeys = mutableSetOf<String>()

        val selection = if (favoritesOnly) {
            "${ContactsContract.CommonDataKinds.Phone.STARRED} = 1"
        } else {
            null
        }

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.PHOTO_URI
        )

        try {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0) ?: continue
                    val name = cursor.getString(1)?.trim() ?: continue
                    val rawNumber = cursor.getString(2)?.trim() ?: continue
                    val photoUri = cursor.getString(3)
                    val normalizedKey = "$name|${rawNumber.replace(Regex("[^0-9+]"), "")}"

                    if (seenKeys.add(normalizedKey)) {
                        contactsList.add(SimpleContact(id, name, rawNumber, photoUri))
                    }
                }
            }
        } catch (_: Exception) {
        }

        contactsAdapter.submitList(contactsList)
        tvEmptyContacts.visibility = if (contactsList.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun placeDirectCall(rawNumber: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastCallPlacedMs < CALL_DEBOUNCE_MS) return
        lastCallPlacedMs = now

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(this, "Call permission required. Tap clock 5x to open Setup.", Toast.LENGTH_LONG).show()
            return
        }

        val cleanNumber = rawNumber.trim()
        val uri = Uri.fromParts("tel", cleanNumber, null)

        try {
            val telecomManager = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            telecomManager.placeCall(uri, Bundle())
        } catch (_: SecurityException) {
            startActivity(Intent(Intent.ACTION_CALL, uri))
        } catch (_: Exception) {
            Toast.makeText(this, "Unable to place call", Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyWallpaper() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uriStr = prefs.getString(KEY_WALLPAPER_URI, null)
        if (!uriStr.isNullOrBlank()) {
            try {
                ivWallpaper.setImageURI(Uri.parse(uriStr))
                return
            } catch (_: Exception) {
            }
        }
        val themeRes = when (prefs.getInt(KEY_WALLPAPER_THEME, 0)) {
            1 -> R.drawable.bg_wallpaper_aurora
            2 -> R.drawable.bg_wallpaper_dusk
            3 -> R.drawable.bg_wallpaper_oled
            else -> R.drawable.bg_wallpaper_midnight
        }
        ivWallpaper.setImageResource(themeRes)
    }

    private fun isDefaultDialer(): Boolean {
        val telecomManager = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        return telecomManager.defaultDialerPackage == packageName
    }

    private fun hasCorePermissions(): Boolean {
        val required = listOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE
        )
        return required.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun updateSetupBannerVisibility() {
        val needsSetup = !hasCorePermissions() || !isDefaultDialer()
        btnSetupBanner.visibility = if (needsSetup) View.VISIBLE else View.GONE
    }

    private fun requestCorePermissions() {
        val perms = mutableListOf(
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun requestDefaultDialerRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager.isRoleAvailable(RoleManager.ROLE_DIALER) &&
                !roleManager.isRoleHeld(RoleManager.ROLE_DIALER)
            ) {
                roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER))
            } else {
                Toast.makeText(this, "Already set as Default Phone App!", Toast.LENGTH_SHORT).show()
            }
        } else {
            @Suppress("DEPRECATION")
            val intent = Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).apply {
                putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, packageName)
            }
            roleLauncher.launch(intent)
        }
    }

    private fun requestDefaultLauncherRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            if (roleManager.isRoleAvailable(RoleManager.ROLE_HOME) &&
                !roleManager.isRoleHeld(RoleManager.ROLE_HOME)
            ) {
                roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME))
                return
            }
        }
        try {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun openSecurityLockSettings() {
        try {
            startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun showAdminDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_admin, null)
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val tvStatus = view.findViewById<TextView>(R.id.tvSetupStatus)
        val btnPerms = view.findViewById<Button>(R.id.btnGrantPermissions)
        val btnDialer = view.findViewById<Button>(R.id.btnSetDefaultDialer)
        val btnLauncher = view.findViewById<Button>(R.id.btnSetDefaultLauncher)
        val btnScreenLock = view.findViewById<Button>(R.id.btnScreenLockSettings)
        val rgCallMode = view.findViewById<RadioGroup>(R.id.rgCallMode)
        val rbCallConfirm = view.findViewById<RadioButton>(R.id.rbCallConfirm)
        val rbCallHold = view.findViewById<RadioButton>(R.id.rbCallHold)
        val rbCallInstant = view.findViewById<RadioButton>(R.id.rbCallInstant)
        val rgClockStyle = view.findViewById<RadioGroup>(R.id.rgClockStyle)
        val rbClockFlux = view.findViewById<RadioButton>(R.id.rbClockFlux)
        val rbClockStacked = view.findViewById<RadioButton>(R.id.rbClockStacked)
        val rbClockIos = view.findViewById<RadioButton>(R.id.rbClockIos)
        val switchRedOne = view.findViewById<SwitchCompat>(R.id.switchRedOne)
        val switchFav = view.findViewById<SwitchCompat>(R.id.switchFavoritesOnly)
        val switchVol = view.findViewById<SwitchCompat>(R.id.switchForceMaxVolume)
        val btnCycleTheme = view.findViewById<Button>(R.id.btnCycleWallpaperTheme)
        val btnWallpaper = view.findViewById<Button>(R.id.btnPickWallpaper)
        val btnSettings = view.findViewById<Button>(R.id.btnOpenSystemSettings)

        val permsOk = if (hasCorePermissions()) "OK" else "Missing"
        val dialerOk = if (isDefaultDialer()) "OK" else "Not Set"
        tvStatus.text = "V2.5  |  Permissions: $permsOk  |  Default Phone: $dialerOk"

        when (getCallMode()) {
            ContactsAdapter.MODE_HOLD -> rbCallHold.isChecked = true
            ContactsAdapter.MODE_INSTANT -> rbCallInstant.isChecked = true
            else -> rbCallConfirm.isChecked = true
        }

        when (prefs.getInt(KEY_CLOCK_STYLE, CLOCK_FLUX)) {
            CLOCK_STACKED -> rbClockStacked.isChecked = true
            CLOCK_IOS -> rbClockIos.isChecked = true
            else -> rbClockFlux.isChecked = true
        }

        switchRedOne.isChecked = prefs.getBoolean(KEY_RED_ONE, true)
        switchFav.isChecked = prefs.getBoolean(KEY_FAVORITES_ONLY, false)
        switchVol.isChecked = prefs.getBoolean(KEY_FORCE_MAX_VOLUME, true)

        rgCallMode.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbCallHold -> ContactsAdapter.MODE_HOLD
                R.id.rbCallInstant -> ContactsAdapter.MODE_INSTANT
                else -> ContactsAdapter.MODE_CONFIRM
            }
            prefs.edit().putInt(KEY_CALL_MODE, mode).apply()
            applyCallModeUI()
        }

        rgClockStyle.setOnCheckedChangeListener { _, checkedId ->
            val style = when (checkedId) {
                R.id.rbClockStacked -> CLOCK_STACKED
                R.id.rbClockIos -> CLOCK_IOS
                else -> CLOCK_FLUX
            }
            prefs.edit().putInt(KEY_CLOCK_STYLE, style).apply()
            updateLiveClock()
        }

        switchRedOne.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(KEY_RED_ONE, isChecked).apply()
            updateLiveClock()
        }

        switchFav.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(KEY_FAVORITES_ONLY, isChecked).apply()
            loadContacts()
        }

        switchVol.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(KEY_FORCE_MAX_VOLUME, isChecked).apply()
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Admin Setup (V2.5)")
            .setView(view)
            .setNegativeButton("Close", null)
            .create()

        btnPerms.setOnClickListener {
            dialog.dismiss()
            requestCorePermissions()
        }

        btnDialer.setOnClickListener {
            dialog.dismiss()
            requestDefaultDialerRole()
        }

        btnLauncher.setOnClickListener {
            dialog.dismiss()
            requestDefaultLauncherRole()
        }

        btnScreenLock.setOnClickListener {
            dialog.dismiss()
            openSecurityLockSettings()
        }

        btnCycleTheme.setOnClickListener {
            val next = (prefs.getInt(KEY_WALLPAPER_THEME, 0) + 1) % 4
            prefs.edit()
                .remove(KEY_WALLPAPER_URI)
                .putInt(KEY_WALLPAPER_THEME, next)
                .apply()
            applyWallpaper()
            val names = arrayOf("Midnight Ocean", "Deep Aurora", "Warm Dusk", "Pure OLED")
            Toast.makeText(this, "Wallpaper: ${names[next]}", Toast.LENGTH_SHORT).show()
        }

        btnWallpaper.setOnClickListener {
            dialog.dismiss()
            wallpaperPickerLauncher.launch(arrayOf("image/*"))
        }

        btnSettings.setOnClickListener {
            dialog.dismiss()
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }

        dialog.show()
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
