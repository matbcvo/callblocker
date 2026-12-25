package ee.prica.callblocker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallDecisionTest {

    private val contactNumber = "+37255512345"
    private val strangerNumber = "+37255599999"

    private fun isAllowed(
        number: String?,
        isBlockingActive: Boolean = true,
        blockEveryIncomingCall: Boolean = false,
        canReadContacts: Boolean = true,
    ) = shouldAllowIncomingCall(
        isBlockingActive = isBlockingActive,
        blockEveryIncomingCall = blockEveryIncomingCall,
        canReadContacts = canReadContacts,
        number = number,
        isInContacts = {
            check(canReadContacts) { "Contacts were read without permission" }
            it == contactNumber
        },
    )

    @Test
    fun `contacts ring and strangers do not`() {
        assertTrue(isAllowed(contactNumber))
        assertFalse(isAllowed(strangerNumber))
    }

    @Test
    fun `withheld numbers are blocked`() {
        assertFalse(isAllowed(null))
        assertFalse(isAllowed(""))
        assertFalse(isAllowed(" "))
    }

    @Test
    fun `everyone rings while blocking is off or paused`() {
        for (number in listOf(contactNumber, strangerNumber, null)) {
            assertTrue(isAllowed(number, isBlockingActive = false))
            assertTrue(
                isAllowed(number, isBlockingActive = false, blockEveryIncomingCall = true)
            )
        }
    }

    @Test
    fun `everyone rings when contacts cannot be read`() {
        for (number in listOf(contactNumber, strangerNumber, null)) {
            assertTrue(isAllowed(number, canReadContacts = false))
        }
    }

    @Test
    fun `nobody rings when every call is blocked`() {
        for (number in listOf(contactNumber, strangerNumber, null)) {
            assertFalse(isAllowed(number, blockEveryIncomingCall = true))
            assertFalse(
                isAllowed(number, blockEveryIncomingCall = true, canReadContacts = false)
            )
        }
    }
}
