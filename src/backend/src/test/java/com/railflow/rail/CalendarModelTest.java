package com.railflow.rail;

import com.railflow.rail.mapper.TimetableMapper.ServiceDay;
import com.railflow.rail.mapper.TimetableMapper.ServiceSize;
import com.railflow.rail.model.DatasetRow;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CalendarModelTest {
    private static final LocalDate FIRST = LocalDate.of(2027,12,1);
    private static final LocalDate LAST = FIRST.plusDays(90);

    private CalendarModel.Rule classify(String days) {
        Map<LocalDate,String> entries = new HashMap<>();
        for (int i=0;i<days.length();i++) if (days.charAt(i)=='1') entries.put(FIRST.plusDays(i),"ORIGINAL");
        return CalendarModel.classify(FIRST,LAST,entries,1);
    }

    @Test void shortestPeriodsAndPhaseAcrossLeapDay() {
        var everyday=classify("1".repeat(91));
        assertEquals("A1",everyday.grade());
        assertTrue(everyday.matches(LAST.plusDays(14)));
        var weekly=classify("1000011".repeat(13));
        assertEquals("A2",weekly.grade());
        for (int i=0;i<14;i++) assertEquals(i%7==0 || i%7>=5,weekly.matches(LAST.plusDays(i+1)));
        var alternate=classify("10".repeat(45)+"1");
        assertEquals("A3",alternate.grade());
        assertEquals(LocalDate.of(2028,2,29),LAST);
        assertFalse(alternate.matches(LAST.plusDays(1)));
        assertTrue(alternate.matches(LAST.plusDays(2)));
        assertEquals("10000000000001",CalendarModel.period("10000000000001".repeat(4)));
        assertFalse(classify("100".repeat(30)+"1").eligible());
    }

    @Test void recentPatternMustPassEveryHeldOutDay() {
        String period="0010100".repeat(8);
        assertTrue(CalendarModel.validateB(period));
        assertFalse(CalendarModel.validateB(period.substring(0,55)+"1"));
        assertFalse(CalendarModel.validateB("10".repeat(28)));
        var recent=classify("0".repeat(35)+period);
        assertEquals("B",recent.grade());
        assertTrue(recent.matches(LAST.plusDays(3)));
        assertEquals("C",classify("0".repeat(49)+"1".repeat(42)).grade());
        assertEquals("E",classify("0".repeat(63)+"1".repeat(28)).grade());
        var ended=classify("1".repeat(24)+"0".repeat(67));
        assertEquals("D",ended.grade());
        assertFalse(ended.eligible());
    }

    @Test void unverifiedVersionNeverExtendsAndHonoursExclusions() {
        var row=new DatasetRow();
        row.coverageStart=FIRST;
        row.coverageEnd=LAST;
        var days=FIRST.datesUntil(LAST.plusDays(1)).map(date -> {
            var entry=new ServiceDay();
            entry.serviceId="s";
            entry.serviceDate=date;
            if (date.equals(FIRST)) entry.exceptionType=2;
            return entry;
        }).toList();
        var model=new CalendarModel(row,days,List.of(new ServiceSize("s",5)));
        assertFalse(model.info.simulationEnabled());
        assertEquals(90,model.days.size());
        assertNull(model.source("s",FIRST));
        assertEquals("ORIGINAL",model.source("s",LAST));
        assertNull(model.source("s",LAST.plusDays(1)));
        assertEquals(LAST,model.info.planningEnd());
        assertThrows(IllegalStateException.class,()->new CalendarModel(row,List.of(days.get(0),days.get(0)),List.of()));
    }
}
