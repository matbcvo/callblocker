package ee.prica.callblocker

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.text.format.DateUtils
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * The list of recently blocked calls, on its own screen so the main screen stays a
 * settings screen. Each row offers to call the number back, send it a
 * message, or save it as a contact so that it can ring next time.
 */
class BlockedCallsActivity : Activity() {

    private lateinit var preferences: Preferences
    private lateinit var listContainer: LinearLayout
    private lateinit var emptyView: View

    /** Drives whether the clear action is offered; there is nothing to clear when empty. */
    private var hasBlockedCalls = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_blocked_calls)
        findViewById<View>(R.id.root).padForSystemBars()
        actionBar?.setDisplayHomeAsUpEnabled(true)

        preferences = Preferences(this)
        listContainer = findViewById(R.id.history_container)
        emptyView = findViewById(R.id.history_empty)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.blocked_calls, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_clear_history)?.isVisible = hasBlockedCalls
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> {
                finish()
                return true
            }
            R.id.action_clear_history -> {
                confirmClearHistory()
                return true
            }
        }
        return super.onOptionsItemSelected(item)
    }

    /** Clearing cannot be undone, so it asks first. */
    private fun confirmClearHistory() {
        AlertDialog.Builder(this)
            .setMessage(R.string.clear_history_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.action_clear_history) { _, _ ->
                preferences.clearBlockedCallHistory()
                render()
            }
            .show()
    }

    private fun render() {
        val blockedCalls = preferences.blockedCallHistory()
        listContainer.removeAllViews()

        hasBlockedCalls = blockedCalls.isNotEmpty()
        emptyView.visibility = if (hasBlockedCalls) View.GONE else View.VISIBLE
        invalidateOptionsMenu()

        for ((day, callsThatDay) in blockedCalls.groupBy { dayLabel(it.timeMillis) }) {
            val headingView = layoutInflater
                .inflate(R.layout.item_day_heading, listContainer, false) as TextView
            headingView.text = day
            listContainer.addView(headingView)

            for ((index, blockedCall) in callsThatDay.withIndex()) {
                val rowView = createRow(blockedCall)
                rowView.setBackgroundResource(rowBackground(index, callsThatDay.size))
                listContainer.addView(rowView)
            }
        }
    }

    /** "Today", "Yesterday" and so on, already translated by the platform. */
    private fun dayLabel(timeMillis: Long): String =
        DateUtils.getRelativeTimeSpanString(
            timeMillis,
            System.currentTimeMillis(),
            DateUtils.DAY_IN_MILLIS,
        ).toString()

    /** Rounds only the outer corners of a day's rows, so they read as one group. */
    private fun rowBackground(index: Int, rowCount: Int): Int = when {
        rowCount == 1 -> R.drawable.row_single
        index == 0 -> R.drawable.row_top
        index == rowCount - 1 -> R.drawable.row_bottom
        else -> R.drawable.row_middle
    }

    private fun createRow(blockedCall: BlockedCall): View {
        val rowView = layoutInflater.inflate(R.layout.item_blocked_call, listContainer, false)
        val hasNumber = blockedCall.number.isNotBlank()
        rowView.findViewById<TextView>(R.id.blocked_number).text = describeCaller(blockedCall)
        rowView.findViewById<TextView>(R.id.blocked_time).text =
            DateUtils.formatDateTime(this, blockedCall.timeMillis, DateUtils.FORMAT_SHOW_TIME)

        val callButton = rowView.findViewById<ImageButton>(R.id.button_call_back)
        val messageButton = rowView.findViewById<ImageButton>(R.id.button_send_message)

        val addContactButton = rowView.findViewById<ImageButton>(R.id.button_add_to_contacts)

        // Nothing to dial, text or save when the caller withheld their number.
        callButton.visibility = if (hasNumber) View.VISIBLE else View.GONE
        messageButton.visibility = if (hasNumber) View.VISIBLE else View.GONE
        addContactButton.visibility = if (hasNumber) View.VISIBLE else View.GONE

        if (hasNumber) {
            // ACTION_DIAL opens the dialer with the number filled in rather than placing
            // the call, which keeps this free of the CALL_PHONE permission.
            callButton.setOnClickListener {
                startExternally(Intent(Intent.ACTION_DIAL, phoneUri("tel", blockedCall.number)))
            }
            messageButton.setOnClickListener {
                startExternally(
                    Intent(Intent.ACTION_SENDTO, phoneUri("smsto", blockedCall.number))
                )
            }
            // The contacts app asks whether to create a contact or extend an existing one,
            // and does the saving, so this needs no permission to write contacts.
            addContactButton.setOnClickListener {
                startExternally(
                    Intent(Intent.ACTION_INSERT_OR_EDIT)
                        .setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
                        .putExtra(ContactsContract.Intents.Insert.PHONE, blockedCall.number)
                )
            }
            // Long press to copy, as dialers and messaging apps do.
            rowView.setOnLongClickListener {
                copyNumber(blockedCall.number)
                true
            }
        }
        return rowView
    }

    private fun copyNumber(number: String) {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), number))
        // From Android 13 the system shows its own confirmation when something is
        // copied, so a toast here would say it twice.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, R.string.number_copied, Toast.LENGTH_SHORT).show()
        }
    }

    private fun phoneUri(scheme: String, number: String): Uri =
        Uri.fromParts(scheme, number, null)

    private fun startExternally(intent: Intent) {
        try {
            startActivity(intent)
        } catch (error: ActivityNotFoundException) {
            // A device with no dialer or messaging app is unusual, but an unhandled
            // intent would take the activity down.
            Toast.makeText(this, R.string.no_app_available, Toast.LENGTH_LONG).show()
        }
    }
}
