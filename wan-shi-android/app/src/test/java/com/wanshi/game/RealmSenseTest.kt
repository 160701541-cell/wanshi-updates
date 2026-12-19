package com.wanshi.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 境界神识：默认不可见、探查察觉、上次所知、前辈称呼。 */
class RealmSenseTest {

    @Test fun npcLayerMapsToRealmIndex() {
        assertEquals(0, RealmSense.realmIndexOfNpcLayer(0))
        assertEquals(1, RealmSense.realmIndexOfNpcLayer(1))
        assertEquals(1, RealmSense.realmIndexOfNpcLayer(12))
        assertEquals(2, RealmSense.realmIndexOfNpcLayer(13))
        assertEquals(9, RealmSense.realmIndexOfNpcLayer(20))
        assertEquals(9, RealmSense.realmIndexOfNpcLayer(99))
    }

    @Test fun senseRangeGrowsByRealmNotLayer() {
        assertEquals(0.0, RealmSense.senseRangeMeters(0), 0.001)
        assertTrue(RealmSense.senseRangeMeters(2, 1) >
            RealmSense.senseRangeMeters(1, 12))
        assertTrue(RealmSense.senseRangeMeters(4, 1) > 1000.0)
    }

    @Test fun sameOrLowerRealmSeenThrough() {
        val r = RealmSense.probe(2, 3, 2, 9, 10.0, 50, 100L)
        assertEquals(RealmSense.ProbeOutcome.SEEN_THROUGH, r.outcome)
        assertEquals(9, r.known?.layer)
        assertEquals("筑基9层", RealmSense.displayLabel(2, 2, 9, null))
    }

    @Test fun higherRealmNotLeakedInLabel() {
        val label = RealmSense.displayLabel(1, 4, 6, null)
        assertFalse(label.contains("元婴"))
        assertTrue(label.startsWith("境界不明"))
    }

    @Test fun probeInsideTargetRangeAlwaysDetected() {
        // 炼气探筑基，站在筑基神识范围内：必被发现。
        val r = RealmSense.probe(1, 5, 2, 3, 50.0, 10, 100L)
        assertTrue(r.detectedByTarget)
        assertEquals(RealmSense.ProbeOutcome.LOWER_BOUND_ONLY, r.outcome)
    }

    @Test fun probeFromOutsideByHigherRealmUnnoticed() {
        // 元婴在结丹神识范围外探查：几乎无感；敏捷高有微弱提示。
        val calm = RealmSense.probe(4, 3, 3, 3, 5000.0, 40, 100L)
        assertFalse(calm.detectedByTarget)
        assertFalse(calm.faintHintToTarget)
        val agile = RealmSense.probe(4, 3, 3, 3, 5000.0, 85, 100L)
        assertFalse(agile.detectedByTarget)
        assertTrue(agile.faintHintToTarget)
    }

    @Test fun twoRealmsHigherUnfathomable() {
        val r = RealmSense.probe(1, 12, 4, 1, 10.0, 50, 7L)
        assertEquals(RealmSense.ProbeOutcome.UNFATHOMABLE, r.outcome)
        // 上次所知只记下限（筑基），不泄露元婴。
        assertEquals(2, r.known?.realmIndex)
    }

    @Test fun knownRealmIsMarkedAsLastKnown() {
        val known = RealmSense.KnownRealm(2, 4, 1000L)
        val label = RealmSense.displayLabel(1, 3, 2, known)
        assertTrue(label.startsWith("上次所知：筑基4层"))
        assertFalse(label.contains("结丹"))
    }

    @Test fun oldPeerNowUnfathomableCalledSenior() {
        assertEquals("前辈", RealmSense.honorific(2, 3, wasPeer = true))
        assertEquals("道友", RealmSense.honorific(3, 3, wasPeer = true))
        assertEquals("前辈", RealmSense.honorific(1, 4, wasPeer = false))
    }

    @Test fun mortalHasNoSense() {
        val r = RealmSense.probe(0, 1, 1, 3, 5.0, 50, 1L)
        assertEquals(RealmSense.ProbeOutcome.NO_SENSE, r.outcome)
    }
}
