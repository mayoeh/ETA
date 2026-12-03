package edu.virginia.cs4720.eta.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * One plan or route shared with chosen friends, at shares/{ownerUid}_{type}_{itemId}.
 *
 * It holds a copy of the item, so friends read only this doc and never your private plans.
 * The rules let you read a share only if you own it or your uid is in toUids.
 */
data class Share(
    val id: String,
    val ownerUid: String,
    val ownerName: String,
    val type: String,             // plan | route
    val itemId: String,
    val toUids: List<String>,
    val data: Map<String, Any?>,
    val updatedAtMs: Long,
) {
    val plan: Plan? get() = if (type == PLAN) Plan.from(itemId, data) else null
    val route: SavedRoute? get() = if (type == ROUTE) SavedRoute.from(itemId, data) else null

    companion object {
        const val PLAN = "plan"
        const val ROUTE = "route"
    }
}

object ShareRepository {
    private val col get() = FirebaseFirestore.getInstance().collection("shares")

    private fun docId(ownerUid: String, type: String, itemId: String) = "${ownerUid}_${type}_$itemId"

    /**
     * Shares an item with exactly these friends (replacing the old list). An empty list un-shares it.
     * Called every time a plan is saved and when a route's "Share" list changes.
     */
    suspend fun sync(owner: UserProfile, type: String, itemId: String, data: Map<String, Any>, toUids: List<String>) {
        val doc = col.document(docId(owner.uid, type, itemId))
        if (toUids.isEmpty()) {
            doc.delete().await()
            return
        }
        doc.set(
            mapOf(
                "ownerUid" to owner.uid,
                "ownerName" to owner.displayName.ifBlank { owner.email },
                "type" to type,
                "itemId" to itemId,
                "toUids" to toUids.distinct(),
                "data" to data,
                "updatedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
    }

    suspend fun unshare(ownerUid: String, type: String, itemId: String) {
        col.document(docId(ownerUid, type, itemId)).delete().await()
    }

    /** Who one of my items is shared with (empty if it isn't). */
    suspend fun sharedWith(ownerUid: String, type: String, itemId: String): List<String> {
        val snap = col.document(docId(ownerUid, type, itemId)).get().await()
        @Suppress("UNCHECKED_CAST")
        return (snap.get("toUids") as? List<String>).orEmpty()
    }

    /** Everything friends have shared with me, live: a new share appears as soon as it's saved. */
    fun observeSharedWithMe(myUid: String): Flow<List<Share>> = callbackFlow {
        val reg = col.whereArrayContains("toUids", myUid).addSnapshotListener { snap, err ->
            if (err != null) {
                close(err)
                return@addSnapshotListener
            }
            trySend(snap?.documents?.map { d ->
                @Suppress("UNCHECKED_CAST")
                Share(
                    id = d.id,
                    ownerUid = d.getString("ownerUid").orEmpty(),
                    ownerName = d.getString("ownerName").orEmpty(),
                    type = d.getString("type").orEmpty(),
                    itemId = d.getString("itemId").orEmpty(),
                    toUids = (d.get("toUids") as? List<String>).orEmpty(),
                    data = (d.get("data") as? Map<String, Any?>).orEmpty(),
                    updatedAtMs = (d.get("updatedAt") as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis(),
                )
            }?.sortedByDescending { it.updatedAtMs } ?: emptyList())
        }
        awaitClose { reg.remove() }
    }

    /** After unfriending: take them off everything I shared with them. */
    suspend fun removeFriendFromMine(myUid: String, friendUid: String) {
        val mine = col.whereEqualTo("ownerUid", myUid).whereArrayContains("toUids", friendUid).get().await()
        mine.documents.forEach { d ->
            @Suppress("UNCHECKED_CAST")
            val left = (d.get("toUids") as? List<String>).orEmpty() - friendUid
            if (left.isEmpty()) d.reference.delete().await()
            else d.reference.update("toUids", FieldValue.arrayRemove(friendUid)).await()
        }
    }
}
