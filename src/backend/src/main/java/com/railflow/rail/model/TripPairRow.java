package com.railflow.rail.model;

/** One ordered board/alight stop pair of a trip, with the service identifier. */
public class TripPairRow {

    public String tripId;
    public String routeId;
    public String serviceId;
    public String tripShortName;
    public String routeShortName;
    public String shapeId;

    public int boardSequence;
    public String boardStopId;
    public String boardStopName;
    public String boardArrivalTime;
    public String boardDepartureTime;
    public int boardArrivalSeconds;
    public int boardDepartureSeconds;

    public int alightSequence;
    public String alightStopId;
    public String alightStopName;
    public String alightArrivalTime;
    public String alightDepartureTime;
    public int alightArrivalSeconds;
    public int alightDepartureSeconds;


}
