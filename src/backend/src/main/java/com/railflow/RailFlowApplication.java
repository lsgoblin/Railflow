package com.railflow;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * RailFlow MVP backend.
 *
 * <p>Run modes are selected by Spring profile (see the backend README):
 * {@code schema} creates migration 1 on the authorised local database, {@code import}
 * performs the fixed GTFS import, and {@code web} serves the UI and its APIs.
 */
@SpringBootApplication
@MapperScan({"com.railflow.rail.mapper", "com.railflow.auth.mapper", "com.railflow.saved.mapper", "com.railflow.agent.mapper"})
public class RailFlowApplication {

    public static void main(String[] args) {
        SpringApplication.run(RailFlowApplication.class, args);
    }
}
