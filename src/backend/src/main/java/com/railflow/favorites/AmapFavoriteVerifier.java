package com.railflow.favorites;

import com.railflow.common.ApiException;
import com.railflow.places.AmapPlaceSearch;
import com.railflow.rail.CityCatalog.CityDetail;
import java.util.Map;
import java.util.function.Supplier;

record AmapFavoriteVerifier(AmapPlaceSearch places, Supplier<Map<String, CityDetail>> cities)
        implements Favorites.Verifier {
    @Override
    public Favorites.Verified lookup(String poiId) throws Favorites.VerificationUnavailable {
        try {
            var place = places.detail(poiId);
            if (place == null) return null;
            String cityId = null;
            for (var entry : cities.get().entrySet()) {
                if (!AmapPlaceSearch.matchesCity(entry.getValue().city().name(), place.city())) continue;
                if (cityId != null) throw new Favorites.VerificationUnavailable();
                cityId = entry.getKey();
            }
            if (cityId == null) throw new Favorites.VerificationUnavailable();
            return new Favorites.Verified(cityId, place);
        } catch (ApiException failure) {
            throw new Favorites.VerificationUnavailable();
        }
    }
}
