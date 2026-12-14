package airq

/** Only the selected, system-resolved, already connected peer is eligible.
 * No scan, connect-by-name, pair, alternate target, implicit writes or reconnect.
 * A partial open must release its resources before returning null or throwing.
 */
fun interface ExistingLink {
    fun acquire(owner: Binding): Lease?
}

/** Bounded operations only. close releases our client without disconnecting Google Health.
 * The adapter MUST call authorised immediately before each pulse, including after any wait.
 * On a false response, cancel all further pulses and perform only safe, same-peer cleanup.
 * No command retry after an ambiguous result. Never mutate a different device for recovery.
 */
interface Lease : AutoCloseable {
    val peer: Binding
    fun signal(pattern: Pattern, authorised: () -> Boolean): Receipt
    override fun close()
}

enum class Receipt {
    SUBMITTED, VERIFIED_AND_RESTORED, CANCELLED_AND_SAFE, UNKNOWN
}

/** Production requires a durable local journal. Each setter must commit before returning.
 * A storage error must disable dispatch until resolved. No automatic clear on boot.
 */
interface Journal {
    var blocked: Boolean
}
