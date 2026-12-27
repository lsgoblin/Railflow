package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AgentRailServiceTest {
    final ObjectMapper json = new ObjectMapper();

    @Test void selectedReceiptMustRespectStationsDatesStaySeatAndTimeWindow() throws Exception {
        var resolver=mock(DatasetResolver.class);
        var row=new com.railflow.rail.model.DatasetRow();
        row.versionName="sample";
        when(resolver.resolveActive()).thenReturn(new DatasetResolver.Resolved(row,List.of()));
        var catalog=mock(CityCatalog.class);
        var cities=new HashMap<String,CityCatalog.CityDetail>();
        var stations=new HashMap<String,CityCatalog.Station>();
        Map.of("A","厦门","B","福州","C","杭州").forEach((id,name)->{
            var station=new CityCatalog.Station(id,new com.railflow.rail.dto.MvpDtos.Station(id,name,null,null,"WGS84",0),"test",id);
            stations.put(id,station);
            cities.put(id,new CityCatalog.CityDetail(new CityCatalog.City(id,name+"市","test",null,null,"WGS84",id,1,1),List.of(station)));
        });
        when(catalog.load(row)).thenReturn(new CityCatalog.Snapshot(1,cities,stations,Map.of()));
        var service=new AgentRailService(resolver,catalog,null);
        var args=json.readTree("""
            {"travelDate":"2026-12-28","nodes":[{"cityId":"A","departureStopId":"A"},{"cityId":"B","stayDays":2},{"cityId":"C"}],
            "earliest":"08:00","latest":"11:59","availableOnly":true,"seatType":"二等座"}
            """);
        var fields=json.readTree("""
            {"origin":"厦门","destination":"杭州","fromStation":"厦门站","via":[{"city":"福州","stayDays":2}],"travelDate":"2026-12-28",
            "earliest":"08:00","latest":"11:59","availableOnly":true,"seatType":"二等座"}
            """);
        service.verifyConditions(fields,args,"sample");
        for (String key:List.of("厦门站","杭州","12-28","08:00","11:59","二等座","福州","Days\":2","true")) {
            String replacement=key.equals("true")?"false":key.endsWith(":2")?"Days\":1":"不同";
            var modified=json.readTree(fields.toString().replace(key,replacement));
            assertThrows(ApiException.class,()->service.verifyConditions(modified,args,"sample"),key);
        }
    }

    @Test void arrivalDatePlusTwoAndPerSeatComparison() throws Exception {
        var f = new LivePlannerTest();
        var req = AgentRailService.request(json.readTree("""
                {"travelDate":"2026-12-25","nodes":[{"cityId":"A"},{"cityId":"B","stayDays":2},{"cityId":"C"}]}
                """));
        var first = f.train("T1", "A", "B", "2026-12-25T23:45", "2026-12-26T00:50", "12.20");
        var second = f.train("T2", "B", "C", "2026-12-28T01:10", "2026-12-28T02:10", "9.90");
        when(f.direct.search(any(), any(), eq(f.day), eq(true))).thenReturn(f.matched(first));
        when(f.direct.search(any(), any(), eq(LocalDate.of(2026,12,28)), eq(false))).thenReturn(f.matched(second));
        var route = f.planner.new Search(req, null, Map.of()).solve(0, f.day);
        var plan = LivePlanner.summarize(route, null, Set.of(), Set.of());
        var item = AgentRailService.candidate(plan, null);
        assertNotNull(item.id());
        assertEquals("22.10", item.fares().get(0).total());
        assertNull(plan.total());
        var missing = AgentRailService.candidate(plan, "一等座").fares().get(0);
        assertEquals(2, missing.missingPrices());
        assertNull(missing.total());
        assertNull(missing.knownSubtotal());
    }

    @Test void manualJoinerTakesOverWhenPlannerIsRevokedBeforeDispatch() throws Exception {
        var reserving = new CountDownLatch(1);
        var revoked = new AtomicBoolean();
        var api = new LiveRail(json,null,"fixture","https://v1.apizero.cn/api/train",20,5) {
            @Override void reserve() throws InterruptedException {
                reserving.countDown();
                while (!revoked.get()) Thread.sleep(5);
            }
            @Override Reply fetch(String type,String query) throws InterruptedException {
                if (!revoked.get()) return super.fetch(type,query);
                return decode(type,200,"{\"code\":0,\"data\":{\"type\":\"tickets\",\"trains\":[]}}".getBytes());
            }
        };
        var pending = CompletableFuture.runAsync(()->LiveRail.guarded(()->{
            if (revoked.get()) throw new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
        }, ()->api.get("tickets",Map.of())));
        var manual = new FutureTask<>(() -> api.get("tickets",Map.of()));
        var thread = new Thread(manual);
        try {
            assertTrue(reserving.await(2,TimeUnit.SECONDS));
            thread.start();
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (thread.getState() != Thread.State.WAITING && System.nanoTime()<end) Thread.sleep(5);
            assertEquals(Thread.State.WAITING,thread.getState());
        } finally { revoked.set(true); }
        assertInstanceOf(ApiException.class,assertThrows(ExecutionException.class,()->pending.get(2,TimeUnit.SECONDS)).getCause());
        assertSame(manual.get(2,TimeUnit.SECONDS), api.get("tickets",Map.of()));
    }

    @Test void changedDatasetCannotSpendRailBudget() {
        var resolver = mock(DatasetResolver.class);
        var row = new com.railflow.rail.model.DatasetRow();
        row.versionName = "after";
        when(resolver.resolveActive()).thenReturn(new DatasetResolver.Resolved(row,List.of()));
        var planner = mock(LivePlanner.class);
        var service = new AgentRailService(resolver,null,planner);
        assertEquals(ErrorCode.DATASET_NOT_ACTIVE,assertThrows(ApiException.class,()->
                service.execute("search_trains",json.createObjectNode(),()->{},"before")).code());
        verifyNoInteractions(planner);
    }

    @Test void inputsAreStrictAndCancellationDoesNotLeakToManualCaller() throws Exception {
        for (String extra : List.of("\"seatType\":null", "\"availableOnly\":1", "\"save\":true", "\"minimumTransferMinutes\":2.4")) {
            var body = json.readTree("{\"travelDate\":\"2026-12-25\",\"nodes\":[{\"cityId\":\"A\"},{\"cityId\":\"B\"}],"+extra+"}");
            assertThrows(ApiException.class, () -> AgentRailService.request(body));
        }
        var client = new LiveRail(json, null, "", "", 20, 5);
        assertThrows(IllegalStateException.class, () -> LiveRail.guarded(() -> { throw new IllegalStateException(); },
                () -> client.get("tickets",Map.of())));
        assertEquals("CONFIG", assertThrows(LiveRail.Failure.class, () -> client.get("tickets",Map.of())).getMessage());
    }
}
