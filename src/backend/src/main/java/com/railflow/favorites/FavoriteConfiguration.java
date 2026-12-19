package com.railflow.favorites;

import com.railflow.rail.CityCatalog;
import com.railflow.rail.DatasetResolver;
import java.util.Optional;
import java.util.stream.Collectors;
import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("web")
@MapperScan(basePackageClasses = FavoriteMapper.class, annotationClass = Mapper.class)
class FavoriteConfiguration {
    @Bean
    Favorites favorites(FavoriteMapper mapper, DatasetResolver datasets, CityCatalog catalog,
                        Optional<Favorites.Verifier> verifier,
                        @Value("${railflow.favorites.retention-approved:false}") boolean approved) {
        return new Favorites(mapper, () -> catalog.load(datasets.resolveActive().row()).cities().values().stream()
                .map(CityCatalog.CityDetail::city)
                .collect(Collectors.toUnmodifiableMap(CityCatalog.City::cityId, CityCatalog.City::name)),
                approved ? verifier.orElse(null) : null);
    }
}
