package ee.prica.callblocker

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.StatusBarManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateUtils
import android.text.style.TextAppearanceSpan
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.time.ZoneId

/**
 * Shows whether blocking is actually live, lets the user fix whatever is missing, and
 * exposes the options. The list of blocked calls lives in [BlockedCallsActivity] so this
 * stays a settings screen.
 */
class MainActivity : Activity() {

    private lateinit var preferences: Preferences

    private lateinit var statusCard: View
    private lateinit var statusIcon: ImageView
    private lateinit var statusTitleText: TextView
    private lateinit var statusDetailText: TextView
    private lateinit var screeningRoleButton: Button
    private lateinit var contactsPermissionButton: Button
    private lateinit var pauseButton: Button
    private lateinit var latestBlockedCallText: TextView
    private lateinit var blockingEnabledSwitch: Switch
    private lateinit var blockEveryCallSwitch: Switch
    private lateinit var silenceInsteadOfRejectSwitch: Switch
    private lateinit var keepInCallLogSwitch: Switch
    private lateinit var notifyWhenBlockedSwitch: Switch

    /** Set while switches are updated from code, so only real taps change preferences. */
    private var isRendering = false

    /**
     * Whether Android would have explained the contacts request before it was last made.
     * If neither that nor the denial leaves an explanation due, no dialog was shown.
     */
    private var couldExplainContactsRequest = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<View>(R.id.root).padForSystemBars()
        preferences = Preferences(this)

        statusCard = findViewById(R.id.status_card)
        statusIcon = findViewById(R.id.status_icon)
        statusTitleText = findViewById(R.id.status_title)
        statusDetailText = findViewById(R.id.status_detail)
        screeningRoleButton = findViewById(R.id.button_screening_role)
        contactsPermissionButton = findViewById(R.id.button_contacts_permission)
        pauseButton = findViewById(R.id.button_pause)
        latestBlockedCallText = findViewById(R.id.latest_blocked_call)
        blockingEnabledSwitch = findViewById(R.id.switch_blocking_enabled)
        blockEveryCallSwitch = findViewById(R.id.switch_block_every_call)
        silenceInsteadOfRejectSwitch = findViewById(R.id.switch_silence_instead_of_reject)
        keepInCallLogSwitch = findViewById(R.id.switch_keep_in_call_log)
        notifyWhenBlockedSwitch = findViewById(R.id.switch_notify_when_blocked)

        screeningRoleButton.setOnClickListener { requestCallScreeningRole() }
        contactsPermissionButton.setOnClickListener { requestContactsPermission() }
        pauseButton.setOnClickListener {
            if (preferences.isBlockingActive) {
                choosePauseLength()
            } else {
                preferences.switchBlocking(true)
                render()
            }
        }
        findViewById<View>(R.id.row_blocked_calls).setOnClickListener {
            startActivity(Intent(this, BlockedCallsActivity::class.java))
        }

        findViewById<TextView>(R.id.version_text).text =
            getString(R.string.about_version, applicationVersionName())
        findViewById<Button>(R.id.button_view_source).setOnClickListener {
            openLink(getString(R.string.url_source))
        }

        blockEveryCallSwitch.appendSummary(R.string.option_block_contacts_hint)
        silenceInsteadOfRejectSwitch.appendSummary(R.string.option_silence_hint)

        blockingEnabledSwitch.onUserChange { preferences.switchBlocking(it) }
        blockEveryCallSwitch.onUserChange { preferences.blockEveryIncomingCall = it }
        silenceInsteadOfRejectSwitch.onUserChange { preferences.silenceInsteadOfReject = it }
        keepInCallLogSwitch.onUserChange { preferences.keepBlockedCallsInCallLog = it }
        notifyWhenBlockedSwitch.onUserChange { isChecked ->
            preferences.notifyWhenCallBlocked = isChecked
            if (isChecked) requestNotificationPermission()
        }
    }

    private fun Switch.onUserChange(storePreference: (Boolean) -> Unit) =
        setOnCheckedChangeListener { _, isChecked ->
            if (!isRendering) {
                storePreference(isChecked)
                render()
            }
        }

    /** Puts a smaller second line under the title, inside the switch's own touch target. */
    private fun Switch.appendSummary(summaryRes: Int) {
        text = SpannableStringBuilder(text)
            .append("\n")
            .append(
                getString(summaryRes),
                TextAppearanceSpan(this@MainActivity, R.style.RowSummary),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        // Before Android 13 only the user can add a tile, by editing Quick Settings.
        menu.findItem(R.id.action_add_tile).isVisible =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_add_tile) {
            requestQuickSettingsTile()
            return true
        }
        if (item.itemId == R.id.action_privacy_policy) {
            openLink(getString(R.string.url_privacy))
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    /**
     * Quick Settings opens over the app without pausing it, so a tap on the tile would
     * otherwise leave an outdated status on screen.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) render()
    }

    override fun onPause() {
        statusCard.removeCallbacks(renderWhenPauseEnds)
        super.onPause()
    }

    // --- pausing -----------------------------------------------------------------

    private fun choosePauseLength() {
        val nowMillis = System.currentTimeMillis()
        val tomorrowMorning = tomorrowMorningMillis(nowMillis, ZoneId.systemDefault())
        val choices = arrayOf(
            getString(R.string.pause_one_hour),
            getString(
                R.string.pause_until_tomorrow,
                DateUtils.formatDateTime(this, tomorrowMorning, DateUtils.FORMAT_SHOW_TIME),
            ),
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.pause_title)
            .setItems(choices) { _, index ->
                preferences.pausedUntilMillis =
                    if (index == 0) {
                        System.currentTimeMillis() + ONE_HOUR_MILLIS
                    } else {
                        tomorrowMorning
                    }
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // --- setup -------------------------------------------------------------------

    private fun requestCallScreeningRole() {
        val roleManager = getSystemService(RoleManager::class.java)
        if (roleManager == null || !roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
            Toast.makeText(this, R.string.role_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        startActivityForResult(
            roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING),
            REQUEST_CODE_CALL_SCREENING_ROLE,
        )
    }

    private fun requestContactsPermission() {
        couldExplainContactsRequest =
            shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)
        requestPermissions(
            arrayOf(Manifest.permission.READ_CONTACTS),
            REQUEST_CODE_READ_CONTACTS,
        )
    }

    /**
     * Notifications are on by default but need permission. Asking once blocking works,
     * rather than on first launch, means the user knows what the notifications are for.
     */
    private fun requestNotificationsOnceSetUp() {
        val isSetUp = CallBlockerService.isCallScreeningRoleHeld(this) &&
            isPermissionGranted(Manifest.permission.READ_CONTACTS)
        if (isSetUp && preferences.notifyWhenCallBlocked) requestNotificationPermission()
    }

    private fun openApplicationSettings() =
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            )
        )

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !canPostNotifications()
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_CODE_POST_NOTIFICATIONS,
            )
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CODE_CALL_SCREENING_ROLE) return
        if (resultCode == RESULT_OK) {
            requestNotificationsOnceSetUp()
        } else {
            Toast.makeText(this, R.string.role_denied, Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val isGranted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            REQUEST_CODE_READ_CONTACTS -> if (isGranted) {
                requestNotificationsOnceSetUp()
            } else {
                Toast.makeText(this, missingContactsDetail(), Toast.LENGTH_LONG).show()
                // After repeated denials Android stops showing the dialog, which would
                // leave the button doing nothing. Settings is the only way left.
                if (!couldExplainContactsRequest &&
                    !shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)
                ) {
                    openApplicationSettings()
                }
            }
            REQUEST_CODE_POST_NOTIFICATIONS -> if (!isGranted) {
                Toast.makeText(this, R.string.notifications_denied, Toast.LENGTH_LONG).show()
            }
        }
        render()
    }

    private fun isPermissionGranted(permission: String) =
        checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Before Android 13 notifications need no permission. */
    private fun canPostNotifications() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            isPermissionGranted(Manifest.permission.POST_NOTIFICATIONS)

    // --- quick settings ----------------------------------------------------------

    private fun requestQuickSettingsTile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        getSystemService(StatusBarManager::class.java)?.requestAddTileService(
            ComponentName(this, BlockingTileService::class.java),
            getString(R.string.app_name),
            Icon.createWithResource(this, R.drawable.ic_blocked),
            mainExecutor,
        ) { result ->
            // Android shows nothing in this case, so the tap would seem to do nothing.
            if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                Toast.makeText(this, R.string.tile_already_added, Toast.LENGTH_LONG).show()
            }
        }
    }

    // --- about -------------------------------------------------------------------

    private fun applicationVersionName(): String {
        val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(0),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        return packageInfo.versionName.orEmpty()
    }

    private fun openLink(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (error: ActivityNotFoundException) {
            // A device with no browser is unusual but not impossible; better a toast
            // than a crash from an unhandled intent.
            Toast.makeText(this, R.string.no_browser, Toast.LENGTH_LONG).show()
        }
    }

    // --- rendering ---------------------------------------------------------------

    private val renderWhenPauseEnds = Runnable { render() }

    private fun render() {
        renderStatus()
        renderLatestBlockedCall()
        renderOptions()
    }

    private fun renderStatus() {
        val hasCallScreeningRole = CallBlockerService.isCallScreeningRoleHeld(this)
        val hasContactsPermission = isPermissionGranted(Manifest.permission.READ_CONTACTS)

        screeningRoleButton.visibility = if (hasCallScreeningRole) View.GONE else View.VISIBLE
        contactsPermissionButton.visibility =
            if (hasContactsPermission) View.GONE else View.VISIBLE

        val isSilencing = preferences.silenceInsteadOfReject
        when {
            !hasCallScreeningRole -> showStatus(
                R.string.status_inactive,
                R.string.status_inactive_detail,
                R.drawable.ic_attention,
                R.color.attention_container,
                R.color.on_attention_container,
            )
            !preferences.isBlockingActive -> showStatus(
                R.string.status_paused,
                R.string.status_paused_detail,
                R.drawable.ic_paused,
                R.color.surface_variant,
                R.color.on_surface,
            )
            // Needed even when everything is blocked: without it Android lets calls from
            // saved contacts ring without asking this app.
            !hasContactsPermission -> showStatus(
                R.string.status_no_contacts,
                missingContactsDetail(),
                R.drawable.ic_attention,
                R.color.attention_container,
                R.color.on_attention_container,
            )
            preferences.blockEveryIncomingCall -> showStatus(
                R.string.status_blocking_everything,
                if (isSilencing) {
                    R.string.status_blocking_everything_silenced_detail
                } else {
                    R.string.status_blocking_everything_detail
                },
                R.drawable.ic_blocked,
                R.color.primary_container,
                R.color.on_primary_container,
            )
            else -> showStatus(
                R.string.status_active,
                if (isSilencing) {
                    R.string.status_active_silenced_detail
                } else {
                    R.string.status_active_detail
                },
                R.drawable.ic_shield,
                R.color.primary_container,
                R.color.on_primary_container,
            )
        }

        renderPause(canPause = hasCallScreeningRole && hasContactsPermission)
    }

    private fun renderPause(canPause: Boolean) {
        val isBlockingActive = preferences.isBlockingActive
        pauseButton.visibility = if (canPause) View.VISIBLE else View.GONE
        pauseButton.setText(if (isBlockingActive) R.string.action_pause else R.string.action_resume)

        statusCard.removeCallbacks(renderWhenPauseEnds)
        val pausedUntilMillis = preferences.pausedUntilMillis
        val remainingMillis = pausedUntilMillis - System.currentTimeMillis()
        if (!preferences.blockingEnabled || remainingMillis <= 0) return

        // Only while the screen is open; the pause itself ends without any help.
        statusCard.postDelayed(renderWhenPauseEnds, remainingMillis)
        if (CallBlockerService.isCallScreeningRoleHeld(this)) {
            statusDetailText.text =
                getString(R.string.status_paused_until_detail, describePauseEnd(pausedUntilMillis))
        }
    }

    private fun missingContactsDetail(): Int =
        if (preferences.blockEveryIncomingCall) {
            R.string.status_no_contacts_blocking_everything_detail
        } else {
            R.string.status_no_contacts_detail
        }

    private fun showStatus(
        titleRes: Int,
        detailRes: Int,
        iconRes: Int,
        containerColorRes: Int,
        contentColorRes: Int,
    ) {
        val containerColor = ColorStateList.valueOf(getColor(containerColorRes))
        val contentColor = ColorStateList.valueOf(getColor(contentColorRes))
        statusCard.backgroundTintList = containerColor
        statusIcon.setImageResource(iconRes)
        statusIcon.backgroundTintList = contentColor
        statusIcon.imageTintList = containerColor
        statusTitleText.setText(titleRes)
        statusTitleText.setTextColor(contentColor)
        statusDetailText.setText(detailRes)
        statusDetailText.setTextColor(contentColor)
        for (button in listOf(screeningRoleButton, contactsPermissionButton)) {
            button.backgroundTintList = contentColor
            button.setTextColor(containerColor)
        }
        // Quieter than the setup buttons: pausing is an offer, not something to fix.
        pauseButton.backgroundTintList = contentColor.withAlpha(PAUSE_BUTTON_ALPHA)
        pauseButton.setTextColor(contentColor)
    }

    private fun renderLatestBlockedCall() {
        val latestBlockedCall = preferences.blockedCallHistory().firstOrNull()
        latestBlockedCallText.text = if (latestBlockedCall == null) {
            getString(R.string.history_empty)
        } else {
            val relativeTime = DateUtils.getRelativeTimeSpanString(
                latestBlockedCall.timeMillis,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
            )
            "${describeCaller(latestBlockedCall)} · $relativeTime"
        }
    }

    private fun renderOptions() {
        isRendering = true
        blockingEnabledSwitch.isChecked = preferences.isBlockingActive
        blockEveryCallSwitch.isChecked = preferences.blockEveryIncomingCall
        silenceInsteadOfRejectSwitch.isChecked = preferences.silenceInsteadOfReject
        keepInCallLogSwitch.isChecked = preferences.keepBlockedCallsInCallLog
        // Shown as off while Android would drop the notifications anyway.
        notifyWhenBlockedSwitch.isChecked =
            preferences.notifyWhenCallBlocked && canPostNotifications()
        isRendering = false

        // Until Android routes calls to this app, none of these options do anything.
        // Leaving them usable would suggest the app is configured when it is not.
        val hasCallScreeningRole = CallBlockerService.isCallScreeningRoleHeld(this)

        // The call-log option only applies to rejected calls; a silenced call is handled
        // by the system dialer and always logged. Notifications are posted either way.
        val isRejectingCalls = !preferences.silenceInsteadOfReject

        blockingEnabledSwitch.isEnabled = hasCallScreeningRole
        blockEveryCallSwitch.isEnabled = hasCallScreeningRole
        silenceInsteadOfRejectSwitch.isEnabled = hasCallScreeningRole
        keepInCallLogSwitch.isEnabled = hasCallScreeningRole && isRejectingCalls
        notifyWhenBlockedSwitch.isEnabled = hasCallScreeningRole
    }

    private companion object {
        /** Out of 255. */
        const val PAUSE_BUTTON_ALPHA = 36
        const val REQUEST_CODE_CALL_SCREENING_ROLE = 1
        const val REQUEST_CODE_READ_CONTACTS = 2
        const val REQUEST_CODE_POST_NOTIFICATIONS = 3
    }
}
