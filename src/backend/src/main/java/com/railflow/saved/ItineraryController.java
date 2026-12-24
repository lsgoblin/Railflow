package com.railflow.saved;

import com.railflow.auth.SameOrigin;
import com.railflow.auth.SessionAccess;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("web")
@RequestMapping("/api/itineraries")
public class ItineraryController {
    private final Itineraries itineraries;

    public ItineraryController(Itineraries itineraries) {
        this.itineraries = itineraries;
    }

    @ModelAttribute("owner")
    long owner(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        var account = SessionAccess.requireAccount(request);
        // A different tab can switch the shared session after this tab captured its draft.
        if (!Long.toString(account.id()).equals(request.getHeader("X-RailFlow-Account"))) {
            throw new ApiException(ErrorCode.AUTH_REQUIRED);
        }
        if ("POST".equals(request.getMethod())) SameOrigin.require(request);
        return account.id();
    }

    @GetMapping
    Itineraries.Page list(@ModelAttribute("owner") Long owner,
                          @RequestParam(name = "before", required = false) LocalDateTime before,
                          @RequestParam(name = "cursor", required = false) UUID cursor) {
        return itineraries.list(owner, before, cursor);
    }

    @GetMapping("/{id}")
    Itineraries.Detail open(@ModelAttribute("owner") Long owner, @PathVariable("id") UUID id) {
        return itineraries.open(owner, id);
    }

    @GetMapping("/requests/{id}")
    Itineraries.Result receipt(@ModelAttribute("owner") Long owner, @PathVariable("id") UUID id) {
        return itineraries.receipt(owner, id);
    }

    @PostMapping
    Itineraries.Result write(@ModelAttribute("owner") Long owner, @RequestBody Itineraries.Command command, HttpServletRequest request) {
        return itineraries.write(owner, command, request.getSession(false));
    }
}
