package com.practice.core.domain.inventory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Domain invariant and raw-input validation unit tests (P1-005, P2-006).
 *
 * Notice invalid Quantity instances are tested strictly here at the domain/raw-input
 * boundary rather than inside repository contract tests.
 */
class DomainValidationTest {

    @Test
    fun `CT-05b - Quantity constructor rejects negative value`() {
        var thrown = false
        try {
            Quantity(-1)
        } catch (_: IllegalArgumentException) {
            thrown = true
        }
        assertTrue("Expected IllegalArgumentException for negative Quantity", thrown)
    }

    @Test
    fun `CT-05b - Quantity createOrNull rejects negative and accepts zero or positive`() {
        assertNull(Quantity.createOrNull(-5))
        assertEquals(Quantity(0), Quantity.createOrNull(0))
        assertEquals(Quantity(42), Quantity.createOrNull(42))
    }

    @Test
    fun `CT-05 - validateQuantityInput rejects negative raw input with typed error`() {
        val invalid = validateQuantityInput(-3)
        assertEquals(QuantityValidationResult.Invalid(RawQuantityError.Negative(-3)), invalid)

        val valid = validateQuantityInput(10)
        assertEquals(QuantityValidationResult.Valid(Quantity(10)), valid)
    }

    @Test
    fun `ProductId rejects blank values and trims in createOrNull`() {
        assertNull(ProductId.createOrNull(""))
        assertNull(ProductId.createOrNull("   "))
        assertEquals(ProductId("P001"), ProductId.createOrNull("  P001  "))
    }

    @Test
    fun `normalizeSearchQuery trims, lowercases, and collapses whitespace`() {
        assertEquals("usb c dock", normalizeSearchQuery("  USB   C\tDock  "))
        assertEquals("", normalizeSearchQuery("   "))
    }
}
