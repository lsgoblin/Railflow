package com.railflow.rail;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class LiveTrackTest {
    @Test void orderedAndUnique() {
        var names = List.of("甲","乙","丙");
        assertTrue(LiveTrack.sameRoute(names,names,1,2));
        assertFalse(LiveTrack.sameRoute(names,names,2,1));
        assertFalse(LiveTrack.sameRoute(names,List.of("甲","丁","丙"),0,2));
        var loop = List.of("甲","乙","甲");
        assertFalse(LiveTrack.sameRoute(loop,loop,0,2));
        assertFalse(LiveTrack.sameRoute(names,List.of(),0,2));
    }
}
