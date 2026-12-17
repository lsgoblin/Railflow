package com.railflow.places;

import com.railflow.common.Params;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import java.math.BigDecimal;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("web")
public class PlaceSearchController {

    private final AmapPlaceSearch search;

    public PlaceSearchController(AmapPlaceSearch search) {
        this.search = search;
    }

    @GetMapping("/api/places/attractions")
    public ResponseEntity<AmapPlaceSearch.Attractions> attractions(@RequestParam Map<String, String> params) {
        int page = Params.optionalInt(params.get("page"), "page", 1, 1, Integer.MAX_VALUE);
        AmapPlaceSearch.Center center = null;
        if (params.containsKey("centerKind") || params.containsKey("centerName") || params.containsKey("poiId")
                || params.containsKey("longitude") || params.containsKey("latitude")) {
            try {
                center = new AmapPlaceSearch.Center(params.get("centerKind"), params.get("centerName"),
                        new BigDecimal(Params.requireText(params.get("longitude"), "longitude", 64)),
                        new BigDecimal(Params.requireText(params.get("latitude"), "latitude", 64)), params.get("poiId"));
            } catch (NumberFormatException ex) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "请确认查询中心坐标");
            }
        }
        var results = search.attractions(params.get("city"), params.get("q"), params.get("types"), page, center);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(results);
    }

    @GetMapping("/api/places")
    public ResponseEntity<AmapPlaceSearch.Results> places(@RequestParam(name = "q", required = false) String query) {
        String stripped = Params.trimUnicodeWhitespace(query);
        var results = search.search(Params.requireText(stripped, "q", 64));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(results);
    }
}
