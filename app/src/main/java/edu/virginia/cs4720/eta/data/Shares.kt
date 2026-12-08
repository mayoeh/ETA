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

/** What you've done with a plan a friend shared: nothing yet, added it, or declined it. */
enum class ShareResponse { Pending, Accepted, Declined }

/** A friend's shared plan as it shows on your calendar. */
data class SharedPlan(val share: Share, val plan: Plan) {
    /** Saved on the copy in your plans, so the calendar knows you already added it. */
    val importKey: String get() = acceptKey(share.id)

    companion object {
        fun acceptKey(shareId: String) = "share_$shareId"

        /**
         * Shared plans from current friends, with your response to each.
         * Accepted = you have a plan whose importKey points at it; Declined = you hid it (kept on this phone).
         */
        fun from(shares: List<Share>, friendIds: Set<String>, myPlans: List<Plan>, declined: Set<String>): List<Pair<SharedPlan, ShareResponse>> {
            val accepted = myPlans.map { it.importKey }.toSet()
            return shares.filter { it.type == Share.PLAN && it.ownerUid in friendIds }.mapNotNull { s ->
                val plan = s.plan ?: return@mapNotNull null
                val response = when {
                    acceptKey(s.id) in accepted -> ShareResponse.Accepted
                    s.id in declined -> ShareResponse.Declined
                    else -> ShareResponse.Pending
                }
                SharedPlan(s, plan) to response
            }
        }
    }
}

object SharedPlanActions {
    /**
     * "Add to my plans": copies the friend's plan into yours (same place, day and times) so you get
     * your own leave-by countdown. It leaves from your current location with your own buffer; you can
     * edit it like any plan. It isn't re-shared.
     */
    suspend fun accept(uid: String, sp: SharedPlan, settings: Settings): String {
        val p = sp.plan
        val mine = p.copy(
            id = "",
            bufferMin = settings.defaultBuffer,
            originMode = "current",
            originName = "",
            originLat = 0.0,
            originLng = 0.0,
            savedRouteId = "",   // their saved routes aren't yours
            shared = false,
            invitees = emptyList(),
            importKey = sp.importKey,
        )
        return PlanRepository.save(uid, mine)
    }
}
