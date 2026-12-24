package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LiveBoardTest {
    @Test void stationAndDate() throws Exception {
        var data = new ObjectMapper().readTree("""
                {"station":"九江","detail":[["G1","九江","广州南","2026-12-24 13:36:00","1检票口","停止检票"],
                ["G2","九江","广州南","13:36:00",null,null]]}
                """);
        var reply = new LiveRail.Reply(data,null);
        var result = LiveBoard.parse(reply,"九江","JJG");
        assertEquals(1,result.entries().size());
        assertEquals(1,result.omitted());
        assertEquals("停止检票",result.entries().get(0).status());
        assertEquals(28800,result.entries().get(0).departureAt().getOffset().getTotalSeconds());
        assertThrows(LiveRail.Failure.class,()->LiveBoard.parse(reply,"九江东","JJG"));
    }
}
