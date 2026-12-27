package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.railflow.rail.mapper.DatasetMapper;
import com.railflow.rail.mapper.StationMapper;
import com.railflow.rail.mapper.TripMapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Fixed local GTFS, simulated stops only. Never calls the live provider. */
@EnabledIfEnvironmentVariable(named="RAILFLOW_TEST_TRACK_READONLY", matches="1")
class ReferenceTrackDatabaseTest {
    @Test void referenceTracksWithSimulatedStops() throws Exception {
        var db = new UnpooledDataSource("com.mysql.cj.jdbc.Driver",System.getenv("DB_URL"),
                System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"));
        var config = new Configuration(new Environment("readonly",new JdbcTransactionFactory(),db));
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(DatasetMapper.class);
        config.addMapper(StationMapper.class);
        config.addMapper(TripMapper.class);
        try (var session = new SqlSessionFactoryBuilder().build(config).openSession()) {
            session.getConnection().setReadOnly(true);
            var datasets = new DatasetResolver(session.getMapper(DatasetMapper.class),null);
            var catalog = new CityCatalog(session.getMapper(StationMapper.class));
            var trips = session.getMapper(TripMapper.class);
            var json = new ObjectMapper();
            var api = mock(LiveRail.class);
            var service = new LiveTrack(new LiveDirect(api,datasets,catalog),trips,new GeometryService(datasets,trips,null,json));
            var dataset = datasets.resolveActive().row();
            assertNull(trips.findTrip(dataset.id,"58000G520400"));
            assertEquals(List.of(new TripMapper.TripEndpoints("6u000G520405","湛江北","广州")),
                    trips.findTrainEndpoints(dataset.id,"G5204"));
            var train = new LiveDirect.Train("G5204","58000G520400","XMS","FZS","厦门","福州",
                    OffsetDateTime.parse("2026-12-28T06:29+08:00"),OffsetDateTime.parse("2026-12-28T08:15+08:00"),
                    true,List.of(),null,null,null);
            var data = (ObjectNode) json.readTree("""
                    {"train_no":"58000G520400","date":"2026-12-28","stops":[
                    {"station_no":1,"station_name":"厦门","is_enabled":true,"start_time":"06:29"},
                    {"station_no":2,"station_name":"厦门北","is_enabled":true,"arrive_time":"06:51","start_time":"06:53"},
                    {"station_no":3,"station_name":"泉州东","is_enabled":true,"arrive_time":"07:18","start_time":"07:19"},
                    {"station_no":4,"station_name":"福州南","is_enabled":true,"arrive_time":"07:57","start_time":"08:00"},
                    {"station_no":5,"station_name":"福州","is_enabled":true,"arrive_time":"08:15"}]}
                    """);
            when(api.get("stops",Map.of("date","2026-12-28","train_no",train.trainNo(),"from","XMS","to","FZS")))
                    .thenReturn(new LiveRail.Reply(data,null));
            var full = service.track(train);
            assertNull(full.reason());
            assertEquals("L3",full.matchLevel());
            var line = full.geometry();
            assertEquals("58000G51040A",line.tripId());
            assertEquals("G5104",TripService.trainName(trips.findTrip(dataset.id,line.tripId())));
            assertEquals("shape-2057",line.shapeId());
            assertEquals("XMS",line.fromStopId());
            assertEquals("FZS",line.toStopId());
            assertEquals("READY",line.status());
            System.out.printf("%s %s %s raw=%d clipped=%d offsets=%.2f/%.2f m%n",line.datasetVersion(),line.tripId(),
                    line.shapeId(),trips.findShapePoints(dataset.id,line.shapeId()).size(),line.points().size(),
                    line.fromDistanceMeters(),line.toDistanceMeters());

            // Reuse the same full itinerary for the three subsegments, not their shorter stop lists.
            assertEquals(329,line.points().size());
            for (var from : List.of(0,1)) for (var to : List.of(3,4)) {
                if (from==0 && to==4) continue;
                var start = full.stops().get(from);
                var end = full.stops().get(to);
                var ride = new LiveDirect.Train(train.trainCode(),train.trainNo(),from==0?"XMS":"XKS",to==4?"FZS":"FYS",
                        start.name(),end.name(),OffsetDateTime.parse("2026-12-28T"+start.departure()+"+08:00"),
                        OffsetDateTime.parse("2026-12-28T"+end.arrival()+"+08:00"),true,List.of(),null,null,null);
                when(api.get("stops",Map.of("date","2026-12-28","train_no",ride.trainNo(),
                        "from",ride.fromCode(),"to",ride.toCode()))).thenReturn(new LiveRail.Reply(data,null));
                var detail = service.track(ride);
                assertEquals("L3",detail.matchLevel());
                assertNull(detail.reason(),ride.fromCode()+"→"+ride.toCode());
                assertEquals(full.stops().subList(from,to+1),detail.stops());
                var segment = detail.geometry();
                assertEquals(line.tripId(),segment.tripId());
                assertEquals(line.shapeId(),segment.shapeId());
                assertEquals(ride.fromCode(),segment.fromStopId());
                assertEquals(ride.toCode(),segment.toStopId());
                assertEquals("GTFS",segment.sourceType());
                assertEquals(from==0?6.116:110.264,segment.fromDistanceMeters(),0.001);
                assertEquals(to==4?9.139:95.187,segment.toDistanceMeters(),0.001);
                assertTrue(segment.points().size()<line.points().size());
            }

            // Hypothetical onward stop: the five stations are now only the passenger segment.
            data.withArray("stops").addObject().put("station_no",6).put("station_name","延伸站").put("is_enabled",false);
            var part = service.track(train);
            assertEquals("L4",part.matchLevel());
            assertNull(part.reason());
            assertEquals(full.stops(),part.stops());
            assertEquals(line.tripId(),part.geometry().tripId());
            assertTrue(LiveTrack.sameDirection(line.points(),part.geometry().points()));

            // A real intermediate stop of the historical namesake must not veto different endpoints.
            var old = trips.findStopTimes(dataset.id,"6u000G520405");
            assertTrue(old.size()>2);
            data.withArray("stops").addObject().put("station_no",7).put("station_name",old.get(1).stopName);
            data.withArray("stops").addObject().put("station_no",8).put("station_name","模拟终站");
            var overlap = service.track(train);
            assertEquals("L4",overlap.matchLevel());
            assertNull(overlap.reason());
            assertEquals(line.tripId(),overlap.geometry().tripId());

            var missing = new LiveDirect.Train("D8335","71000D833519","NFZ","FBZ","南宁东","防城港北",
                    null,null,true,List.of(),null,null,null);
            var twoStops = List.of(new LiveTrack.Stop("南宁东","----","19:35"),new LiveTrack.Stop("防城港北","20:26","----"));
            var original = service.match(dataset.id,dataset.versionName,missing,twoStops,0,1,null);
            assertEquals("L3",original.matchLevel());
            assertNull(original.reason());
            assertEquals("shape-4962",original.geometry().shapeId());
            assertEquals(157,original.geometry().points().size());
        }
    }
}
