package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LiveDirectTest {
    @Test void overnightAndFare() throws Exception {
        var json = new ObjectMapper();
        var row = json.readTree("""
                {"train_code":"V6061","train_no":"abc","start_time":"11:59","duration":"18:46",
                 "arrive_time":"06:45","from_station":"北京南","to_station":"上海虹桥","seats":{"二等座":"有"}}
                """);
        var day = LocalDate.of(2026,12,25);
        var prices = json.createObjectNode();
        var list = prices.putArray("trains");
        list.addObject().put("train_code","other");
        list.add((com.fasterxml.jackson.databind.JsonNode)row.deepCopy());
        list.get(1).withObject("/prices").put("二等座","795元");
        var reply = new LiveRail.Reply(prices,null);
        var train = LiveDirect.parse(day,row,null,reply,null,"硬座");
        assertEquals(day.plusDays(1),train.arrivalAt().toLocalDate());
        assertEquals("795.00",train.seats().get(0).publishedPrice());
        assertEquals("UNKNOWN",train.seats().get(1).availability());
        assertFalse(new LiveDirect.Request(null,null,"硬座",true,null,null,null).accepts(train,true));
        var other = (com.fasterxml.jackson.databind.node.ObjectNode)row.deepCopy();
        other.put("train_no","def");
        var tickets = json.createArrayNode().add(row).add(other);
        ((com.fasterxml.jackson.databind.node.ObjectNode)list.get(1)).remove("train_no");
        assertTrue(LiveDirect.ambiguous(row,tickets,list));
        list.add((com.fasterxml.jackson.databind.JsonNode)row.deepCopy());
        assertNull(LiveDirect.parse(day,row,null,reply,null,null).seats().get(0).publishedPrice());
        ((com.fasterxml.jackson.databind.node.ObjectNode)row).put("arrive_time","06:44");
        assertNull(LiveDirect.parse(day,row,null,null,null,null));
    }
}
