package com.railflow.rail;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.railflow.common.ApiException;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AgentInventoryTest {
    final ObjectMapper json = new ObjectMapper();
    final LiveDirect direct=mock(LiveDirect.class);
    final AgentRailService rail=mock(AgentRailService.class);
    final AgentInventory stock=new AgentInventory(direct,rail);
    final OffsetDateTime now=OffsetDateTime.parse("2026-12-27T16:00:00+08:00");
    final LocalDate day=LocalDate.parse("2026-12-28");

    ObjectNode train(String from,long seconds) throws Exception {
        var t=(ObjectNode)json.readTree("""
          {"trainNo":"NO1","trainCode":"G5204","to":"福州","toCode":"FZ",
           "departureAt":"2026-12-28T08:00:00+08:00","arrivalAt":"2026-12-28T09:00:00+08:00",
           "seats":[{"seatType":"二等座","availability":"COUNT","count":3,"publishedPrice":"23.00"},
                    {"seatType":"一等座","availability":"NONE","publishedPrice":null}]}
          """);
        t.putObject("tickets").put("queriedAt",now.minusSeconds(seconds).toString()).put("source","tickets");
        return t.put("fromCode",from).put("from",from.equals("XM") ? "厦门" : "厦门北");
    }
    ObjectNode batch() throws Exception {
        var b=json.createObjectNode().put("datasetVersion","test");
        var options=b.putArray("candidates");
        for (String from:List.of("XM","XB")) {
            var trains=options.addObject().put("id",from).putObject("plan").putArray("legs").addObject().putArray("trains");
            trains.add(train(from,31)).add(train("XM",31)).add(train("XB",1));
        }
        return b;
    }
    LiveRail.Reply reply(String instance) throws Exception {
        var rows=json.readTree("""
          {"trains":[{"train_code":"G5204","train_no":"%s","from_station":"厦门","to_station":"福州",
          "from_station_code":"XM","to_station_code":"FZ","duration":"01:00","start_time":"08:00","arrive_time":"09:00",
          "seats":{"二等座":"无","一等座":"--"}}]}
          """.formatted(instance));
        return new LiveRail.Reply(rows,new LiveRail.Stamp("tickets",now));
    }
    @Test void orderedIntervalsDeduplicateBeforeLimitButKeepDistinctStops() throws Exception {
        var mapper=json.copy().findAndRegisterModules();
        var plans=new ArrayList<LivePlanner.Plan>();
        for (int i=0;i<5;i++) {
            var train=mapper.treeToValue(train(i<4?"XM":"XB",i),LiveDirect.Train.class);
            var leg=new LivePlanner.Leg(0,day,List.of(train),List.of(),true);
            plans.add(LivePlanner.summarize(new LivePlanner.Path(List.of(leg),"MATCHED",null,null),null,Set.of(),Set.of()));
        }
        assertEquals(List.of("厦门","厦门北"),AgentRailService.candidates(plans,null).stream()
                .map(c -> c.plan().trains().get(0).from()).toList());
    }

    @Test void sameNumberDistinctPairsPartialFailureAndNoPriceOverwrites() throws Exception {
        var b=batch();
        when(direct.query("tickets",day,"XM","FZ")).thenReturn(reply("NO1"));
        when(direct.query("tickets",day,"XB","FZ")).thenThrow(new LiveRail.Failure("QUOTA"));
        stock.refresh(b,null,null,()->{},now);
        AgentInventory.expose(b,now);
        verify(direct,times(2)).query(eq("tickets"),eq(day),any(),any());
        var first=b.at("/candidates/0/plan/trains/0");
        assertEquals("NONE",first.at("/seats/0/availability").asText());
        assertEquals("UNKNOWN",first.at("/seats/1/availability").asText());
        assertEquals("23.00",first.at("/seats/0/publishedPrice").asText());
        assertTrue(first.at("/seats/1/publishedPrice").isNull());
        assertEquals("QUOTA",b.at("/candidates/1/plan/trains/0/inventoryError").asText());
        assertTrue(b.at("/candidates/1/plan/trains/0/seats/0/count").isMissingNode());
        assertEquals("CURRENT",b.at("/candidates/1/plan/trains/2/inventoryState").asText());
        assertEquals("XM",b.at("/candidates/0/id").asText());
    }
    @Test void scopedRefreshCoalescesAndRefusesWrongInstance() throws Exception {
        var b=batch();
        when(direct.query("tickets",day,"XM","FZ")).thenReturn(reply("different"),reply("NO1"));
        stock.refresh(b,0,1,()->{},now);
        assertEquals("RECHECK",b.at("/candidates/0/plan/legs/0/trains/1/inventoryError").asText());
        stock.refresh(b,0,null,()->{},now);
        verify(direct,times(2)).query("tickets",day,"XM","FZ");
        verifyNoMoreInteractions(direct);
        AgentInventory.expose(b,now);
        assertEquals("EXPIRED",b.at("/candidates/1/plan/trains/0/inventoryState").asText());
        assertEquals("CURRENT",b.at("/candidates/1/plan/trains/1/inventoryState").asText());
        assertThrows(ApiException.class,()->stock.refresh(b,null,2,()->{},now));
        assertThrows(ApiException.class,()->stock.refresh(b,0,9,()->{},now));
    }
}
