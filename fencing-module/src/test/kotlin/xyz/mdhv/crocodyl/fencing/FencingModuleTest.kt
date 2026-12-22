package xyz.mdhv.crocodyl.fencing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FencingModuleTest {
    @Test
    fun `all three weapons have stable ids and rules`() {
        assertEquals(listOf("sabre", "foil", "epee"), FencingWeapon.entries.map { it.id })
        assertEquals("Right of way", FencingWeapon.SABRE.priorityRule)
        assertEquals("Whole body", FencingWeapon.EPEE.targetSummary)
        assertTrue(FencingWeapon.FOIL.equipmentSummary.contains("lamé"))
    }

    @Test
    fun `each weapon offers only its own target and conventions`() {
        assertFalse(TouchZone.LEG in FencingWeapon.SABRE.zones)
        assertFalse(TouchZone.ARM in FencingWeapon.FOIL.zones)
        assertFalse(TouchZone.HEAD in FencingWeapon.FOIL.zones)
        assertTrue(TouchZone.FOOT in FencingWeapon.EPEE.zones)
        assertFalse(TouchAction.POINT_IN_LINE in FencingWeapon.EPEE.actions)
        assertTrue(TouchAction.POINT_IN_LINE in FencingWeapon.FOIL.actions)
        assertEquals(listOf(FencingWeapon.EPEE), FencingWeapon.entries.filter { it.allowsDouble })
    }
}
