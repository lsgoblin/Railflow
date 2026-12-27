package com.railflow.agent;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.railflow.agent.mapper.ChatMapper.Message;
import com.railflow.common.ApiException;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TripMemoryTest {
    final ObjectMapper json = new ObjectMapper();
    final List<Message> history = new ArrayList<>();
    long time = Instant.parse("2026-12-27T12:00:00Z").toEpochMilli();
    String stored = "{}";
    TripMemory memory;
    ObjectNode input;

    // Script only the Pi deltas, round-trip persisted state and check the actual next model input.
    ObjectNode step(String message, String delta) throws Exception {
        return step(message,delta,null);
    }
    ObjectNode reply;
    ObjectNode step(String message, String delta, JsonNode batch) throws Exception {
        var row = new Message(history.size()+1,time,message,"继续","result","{}");
        memory = new TripMemory(json,stored,row.seq());
        input = memory.input(json,new ChatHistory.Round(null,row,history));
        var answer=(ObjectNode)json.readTree(delta);
        if (!answer.has("reply")) answer.put("reply","请核对条件。");
        memory.apply(answer);
        reply=AgentResult.resolve(json,answer,batch,memory);
        memory.remember(reply);
        history.add(0,new Message(row.seq(),time,message,reply.path("reply").asText(),"result",reply.toString()));
        stored=memory.state.toString();
        return memory.current();
    }

    @Test void sevenUtterancesAndBoundedHistoryAcrossTrips() throws Exception {
        var a=step("明天从厦门到福州，有哪些车？", """
            {"changes":{"origin":"厦门","destination":"福州","travelDate":"2026-12-28"}}
            """);
        assertEquals("2026-12-27",input.get("today").asText());
        assertEquals("厦门",a.get("origin").asText());
        assertEquals("福州",a.get("destination").asText());
        var b=step("中途在福州停两天", """
            {"changes":{"destination":null,"via":[{"city":"福州","stayDays":2}],"pending":"福州之后去哪"},"reply":"福州之后想去哪？"}
            """);
        assertEquals("2026-12-28",b.get("travelDate").asText());
        assertEquals(2,b.at("/via/0/stayDays").asInt());
        var c=step("我现在又想要去上海","{\"changes\":{\"destination\":\"上海\",\"pending\":null}}");
        assertEquals("上海",c.get("destination").asText());
        var d=step("从广州市出发，29号出发", """
            {"changes":{"origin":"广州","travelDate":"2026-12-29","pending":"是否仍在福州停两天"},"reply":"还需要在福州停留两天吗？"}
            """);
        assertEquals("上海",input.at("/task/conditions/destination").asText());
        assertEquals("上海",d.get("destination").asText());
        assertEquals("是否仍在福州停两天",d.get("pending").asText());
        var e=step("不经过福州了，尽量便宜", """
             {"changes":{"via":null,"pending":null,"pricePreference":"经济"},"candidateIds":["first","second"],"compareSeat":"二等座"}
             """,json.readTree("""
             {"status":"MATCHED","candidates":[{"id":"second","plan":{"status":"MATCHED","trains":[{"trainCode":"G2","from":"广州南","to":"上海虹桥","seats":[{"availability":"COUNT"}]}]},
             "fares":[{"seatType":"二等座","total":"90.00","missingPrices":0}]},
             {"id":"first","plan":{"status":"MATCHED","trains":[{"trainCode":"G1","from":"广州","to":"上海"}]},
             "fares":[{"seatType":"二等座","total":"80.00","missingPrices":0}]}]}
             """));
        assertTrue(reply.path("reply").asText().contains("80.00"));
        assertFalse(e.has("via"));
        assertEquals("福州",memory.trip().at("/revoked/via/was/0/city").asText());
        assertEquals("广州",e.get("origin").asText());
        assertEquals("上海",e.get("destination").asText());
        assertEquals("2026-12-29",e.get("travelDate").asText());
        step("第二个方案呢？","{\"focus\":{\"batch\":5,\"number\":2}}");
        assertTrue(reply.get("reply").asText().contains("广州南 → 上海虹桥"));
        assertEquals("second",input.at("/task/last/options/1/id").asText());
        assertFalse(input.toString().contains("COUNT"));
        assertEquals("广州南",memory.focus(json.readTree("{\"batch\":5,\"number\":2}")).at("/segments/0/from").asText());
        assertThrows(ApiException.class,()->memory.focus(json.readTree("{\"batch\":5,\"number\":3}")));
        stored=memory.state.toString();
        var g=step("把这个改成上午出发","{\"changes\":{\"earliest\":\"06:00\",\"latest\":\"11:59\"}}");
        assertEquals(2,input.at("/task/focus/number").asInt());
        assertEquals("经济",g.get("pricePreference").asText());
        assertEquals("11:59",g.get("latest").asText());
        for (int i=0;i<10;i++) step("还有呢？","{}");
        assertTrue(input.path("history").size()<=4);
        assertEquals(4,input.at("/task/source/travelDate").asInt());
        time+=3*86400000L;
        var next=step("另开一趟，去杭州", "{\"trip\":\"new\",\"changes\":{\"destination\":\"杭州\"}}");
        assertTrue(input.at("/task/pastDate").asBoolean());
        assertFalse(next.has("origin"));
        assertFalse(memory.trip().has("last"));
        assertEquals(g,step("继续上海那趟","{\"trip\":1}"));
        assertEquals("2026-12-29",memory.current().path("travelDate").asText());
    }

    @Test void missingOptionsRequireRealBatchAndDoNotChangeFocus() throws Exception {
        step("查车","{\"candidateIds\":[\"only\"]}",json.readTree("""
                {"status":"MATCHED","candidates":[{"id":"only","plan":{"status":"MATCHED","trains":[]}}]}
                """));
        step("第二个方案呢？","{\"missing\":{\"batch\":1,\"number\":2},\"reply\":\"本次没有第二项。\"}");
        assertTrue(reply.path("reply").asText().contains("没有第 2 个"));
        assertFalse(memory.trip().has("focus"));
        for (String ref:List.of("{\"batch\":1,\"number\":1}","{\"batch\":8,\"number\":2}"))
            assertThrows(ApiException.class,()->step("错误引用","{\"missing\":"+ref+"}"));
    }

    @Test void invalidOrInventedFieldsNeverCommit() {
        for (String patch:List.of("{\"trip\":2}","{\"changes\":{\"price\":0}}","{\"changes\":{\"latest\":\"26:30\"}}",
                "{\"changes\":{\"travelDate\":\" 2026-12-29 \"}}",
                "{\"changes\":{\"travelDate\":\"2026-02-29\"}}","{\"changes\":{\"via\":[{\"city\":\"福州\",\"stayDays\":-1}]}}"))
            assertThrows(ApiException.class,()->step("测试",patch));
        assertEquals("{}",stored);
    }
}
