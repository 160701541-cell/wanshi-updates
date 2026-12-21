package com.wanshi.game.gate

// NpcScheduleGate stage (pure, not merged): village NPC daily routine gate.
// Queue5 village loop / blackboard NPC drift, zombie idle, street cultivation.
// Deterministic per-NPC jitter, occupation schedules, weather shift,
// interaction availability, and NO teleport: travel takes distance/speed,
// a missed activity is skipped, never caught up by teleporting.
import kotlin.math.*

enum class Occupation { FARMER, MERCHANT, SCHOLAR, HUNTER, CULTIVATOR, ELDER, CHILD }
enum class Activity { SLEEP, WAKE_WASH, BREAKFAST, WORK, LUNCH, REST, SOCIAL, DINNER, CULTIVATE, STUDY, PLAY, RETURN_HOME }
enum class Place { HOME, FIELD, SHOP, SCHOOL, FOREST_EDGE, WELL_SQUARE, TEAHOUSE, SECLUDED_GROVE }
enum class ScheduleWeather { CLEAR, RAIN, SNOW, STORM }

data class Slot(val startMin: Int, val activity: Activity, val place: Place)
data class NpcState(
    val activity: Activity, val place: Place, val slotStartMin: Int,
    val talkable: Boolean, val wakePenalty: Int, // affinity delta if woken
    val travelling: Boolean, val travelRemainingMin: Double
)

object NpcScheduleGate {
    const val WALK_MPS = 2.2            // aligns Gait walk tier
    const val MAX_JITTER_MIN = 20       // per-NPC deterministic offset cap
    const val MAX_TRAVEL_MIN = 180.0    // farther than this = data error, reject

    // Base day (minutes from midnight). Cultivation only at grove/home, never street.
    private fun baseDay(occ: Occupation): List<Slot> = when (occ) {
        Occupation.FARMER -> listOf(
            Slot(0, Activity.SLEEP, Place.HOME), Slot(330, Activity.WAKE_WASH, Place.HOME),
            Slot(360, Activity.BREAKFAST, Place.HOME), Slot(420, Activity.WORK, Place.FIELD),
            Slot(720, Activity.LUNCH, Place.HOME), Slot(780, Activity.REST, Place.HOME),
            Slot(840, Activity.WORK, Place.FIELD), Slot(1080, Activity.RETURN_HOME, Place.HOME),
            Slot(1140, Activity.DINNER, Place.HOME), Slot(1200, Activity.SOCIAL, Place.WELL_SQUARE),
            Slot(1260, Activity.SLEEP, Place.HOME))
        Occupation.MERCHANT -> listOf(
            Slot(0, Activity.SLEEP, Place.HOME), Slot(420, Activity.WAKE_WASH, Place.HOME),
            Slot(450, Activity.BREAKFAST, Place.HOME), Slot(510, Activity.WORK, Place.SHOP),
            Slot(720, Activity.LUNCH, Place.SHOP), Slot(780, Activity.WORK, Place.SHOP),
            Slot(1050, Activity.SOCIAL, Place.TEAHOUSE), Slot(1140, Activity.DINNER, Place.HOME),
            Slot(1260, Activity.REST, Place.HOME), Slot(1320, Activity.SLEEP, Place.HOME))
        Occupation.SCHOLAR -> listOf(
            Slot(0, Activity.SLEEP, Place.HOME), Slot(360, Activity.WAKE_WASH, Place.HOME),
            Slot(390, Activity.BREAKFAST, Place.HOME), Slot(450, Activity.STUDY, Place.SCHOOL),
            Slot(720, Activity.LUNCH, Place.HOME), Slot(810, Activity.STUDY, Place.SCHOOL),
            Slot(1020, Activity.SOCIAL, Place.TEAHOUSE), Slot(1140, Activity.DINNER, Place.HOME),
            Slot(1200, Activity.STUDY, Place.HOME), Slot(1320, Activity.SLEEP, Place.HOME))
        Occupation.HUNTER -> listOf(
            Slot(0, Activity.SLEEP, Place.HOME), Slot(300, Activity.WAKE_WASH, Place.HOME),
            Slot(330, Activity.BREAKFAST, Place.HOME), Slot(390, Activity.WORK, Place.FOREST_EDGE),
            Slot(780, Activity.LUNCH, Place.FOREST_EDGE), Slot(840, Activity.WORK, Place.FOREST_EDGE),
            Slot(1050, Activity.RETURN_HOME, Place.HOME), Slot(1140, Activity.DINNER, Place.HOME),
            Slot(1200, Activity.SOCIAL, Place.WELL_SQUARE), Slot(1260, Activity.SLEEP, Place.HOME))
        Occupation.CULTIVATOR -> listOf(
            Slot(0, Activity.CULTIVATE, Place.SECLUDED_GROVE), Slot(240, Activity.SLEEP, Place.HOME),
            Slot(420, Activity.WAKE_WASH, Place.HOME), Slot(480, Activity.BREAKFAST, Place.HOME),
            Slot(540, Activity.WORK, Place.WELL_SQUARE), Slot(720, Activity.LUNCH, Place.HOME),
            Slot(780, Activity.CULTIVATE, Place.HOME), Slot(1020, Activity.SOCIAL, Place.TEAHOUSE),
            Slot(1140, Activity.DINNER, Place.HOME), Slot(1200, Activity.CULTIVATE, Place.SECLUDED_GROVE))
        Occupation.ELDER -> listOf(
            Slot(0, Activity.SLEEP, Place.HOME), Slot(360, Activity.WAKE_WASH, Place.HOME),
            Slot(420, Activity.BREAKFAST, Place.HOME), Slot(540, Activity.SOCIAL, Place.WELL_SQUARE),
            Slot(720, Activity.LUNCH, Place.HOME), Slot(780, Activity.REST, Place.HOME),
            Slot(960, Activity.SOCIAL, Place.WELL_SQUARE), Slot(1080, Activity.DINNER, Place.HOME),
            Slot(1200, Activity.SLEEP, Place.HOME))
        Occupation.CHILD -> listOf(
            Slot(0, Activity.SLEEP, Place.HOME), Slot(420, Activity.WAKE_WASH, Place.HOME),
            Slot(450, Activity.BREAKFAST, Place.HOME), Slot(540, Activity.STUDY, Place.SCHOOL),
            Slot(720, Activity.LUNCH, Place.HOME), Slot(810, Activity.PLAY, Place.WELL_SQUARE),
            Slot(1020, Activity.RETURN_HOME, Place.HOME), Slot(1080, Activity.DINNER, Place.HOME),
            Slot(1200, Activity.SLEEP, Place.HOME))
    }

    /** Deterministic jitter in [-20,+20] min from npcId; same id = same offset forever. */
    fun jitterMin(npcId: Long): Int {
        var h = npcId * -7046029254386353131L
        h = h xor (h ushr 33); h *= -49064778989728563L; h = h xor (h ushr 29)
        return ((h % (2 * MAX_JITTER_MIN + 1)) + 2 * MAX_JITTER_MIN + 1).toInt() % (2 * MAX_JITTER_MIN + 1) - MAX_JITTER_MIN
    }

    private fun weatherPlace(slot: Slot, weather: ScheduleWeather): Place {
        // Outdoor work moves under roof in rain/snow/storm; sleep/meals unchanged.
        if (weather == ScheduleWeather.CLEAR) return slot.place
        return when (slot.place) {
            Place.FIELD, Place.FOREST_EDGE, Place.WELL_SQUARE ->
                if (slot.activity == Activity.WORK) Place.HOME else Place.TEAHOUSE
            Place.SECLUDED_GROVE -> Place.HOME // cultivate indoors, never street
            else -> slot.place
        }
    }

    /**
     * State at [minuteOfDay] (any finite value, wrapped). [distToPlaceM] is the
     * NPC's current distance to the slot place: while travel time remains the
     * NPC is travelling (activity reported but talkable=false), and if travel
     * would outlast the whole slot the activity is missed -> next slot governs.
     * Returns null on invalid distance (NaN/negative/absurd) instead of teleporting.
     */
    fun stateAt(npcId: Long, occ: Occupation, minuteOfDay: Double, weather: ScheduleWeather, distToPlaceM: Double): NpcState? {
        if (!minuteOfDay.isFinite() || !distToPlaceM.isFinite() || distToPlaceM < 0.0) return null
        val travelMin = distToPlaceM / WALK_MPS / 60.0
        if (travelMin > MAX_TRAVEL_MIN) return null
        val jitter = jitterMin(npcId)
        val day = baseDay(occ).map { Slot(((it.startMin + jitter) % 1440 + 1440) % 1440, it.activity, it.place) }
            .sortedBy { it.startMin }
        val minute = ((minuteOfDay % 1440.0) + 1440.0) % 1440.0
        var idx = day.indexOfLast { it.startMin <= minute }
        if (idx < 0) idx = day.lastIndex // before first slot: yesterday's last slot governs
        // Missed-activity skip: if still travelling past this slot's end, it never happens.
        repeat(day.size) {
            val slot = day[idx]
            val nextStart = day[(idx + 1) % day.size].startMin
            val slotLen = ((nextStart - slot.startMin) % 1440 + 1440) % 1440
            val elapsed = ((minute - slot.startMin) % 1440 + 1440) % 1440
            val upcoming = elapsed > 720 // slot starts later today: travelling toward it
            if (upcoming || travelMin <= slotLen - elapsed || slotLen == 0) {
                val place = weatherPlace(slot, weather)
                val travelling = travelMin > 0.5
                val sleeping = slot.activity == Activity.SLEEP
                val cultivating = slot.activity == Activity.CULTIVATE
                return NpcState(
                    activity = slot.activity, place = place, slotStartMin = slot.startMin,
                    talkable = !sleeping && !cultivating && !travelling,
                    wakePenalty = if (sleeping) -3 else if (cultivating) -5 else 0,
                    travelling = travelling,
                    travelRemainingMin = if (travelling) travelMin else 0.0)
            }
            idx = (idx + 1) % day.size // missed: fall through to next slot, no teleport catch-up
        }
        return null
    }

    /** Minutes to walk [distM]; null on invalid input. */
    fun travelMinutes(distM: Double): Double? =
        if (!distM.isFinite() || distM < 0.0) null else distM / WALK_MPS / 60.0
}
