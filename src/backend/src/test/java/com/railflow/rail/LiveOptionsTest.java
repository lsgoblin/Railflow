package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.railflow.rail.LiveDirect.*;
import static com.railflow.rail.LivePlanner.*;

class LiveOptionsTest {
    Plan plan(String code, int duration) {
        var start = OffsetDateTime.parse("2026-12-25T10:00:00+08:00");
        var train = new Train(code,"123","VNP","AOH","北京南","上海虹桥",start,start.plusMinutes(duration),true,
                List.of(new Seat("二等座","COUNT",7,"795.00")),null,null,null);
        var path = new Path(List.of(new Leg(0,start.toLocalDate(),List.of(train),List.of(),true)),"MATCHED",null,null);
        return summarize(path,"二等座",Set.of(),Set.of());
    }

    @Test void rankAndSnapshot() {
        var fast = plan("Z1",260);
        var g = plan("G1",300);
        var list = new ArrayList<>(List.of(g,fast));
        LiveOptions.sort(list,"TIME");
        assertSame(fast,list.get(0));
        LiveOptions.sort(list,"GDC");
        assertSame(g,list.get(0));
        var options = new LiveOptions(null,null,new ObjectMapper());
        var snapshot = options.snapshot(new Request("2026-12-25",List.of(),"二等座",true,null,null,null),g,"v");
        assertEquals("G1",snapshot.at("/liveSegments/0/trainCode").asText());
        assertFalse(snapshot.toString().contains("795.00"));
        assertFalse(snapshot.toString().contains("availability"));
        var choices = new LiveOptions.Selections();
        var now = Instant.now();
        var id = choices.add(snapshot,now);
        assertEquals(snapshot,choices.get(id,now));
        assertNull(new LiveOptions.Selections().get(id,now));
        assertNull(choices.get(id,now.plusSeconds(1800)));
    }
}
