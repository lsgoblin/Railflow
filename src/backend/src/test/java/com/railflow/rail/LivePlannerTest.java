package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.rail.dto.MvpDtos;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.railflow.rail.LiveDirect.*;
import static com.railflow.rail.LivePlanner.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LivePlannerTest {
    final LocalDate day = LocalDate.of(2026,12,25);
    final Node a = new Node("A",null,null,null), b = new Node("B",null,null,null);
    final LiveDirect direct = mock(LiveDirect.class);
    final LivePlanner planner = new LivePlanner(direct);
    Train train(String id, String from, String to, String start, String end, String price) {
        return new Train(id,id,from,to,from,to,OffsetDateTime.parse(start+"+08:00"),OffsetDateTime.parse(end+"+08:00"),
                null,List.of(new Seat("二等座","AVAILABLE",null,price)),null,null,null);
    }
    Result matched(Train t) { return new Result("MATCHED",day,List.of(t),null,List.of(),List.of()); }

    @Test void overnightAndPartial() {
        var left = train("G1","A","B","2026-12-25T11:59","2026-12-26T06:45","100.50");
        var next = day.plusDays(2);
        var req = new Request(day.toString(),List.of(a,b,new Node("C",null,null,null)),null,false,null,null,null);
        when(direct.search(any(),any(),eq(day),eq(true))).thenReturn(matched(left));
        when(direct.search(any(),any(),eq(next),eq(false))).thenReturn(
                new Result("PENDING_DATE",next,List.of(),"OUTSIDE_WINDOW",List.of(),List.of()));
        when(direct.end(null,a,true)).thenThrow(new LiveRail.Failure("NETWORK"));
        var path = planner.new Search(req,null,Map.of()).solve(0,day);
        assertEquals("PENDING_DATE",path.status());
        assertEquals(next,path.nextDate());
        assertEquals(1,path.legs().size());
        var partial = summarize(path,"二等座",Set.of(),Set.of());
        assertNull(partial.total());
        assertEquals("100.50",partial.knownSubtotal());
    }

    CityCatalog.Station station(String code) {
        return new CityCatalog.Station("M",new MvpDtos.Station(code,code,null,null,"WGS84",0),"test",code);
    }
    @Test void directionalOvernightConnection() throws Exception {
        var directory = new CityCatalog.Snapshot(1,Map.of(),Map.of("X",station("X"),"Y",station("Y")),Map.of());
        var left = train("G1","A","X","2026-12-25T21:00","2026-12-25T23:40","100.50");
        var right = train("G2","Y","B","2026-12-26T00:20","2026-12-26T01:00","40.00");
        var req = new Request(day.toString(),List.of(a,b),"二等座",false,null,null,null);
        when(direct.search(any(),any(),eq(day),eq(true))).thenAnswer(inv -> {
            Request r = inv.getArgument(1);
            if (r.nodes().get(1).equals(b)) return new Result("NO_MATCH",day,List.of(),null,List.of(),List.of());
            return matched(left);
        });
        when(direct.search(any(),any(),eq(day.plusDays(1)),eq(false))).thenReturn(matched(right));
        when(direct.end(directory,a,true)).thenReturn(new End("A",Map.of(),null));
        when(direct.end(directory,b,false)).thenReturn(new End("B",Map.of(),null));
        var data = new ObjectMapper().readTree("""
                {"transfers":[{"wait_time":"40分钟","segments":[
                {"train_code":"G1","from_station":"A","to_station":"X","start_time":"21:00","arrive_time":"23:40"},
                {"train_code":"G2","from_station":"Y","to_station":"B","start_time":"00:20","arrive_time":"01:00"}]}]}
                """);
        when(direct.query("transfer",day,"A","B")).thenReturn(new LiveRail.Reply(data,null));
        var path = planner.new Search(req,directory,Map.of("X",Map.of("Y",600))).solve(0,day);
        assertEquals(1,path.changes());
        assertEquals("140.50",summarize(path,"二等座",Set.of(),Set.of()).total());
        assertNull(summarize(path,"一等座",Set.of(),Set.of()).total());
        assertEquals("CONNECTION_FAILED",planner.new Search(req,directory,Map.of("Y",Map.of("X",600))).solve(0,day).status());
        var rejected = planner.new Search(req,directory,Map.of()).solve(0,day);
        assertEquals(List.of(left),rejected.legs().get(0).trains());
        var reached = new Path(path.legs(),"PENDING_DATE",day.plusDays(2),null);
        assertTrue(reached.beats(rejected));
        assertFalse(rejected.beats(reached));
        var middle = train("G3","Y","X","2026-12-26T00:20","2026-12-26T01:00","40.00");
        var last = train("G4","Y","B","2026-12-26T01:45","2026-12-26T02:35","50.00");
        when(direct.search(any(),any(),eq(day.plusDays(1)),eq(false))).thenReturn(matched(middle),matched(last));
        var three = new ObjectMapper().readTree("""
                [{"train_code":"G1","from_station":"A","to_station":"X","start_time":"21:00","arrive_time":"23:40"},
                 {"train_code":"G3","from_station":"Y","to_station":"X","start_time":"00:20","arrive_time":"01:00"},
                 {"train_code":"G4","from_station":"Y","to_station":"B","start_time":"01:45","arrive_time":"02:35"}]
                """);
        var multi = planner.new Search(req,directory,Map.of("X",Map.of("Y",600))).checkProposal(0,day,a,b,data,three);
        assertTrue(multi.complete());
        assertEquals(2,multi.changes());
        assertEquals(2,multi.legs().get(0).connections().size());
        assertFalse(connects(240,30,0));
        assertTrue(connects(1800,30,0));
        assertFalse(connects(2399,30,600));
        assertFalse(waitMatches("4分钟",2400));
    }
}
