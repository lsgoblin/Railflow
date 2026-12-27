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
        memory.prepare(input,answer);
        memory.apply(answer);
        memory.checkSources(input,answer,batch);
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
        assertTrue(reply.get("reply").asText().contains("历史比价：仅比较本批所列 2 项有完整二等座公布价的方案，方案 1 费用最低（¥80.00）"));
        assertEquals("second",input.at("/task/last/options/1/id").asText());
        assertFalse(input.toString().contains("COUNT"));
        assertEquals("广州南",memory.focus(json.readTree("{\"batch\":5,\"number\":2}")).at("/segments/0/from").asText());
        assertThrows(ApiException.class,()->memory.focus(json.readTree("{\"batch\":5,\"number\":3}")));
        stored=memory.state.toString();
        var g=step("把这个改成上午出发","{\"changes\":{\"earliest\":\"06:00\",\"latest\":\"11:59\"}}");
        assertEquals(2,input.at("/task/focus/number").asInt());
        assertEquals("广州南",input.at("/task/focusedPlan/segments/0/from").asText());
        assertTrue(input.at("/task/focusedPlan").findValues("seats").isEmpty());
        assertEquals("经济",g.get("pricePreference").asText());
        assertEquals("11:59",g.get("latest").asText());
        for (int i=0;i<10;i++) step("还有呢？","{}");
        assertTrue(input.path("history").size()<=4);
        assertEquals(4,input.at("/task/source/travelDate").asInt());
        time+=3*86400000L;
        var next=step("另开一趟，去杭州", "{\"trip\":\"new\",\"tripQuote\":\"另开一趟\",\"changes\":{\"destination\":\"杭州\"}}");
        assertTrue(input.at("/task/pastDate").asBoolean());
        assertFalse(next.has("origin"));
        assertFalse(memory.trip().has("last"));
        assertEquals(g,step("继续上海那趟","{\"trip\":1,\"tripQuote\":\"上海那趟\"}"));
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

    @Test void failedWordsAreNotStateOrEvidenceAndUseTheirOwnDay() throws Exception {
        step("厦门出发","{\"changes\":{\"origin\":\"厦门\"}}");
        history.add(0,new Message(2,time,"明天去上海","不可信","invalid_response","{\"price\":1}"));
        var current=new Message(3,time+86400000L,"改广州出发","","interrupted","{}");
        var next=new TripMemory(json,stored,3);
        var input=next.input(json,new ChatHistory.Round(null,current,history));
        assertFalse(input.at("/task/conditions").has("destination"));
        assertTrue(input.at("/history/1/uncommitted").asBoolean());
        assertFalse(input.toString().contains("不可信") || input.toString().contains("price"));
        var patch=(ObjectNode)json.readTree("""
            {"dateQuote":"明天","changes":{"origin":"广州","destination":"上海","travelDate":"2026-12-28"}}
            """);
        next.checkSources(input,patch,null);
        var changes=(ObjectNode)patch.path("changes");
        changes.put("travelDate","2026-12-29");
        assertThrows(AgentRejection.class,()->next.checkSources(input,patch,null));
        changes.put("travelDate","2026-12-28").put("destination","杭州");
        assertThrows(AgentRejection.class,()->next.checkSources(input,patch,null));
        history.add(0,new Message(3,time,"去杭州","","user_cancelled","{}"));
        assertTrue(next.input(json,new ChatHistory.Round(null,current,history)).path("history").isEmpty());
    }

    @Test void noDefaultDepartureDateEvenIfTodayOrStayAppearsInInput() throws Exception {
        var input=json.createObjectNode().put("today","2026-12-27").put("message","厦门经福州停两天到杭州");
        var day=json.valueToTree("2026-12-29");
        assertFalse(TripMemory.hasDateSource(input));
        assertFalse(TripMemory.dateSupported(input,day,null));
        assertFalse(TripMemory.dateSupported(input,day,json.valueToTree("两天")));
        assertFalse(TripMemory.dateSupported(input,day,json.valueToTree("29号")));
        for (String phrase:List.of("福州停留2日","福州停留 2日","福州2日游","2号车厢")) {
            input.put("message",phrase);
            assertFalse(TripMemory.hasDateSource(input));
        }
        input.put("message","29号出发");
        assertTrue(TripMemory.hasDateSource(input));
        assertTrue(TripMemory.dateSupported(input,day,json.valueToTree("29号")));
        input.putObject("task").putObject("conditions").set("travelDate",day);
        input.put("message","换上午");
        assertTrue(TripMemory.dateSupported(input,day,null));
    }

    @Test void datesNeedWholeUserTokensAndLatestCorrectionWins() {
        var in=json.createObjectNode().put("today","2026-12-27").put("message","从广州市出发，29号出发");
        var day=json.valueToTree("2026-12-29");
        in.putObject("task").putObject("conditions").put("travelDate","2026-12-28");
        assertTrue(TripMemory.dateSupported(in,day,null));
        assertFalse(TripMemory.dateSupported(in,json.valueToTree("2026-12-28"),null));
        assertFalse(TripMemory.dateSupported(in,json.valueToTree("2027-01-09"),json.valueToTree("9号")));
        for (String wrong:List.of("2025年12月29日","2027年12月29日","11月29日","2027-12-29")) {
            in.put("message",wrong);
            assertFalse(TripMemory.dateSupported(in,day,null));
            assertFalse(TripMemory.dateSupported(in,day,json.valueToTree("29日")));
        }
        in.put("message","改为1号出发");
        assertTrue(TripMemory.dateSupported(in,json.valueToTree("2027-01-01"),null));
    }

    @Test void pendingReferenceDoesNotRenderRejectedClaimsOrChooseANewQuestion() throws Exception {
        step("中途在长沙停三天", """
            {"changes":{"pending":"destination","via":[{"city":"长沙","stayDays":3}]},"reply":"G123 已售罄。"}
            """);
        assertEquals("接下来想去哪里？",reply.path("reply").asText());
        assertThrows(AgentRejection.class,()->step("测试","{\"changes\":{\"pending\":\"随便\"},\"reply\":\"G123 有票\"}"));
        assertThrows(AgentRejection.class,()->step("测试","{\"changes\":{\"pending\":[\"destination\"]}}"));
    }

    @Test void answeredAliasesAndSameTurnQuestionsAreCleared() throws Exception {
        step("去上海","{\"changes\":{\"destination\":\"上海\",\"pending\":\"出发日期\"}}");
        assertFalse(step("29号","{\"changes\":{\"travelDate\":\"2026-12-29\"}}").has("pending"));
        assertFalse(step("30号出发","{\"changes\":{\"travelDate\":\"2026-12-30\",\"pending\":\"travelDate\"},\"reply\":\"哪天出发？\"}").has("pending"));
        assertFalse(reply.path("reply").asText().contains("哪天"));
        assertEquals("origin",step("去杭州","{\"changes\":{\"destination\":\"杭州\",\"pending\":\"origin\"}}").path("pending").asText());
    }

    @Test void protectUnmentionedFieldsAndRejectInventedChanges() throws Exception {
        step("明天从厦门出发经福州停两天", """
            {"changes":{"origin":"厦门","travelDate":"2026-12-28","via":[{"city":"福州","stayDays":2}],"pending":"destination"}}
            """);
        assertFalse(step("去上海","{\"changes\":{\"destination\":\"上海\"}}").has("pending"));
        var update=step("从广州出发，29号出发", """
            {"changes":{"origin":"广州","travelDate":"2026-12-29","destination":null,"via":null}}
            """);
        assertEquals("上海",update.path("destination").asText());
        assertEquals(2,update.at("/via/0/stayDays").asInt());
        for (String bad:List.of("\"trip\":\"new\"", "\"changes\":{\"earliest\":\"08:00\"}",
                "\"changes\":{\"pricePreference\":\"低价\"}","\"changes\":{\"availableOnly\":true}","\"changes\":{\"minimumTransferMinutes\":60}",
                "\"changes\":{\"via\":[{\"city\":\"福州\",\"stayDays\":3}]}","\"changes\":{\"budget\":\"20.00\"}",
                "\"changes\":{\"via\":null},\"clear\":{\"via\":\"取消停留\"}"))
            assertThrows(AgentRejection.class,()->step("看一下", "{"+bad+"}"));
        assertFalse(step("取消停留","{\"changes\":{\"via\":null},\"clear\":{\"via\":\"取消停留\"}}").has("via"));
    }

    @Test void emptyViaCannotDiscardStopsWithoutEvidenceOrReopenAnsweredQuestions() throws Exception {
        step("去上海经福州两天", """
            {"changes":{"destination":"上海","via":[{"city":"福州","stayDays":2}]}}
            """);
        var updated=step("29号从广州市出发", """
            {"changes":{"via":[],"origin":"广州","travelDate":"2026-12-29","pending":"destination"},"reply":"去哪？"}
            """);
        assertEquals("上海",updated.path("destination").asText());
        assertFalse(updated.has("pending"));
        assertFalse(reply.path("reply").asText().contains("去哪"));
        assertEquals(2,updated.at("/via/0/stayDays").asInt());
        assertFalse(step("不经过福州了","{\"changes\":{\"via\":[]}}").has("via"));
    }

    @Test void supersededBatchIsNotCurrentAndNewSearchNamesTheOldFocus() throws Exception {
        var batch=json.readTree("""
                {"status":"MATCHED","candidates":[{"id":"only","plan":{"status":"MATCHED","trains":[]},
                 "fares":[{"seatType":"二等座","total":"90.00","missingPrices":0}]}]}
                """);
        step("查车","{\"candidateIds\":[\"only\"]}",batch);
        step("第一项","{\"focus\":{\"batch\":1,\"number\":1}}");
        assertTrue(reply.path("reply").asText().contains("90.00"));
        step("改成上午","{\"changes\":{\"earliest\":\"06:00\",\"latest\":\"11:59\"},\"candidateIds\":[\"only\"]}",batch);
        assertEquals(1,reply.at("/priorFocus/batch").asInt());
        for (var key:List.of("focus","missing"))
            assertThrows(AgentRejection.class,()->step("之前的方案","{\""+key+"\":{\"batch\":1,\"number\":"+(key.equals("focus")?1:2)+"}}"));
        step("再查一次","{\"candidateIds\":[\"only\"]}",batch);
        step("看看之前的首项","{\"focus\":{\"batch\":3,\"number\":1}}");
        step("换成上海出发","{\"changes\":{\"origin\":\"上海\"}}");
        assertThrows(AgentRejection.class,()->step("第一项","{\"focus\":{\"batch\":3,\"number\":1}}"));
        assertFalse(input.at("/task/last").has("options"));
        assertFalse(input.at("/task/previous").has("options"));
    }

    @Test void clearMustReferToTheConstraintAndPartialViaCannotLoseStopsOrStations() throws Exception {
        step("经福州南停两天、杭州停一天，预算500元", """
            {"changes":{"via":[{"city":"福州","arrivalStation":"福州南","stayDays":2},{"city":"杭州","stayDays":1}],"budget":"500.00"}}
            """);
        for (String quote:List.of("方案","取消停留"))
            assertThrows(AgentRejection.class,()->step(quote,"{\"changes\":{\"budget\":null},\"clear\":{\"budget\":\""+quote+"\"}}"));
        assertEquals(2,step("福州杭州仍然保留","{\"changes\":{\"via\":[]}}").path("via").size());
        String partial="{\"changes\":{\"via\":[{\"city\":\"福州\",\"stayDays\":2}]}}";
        assertThrows(AgentRejection.class,()->step("仍去福州",partial));
        assertEquals("福州南",step("不再去杭州",partial).at("/via/0/arrivalStation").asText());
        assertEquals(1,step("福州仍然停两天","{\"changes\":{\"via\":[]}}").path("via").size());
        assertEquals(1,step("不要取消福州","{\"changes\":{\"via\":[]}}").path("via").size());
        assertThrows(AgentRejection.class,()->step("不要取消预算限制","{\"changes\":{\"budget\":null},\"clear\":{\"budget\":\"取消预算限制\"}}"));
        assertFalse(step("取消预算限制","{\"changes\":{\"budget\":null},\"clear\":{\"budget\":\"取消预算限制\"}}").has("budget"));
    }

    @Test void numbersAreNotInterchangeableAcrossFields() throws Exception {
        assertThrows(AgentRejection.class,()->step("最多4个方案","{\"changes\":{\"budget\":\"4.00\"}}"));
        assertThrows(AgentRejection.class,()->step("8点30分出发","{\"changes\":{\"minimumTransferMinutes\":30}}"));
        step("换乘至少30分钟","{\"changes\":{\"minimumTransferMinutes\":30}}");
        for (String message:List.of("29号出发","2026-12-29","预算500元，29日走","29分钟"))
            assertThrows(AgentRejection.class,()->step(message,"{\"changes\":{\"budget\":\"29.00\"}}"));
        for (String message:List.of("8点出发","上午出发","上午八点出发","18:59出发"))
            assertThrows(AgentRejection.class,()->step(message,"{\"changes\":{\"earliest\":\"08:59\"}}"));
        assertThrows(AgentRejection.class,()->step("上午出发","{\"changes\":{\"earliest\":\"00:01\",\"latest\":\"00:02\"}}"));
        step("预算29.50元，8点30分出发","{\"changes\":{\"budget\":\"29.50\",\"earliest\":\"08:30\"}}");
        assertEquals("08:00",step("改成8点出发","{\"changes\":{\"earliest\":\"08:00\"}}").path("earliest").asText());
    }

    @Test void failedSourceNeverOverridesNewerCorrection() throws Exception {
        step("厦门出发","{\"changes\":{\"origin\":\"厦门\"}}");
        history.add(0,new Message(2,time,"改北京出发，预算500元","","invalid_response","{}"));
        assertThrows(AgentRejection.class,()->step("改广州出发","{\"changes\":{\"origin\":\"北京\"}}"));
        assertThrows(AgentRejection.class,()->step("现在预算400元","{\"changes\":{\"budget\":\"500.00\"}}"));
        assertEquals("广州",step("改广州出发","{\"changes\":{\"origin\":\"广州\",\"budget\":\"500.00\"}}").path("origin").asText());
    }
}
