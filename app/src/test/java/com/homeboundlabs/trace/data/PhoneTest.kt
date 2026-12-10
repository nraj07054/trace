package com.homeboundlabs.trace.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneTest {
    @Test fun indianMobileGetsCountryCode() {
        assertEquals("919876543210", Phone.normalize("98765 43210"))
        assertEquals("919876543210", Phone.normalize("098765-43210"))
        assertEquals("919876543210", Phone.normalize("+91 98765 43210"))
        assertEquals("919876543210", Phone.normalize("0091 9876543210"))
    }

    @Test fun otherCountriesKeepTheirCode() {
        assertEquals("447911123456", Phone.normalize("+44 7911 123456"))
    }

    @Test fun rejectsJunk() {
        assertNull(Phone.normalize("12345"))
        assertNull(Phone.normalize(""))
        assertNull(Phone.normalize("+1 234 567 890 123 456"))
    }

    @Test fun prettyPrintsIndianNumbers() {
        assertEquals("+91 98765 43210", Phone.pretty("919876543210"))
        assertEquals("+447911123456", Phone.pretty("447911123456"))
    }
}
