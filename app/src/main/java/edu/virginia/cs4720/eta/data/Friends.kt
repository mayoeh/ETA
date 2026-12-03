package edu.virginia.cs4720.eta.data

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/** Someone else's public profile (users/{uid}). */
data class UserProfile(val uid: String, val displayName: String, val email: String)

/** A friend request at friendRequests/{fromUid_toUid}. */
data class FriendRequest(
    val id: String,
    val fromUid: String,
    val toUid: String,
    val fromName: String,
    val toName: String,
    val status: String,   // pending | accepted | declined
)

/** One accepted friendship, stored on both sides at users/{uid}/friends/{friendUid}. */
data class Friend(val uid: String, val displayName: String, val email: String)

/**
 * Friends are the app's "other users' data":
 * find people by exact email, send and answer requests, and see what friends share (Shares.kt).
 * Firestore rules (firestore.rules) enforce who can read and write each of these.
 */
object FriendRepository {
    private val db get() = FirebaseFirestore.getInstance()
    private val requests get() = db.collection("friendRequests")
    private fun friends(uid: String) = db.collection("users").document(uid).collection("friends")

    /** My own profile (creates nothing). */
    suspend fun myProfile(uid: String): UserProfile? {
        val snap = db.collection("users").document(uid).get().await()
        val m = snap.data ?: return null
        return UserProfile(uid, m["displayName"] as? String ?: "", m["email"] as? String ?: "")
    }

    /**
     * Finds one person by their exact email. No partial matches or name search, so nobody can
     * browse other users' emails; the rules also only allow lookups of at most one profile.
     */
    suspend fun findByEmail(email: String, myUid: String): UserProfile? {
        val q = email.trim().lowercase()
        if (!q.contains('@')) return null
        val doc = db.collection("users").whereEqualTo("emailLower", q).limit(1).get().await()
            .documents.firstOrNull() ?: return null
        if (doc.id == myUid) return null
        return UserProfile(doc.id, doc.getString("displayName").orEmpty(), doc.getString("email").orEmpty())
    }

    fun observeIncoming(myUid: String): Flow<List<FriendRequest>> =
        observeRequests("toUid", myUid)

    fun observeOutgoing(myUid: String): Flow<List<FriendRequest>> =
        observeRequests("fromUid", myUid)

    private fun observeRequests(field: String, myUid: String): Flow<List<FriendRequest>> = callbackFlow {
        val reg = requests.whereEqualTo(field, myUid).whereEqualTo("status", "pending")
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    close(err)
                    return@addSnapshotListener
                }
                trySend(snap?.documents?.map {
                    FriendRequest(
                        id = it.id,
                        fromUid = it.getString("fromUid").orEmpty(),
                        toUid = it.getString("toUid").orEmpty(),
                        fromName = it.getString("fromName").orEmpty(),
                        toName = it.getString("toName").orEmpty(),
                        status = it.getString("status").orEmpty(),
                    )
                } ?: emptyList())
            }
        awaitClose { reg.remove() }
    }

    fun observeFriends(myUid: String): Flow<List<Friend>> = callbackFlow {
        val reg = friends(myUid).addSnapshotListener { snap, err ->
            if (err != null) {
                close(err)
                return@addSnapshotListener
            }
            trySend(snap?.documents?.map {
                Friend(it.id, it.getString("displayName").orEmpty(), it.getString("email").orEmpty())
            }?.sortedBy { it.displayName.lowercase() } ?: emptyList())
        }
        awaitClose { reg.remove() }
    }

    /** Sends a request; an old declined one from me to them is cleared first so I can ask again. */
    suspend fun sendRequest(me: UserProfile, to: UserProfile) {
        val doc = requests.document("${me.uid}_${to.uid}")
        runCatching { doc.delete().await() }   // no-op if it doesn't exist
        doc.set(
            mapOf(
                "fromUid" to me.uid,
                "toUid" to to.uid,
                "fromName" to me.displayName.ifBlank { me.email },
                "toName" to to.displayName.ifBlank { to.email },
                "status" to "pending",
                "createdAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
    }

    /**
     * Accepting is one batched write: mark the request accepted and add each person to the other's
     * friends list. The rules only allow the friends docs because the same batch accepts the request.
     */
    suspend fun accept(req: FriendRequest, me: UserProfile, sender: UserProfile) {
        val batch = db.batch()
        batch.update(requests.document(req.id), "status", "accepted")
        batch.set(
            friends(me.uid).document(sender.uid),
            mapOf("displayName" to sender.displayName, "email" to sender.email, "since" to FieldValue.serverTimestamp()),
        )
        batch.set(
            friends(sender.uid).document(me.uid),
            mapOf("displayName" to me.displayName, "email" to me.email, "since" to FieldValue.serverTimestamp()),
        )
        batch.commit().await()
    }

    suspend fun decline(req: FriendRequest) {
        requests.document(req.id).update("status", "declined").await()
    }

    suspend fun cancel(req: FriendRequest) {
        requests.document(req.id).delete().await()
    }

    /** Removes the friendship on both sides, and the old request so either person can ask again. */
    suspend fun unfriend(myUid: String, friendUid: String) {
        val batch = db.batch()
        batch.delete(friends(myUid).document(friendUid))
        batch.delete(friends(friendUid).document(myUid))
        batch.commit().await()
        runCatching { requests.document("${myUid}_$friendUid").delete().await() }
        runCatching { requests.document("${friendUid}_$myUid").delete().await() }
        runCatching { ShareRepository.removeFriendFromMine(myUid, friendUid) }
    }

    suspend fun profile(uid: String): UserProfile? = myProfile(uid)
}
