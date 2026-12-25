package ee.prica.callblocker

/**
 * Decides whether an incoming call may ring. Free of Android types so that it can be
 * unit tested: a mistake here means missed calls.
 *
 * @param number the caller's number, or null when it was withheld.
 * @param isInContacts only called when the answer depends on it.
 */
internal fun shouldAllowIncomingCall(
    isBlockingActive: Boolean,
    blockEveryIncomingCall: Boolean,
    canReadContacts: Boolean,
    number: String?,
    isInContacts: (String) -> Boolean,
): Boolean = when {
    !isBlockingActive -> true
    // Checked before the contacts permission, so strangers stay blocked without it.
    // Saved contacts do not: unless the app may read contacts, Android lets their calls
    // ring without consulting this app at all.
    blockEveryIncomingCall -> false
    // Failing open: there is no telling who is calling.
    !canReadContacts -> true
    // A withheld or payphone call has no number to match, so it can never be a contact.
    number.isNullOrBlank() -> false
    else -> isInContacts(number)
}
