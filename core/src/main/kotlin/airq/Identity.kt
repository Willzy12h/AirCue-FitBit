package airq

/** Process-local handles assigned by a trusted adapter after explicit selection.
 * Never derive a handle from an advertised name, proximity or a claimed address.
 * Reference identity intentionally prevents handles surviving process recreation.
 */
class PeerHandle {
    override fun toString() = "PeerHandle(redacted)"
}

class SelectedPeer(val binding: Binding, val handle: PeerHandle)

/** No ambiguous fallback to a previously observed or remotely constructed device.
 * Supply only facts for the previously selected peer. No collection of nearby peers.
 */
class Evidence(
    val currentSelection: Binding?,
    val associationPeer: PeerHandle?,
    val bondedPeer: PeerHandle?,
    val connectedPeer: PeerHandle?,
    val encryptedPeer: PeerHandle?,
    val continuityKnown: Boolean,
    val channel: Availability = Availability.UNKNOWN
)

/** Translate independently sampled facts into a deny-by-default link.
 * The Android adapter owns identity resolution. This logic cannot authenticate hardware.
 */
fun resolveLink(selected: SelectedPeer?, evidence: Evidence?): Link {
    if (selected == null || evidence == null || !evidence.continuityKnown ||
        evidence.currentSelection != selected.binding ||
        evidence.associationPeer !== selected.handle ||
        evidence.bondedPeer !== selected.handle) return Link()
    val present = Link(selected.binding, associated = true, leBonded = true)
    if (evidence.connectedPeer == null) return present
    if (evidence.connectedPeer !== selected.handle || evidence.encryptedPeer !== selected.handle)
        return Link()
    return present.copy(connected = true, encrypted = true, channel = evidence.channel)
}
