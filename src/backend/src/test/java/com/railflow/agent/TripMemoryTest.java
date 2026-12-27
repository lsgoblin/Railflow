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

    @Test void detourKeepsTaskAndPreferenceIsNotARailwayAssertion() throws Exception {
        var task=step("中途在福州停两天", """
            {"changes":{"pending":"destination","via":[{"city":"福州","stayDays":2}]},"reply":"停两天也好。之后往哪走？"}
            """);
        assertEquals(task,step("先聊聊福州吧", "{\"reply\":\"头一天慢慢逛三坊七巷，第二天去西湖公园。\\n更想看老建筑，还是散步？\"}"));
        assertEquals("头一天慢慢逛三坊七巷，第二天去西湖公园。\n更想看老建筑，还是散步？",reply.path("reply").asText());
        step("想出去走走","{\"reply\":\"山上值得去一趟，顺路可以逛一逛古街。\"}");
        assertThrows(AgentRejection.class,()->step("查车","{\"reply\":\"只有一趟列车。\"}"));
        assertThrows(AgentRejection.class,()->step("查车","{\"reply\":\"去一趟车站后还有三班车。\"}"));
        for (String preference:List.of("价格最低","给我一个价格最便宜的方案")) {
            var fields=step(preference,"{\"changes\":{\"pricePreference\":\""+preference+"\"},\"reply\":\"我会优先考虑开销。\"}");
            assertEquals(preference,fields.path("pricePreference").asText());
            assertFalse(fields.has("budget"));
        }
        assertThrows(AgentRejection.class,()->step("看看吧","{\"changes\":{\"pricePreference\":\"最低价\"}}"));
        for (String claim:List.of("这个方案价格最低。","这班车九点出发。","可以去公园。还有票。","从北京南站发车。","【2】","历史批次 10 的方案 2。"))
            assertThrows(AgentRejection.class,()->step("试试","{\"reply\":\""+claim+"\"}"),claim);
    }

    @Test void ordinaryActivityDurationsAreNotTimetables() throws Exception {
        for (String text:List.of("不必画满一张，画个轮廓也行。","你们可以一人画一张，互相交换。","一起站在岸边，花十分钟看一看。","画到一半，给自己留五分钟。"))
            step("有什么主意？","{\"reply\":\""+text+"\"}");
        for (String text:List.of("这班仅余一张。","一张都买不到了。","二等座还有一张。","库存充足，可以各买一张。","两点出发。","十分钟能赶上。"))
            assertThrows(AgentRejection.class,()->step("别猜","{\"reply\":\""+text+"\"}"),text);
        for (String text:List.of("错峰吃基本不用等。","周末去肯定不用排队。","现在人很少。","今天一定开门。","这趟车下午一点就到。"))
            assertThrows(AgentRejection.class,()->step("来得及吗","{\"reply\":\""+text+"\"}"),text);
        step("人多吗","{\"reply\":\"我无法核实现场客流，别假设错峰就不用排队。\"}");
        for (String text:List.of("闭上眼睛听三十秒，再说出最先听到的声音。","两个人各用一分钟描述一扇窗。","找个地方坐十分钟，听听身边的声音。",
                "主要区别有两点：外形和演奏姿势。","琴颈低一点，右手靠近面板。","最直观的一点是姿势。","坐在廊下，安静听半分钟。",
                "走累了可以停下，花几分钟拍一张合影。","每个点只画五分钟，另一位去找下一处风景。","两个人各拿一张纸，边走边画。")) {
            step("来个小游戏","{\"reply\":\""+text+"\"}");
            assertEquals(text,reply.get("reply").textValue());
        }
        for (String text:List.of("坐十分钟就能到站。","走三分钟到车站。","离发车还有十分钟。","开车前一分钟停止检票。","等一分钟就有车。","车程只要三十秒。",
                "上午十点开门。","推荐这趟，两点就能到。","十四点整出发。","中午一点，进站。","就剩两张。","单程二十块。",
                "步行到目的地要十分钟。","向东走两分钟就到。","检票口还得等五分钟。","换乘只需十分钟。"))
            assertThrows(AgentRejection.class,()->step("猜猜","{\"reply\":\""+text+"\"}"),text);
    }

    @Test void longProseIsExcerptedOnlyForContextAndDoesNotReviveFailedRequests() throws Exception {
        var old=new Message(1,time,"未完成的要求","失败","invalid_response","{}");
        history.add(old);
        String full="白墙黛瓦，沿着小巷走一走，看看屋檐下的木雕和窗边的花格。".repeat(7);
        step("随便走走呢？","{\"reply\":\""+full+"\"}");
        assertEquals(full,reply.path("reply").asText());
        step("哪里有木雕？","{\"reply\":\"可以留意门窗。\"}");
        assertEquals(1,input.path("history").size());
        assertTrue(input.at("/history/0/replyExcerpts/0").asText().contains("木雕"));
        assertFalse(input.toString().contains(full));
    }

    @Test void repeatedWireFieldsMustAgreeAndRemainSubjectToReceiptChecks() throws Exception {
        var decision="{\"changes\":{\"highlight\":\"x\",\"candidateIds\":[\"x\"]},\"candidateIds\":[\"x\"]}";
        var batch=json.readTree("{\"status\":\"MATCHED\",\"candidates\":[{\"id\":\"x\",\"plan\":{\"status\":\"MATCHED\"}}]}");
        step("看看这项",decision,batch);
        assertEquals(1,reply.path("highlight").asInt());
        assertFalse(memory.current().has("candidateIds"));
        assertThrows(AgentRejection.class,()->step("看看",decision.replace("x","y"),batch));
        assertThrows(AgentRejection.class,()->step("看看",decision.replaceFirst("x","y"),batch));
        assertThrows(AgentRejection.class,()->step("看看",decision.replaceFirst("\\[\"x\"\\]","[\"y\"]"),batch));
        assertThrows(AgentRejection.class,()->step("看看",decision));
    }

    @Test void anUnrelatedFollowUpIsNotANewFarePreferenceEvenWhenQuotedExactly() throws Exception {
        step("我只考虑总价，尽量便宜","{\"changes\":{\"pricePreference\":\"尽量便宜\"}}");
        var unchanged=step("还有没有其他合适的选择？","{\"changes\":{\"pricePreference\":\"还有没有其他合适的选择？\"}}");
        assertEquals("尽量便宜",unchanged.path("pricePreference").asText());
        var revised=step("不必最便宜，贵点也行","{\"changes\":{\"pricePreference\":\"贵点也行\"}}");
        assertEquals("贵点也行",revised.path("pricePreference").asText());
    }

    @Test void defaultStayCannotReplaceAnExplicitDuration() throws Exception {
        var shortStop="{\"changes\":{\"via\":[{\"city\":\"福州\",\"stayDays\":1}]}}";
        assertThrows(AgentRejection.class,()->step("福州只是中间一站，我想在那儿待两天。",shortStop));
        assertThrows(AgentRejection.class,()->step("经福州停12天",shortStop));
        assertEquals(1,step("明天去福州，中途停一下",shortStop).at("/via/0/stayDays").asInt());
    }

    @Test void companionFragmentsMustBeOneContiguousQuotation() throws Exception {
        var delta="{\"changes\":{\"constraints\":[\"带着老人\",\"不想换站\"]}}";
        assertEquals("带着老人，不想换站",step("这次带着老人，不想换站。",delta).path("constraints").asText());
        assertThrows(ApiException.class,()->step("带着朋友，不想换站",delta.replace("老人","孩子")));
        assertThrows(ApiException.class,()->step("带着孩子，但并没有说不想换站",delta.replace("老人","孩子")));
        assertThrows(ApiException.class,()->step("这班车还有票","{\"changes\":{\"constraints\":[\"这班车还有票\"]}}"));
    }

    @Test void focusSurvivesQuotedPreferenceButNotChangedWindow() throws Exception {
        var batch=json.readTree("""
            {"status":"MATCHED","candidates":[{"id":"v","plan":{"status":"MATCHED","trains":[
              {"trainCode":"V528","from":"广州白云","to":"上海松江","departureAt":"2026-12-29T08:18:00+08:00","arrivalAt":"2026-12-30T03:46:00+08:00"}]},"fares":[]}]}
            """);
        step("广州到上海","{\"candidateIds\":[\"v\"]}",batch);
        String focus="\"focus\":{\"batch\":1,\"number\":1}";
        step("看看这个","{"+focus+"}");
        var fields=step("我想上午出发","{"+focus+",\"changes\":{\"timePreference\":\"上午出发\"},\"reply\":\"原本就是上午出发，凌晨抵达。\"}");
        assertEquals("上午出发",fields.path("timePreference").textValue());
        assertFalse(fields.has("earliest"));
        assertTrue(reply.path("reply").asText().endsWith("原本就是上午出发，凌晨抵达。"));
        assertThrows(AgentRejection.class,()->step("再晚一点","{"+focus+",\"changes\":{\"earliest\":\"09:00\"}}"));
        assertThrows(AgentRejection.class,()->step("改成下午","{"+focus+",\"changes\":{\"earliest\":\"12:00\"}}"));
        assertThrows(AgentRejection.class,()->step("到达呢","{"+focus+",\"reply\":\"上午抵达。\"}"));
        assertThrows(AgentRejection.class,()->step("上午呢","{"+focus+",\"reply\":\"上午出发能避开夜间赶路。\"}"));
        assertThrows(AgentRejection.class,()->step("能晚一点吗","{"+focus+",\"reply\":\"到站时间也会跟着往后推。\"}"));
        step("能晚一点吗","{"+focus+",\"reply\":\"现在本来就是上午出发。你希望大概几点走？\"}");
        step("改成上午出发","{"+focus+",\"reply\":\"原方案已是上午出发。你想更早一点，还是晚一点走？\"}");
        assertTrue(reply.path("reply").asText().contains("你想更早一点"));
        step("想改时间","{"+focus+",\"reply\":\"原方案已是上午出发。您希望更早一些还是晚一些？\"}");
        assertTrue(reply.path("reply").asText().contains("更早一些"));
        for (String bad:List.of("原方案更早出发。","想选更早出发的这班车吗？","想更早一点就坐最早的这班车。"))
            assertThrows(AgentRejection.class,()->step("改时间","{"+focus+",\"reply\":\""+bad+"\"}"));
        assertThrows(AgentRejection.class,()->step("查了吗","{"+focus+",\"reply\":\"我重新查了。\"}"));
        assertThrows(AgentRejection.class,()->step("路况呢","{"+focus+",\"reply\":\"下午到站后正好赶上晚高峰。\"}"));
        assertThrows(AgentRejection.class,()->step("路况呢","{"+focus+",\"reply\":\"到站时路况畅通。\"}"));
        for (String unsupported:List.of("那个时段公交和地铁班次少。","凌晨到站后地铁和公交多半还没开。","地铁已经停运了。",
                "广州白云离市区不近。","上海松江距离市中心很远。","离市区比原站远一些。","到市区还有一段。"))
            assertThrows(AgentRejection.class,()->step("接驳呢","{"+focus+",\"reply\":\""+unsupported+"\"}"),unsupported);
        step("接驳呢","{"+focus+",\"reply\":\"可以先核实车站到住处的距离。\"}");
        step("接驳呢","{"+focus+",\"reply\":\"建议出发前核实公交和地铁的运营时间。\"}");
        step("路况呢","{"+focus+",\"reply\":\"我不能核实路况，建议出站前确认接驳。\"}");
        step("什么时候走","{"+focus+",\"reply\":\"这趟车上午出发，凌晨到达，记得确认接驳。\"}");
        assertTrue(reply.path("reply").asText().contains("记得确认接驳"));
        assertThrows(AgentRejection.class,()->step("什么时候走","{"+focus+",\"reply\":\"这趟车下午出发，凌晨到达。\"}"));
    }

    @Test void stopoverIsNotAnImmediateTransfer() throws Exception {
        var options=json.readTree("""
            [{"segments":[{"from":"甲","to":"乙","trainCode":"A","departureAt":"2026-12-28T22:00:00+08:00","arrivalAt":"2026-12-29T06:00:00+08:00"},
              {"from":"乙","to":"丙","trainCode":"B","departureAt":"2026-12-31T05:00:00+08:00","arrivalAt":"2026-12-31T10:00:00+08:00"}]}]
            """);
        var task=json.createObjectNode();
        var choice=new AgentResult.Choice(json.createObjectNode(),options,options,null,1);
        var alternatives=json.createArrayNode().add(options.get(0)).add(options.get(0).deepCopy());
        ((ObjectNode)alternatives.at("/1/segments/0")).put("to","乙南");
        var other=new AgentResult.Choice((ObjectNode)json.readTree("{\"focus\":{\"batch\":5,\"number\":1}}"),alternatives,alternatives,null,1);
        var brief=RailProse.brief(other,task,"另一个呢？");
        RailProse.contrast(brief,other,json.readTree("{\"focus\":{\"batch\":5,\"number\":2}}"));
        assertEquals("不同站 → 同站",brief.at("/相较刚才讨论的选项/途中站点关系").textValue());
        assertFalse(brief.toString().contains("乙南"));
        assertEquals(2,RailProse.brief(choice,task,"哪天走？").at("/所谈方案/1/距上一段抵达相隔自然日").asInt());
        for (var bad:List.of("中转不用过夜。","直接按同站换乘走。","第二天到站后直接换乘。","第二天再从容去车站。","中间留了整两天。"))
            assertThrows(AgentRejection.class,()->choice.finish(json.createObjectNode().put("reply",bad),task),bad);
        assertTrue(choice.finish(json.createObjectNode().put("reply","离开前再确认好行李和证件。"),task).path("reply").asText().contains("相隔2天"));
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
             {"changes":{"via":null,"pending":null,"pricePreference":"经济"},"candidateIds":["first","second"],"highlight":"first","compareSeat":"二等座","reply":"按你的偏好，先把到站接驳也算进去。"}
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
        step("第二个方案呢？","{\"focus\":{\"batch\":5,\"number\":2},\"reply\":\"可以对照到站后的安排。\"}");
        assertTrue(reply.get("reply").asText().contains("广州南 → 上海虹桥"));
        assertTrue(reply.get("reply").asText().contains("历史二等座公布价 ¥90.00（本次2项中有2项全程报价完整，比最低价高 ¥10.00）"));
        assertTrue(reply.get("reply").asText().contains("¥80.00"));
        assertEquals("second",input.at("/task/last/options/1/id").asText());
        var choice=AgentResult.select(json,(ObjectNode)json.readTree("{\"focus\":{\"batch\":5,\"number\":2}}"),null,memory);
        var brief=RailProse.brief(choice,memory.current(),"另一项呢？");
        RailProse.contrast(brief,choice,input.path("task"));
        assertTrue(brief.at("/相较刚才讨论的选项/起点上车站改变").asBoolean());
        assertTrue(brief.at("/相较刚才讨论的选项/终点下车站改变").asBoolean());
        assertFalse(brief.toString().contains("G1"));
        var stale=json.createObjectNode();
        RailProse.contrast(stale,choice,json.readTree("{\"focus\":{\"batch\":9,\"number\":1}}"));
        assertTrue(stale.isEmpty());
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
        assertEquals("本次没有第二项。",reply.path("reply").asText());
        assertEquals(2,reply.at("/missing/number").intValue());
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

    @Test void exactToolEchoIsNotAConditionAndCannotOverrideTheRequest() throws Exception {
        var query=json.readTree("""
            {"travelDate":"2026-12-28","nodes":[{"cityId":"A"},{"cityId":"B"}]}
            """);
        var batch=json.createObjectNode().put("receipt","R1").set("query",query);
        var next=new TripMemory(json,stored,1);
        var patch=(ObjectNode)json.readTree("""
            {"changes":{"origin":"厦门","destination":"福州","receipt":"R1","dateQuote":"明天"}}
            """);
        var delta=(ObjectNode)patch.path("changes");
        delta.set("nodes",query.path("nodes"));
        var changed=patch.deepCopy();
        ((ObjectNode)changed.at("/changes/nodes/0")).put("cityId","X");
        assertThrows(AgentRejection.class,()->next.bindQuery(changed,batch,null));
        next.bindQuery(patch,batch,null);
        var input=json.createObjectNode().put("message","厦门去福州，明天走").put("today","2026-12-27");
        next.prepare(input,patch);
        next.apply(patch);
        next.checkSources(input,patch,batch);
        assertEquals(3,next.current().size());
        patch.put("dateQuote","昨天");
        assertThrows(AgentRejection.class,()->next.checkSources(input,patch,batch));
    }

    @Test void implicitOriginCanBeRecoveredOnlyFromContiguousUncommittedMessages() throws Exception {
        history.add(new Message(1,time,"厦门去福州，明天走。","错误","invalid_response","{}"));
        var fields=step("再查一遍吧","{\"changes\":{\"origin\":\"厦门\",\"destination\":\"福州\"}}");
        assertEquals("厦门",fields.path("origin").textValue());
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
        assertThrows(AgentRejection.class,()->step("中途在长沙停三天", """
            {"changes":{"pending":"destination","via":[{"city":"长沙","stayDays":3}]},"reply":"G123 已售罄。"}
            """));
        assertThrows(AgentRejection.class,()->step("测试","{\"changes\":{\"pending\":\"随便\"},\"reply\":\"G123 有票\"}"));
        assertThrows(AgentRejection.class,()->step("测试","{\"changes\":{\"pending\":[\"destination\"]}}"));
    }

    @Test void answeredAliasesAndSameTurnQuestionsAreCleared() throws Exception {
        step("去上海","{\"changes\":{\"destination\":\"上海\",\"pending\":\"出发日期\"}}");
        assertFalse(step("29号","{\"changes\":{\"travelDate\":\"2026-12-29\"}}").has("pending"));
        assertThrows(AgentRejection.class,()->step("30号出发","{\"changes\":{\"travelDate\":\"2026-12-30\",\"pending\":\"travelDate\"},\"reply\":\"哪天出发？\"}"));
        assertFalse(step("30号出发","{\"changes\":{\"travelDate\":\"2026-12-30\",\"pending\":\"travelDate\"}}").has("pending"));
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
            {"changes":{"via":[],"origin":"广州","travelDate":"2026-12-29","pending":"destination"},"reply":"保留原来的目的地。"}
            """);
        assertEquals("上海",updated.path("destination").asText());
        assertFalse(updated.has("pending"));
        assertFalse(reply.path("reply").asText().contains("去哪"));
        assertEquals(2,updated.at("/via/0/stayDays").asInt());
        assertFalse(step("不经过福州了","{\"changes\":{\"via\":[]}}").has("via"));
    }

    @Test void recheckProjectionIsScopedAndDoesNotPromoteComparisonToSeatFilter() throws Exception {
        var batch=json.readTree("""
            {"status":"MATCHED","compareSeat":"二等座","query":{"travelDate":"2026-12-28","nodes":[{"cityId":"X"},{"cityId":"Y"}]},
             "candidates":[{"id":"train","plan":{"status":"MATCHED","trains":[]},"fares":[{"seatType":"二等座","total":"90.00","missingPrices":0}]}]}
            """);
        step("查看价格","{\"candidateIds\":[\"train\"]}",batch);
        step("问问接驳","{}");
        assertEquals("二等座",input.at("/task/recheckArgs/compareSeat").textValue());
        var reference=input.at("/task/last/options/0/focus");
        assertEquals(1L,reference.path("batch").longValue());
        assertEquals(1,reference.path("number").intValue());
        assertEquals("train",memory.options(reference).get(0).path("id").asText());
        assertFalse(memory.trip().at("/last/options/0").has("focus"));
        assertEquals(batch.at("/query/nodes"),input.at("/task/recheckArgs/nodes"));
        assertFalse(input.at("/task/recheckArgs").has("seatType"));
        assertFalse(memory.trip().at("/last/query").has("compareSeat"));
        step("换杭州出发","{\"changes\":{\"origin\":\"杭州\"}}");
        step("帮我看看","{}");
        assertFalse(input.path("task").has("recheckArgs"));
    }

    @Test void supersededBatchIsNotCurrentAndNewSearchNamesTheOldFocus() throws Exception {
        var batch=json.readTree("""
                {"status":"MATCHED","candidates":[{"id":"only","plan":{"status":"MATCHED","trains":[]},
                 "fares":[{"seatType":"二等座","total":"90.00","missingPrices":0}]}]}
                """);
        step("查车","{\"candidateIds\":[\"only\"]}",batch);
        step("第一项","{\"focus\":{\"batch\":1,\"number\":1},\"reply\":\"也要考虑进站换乘的时间。\",\"compareSeat\":\"二等座\"}");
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
