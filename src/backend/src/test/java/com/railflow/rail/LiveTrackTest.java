package com.railflow.rail;

import org.junit.jupiter.api.Test;
import java.util.List;
import com.railflow.rail.dto.MvpDtos;
import com.railflow.rail.mapper.TripMapper;
import com.railflow.rail.model.StopTimeRow;
import com.railflow.rail.model.TripRow;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class LiveTrackTest {
    @Test void numberMatchesDespiteCodeChangeButCannotOverrideRouteOrStation() {
        var trips = mock(TripMapper.class);
        var geometry = mock(GeometryService.class);
        var service = new LiveTrack(null,trips,geometry);
        var train = new LiveDirect.Train("G8293","5f000G829602","SZH","SHH","苏州","上海",
                null,null,true,List.of(),null,null,null);
        var trip = new TripRow();
        trip.tripId = train.trainNo();
        trip.tripShortName = "G8296";
        var local = List.of(stop(1,"WXH","无锡"),stop(2,"SZH","苏州"),
                stop(3,"KNH","昆山南"),stop(4,"SHH","上海"));
        var names = List.of("无锡","苏州","昆山南","上海");
        when(trips.findStopTimes(1,trip.tripId)).thenReturn(local);
        var line = mock(MvpDtos.SegmentGeometry.class);
        when(geometry.clipTrip(1,"test",trip.tripId,trip,local,1,3,null)).thenReturn(line);
        assertSame(line,service.verifiedTrip(1,"test",train,trip,names,1,3));
        assertNull(service.verifiedTrip(1,"test",train,trip,names,3,1));
        assertNull(service.verifiedTrip(1,"test",train,trip,List.of("无锡","苏州","昆山","上海"),1,3));
        local.get(1).stopId = "OTHER";
        assertNull(service.verifiedTrip(1,"test",train,trip,names,1,3));
        local.get(1).stopId = "SZH";
        trip.tripId = "other";
        assertNull(service.verifiedTrip(1,"test",train,trip,names,1,3));
    }

    private static StopTimeRow stop(int sequence, String code, String name) {
        var row = new StopTimeRow();
        row.stopSequence = sequence;
        row.stopId = code;
        row.stopName = name;
        return row;
    }

    @Test void orderedAndUnique() {
        var names = List.of("甲","乙","丙");
        assertTrue(LiveTrack.sameRoute(names,names,1,2));
        assertFalse(LiveTrack.sameRoute(names,names,2,1));
        assertFalse(LiveTrack.sameRoute(names,List.of("甲","丁","丙"),0,2));
        var loop = List.of("甲","乙","甲");
        assertFalse(LiveTrack.sameRoute(loop,loop,0,2));
        assertFalse(LiveTrack.sameRoute(names,List.of(),0,2));
    }
}
