package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.domain.DeckPlan

/**
 * Deck plans saved by hand, one per quote (kept on this phone). A quote with no saved plan gets the one
 * [com.example.domain.DeckPlanReader] reads from its lines.
 */
object DeckPlanStore {
    private const val PREFS = "deck_plans"
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun load(estimateId: Long): DeckPlan? = prefs?.getString(key(estimateId), null)?.let { DeckPlan.parse(it) }

    fun save(estimateId: Long, plan: DeckPlan) {
        prefs?.edit()?.putString(key(estimateId), plan.copy(fromQuote = false).encode())?.apply()
    }

    /** Back to the plan read from the quote. */
    fun clear(estimateId: Long) {
        prefs?.edit()?.remove(key(estimateId))?.apply()
    }

    private fun key(id: Long) = "plan_$id"

    /** The trade check picked by hand for a quote ([com.example.domain.CheckKind]); null = work it out from the quote. */
    fun loadKind(estimateId: Long): com.example.domain.CheckKind? =
        prefs?.getString("kind_$estimateId", null)?.let { k -> com.example.domain.CheckKind.entries.firstOrNull { it.name == k } }
    fun saveKind(estimateId: Long, kind: com.example.domain.CheckKind) {
        prefs?.edit()?.putString("kind_$estimateId", kind.name)?.apply()
    }

    /** Framing wall lists and concrete pour lists, the same way. */
    fun loadFrame(estimateId: Long): com.example.domain.FramePlan? = prefs?.getString("frame_$estimateId", null)?.let { com.example.domain.FramePlan.parse(it) }
    fun saveFrame(estimateId: Long, plan: com.example.domain.FramePlan?) {
        prefs?.edit()?.apply { if (plan == null) remove("frame_$estimateId") else putString("frame_$estimateId", plan.encode()) }?.apply()
    }
    fun loadConcrete(estimateId: Long): com.example.domain.ConcretePlan? = prefs?.getString("concrete_$estimateId", null)?.let { com.example.domain.ConcretePlan.parse(it) }
    fun saveConcrete(estimateId: Long, plan: com.example.domain.ConcretePlan?) {
        prefs?.edit()?.apply { if (plan == null) remove("concrete_$estimateId") else putString("concrete_$estimateId", plan.encode()) }?.apply()
    }

    /** Roof plans and floor lists, the same way. */
    fun loadRoof(estimateId: Long): com.example.domain.RoofPlan? = prefs?.getString("roof_$estimateId", null)?.let { com.example.domain.RoofPlan.parse(it) }
    fun saveRoof(estimateId: Long, plan: com.example.domain.RoofPlan?) {
        prefs?.edit()?.apply { if (plan == null) remove("roof_$estimateId") else putString("roof_$estimateId", plan.encode()) }?.apply()
    }
    fun loadFloor(estimateId: Long): com.example.domain.FloorPlan? = prefs?.getString("floor_$estimateId", null)?.let { com.example.domain.FloorPlan.parse(it) }
    fun saveFloor(estimateId: Long, plan: com.example.domain.FloorPlan?) {
        prefs?.edit()?.apply { if (plan == null) remove("floor_$estimateId") else putString("floor_$estimateId", plan.encode()) }?.apply()
    }

    /** Wall lists for siding jobs, the same way. */
    fun loadSiding(estimateId: Long): com.example.domain.SidingPlan? =
        prefs?.getString("siding_$estimateId", null)?.let { com.example.domain.SidingPlan.parse(it) }

    fun saveSiding(estimateId: Long, plan: com.example.domain.SidingPlan?) {
        prefs?.edit()?.apply { if (plan == null) remove("siding_$estimateId") else putString("siding_$estimateId", plan.encode()) }?.apply()
    }

    /** Walk-through notes, saved as they're typed, and the scope text last written from them. */
    fun loadWalk(estimateId: Long): com.example.domain.WalkSheet = com.example.domain.WalkSheet.parse(prefs?.getString("walk_$estimateId", null).orEmpty())
    fun saveWalk(estimateId: Long, sheet: com.example.domain.WalkSheet) {
        prefs?.edit()?.putString("walk_$estimateId", sheet.encode())?.apply()
    }
    /** Kinds of work he named himself, newest first, for every room and job. */
    fun loadOwnKinds(): List<com.example.domain.WalkSheet.OwnKind> = prefs?.getString("walk_own_kinds", null).orEmpty().lines().mapNotNull { l ->
        val p = l.split("\t")
        if (p.size < 4 || p[0].isBlank()) null else com.example.domain.WalkSheet.OwnKind(p[0], p[1], p[2], p[3].toLongOrNull() ?: 0)
    }
    fun saveOwnKinds(kinds: List<com.example.domain.WalkSheet.OwnKind>) {
        fun clean(s: String) = s.replace(Regex("[\t\r\n]"), " ")
        prefs?.edit()?.putString("walk_own_kinds", kinds.joinToString("\n") { "${clean(it.name)}\t${clean(it.unit)}\t${clean(it.cost)}\t${it.costAt}" })?.apply()
    }

    /** Which walk-through room each photo is filed under, by photo id. */
    fun loadWalkPhotos(estimateId: Long): Map<Long, com.example.domain.RoomPhotos.Tag> =
        com.example.domain.RoomPhotos.parse(prefs?.getString("walkphotos_$estimateId", null).orEmpty())
    fun saveWalkPhotos(estimateId: Long, tags: Map<Long, com.example.domain.RoomPhotos.Tag>) {
        prefs?.edit()?.putString("walkphotos_$estimateId", com.example.domain.RoomPhotos.encode(tags))?.apply()
    }
    fun loadWalkScope(estimateId: Long): String = prefs?.getString("walkscope_$estimateId", null).orEmpty()
    fun saveWalkScope(estimateId: Long, scope: String) {
        prefs?.edit()?.putString("walkscope_$estimateId", scope)?.apply()
    }

    /** Room lists for drywall and paint jobs, the same way. */
    fun loadRooms(estimateId: Long): com.example.domain.RoomPlan? =
        prefs?.getString("rooms_$estimateId", null)?.let { com.example.domain.RoomPlan.parse(it) }

    fun saveRooms(estimateId: Long, plan: com.example.domain.RoomPlan?) {
        prefs?.edit()?.apply { if (plan == null) remove("rooms_$estimateId") else putString("rooms_$estimateId", plan.encode()) }?.apply()
    }

    /** Opening lists for door jobs, the same way. */
    fun loadDoor(estimateId: Long): com.example.domain.DoorPlan? =
        prefs?.getString("door_$estimateId", null)?.let { com.example.domain.DoorPlan.parse(it) }

    fun saveDoor(estimateId: Long, plan: com.example.domain.DoorPlan?) {
        prefs?.edit()?.apply { if (plan == null) remove("door_$estimateId") else putString("door_$estimateId", plan.encode()) }?.apply()
    }
}
