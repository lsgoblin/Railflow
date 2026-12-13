package com.railflow.saved;

import com.railflow.common.ApiException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ItineraryTest {
    @Test
    void acceptsFortyUnicodeCodePoints() {
        String name = "🚆".repeat(40);
        assertEquals(name, Itineraries.checkedName("　" + name + " "));
        assertThrows(ApiException.class, () -> Itineraries.checkedName(name + "a"));
        assertThrows(ApiException.class, () -> Itineraries.checkedName("　 \t"));
        assertThrows(ApiException.class, () -> Itineraries.checkedName(null));
    }
}
