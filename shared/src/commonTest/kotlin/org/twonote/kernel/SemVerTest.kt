package org.twonote.kernel

import kotlin.test.*

class SemVerTest {

    @Test
    fun `SemVer parsing should be fuzzy and resilient`() {
        assertEquals(SemVer(1, 2, 3), SemVer.parse("1.2.3"))
        assertEquals(SemVer(1, 2, 3), SemVer.parse("v1.2.3")) // Handles 'v' prefix
        assertEquals(SemVer(2, 0, 0), SemVer.parse("2"))     // Handles missing parts
        assertEquals(SemVer(0, 0, 0), SemVer.parse("invalid"))
    }

    @Test
    fun `Exact matching should be strict`() {
        val req = VersionRequirement("1.2.3")
        assertTrue(req.isSatisfiedBy(SemVer(1, 2, 3)))
        assertFalse(req.isSatisfiedBy(SemVer(1, 2, 4)), "Exact match should fail on patch diff")
        assertFalse(req.isSatisfiedBy(SemVer(1, 3, 3)), "Exact match should fail on minor diff")
    }

    @Test
    fun `Caret matching should allow non-breaking updates`() {
        val req = VersionRequirement("^1.2.3")
        assertTrue(req.isSatisfiedBy(SemVer(1, 2, 3)))
        assertTrue(req.isSatisfiedBy(SemVer(1, 5, 0)), "Caret allows minor updates")
        assertTrue(req.isSatisfiedBy(SemVer(1, 2, 10)), "Caret allows patch updates")
        assertFalse(req.isSatisfiedBy(SemVer(2, 0, 0)), "Caret blocks major updates")
        assertFalse(req.isSatisfiedBy(SemVer(1, 2, 2)), "Caret blocks lower versions")
    }

    @Test
    fun `Tilde matching should allow only patch updates`() {
        val req = VersionRequirement("~1.2.3")
        assertTrue(req.isSatisfiedBy(SemVer(1, 2, 3)))
        assertTrue(req.isSatisfiedBy(SemVer(1, 2, 9)), "Tilde allows patch updates")
        assertFalse(req.isSatisfiedBy(SemVer(1, 3, 0)), "Tilde blocks minor updates")
        assertFalse(req.isSatisfiedBy(SemVer(2, 0, 0)), "Tilde blocks major updates")
    }
}