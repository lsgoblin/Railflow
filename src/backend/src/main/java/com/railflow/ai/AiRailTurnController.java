package com.railflow.ai;

import com.railflow.ai.AiRailTurnService.AuthorizedTurn;
import com.railflow.auth.SessionAccess;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.rail.AiRailTools.Alternative;
import com.railflow.rail.AiRailTools.Boundary;
import com.railflow.rail.AiRailTools.ContinueWhen;
import com.railflow.rail.AiRailTools.Operation;
import com.railflow.rail.CityPlanner.Request;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("web")
class AiRailTurnController {
    private static final String PATH = "/api/ai/rail-turn";
    private final AiRailTurnService service;
    private final AiRailTurnService.Advisor advisor;
    private final AiRailTurnService.Recommender recommender;
    private final Clock clock;
    private final ConcurrentHashMap<TurnKey, Control> turns = new ConcurrentHashMap<>();

    @Autowired
    AiRailTurnController(AiRailTurnService service, AiIntentService model) {
        this(service, model::adviseRail, model::recommendRail, Clock.systemUTC());
    }

    AiRailTurnController(AiRailTurnService service, AiRailTurnService.Advisor advisor, Clock clock) {
        this(service, advisor, null, clock);
    }

    private AiRailTurnController(AiRailTurnService service, AiRailTurnService.Advisor advisor,
                                 AiRailTurnService.Recommender recommender, Clock clock) {
        this.service = service;
        this.advisor = advisor;
        this.recommender = recommender;
        this.clock = clock;
    }

    @PostMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<AiRailTurnService.Result> run(@RequestBody Input input, HttpServletRequest connection) {
        AiController.requireLocal(connection);
        UUID id = requestId(input.requestId());
        if (input.itineraryVersion() == null || input.itineraryVersion() < 0 || input.operation() == null ||
                input.boundary() == null || input.primary() == null || input.remainingCalls() == null ||
                input.remainingCalls() < 0 || input.deadlineEpochMs() == null ||
                (input.targetTrip() != null && input.targetTrip() < 1) ||
                (input.totalDays() != null && input.totalDays() < 1) ||
                (input.preference() != null && (input.preference().isBlank() || input.preference().length() > 120))) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }
        Instant now = clock.instant();
        discardExpired(now);
        var key = new TurnKey(SessionAccess.requestOwner(connection), id);
        var control = new Control(now.plusSeconds(AiRailTurnBudget.MAX_DURATION_SECONDS));
        Control previous = turns.putIfAbsent(key, control);
        if (previous != null) {
            String stopped = previous.reason().get();
            if (stopped == null) throw new ApiException(ErrorCode.AI_BUSY);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new AiRailTurnService.Result(
                    input.requestId(), 0, null, null, AiRailDecision.Action.END, stopped, List.of(), input.targetTrip(), null, null));
        }
        var budget = new AiRailTurnBudget(clock, input.remainingCalls(), Instant.ofEpochMilli(input.deadlineEpochMs()),
                () -> "user_cancelled".equals(control.reason().get()));
        var scope = new AuthorizedTurn(input.requestId(), input.itineraryVersion(), input.operation(), input.boundary(),
                input.primary(), input.continueWhen(), input.alternatives() == null ? List.of() : input.alternatives(),
                input.targetTrip(), input.preference(), input.candidateId(), input.totalDays());
        var result = service.execute(scope,
                () -> "route_changed".equals(control.reason().get()) ? -1 : scope.itineraryVersion(), budget, advisor, recommender);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    @DeleteMapping(PATH + "/{requestId}")
    ResponseEntity<Void> cancel(@PathVariable String requestId,
                                @RequestParam(defaultValue = "user_cancelled") String reason,
                                HttpServletRequest connection) {
        AiController.requireLocal(connection);
        UUID id = requestId(requestId);
        if (!"user_cancelled".equals(reason) && !"route_changed".equals(reason)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }
        Instant now = clock.instant();
        discardExpired(now);
        var key = new TurnKey(SessionAccess.requestOwner(connection), id);
        Control control = turns.computeIfAbsent(key, ignored ->
                new Control(now.plusSeconds(AiRailTurnBudget.MAX_DURATION_SECONDS)));
        control.reason().compareAndSet(null, reason);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private void discardExpired(Instant now) {
        turns.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().expiresAt()));
    }

    private static UUID requestId(String value) {
        if (value != null && value.length() == 36) {
            try {
                UUID id = UUID.fromString(value);
                if (id.toString().equals(value)) return id;
            } catch (IllegalArgumentException ignored) {
                // Invalid identities use the API's validation envelope.
            }
        }
        throw new ApiException(ErrorCode.VALIDATION_FAILED);
    }

    private record TurnKey(String owner, UUID id) {}

    private record Control(Instant expiresAt, AtomicReference<String> reason) {
        Control(Instant expiresAt) { this(expiresAt, new AtomicReference<>()); }
    }

    record Input(String requestId, Long itineraryVersion, Operation operation, Boundary boundary, Request primary,
                 ContinueWhen continueWhen, List<Alternative> alternatives, Integer remainingCalls, Long deadlineEpochMs,
                 Integer targetTrip, String preference, UUID candidateId, Integer totalDays) {}
}
